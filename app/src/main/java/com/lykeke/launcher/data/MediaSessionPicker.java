package com.lykeke.launcher.data;

import android.content.ComponentName;
import android.content.Context;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;

import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.MediaSessionAccess;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.music.PlayingListener;

import java.util.List;

/**
 * 「此刻该把媒体键送给谁」的唯一查询入口（data 层，API 21+）。
 *
 * <p><b>它干什么</b>：{@code MediaSessionManager.getActiveSessions()} 拿到系统里所有活跃会话，
 * 选出一个<b>外部播放器</b>的会话交给调用方。判定规则全在下面 {@link #pick} 里，
 * 是纯静态函数，可以在 JVM 上直接跑（入参是一组「会话摘要」，不是 {@code MediaController}）。
 *
 * <p><b>为什么在 data 层</b>：本类 import 了 {@code android.media.session}。业务层
 * （{@code keys/}）不许碰它——与 {@code music/MediaSessionBridge} 同一口径。
 * 业务层只认 {@code keys/MediaKeyRelay} 那个不含 android 的接口。
 *
 * <p><b>为什么不用 {@code PlayingListener} 的会话表</b>：那个表会被
 * `MusicSessionTracker` 的过滤规则筛过（只留常见音乐 App），转发的判定标准不同：
 * 转发要的是「任意一个外部播放器」，包括本工程不认识的播放器。
 *
 * <p><b>权限</b>：{@code getActiveSessions} 要求调用方是已启用的通知监听器；
 * 传 {@link PlayingListener} 的 {@link ComponentName} 复用它已有的「通知使用权」。
 * 没授权时抛 {@code SecurityException}，本类归一为「没有活跃会话」，由上层放行。
 *
 * 与 {@code music/MediaSessionBridge} 走<b>同一份</b>授权顺序
 * （{@link MediaSessionAccess#attemptOrder(boolean)}）：有平台签名时先试
 * {@code getActiveSessions(null)}，失败再退回传监听器组件名；没有平台签名时序列里
 * 只有通知监听器那一项，行为与加本功能之前逐字相同。
 * 两个读会话的地方共用一个判定，才不会出现「歌词能读、媒体键读不到」这种半截状态。
 *
 * <p><b>降级</b>：API 19 平台没有这些类，本类<b>只会在 {@link #available(int)} 为真时被加载</b>；
 * 其余异常一律归一为 null，不向上抛。
 */
public final class MediaSessionPicker {

    private static final String TAG = "MediaKeyRelay";

    /** 媒体会话 API 的起始版本。 */
    public static final int MIN_SDK = Build.VERSION_CODES.LOLLIPOP;

    private MediaSessionPicker() {
    }

    /**
     * 这个系统版本能不能查会话。
     *
     * @param sdkInt 系统版本号（由能力门或调用方注入，不在业务层直读 {@code Build}）
     * @return true 表示可以加载本类
     */
    public static boolean available(int sdkInt) {
        return sdkInt >= MIN_SDK;
    }

    /**
     * 挑一个外部播放会话并返回它的控制器。
     *
     * @param context 任意 Context；内部取应用上下文
     * @return 选中会话的控制器；没有可用会话 / 无权限 / 系统拒绝时 null（调用方据此放行）
     */
    static MediaController pickController(Context context) {
        if (context == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return null;
        }
        try {
            Context app = context.getApplicationContext();
            MediaSessionManager manager =
                    (MediaSessionManager) app.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (manager == null) {
                return null;
            }
            ComponentName listener = new ComponentName(app, PlayingListener.class);
            List<MediaController> controllers = sessionsOf(manager, listener,
                    hasMediaControlPrivilege());
            return pick(controllers, app.getPackageName());
        } catch (SecurityException denied) {
            // 两条授权都被拒：读不到会话，按「没有活跃会话」处理 → 上层放行
            AppLog.w(TAG, "没有通知使用权，媒体键按放行处理");
        } catch (RuntimeException broken) {
            AppLog.w(TAG, "媒体会话不可用: " + broken.getClass().getSimpleName());
        }
        return null;
    }

    /**
     * 按授权顺序拿会话列表，第一个成功的留下。
     *
     * <p>与 {@code MediaSessionBridge} 共用 {@link MediaSessionAccess} 的判定，
     * 本类不自己判「有没有平台签名」——两处各判一份必然分叉。
     *
     * @param manager   媒体会话服务
     * @param listener  本应用的通知监听器组件
     * @param privilege 是否持有 {@code MEDIA_CONTENT_CONTROL}
     * @return 会话列表；两条授权都没成时返回 null
     */
    private static List<MediaController> sessionsOf(MediaSessionManager manager,
                                                    ComponentName listener, boolean privilege) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return null;
        }
        for (int mode : MediaSessionAccess.attemptOrder(privilege)) {
            ComponentName target = MediaSessionAccess.needsListenerComponent(mode) ? listener : null;
            try {
                return manager.getActiveSessions(target);
            } catch (SecurityException denied) {
                // 这一条被拒，试下一条（有特权时下一条就是通知监听器）
            }
        }
        return null;
    }

    /**
     * 本应用有没有 {@code MEDIA_CONTENT_CONTROL}。
     *
     * <p>问能力门而不是自己查权限：判据只有 {@code IPlatformProbe} 一处。
     * 能力门拿不到时按「没有」处理——退回通知监听器那条现有路径。
     */
    private static boolean hasMediaControlPrivilege() {
        try {
            return EffectiveGate.get().can(ICapabilityGate.FEATURE_MEDIA_CONTROL);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    /**
     * 从会话列表里挑一个（<b>纯函数，单测主入口</b>）。
     *
     * <p>规则，按优先级：
     * <ol>
     *   <li>跳过 null、跳过本应用自己的会话（<b>绝不转发给自己</b>，否则就是回灌）；</li>
     *   <li>优先「正在播放」（{@code STATE_PLAYING}）的会话；</li>
     *   <li>播放中的没有就退一步：有播放态但没在播也算（<b>暂停中的播放器也是当前播放器</b>，
     *       用户按「播放」就是要它继续放）；</li>
     *   <li>再退一步：什么播放态都没报的会话也参与，但排在后面；</li>
     *   <li>同级里取列表靠前的（系统给的顺序本身含「最近活跃」）。</li>
     * </ol>
     *
     * <p><b>为什么「暂停中」也要能转发</b>：只认「正在播放」会让用户在最常见的场景
     * （暂停着，想按播放续上）完全失效——那时按键被放行、系统送给谁都由它决定，
     * 而这正是我们要修的问题。
     *
     * @param controllers 系统给的会话列表；可 null
     * @param selfPackage 本应用包名；为 null 时不做自我过滤
     * @return 选中的控制器；没有可用的返回 null
     */
    static MediaController pick(List<MediaController> controllers, String selfPackage) {
        if (controllers == null || controllers.isEmpty()) {
            return null;
        }
        MediaController playing = null;
        MediaController paused = null;
        MediaController unknown = null;
        for (MediaController controller : controllers) {
            if (controller == null || isSelf(controller, selfPackage)) {
                continue;
            }
            int state = stateOf(controller);
            if (state == PlaybackState.STATE_PLAYING) {
                if (playing == null) {
                    playing = controller;
                }
            } else if (state == PlaybackState.STATE_NONE || state == PlaybackState.STATE_ERROR) {
                if (unknown == null) {
                    unknown = controller;
                }
            } else if (paused == null) {
                paused = controller;
            }
        }
        if (playing != null) {
            return playing;
        }
        return paused != null ? paused : unknown;
    }

    /** 这个会话是不是本应用自己的。 */
    private static boolean isSelf(MediaController controller, String selfPackage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return true;    // 低版本无会话 API：保守地按「自家」处理，不转发
        }
        if (selfPackage == null) {
            return false;
        }
        try {
            return selfPackage.equals(controller.getPackageName());
        } catch (RuntimeException gone) {
            return true;    // 读不到包名时按自家处理：宁可不转发，也不能回灌
        }
    }

    /** 播放态；读不到按 {@code STATE_NONE}（0）处理。 */
    private static int stateOf(MediaController controller) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return 0;   // STATE_NONE = 0，但该常量本身也是 API 21；用字面量避免 NewApi
        }
        try {
            PlaybackState state = controller.getPlaybackState();
            return state != null ? state.getState() : PlaybackState.STATE_NONE;
        } catch (RuntimeException gone) {
            return PlaybackState.STATE_NONE;
        }
    }
}
