package com.lykeke.launcher.data;

import android.content.Context;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Build;

import com.lykeke.launcher.keys.MediaKeyRelay;
import com.lykeke.launcher.keys.MediaKeyRelayPolicy;
import com.lykeke.launcher.log.AppLog;

/**
 * {@link MediaKeyRelay.SessionLink} 的生产实现（data 层）：把语义转成
 * {@code TransportControls} 上的一个方法调用。
 *
 * <p><b>为什么不用「发一条 MEDIA_BUTTON 广播」</b>：那是本工程<b>已经在做</b>的事
 * （{@code domain/MediaKeys}），问题恰恰是它<b>不定向</b>——广播发给谁由系统决定。
 * 要「转给当前活跃的播放会话」只能直接拿会话的 {@code TransportControls}
 * ——这也是平台给出的唯一一条定向通道。
 *
 * <p><b>TOGGLE 的语义</b>：不转发「切换」这个动作，而是<b>先读当前播放态再决定发 play 还是
 * pause</b>——{@code TransportControls} 上根本没有 {@code toggle()}。
 *
 * <p><b>降级</b>：API 19 平台没有 {@code android.media.session}，所以本类
 * <b>只会在 {@link MediaSessionPicker#available(int)} 为真时被构造</b>；任何异常都归为
 * 返回 false（= 没发出去 = 上层放行），绝不向上抛。
 *
 * <p><b>每次转发都重查会话</b>：会话可能在两次按键之间换掉。{@code hasExternalSession} 只在
 * 判定阶段问一次，{@code relay} 里<b>再查一次</b>——两次之间用户可能刚好切了播放器，
 * 拿旧控制器发出去就是「按了一下，切了另一个 App 的歌」。
 *
 * <p><b>脱敏</b>：日志只记语义名与异常类型名，不记包名、不记歌名。
 */
public final class MediaKeyRelayLink implements MediaKeyRelay.SessionLink {

    private static final String TAG = "MediaKeyRelay";

    /** 应用上下文；只用于查会话，不持 Activity。 */
    private final Context context;

    public MediaKeyRelayLink(Context context) {
        this.context = context != null ? context.getApplicationContext() : null;
    }

    @Override
    public boolean hasExternalSession(int semantic) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return false;
        }
        return MediaSessionPicker.pickController(context) != null;
    }

    /**
     * 转一次：<b>重新查</b>当前会话 → 按语义调 {@code TransportControls} 对应方法。
     *
     * @param semantic {@link MediaKeyRelayPolicy} 的语义常量
     * @return true 表示真的调出去了
     */
    @Override
    public boolean relay(int semantic) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return false;
        }
        MediaController controller = MediaSessionPicker.pickController(context);
        if (controller == null) {
            return false;       // 会话已消失：按放行处理（验收第 5 条）
        }
        try {
            return send(controller, semantic);
        } catch (RuntimeException gone) {
            AppLog.w(TAG, "媒体键转发失败: " + nameOf(semantic)
                    + " / " + gone.getClass().getSimpleName());
        } catch (Throwable t) {
            AppLog.w(TAG, "媒体键转发失败: " + nameOf(semantic)
                    + " / " + t.getClass().getSimpleName());
        }
        return false;
    }

    /**
     * 语义 → {@code TransportControls} 方法。
     *
     * <p><b>为什么拆成两个方法</b>：{@code 仓库校验闸门} 的复杂度上限是
     * 10，而这一段本身就有 8 个 {@code case}。加上版本守卫与空检查后单方法算到 11，
     * 拆出去的是「拿 controls + 空检查」这一半，switch 留在 {@link #dispatch}。
     *
     * @return true 表示调用没抛异常
     */
    private static boolean send(MediaController controller, int semantic) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return false;
        }
        MediaController.TransportControls controls = controller.getTransportControls();
        if (controls == null) {
            return false;
        }
        return dispatch(controller, controls, semantic);
    }

    /**
     * 把语义落到 {@code TransportControls} 的一个具体方法上。
     *
     * <p><b>为什么这里还要再判一次版本</b>：静态检查只看<b>本方法内</b>有没有守卫，
     * 不看调用方——守卫只在 {@link #send} 里的话，这 8 个高版本调用会各自报一条
     * {@code NewApi}。两处都判是静态检查逼出来的，不是业务上的重复保护。
     */
    private static boolean dispatch(MediaController controller,
            MediaController.TransportControls controls, int semantic) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return false;
        }
        switch (semantic) {
            case MediaKeyRelayPolicy.SEMANTIC_PLAY:
                controls.play();
                return true;
            case MediaKeyRelayPolicy.SEMANTIC_PAUSE:
                controls.pause();
                return true;
            case MediaKeyRelayPolicy.SEMANTIC_STOP:
                controls.stop();
                return true;
            case MediaKeyRelayPolicy.SEMANTIC_NEXT:
                controls.skipToNext();
                return true;
            case MediaKeyRelayPolicy.SEMANTIC_PREV:
                controls.skipToPrevious();
                return true;
            case MediaKeyRelayPolicy.SEMANTIC_REWIND:
                controls.rewind();
                return true;
            case MediaKeyRelayPolicy.SEMANTIC_FORWARD:
                controls.fastForward();
                return true;
            case MediaKeyRelayPolicy.SEMANTIC_TOGGLE:
                return toggle(controller, controls);
            default:
                return false;
        }
    }

    /**
     * 播放 / 暂停切换：读当前态再决定发哪个。
     *
     * <p>{@code STATE_PLAYING} 才发 pause，其余一律发 play——包括「缓冲中」
     * （{@code STATE_BUFFERING}）：缓冲时用户按一下通常是「别等了，直接放」，
     * 发 pause 会让他更懵。
     */
    private static boolean toggle(MediaController controller, MediaController.TransportControls controls) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return false;
        }
        PlaybackState state = controller.getPlaybackState();
        boolean playing = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        if (playing) {
            controls.pause();
        } else {
            controls.play();
        }
        return true;
    }

    /** 语义名（日志用，脱敏：只有名字，没有任何播放内容）。 */
    private static String nameOf(int semantic) {
        switch (semantic) {
            case MediaKeyRelayPolicy.SEMANTIC_TOGGLE: return "TOGGLE";
            case MediaKeyRelayPolicy.SEMANTIC_PLAY: return "PLAY";
            case MediaKeyRelayPolicy.SEMANTIC_PAUSE: return "PAUSE";
            case MediaKeyRelayPolicy.SEMANTIC_NEXT: return "NEXT";
            case MediaKeyRelayPolicy.SEMANTIC_PREV: return "PREV";
            case MediaKeyRelayPolicy.SEMANTIC_REWIND: return "REWIND";
            case MediaKeyRelayPolicy.SEMANTIC_FORWARD: return "FORWARD";
            case MediaKeyRelayPolicy.SEMANTIC_STOP: return "STOP";
            default: return "NONE";
        }
    }
}
