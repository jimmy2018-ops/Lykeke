package com.lykeke.launcher.domain;

/**
 * 音频焦点状态机（业务领域层，纯 Java，零 {@code android.*}）。
 *
 * <p><b>它解决的问题</b>：车机默认音乐声道与地图都是 3，两者共用一条声道。谁都不申请焦点时，
 * 导航播报与音乐同时出声——听起来就是"一导航就吵成一团"。申请了焦点还不够，
 * <b>四种焦点事件的处置必须分开</b>，一刀切全暂停的后果是"听歌时一导航就断"，
 * 一刀切全压低又会让长段语音被翻江倒海的音乐盖住。
 *
 * <p><b>为什么抽成纯类</b>：真机上调音频焦点要真出声、真放导航，没法在构建机上验。
 * 把"收到什么事件 → 该做什么动作"这段判断搬到这里，用 JUnit 把四种事件与它们的
 * 先后组合钉死；{@code data/AudioFocusAgent} 只负责把 {@code AudioManager} 的
 * 四个 {@code int} 翻译成本类的 {@link #EVENT_LOSS} 一族，再照返回值办事。
 *
 * <p><b>两个状态位就够</b>：
 * <ul>
 *   <li>{@code ducked}——此刻是不是压着音量（收到 {@link #EVENT_LOSS_TRANSIENT_CAN_DUCK} 后为真）；</li>
 *   <li>{@code waitingResume}——此刻的暂停是不是"等焦点回来就续播"（收到
 *       {@link #EVENT_LOSS_TRANSIENT} 后为真）。</li>
 * </ul>
 * {@link #EVENT_LOSS} 把两个位都清掉，这就是"<b>暂停且不再自动恢复</b>"的实现——
 * 不需要第三个"禁止恢复"标志位：不等待就是不恢复。
 *
 * <p><b>为什么 {@link #handle(int, boolean)} 要收 {@code playing}</b>：焦点事件是"别人要声音"
 * 的通知，不是"你现在在放"的事实。已经在暂停时收到 {@code CAN_DUCK}，再去压一次音量毫无意义；
 * 而在暂停时收到 {@code LOSS_TRANSIENT} 也不该把 {@code waitingResume} 打开——
 * 那会让用户手动暂停的歌在导航说完后自己响起来。
 */
public final class AudioFocusMachine {

    /** 未知 / 不该出现的事件：一律不动（宁可少做一个动作，也不要误暂停）。 */
    public static final int EVENT_UNKNOWN = 0;

    /** 永久失去焦点：别的应用要长期占用声音。 */
    public static final int EVENT_LOSS = 1;

    /** 短期失去焦点：导航播报、来电提示音——焦点一会儿就还回来。 */
    public static final int EVENT_LOSS_TRANSIENT = 2;

    /** 短期失去焦点但可以压低：导航短提示音。 */
    public static final int EVENT_LOSS_TRANSIENT_CAN_DUCK = 3;

    /** 重新拿到焦点。 */
    public static final int EVENT_GAIN = 4;

    // ---- 平台原始值（AudioManager.AUDIOFOCUS_* 的数值）----
    //
    // 为什么在这里再写一遍数字：翻译这一步本身就是「平台 → 我们」的边界，
    // 它必须能被 JVM 单测覆盖，而单测里拿不到 AudioManager 的运行时。
    // android.jar 里这四个是编译期常量，javac 会把引用内联成字面量，所以
    // AudioFocusMachineTest 能同时写「平台常量名」与「我们的常量」做等值断言——
    // 两边一旦漂移（极不可能，但这类静默错配最难查）测试立刻红。

    /** {@code AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK} 的数值。 */
    private static final int RAW_CAN_DUCK = -3;

    /** {@code AudioManager.AUDIOFOCUS_LOSS_TRANSIENT} 的数值。 */
    private static final int RAW_LOSS_TRANSIENT = -2;

    /** {@code AudioManager.AUDIOFOCUS_LOSS} 的数值。 */
    private static final int RAW_LOSS = -1;

    /** {@code AudioManager.AUDIOFOCUS_GAIN} 的数值。 */
    private static final int RAW_GAIN = 1;

    /** 什么都不做。 */
    public static final int ACTION_NONE = 0;

    /** 暂停，且焦点回来也不续播（永久失去焦点）。 */
    public static final int ACTION_PAUSE_HOLD = 1;

    /** 暂停，焦点回来后续播。 */
    public static final int ACTION_PAUSE_THEN_RESUME = 2;

    /** 不暂停，把音量压到 {@link #DUCK_VOLUME}。 */
    public static final int ACTION_DUCK = 3;

    /** 撤销压低，不改变播放态。 */
    public static final int ACTION_RESTORE = 4;

    /** 撤销压低并把播放接回去。 */
    public static final int ACTION_RESTORE_AND_RESUME = 5;

    /**
     * 压低时的音量系数。
     *
     * <p>取值理由：0.2 约合 -14 dB，是"还听得见旋律、但说话声明显压过去"的常用档位。
     * 压在<b>我们自己的播放器</b>上（{@code ExoPlayer.setVolume}），不动系统媒体音量——
     * 动系统音量会把用户自己拧的旋钮改掉，也会连带影响别的应用。
     */
    public static final float DUCK_VOLUME = 0.2f;

    /** 此刻压着音量。 */
    private boolean ducked;

    /** 此刻的暂停是"等焦点回来就续播"。 */
    private boolean waitingResume;

    /**
     * 把 {@code AudioManager} 的焦点常量翻成本类的事件。
     *
     * <p><b>为什么翻译放在这里而不是 data 层</b>：这一步是「八档系统语义 → 我们四档行为」
     * 的全部映射，它一旦写错，四类事件的处置就全错，而它完全不依赖任何 Android 对象。
     * 放在纯类里，JVM 单测能直接喂 {@code -3 / -2 / -1 / 1} 四个数进来验；
     * 留在 {@code data/AudioFocusAgent} 里就只能靠真车机验证。
     *
     * <p>四档写成独立比较而不是区间判断：这四个是平台常量，将来若平台再加一档，
     * 区间写法会把它错认成相邻那一档。
     *
     * @param focusChange {@code AudioManager.AUDIOFOCUS_*} 的原始值
     * @return {@link #EVENT_LOSS} 等；不认识的值返回 {@link #EVENT_UNKNOWN}
     */
    public static int translate(int focusChange) {
        if (focusChange == RAW_LOSS) {
            return EVENT_LOSS;
        }
        if (focusChange == RAW_LOSS_TRANSIENT) {
            return EVENT_LOSS_TRANSIENT;
        }
        if (focusChange == RAW_CAN_DUCK) {
            return EVENT_LOSS_TRANSIENT_CAN_DUCK;
        }
        if (focusChange == RAW_GAIN) {
            return EVENT_GAIN;
        }
        return EVENT_UNKNOWN;
    }

    /**
     * 处理一个焦点事件。
     *
     * @param event    {@link #EVENT_LOSS} 等事件常量；未知值返回 {@link #ACTION_NONE}
     * @param playing  此刻是否真的在出声
     * @return {@link #ACTION_NONE} 等动作常量，调用方照它办
     */
    public int handle(int event, boolean playing) {
        switch (event) {
            case EVENT_LOSS:
                return onLoss(playing);
            case EVENT_LOSS_TRANSIENT:
                return onLossTransient(playing);
            case EVENT_LOSS_TRANSIENT_CAN_DUCK:
                return onCanDuck(playing);
            case EVENT_GAIN:
                return onGain();
            default:
                return ACTION_NONE;
        }
    }

    /**
     * 永久失焦：停，并且不再自动恢复。
     *
     * <p>{@code playing} 为假时返回 {@link #ACTION_NONE}——本来就没出声，没有"停"可言。
     * 两个状态位在这里被一起清掉：这就是"不自动恢复"的全部实现。
     */
    private int onLoss(boolean playing) {
        ducked = false;
        waitingResume = false;
        return playing ? ACTION_PAUSE_HOLD : ACTION_NONE;
    }

    /**
     * 短期失焦：停，但记住"焦点回来要接着放"。
     *
     * <p>已经在暂停时不打开 {@code waitingResume}（用户手动暂停的歌不许自己响），
     * 但若此刻正压着音量（先 {@code CAN_DUCK}、后 {@code LOSS_TRANSIENT}），
     * 要把音量还回去——否则下一次起播会带着小音量。
     */
    private int onLossTransient(boolean playing) {
        if (playing) {
            ducked = false;
            waitingResume = true;
            return ACTION_PAUSE_THEN_RESUME;
        }
        if (ducked) {
            ducked = false;
            return ACTION_RESTORE;
        }
        return ACTION_NONE;
    }

    /**
     * 可以压低：<b>不暂停</b>，把音量压下去。
     *
     * <p>导航提示音就是这一档。压着的时候又来一次（连着两条播报）不重复压——
     * {@code ducked} 为真就返回 {@link #ACTION_NONE}，避免音量被反复写成同一个值。
     */
    private int onCanDuck(boolean playing) {
        if (!playing || ducked) {
            return ACTION_NONE;
        }
        ducked = true;
        waitingResume = false;
        return ACTION_DUCK;
    }

    /**
     * 焦点回来了：按进来的姿势分别处理。
     *
     * <p>只有 {@code waitingResume} 为真才续播；被 {@link #EVENT_LOSS} 停下来的
     * 那次暂停不置这个位，所以"永久失焦后焦点回来"落到 {@link #ACTION_RESTORE} / {@link #ACTION_NONE}，
     * <b>不会自己响</b>——用户得自己按播放。
     */
    private int onGain() {
        boolean resume = waitingResume;
        boolean restore = ducked;
        ducked = false;
        waitingResume = false;
        if (resume) {
            return ACTION_RESTORE_AND_RESUME;
        }
        return restore ? ACTION_RESTORE : ACTION_NONE;
    }

    /** 此刻压着音量（诊断与单测用）。 */
    public boolean ducked() {
        return ducked;
    }

    /** 此刻在等焦点回来续播（诊断与单测用）。 */
    public boolean waitingResume() {
        return waitingResume;
    }

    /**
     * 被外部原因叫停（拔耳机 / 蓝牙断开）：状态清零。
     *
     * <p>不复用 {@link #handle(int, boolean)}：这不是焦点事件，没有任何"焦点回来"的后续，
     * 所以两个状态位一律清掉，{@code waitingResume} 绝不能留着——否则下次拿到焦点时
     * 会去"续播"一段用户已经拔掉耳机的歌。
     */
    public void onStoppedExternally() {
        ducked = false;
        waitingResume = false;
    }

    /** 彻底归零（释放焦点 / 换承接者时用）。 */
    public void reset() {
        ducked = false;
        waitingResume = false;
    }
}
