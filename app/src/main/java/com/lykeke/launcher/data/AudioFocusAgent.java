package com.lykeke.launcher.data;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.AudioFocusMachine;
import com.lykeke.launcher.log.AppLog;

/**
 * 音频焦点的申请、释放与事件翻译（平台适配层：唯一直接用 {@link AudioManager} 做焦点的地方）。
 *
 * <p><b>为什么必须有这一层</b>：车机默认音乐声道与地图都是 3，两者共用一条声道。
 * 不申请焦点时，导航播报与音乐同时出声；申请之后，系统会在别人要声音时通知我们，
 * 我们才有机会按「永久失焦 / 短期失焦 / 可压低」分档处置。
 *
 * <p><b>两套接口怎么写才不会分叉</b>：API 26 起有 `AudioFocusRequest`，
 * API 19 ~ 25 只有旧版 {@code requestAudioFocus(listener, streamType, durationHint)}。
 * 申请与释放都写成同一对入口，内部分档；<b>分档判定问注入的 {@link Builder#modern(Boolean)}</b>，
 * 生产侧答案来自 {@code domain/CapabilityGate} 的 {@code FEATURE_AUDIO_FOCUS_MODERN}，
 * 单测侧直接注入 true / false 走完两条分支。这样「两条路都能测」不取决于跑测试的机器版本
 * （{@code 项目约定.md} §4「版本分档口径裁决」）。
 *
 * <p><b>不新增权限</b>：音频焦点是系统服务的一次调用，manifest 一条都不用加。
 *
 * <p><b>四种处置</b>都由 {@link AudioFocusMachine} 算，本类只照做。其中
 * {@code AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK} <b>必须不暂停</b>——一刀切全暂停会让用户
 * 觉得「听歌时一导航就断」，而那正是本轮要避免的体验。
 *
 * <p><b>释放一定要走到</b>：换源 / 关页 / 切收音机都要调 {@link #abandon()}。
 * 焦点申请到却不释放，别的应用（含导航）就永远拿不到。
 */
public final class AudioFocusAgent {

    private static final String TAG = "AudioFocus";

    /**
     * 焦点事件的承接者。
     *
     * <p>只有「停 / 压 / 还 / 续」四个动作，实现方不需要认识 {@code AUDIOFOCUS_*} 常量。
     */
    public interface Callback {
        /** 此刻是否真的在出声。焦点回调里要靠它判断「这个事件值不值得动作」。 */
        boolean isPlaying();

        /** 暂停（不自动续播）。 */
        void pause();

        /** 暂停，焦点回来要接着放。 */
        void pauseForResume();

        /** 把音量压到 {@link AudioFocusMachine#DUCK_VOLUME}。 */
        void duck();

        /** 把音量还原成 1.0，不改变播放态。 */
        void restoreVolume();

        /** 继续播放（调用前音量已由 {@link #restoreVolume()} 还原）。 */
        void resume();
    }

    /** 构造参数。 */
    public static final class Builder {
        private Context context;
        private Callback callback;
        private Boolean modern;

        /** 任意 Context（内部只留应用上下文）。 */
        public Builder context(Context value) {
            this.context = value;
            return this;
        }

        /** 事件承接者；传 null 时本类所有动作退化成空操作。 */
        public Builder callback(Callback value) {
            this.callback = value;
            return this;
        }

        /**
         * 是否走 API 26 的新版接口。
         *
         * <p><b>生产代码必须显式传值</b>（值取自能力门），不要留空——
         * 留空会退化成「按当前机型猜」，那样两条分支里总有一条在实际车机上走不到。
         * 本参数允许 null 只是为了让就地构造（诊断页 / 单测）不必先取能力门。
         */
        public Builder modern(Boolean value) {
            this.modern = value;
            return this;
        }

        /** 造出实例。 */
        public AudioFocusAgent build() {
            return new AudioFocusAgent(this);
        }
    }

    private final Context appContext;
    private final Callback callback;
    private final boolean modern;
    private final AudioFocusMachine machine = new AudioFocusMachine();
    private final Handler main = new Handler(Looper.getMainLooper());

    /**
     * API 26+ 的请求句柄；旧版路径恒为 null，释放后置回 null。
     *
     * <p>类型是 {@code Object} 而不是 `AudioFocusRequest`：字段声明本身就是
     * 「签名里引用了这个 since-26 的类」，API 19 的 Dalvik 照样要解析它并打
     * {@code VFY: unable to find class referenced in signature}。真正的类型留在
     * {@link AudioFocusRequestApi26} 里。
     */
    private Object request;

    /** 焦点回调；两条路径共用同一个实例（旧版直接传它，新版包进 request）。 */
    private final AudioManager.OnAudioFocusChangeListener listener =
            new AudioManager.OnAudioFocusChangeListener() {
                @Override
                public void onAudioFocusChange(int focusChange) {
                    onSystemEvent(focusChange);
                }
            };

    private AudioFocusAgent(Builder builder) {
        Context app = builder.context == null ? null : builder.context.getApplicationContext();
        this.appContext = app != null ? app : builder.context;
        this.callback = builder.callback;
        this.modern = builder.modern != null ? builder.modern.booleanValue() : false;
    }

    /** 是否走新版接口（诊断与单测用：验两条分支真的分开了）。 */
    public boolean usesModernApi() {
        return modern;
    }

    /**
     * 开始出声前申请焦点。
     *
     * <p><b>申请失败也要继续播</b>：拿不到焦点通常意味着别的应用正在占用声音，
     * 此时拦住播放只会让用户以为「点了没反应」。焦点是「尽量争取」，不是「准入许可」——
     * 返回 false 的调用方<b>不该</b>据此拒播。
     *
     * @return true 表示系统授予了焦点
     */
    public boolean request() {
        AudioManager am = audioManager();
        if (am == null) {
            return false;
        }
        try {
            int result;
            if (modern) {
                // 句柄经 out 参数回填（数组长度 1）。类型只在这里是 Object，真正的
                // AudioFocusRequest 留在隔离宿主内部，API 19 的 Dalvik 不解析它。
                Object[] handle = new Object[1];
                result = AudioFocusRequestApi26.request(am, listener, main, handle);
                request = handle[0];
            } else {
                result = requestLegacy(am);
            }
            boolean granted = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            // 脱敏：只记接口形态与结果，不记焦点等级、不记任何应用名
            AppLog.w(TAG, "申请焦点 " + (modern ? "新版" : "旧版")
                    + " 结果=" + (granted ? "已授予" : "未授予"));
            return granted;
        } catch (Throwable t) {
            // 老车机上 AudioManager 偶发 NPE / 服务被回收，一律当「未授予」，绝不把异常抛给播放路径
            AppLog.w(TAG, "申请焦点异常 " + t.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 释放焦点。任何状态都安全、可重复调用。
     *
     * <p><b>不提前返回</b>：哪怕从没申请成功也发一次释放——系统那边多一次是幂等的，
     * 少一次就会让导航永远拿不到声音。
     */
    public void abandon() {
        machine.reset();
        AudioManager am = audioManager();
        if (am != null) {
            try {
                if (modern) {
                    if (request != null) {
                        AudioFocusRequestApi26.abandon(am, request);
                    }
                } else {
                    am.abandonAudioFocus(listener);
                }
            } catch (Throwable t) {
                AppLog.w(TAG, "释放焦点异常 " + t.getClass().getSimpleName());
            }
        }
        request = null;
    }

    /**
     * 音频输出断开（拔耳机 / 蓝牙断开，{@code AUDIO_BECOMING_NOISY}）：暂停并清空续播意图。
     *
     * <p>与焦点事件不是一回事：没有人「要」声音，只是输出口没了。所以走独立入口，
     * 且必须清掉「等焦点回来续播」那个位——否则下次拿到焦点会去续播一段
     * 用户已经拔掉耳机的歌。
     */
    public void notifyOutputLost() {
        machine.onStoppedExternally();
        AppLog.w(TAG, "音频输出断开，已暂停");
        if (callback != null && callback.isPlaying()) {
            callback.pause();
        }
    }

    // ---------------- 内部 ----------------

    /** 旧版路径（API 19 ~ 25）：媒体流 + 长期占用。 */
    @SuppressWarnings("deprecation")
    private int requestLegacy(AudioManager am) {
        return am.requestAudioFocus(listener, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN);
    }

    /** 系统焦点事件 → 状态机 → 承接者。 */
    private void onSystemEvent(int focusChange) {
        boolean playing = callback != null && callback.isPlaying();
        int action = machine.handle(AudioFocusMachine.translate(focusChange), playing);
        dispatch(action);
    }

    /** 照状态机的结论办事。 */
    private void dispatch(int action) {
        Callback sink = callback;
        if (sink == null) {
            return;
        }
        switch (action) {
            case AudioFocusMachine.ACTION_PAUSE_HOLD:
                sink.pause();
                break;
            case AudioFocusMachine.ACTION_PAUSE_THEN_RESUME:
                sink.pauseForResume();
                break;
            case AudioFocusMachine.ACTION_DUCK:
                sink.duck();
                break;
            case AudioFocusMachine.ACTION_RESTORE:
                sink.restoreVolume();
                break;
            case AudioFocusMachine.ACTION_RESTORE_AND_RESUME:
                sink.restoreVolume();
                sink.resume();
                break;
            default:
                break;
        }
    }

    private AudioManager audioManager() {
        if (appContext == null) {
            return null;
        }
        try {
            Object service = appContext.getSystemService(Context.AUDIO_SERVICE);
            return service instanceof AudioManager ? (AudioManager) service : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
