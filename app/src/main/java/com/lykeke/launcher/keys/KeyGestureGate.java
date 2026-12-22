package com.lykeke.launcher.keys;

/**
 * 方控「单击 / 双击 / 长按」的时序判定（业务领域层，<b>零 android import</b>）。
 *
 * <p><b>为什么必须是一个纯函数类</b>：分档判定是「按下一个键，过一会儿才决定刚才那下算什么」，
 * 天然带定时器。定时器若散进 {@code CustomKeyManager}（桌面前台）、{@code GlobalKeyRouter}
 * （全局通道）、{@code KeyCaptureService}（无障碍）三处，就会出现「同一个键在桌面按是双击、
 * 在导航里按是两次单击」这种没法解释的行为。所以<b>时间判定全在本类</b>：
 * 调用方只负责把「此刻几点」和「按下了 / 松开了 / 定时器到点」喂进来。
 *
 * <p>本类入参全是 {@code long} 与枚举，零 Android 依赖，每条时序边界都能在 JVM 上跑。
 *
 * <hr>
 *
 * <ol>
 *   <li>{@code ui/KeyCaptureService.onKeyEvent}：<b>收得到 ACTION_UP</b>。它写的是
 *       {@code if (event.getAction() != KeyEvent.ACTION_DOWN) return false;}——
 *       会拿 UP 来比较，就证明 UP 真的回调进来了，只是取到之后被放行丢掉。</li>
 *   <li>{@code data/EcarxKeyCaptureSource}：厂商接口 {@code IKeyCallback} 声明了
 *       {@code onKeyPressed(int)} 与 {@code onKeyReleased(int)}，本工程也实现了
 *       {@code Callback.onKeyReleased}，但方法体是空的（注释写「抬起丢弃」）。
 *       <b>抬起拿得到，只是没接</b>。</li>
 *   <li>{@code keys/GlobalKeyPolicy}：只认「按下且 {@code repeatCount == 0}」，抬起一律放行。</li>
 *   <li>{@code desktop/LauncherActivity}：{@code onKeyDown} 与 {@code onKeyUp} 都转发给
 *       {@code CustomKeyManager}；旧实现只在 {@code ACTION_UP} 执行动作。</li>
 * </ol>
 * （见 {@link KeyGestureDispatcher}），长按由「按下后一直没松开、走到
 * {@link #LONG_PRESS_MS}」判定，松手即取消——不靠猜。
 *
 * <p><b>降级余地</b>：万一某台车机的厂商通道只回调按下不回调抬起（接口在、实现空转），
 * 本类仍能工作——长按靠定时器兑现，单击靠双击窗口到点兜底。
 *
 * <hr>
 *
 * <p><b>单击等待的取舍（写进交付的那一条）</b>：一个键只要配了双击或长按，
 * 它的一次「按下又松开」就不能立刻当单击派发，必须等窗口关掉——这是双击语义的必然代价。
 * 为此提供开关「单击立即响应」（构造第二参）：打开后按下当即派发，<b>双击与长按不再生效</b>
 * （而不是「仍然生效但晚一点」，那会让一次按键执行两个动作）。只配单击的键在两档下都是<b>零延迟</b>。
 */
public final class KeyGestureGate {

    /**
     * 长按阈值（毫秒）。
     *
     * <p><b>取值理由</b>：方向盘正常按键时长在 80~200ms，误触最多到 300ms；而「我要长按」
     * 用户至少要按 500ms 才会觉得「我按住了」。500 落在两者之间：短于它的一定不是长按，
     * 长于它的基本就是长按。与 Android 官方 {@code ViewConfiguration.getLongPressTimeout()}
     * 同值，用户对手感已有预期，不自创一套。
     */
    public static final long LONG_PRESS_MS = 500L;

    /**
     * 双击间隔（毫秒）：第一次<b>按下</b>到第二次<b>按下</b>的最大间隔。
     *
     * <p><b>取值理由</b>：人手连按两下的间隔常在 120~250ms，超过 300ms 的两下更像两次独立
     * 操作。取 300 比上限略宽，容得下稍慢的连按，又不会把「两次有意单击」并成一次双击。
     *
     * <p><b>必须小于 {@link #LONG_PRESS_MS}</b>（300 &lt; 500）：这样「按得连」与「按得久」
     * 在时间轴上不会互相冒充——同时配双击与长按时，第二下落在 300ms 内是双击，
     * 第一下按住超过 500ms 是长按。
     */
    public static final long DOUBLE_TAP_MS = 300L;

    /** 触发方式位：单击。 */
    public static final int MODE_SINGLE = 1;

    /** 触发方式位：双击。 */
    public static final int MODE_DOUBLE = 1 << 1;

    /** 触发方式位：长按。 */
    public static final int MODE_LONG = 1 << 2;

    /** 三种全开。 */
    public static final int MODE_ALL = MODE_SINGLE | MODE_DOUBLE | MODE_LONG;

    /** 一次按键的判定结果；{@link #NONE} 表示「什么都不做」。 */
    public enum Event {
        /** 什么都不做。 */
        NONE,
        /** 确认是一次单击。 */
        SINGLE,
        /** 确认是一次双击。 */
        DOUBLE,
        /** 确认是一次长按。 */
        LONG
    }

    /** 相位：空闲。 */
    private static final int IDLE = 0;
    /** 相位：第一次按下已收到、还没松开。 */
    private static final int FIRST_DOWN = 1;
    /** 相位：第一次已松开，在双击窗口里等第二下。 */
    private static final int AFTER_FIRST = 2;
    /** 相位：第二下已按下、还没松开。 */
    private static final int SECOND_DOWN = 3;
    /** 相位：长按已兑现，等松手复位。 */
    private static final int LONG_HELD = 4;

    /** 配置的触发方式位掩码（不受「单击立即响应」影响，原样保存）。 */
    private final int mode;

    /** 「单击立即响应」：打开时双击与长按都不再生效。 */
    private final boolean immediateSingle;

    private int phase = IDLE;

    /** 本轮第一次按下的时刻。 */
    private long firstDownAt;

    /** 本轮第二次按下的时刻（仅 {@link #SECOND_DOWN} 有意义）。 */
    private long secondDownAt;

    /**
     * @param mode            触发方式位掩码；{@code 0} 时恒返回 {@link Event#NONE}
     * @param immediateSingle 是否「单击立即响应」
     */
    public KeyGestureGate(int mode, boolean immediateSingle) {
        this.mode = mode & MODE_ALL;
        this.immediateSingle = immediateSingle;
    }

    /** 实际生效的触发方式位（已考虑「单击立即响应」开关）。 */
    public int mode() {
        return immediateSingle ? (mode & MODE_SINGLE) : mode;
    }

    /** 配置里原本写了哪几位（不看开关），界面显示用。 */
    public int configuredMode() {
        return mode;
    }

    /** 是否还有挂起的手势（调用方据此决定要不要撤掉已排的定时器）。 */
    public boolean isPending() {
        return phase != IDLE;
    }

    /** 当前相位的中文名，仅用于诊断页展示。 */
    public String phaseName() {
        switch (phase) {
            case FIRST_DOWN:
                return "首次按下";
            case AFTER_FIRST:
                return "等第二下";
            case SECOND_DOWN:
                return "第二下按住";
            case LONG_HELD:
                return "长按已兑现";
            default:
                return "空闲";
        }
    }

    /** 复位成空闲；切页面、改映射、关掉全局方控时调，避免半个手势跨场景留在内存里。 */
    public void reset() {
        phase = IDLE;
        firstDownAt = 0L;
        secondDownAt = 0L;
    }

    // ---------------- 三个入口 ----------------

    /**
     * 收到一次「按下」（调用方已滤掉 {@code repeatCount > 0} 的连发）。
     *
     * @param nowMs 当前时刻（单调递增毫秒）
     * @return 立刻可以确定的结果；需要等窗口时返回 {@link Event#NONE}
     */
    public Event onDown(long nowMs) {
        if (immediateSingle) {
            reset();                          // 单击立即响应：按下即兑现
            return configured(MODE_SINGLE) ? Event.SINGLE : Event.NONE;
        }
        if (phase == IDLE || phase == LONG_HELD) {
            // 长按已兑现后收到的按下，是一次新的按键：上游已滤掉 repeatCount>0 的连发，
            // 走到这里的按下不会是「按住不放的补发」。就地开始新一轮，不必再挂复位定时器。
            return onFirstDown(nowMs);
        }
        if (phase == AFTER_FIRST) {
            return onSecondDown(nowMs);
        }
        return Event.NONE;                    // 已按住的重复按下（连发）：丢弃，不连发动作
    }

    /**
     * 收到一次「松开」。抬起<b>从不单独触发动作</b>，只把「按下之后松开」这条事实交给判定，
     * 让单击与双击立刻定案、让长按立刻取消。
     *
     * @param nowMs 当前时刻
     * @return 定案结果；{@link Event#NONE} 表示继续等
     */
    public Event onUp(long nowMs) {
        switch (phase) {
            case FIRST_DOWN:
                return onFirstUp(nowMs);
            case SECOND_DOWN:
                return onSecondUp(nowMs);
            case LONG_HELD:
                reset();                      // 长按已兑现过，松手只复位
                return Event.NONE;
            default:
                return Event.NONE;
        }
    }

    /**
     * 定时器到点：问一句「现在该不该有结论了」。
     *
     * <p>调用方按 {@link #nextDeadline(long)} 排表，到点就调本方法，不必自己算阈值。
     *
     * @param nowMs 当前时刻
     * @return 到点该兑现的结果；还没到任一阈值时返回 {@link Event#NONE} 且不改状态
     */
    public Event onTimer(long nowMs) {
        switch (phase) {
            case FIRST_DOWN:
                return onFirstDeadline(nowMs);
            case AFTER_FIRST:
                return nowMs - firstDownAt >= DOUBLE_TAP_MS ? close(Event.SINGLE) : Event.NONE;
            case SECOND_DOWN:
                return onSecondDeadline(nowMs);
            case LONG_HELD:
                return nowMs - firstDownAt >= LONG_PRESS_MS + DOUBLE_TAP_MS
                        ? close(Event.NONE) : Event.NONE;
            default:
                return Event.NONE;
        }
    }

    /**
     * 下一次该调 {@link #onTimer(long)} 的绝对时刻；没有挂起时返回 {@code -1}。
     *
     * @param nowMs 当前时刻（本方法不依赖它，留着是为了让调用方少写一句分支）
     * @return 绝对时刻；{@code -1} 表示不需要定时器
     */
    public long nextDeadline(long nowMs) {
        switch (phase) {
            case FIRST_DOWN:
                return firstDownAt + (configured(MODE_LONG) ? LONG_PRESS_MS : DOUBLE_TAP_MS);
            case AFTER_FIRST:
                return firstDownAt + DOUBLE_TAP_MS;
            case SECOND_DOWN:
                return secondDownAt + LONG_PRESS_MS;
            case LONG_HELD:
                return firstDownAt + LONG_PRESS_MS + DOUBLE_TAP_MS;
            default:
                return -1L;
        }
    }

    // ---------------- 各相位的转移 ----------------

    /** 空闲态按下：只配单击的直接兑现；其余挂起等窗口。 */
    private Event onFirstDown(long nowMs) {
        if (configured(MODE_SINGLE) && !configured(MODE_DOUBLE) && !configured(MODE_LONG)) {
            return Event.SINGLE;              // 只配单击：零延迟，不挂定时器
        }
        phase = FIRST_DOWN;
        firstDownAt = nowMs;
        return Event.NONE;
    }

    /**
     * 等第二下时按下。
     *
     * <p><b>为什么还要再判一次窗口</b>：定时器有可能被主线程上的别的事推迟，
     * 于是「窗口早就过期了，第二下才到」这件事真的会发生。此时若直接进第二下，
     * 第一下的单击就被吞了（用户少执行一个动作）。这里的处理是：
     * 先把第一下兑现成单击，再把这一下当成新一轮的第一下——两次按下各算各的。
     */
    private Event onSecondDown(long nowMs) {
        if (nowMs - firstDownAt > DOUBLE_TAP_MS) {
            phase = FIRST_DOWN;
            firstDownAt = nowMs;
            return configured(MODE_SINGLE) ? Event.SINGLE : Event.NONE;
        }
        phase = SECOND_DOWN;
        secondDownAt = nowMs;
        return Event.NONE;
    }

    /** 第一次按下后松开：配了双击就等第二下，否则立刻判单击。 */
    private Event onFirstUp(long nowMs) {
        if (configured(MODE_LONG) && nowMs - firstDownAt >= LONG_PRESS_MS) {
            phase = LONG_HELD;                // 松开事件迟到：按长按补上，不降级成单击
            return Event.LONG;
        }
        if (configured(MODE_DOUBLE)) {
            phase = AFTER_FIRST;
            return Event.NONE;
        }
        return close(configured(MODE_SINGLE) ? Event.SINGLE : Event.NONE);
    }

    /** 第二下松开：按住够久就是长按，窗口内且配了双击就是双击，否则单击。 */
    private Event onSecondUp(long nowMs) {
        if (configured(MODE_LONG) && nowMs - secondDownAt >= LONG_PRESS_MS) {
            return close(Event.LONG);
        }
        boolean withinWindow = secondDownAt - firstDownAt <= DOUBLE_TAP_MS;
        if (withinWindow && configured(MODE_DOUBLE)) {
            return close(Event.DOUBLE);
        }
        return close(configured(MODE_SINGLE) ? Event.SINGLE : Event.NONE);
    }

    /**
     * 第一次按下一直没松开的定时器。
     *
     * <p><b>配了长按时这里只可能给出长按</b>：手指还按着、时间又没到 500ms，
     * 就既不是长按、也还说不清是不是单击——单击要等松手（{@link #onUp(long)} 那条路）
     * 或双击窗口到点，定时器不能替它先把话说死，否则「按住不放」会在半路先执行一次单击、
     * 到了 500ms 再执行一次长按，一个手势两个动作。
     */
    private Event onFirstDeadline(long nowMs) {
        long held = nowMs - firstDownAt;
        if (configured(MODE_LONG)) {
            if (held >= LONG_PRESS_MS) {
                phase = LONG_HELD;
                return Event.LONG;
            }
            return Event.NONE;                // 还没到长按阈值，继续按着等
        }
        if (configured(MODE_DOUBLE) && held < DOUBLE_TAP_MS) {
            return Event.NONE;                // 双击窗口还没关
        }
        return close(configured(MODE_SINGLE) ? Event.SINGLE : Event.NONE);
    }

    /** 第二下一直没松开的定时器：按久了算长按，否则等松开定案。 */
    private Event onSecondDeadline(long nowMs) {
        if (configured(MODE_LONG) && nowMs - secondDownAt >= LONG_PRESS_MS) {
            return close(Event.LONG);
        }
        return Event.NONE;
    }

    private boolean configured(int bit) {
        return (mode & bit) != 0;
    }

    /** 复位并返回定案结果。 */
    private Event close(Event result) {
        reset();
        return result;
    }
}
