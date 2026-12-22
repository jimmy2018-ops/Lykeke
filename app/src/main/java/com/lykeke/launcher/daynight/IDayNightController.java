package com.lykeke.launcher.daynight;

/**
 * 日夜模式调度契约（domain 层，对应 docs/ARCHITECTURE.md 2.8 节与 3.4 节）。
 *
 * <p>把「什么时候切日间 / 什么时候切夜间」收敛成一份与界面无关的契约：
 * 界面只调这里的方法、只读 {@link #currentMode()} 与 {@link #scheduleMode()}，
 * 不碰闹钟、不读存储、不判系统版本。
 *
 * <p>三种调度模式：
 * <ul>
 *   <li>{@link #SCHEDULE_MANUAL} 手动：只认 {@link #setManualMode(int)}，不挂闹钟；</li>
 *   <li>{@link #SCHEDULE_TIMED} 定时：按 {@link #setSwitchTime} 配的起止时间到点切换（默认）；</li>
 *   <li>{@link #SCHEDULE_SENSOR} 传感器：跟随光照传感器 / 系统 UiMode，
 *       本机没有光感时降级为 {@link #SCHEDULE_TIMED}，不做静默失灵。</li>
 * </ul>
 *
 * <p>模式取值与 {@link com.lykeke.launcher.daynight.DayNightHelper} 保持一致：
 * {@code 0} 日间 / {@code 1} 夜间 / {@code -1} 未定。
 *
 * <p>老车机约束：任何一次设置变更都由实现方立即 commit() 同步落盘，熄火断电不丢；
 * 回调一律在主线程派发，界面可以直接改视图。
 */
public interface IDayNightController {

    /** 调度模式：手动，不自动切换。 */
    int SCHEDULE_MANUAL = 0;

    /** 调度模式：按时间自动切换（默认）。 */
    int SCHEDULE_TIMED = 1;

    /** 调度模式：跟随光感 / 系统 UiMode，无光感时降级为 {@link #SCHEDULE_TIMED}。 */
    int SCHEDULE_SENSOR = 2;

    /**
     * 启动调度：注册监听并挂上下一次切换闹钟。
     *
     * <p>新注册的监听会立刻收到一次当前模式，界面不必再自己拉一次。
     * 重复调用无副作用（同一监听不会重复登记，也不会重复回调）。
     *
     * @param l 界面刷新回调，可为 null（只挂调度不关心结果）
     */
    void start(Listener l);

    /**
     * 停止调度：取消闹钟并摘掉全部监听。
     *
     * <p>车机熄火前停掉，避免残留闹钟在后台把进程反复拉起。
     * 停止后仍可查询 {@link #currentMode()}，但不再有回调。
     */
    void stop();

    /**
     * 当前生效的日夜模式。
     *
     * @return {@code 0} 日间 / {@code 1} 夜间 / {@code -1} 尚未判定
     */
    int currentMode();

    /**
     * 手动切换并立即生效。
     *
     * <p>只改当前模式，不改 {@link #scheduleMode()}：定时模式下临时切一次，
     * 下一次到点仍按时间切换。模式本身即时落盘，重启后手动模式仍能复原。
     *
     * @param mode {@code 0} 日间 / {@code 1} 夜间；其它值回调 {@link Listener#onError(String)}
     */
    void setManualMode(int mode);

    /**
     * 设置调度模式。
     *
     * @param mode {@link #SCHEDULE_MANUAL} / {@link #SCHEDULE_TIMED} / {@link #SCHEDULE_SENSOR}；
     *             非法值回调 {@link Listener#onError(String)} 且不改变现状
     */
    void setScheduleMode(int mode);

    /** 当前调度模式，取值见 {@link #SCHEDULE_MANUAL} 等常量。 */
    int scheduleMode();

    /**
     * 设置日间 / 夜间起始时间并立即重排闹钟。
     *
     * <p>日间窗口为 [dayStart, nightStart)，允许跨零点（例如 20:00 起日间、08:00 起夜间）。
     * 时分越界或两个起点相同视为非法：回调 {@link Listener#onError(String)}，不落盘、不改现状。
     *
     * @param dayHour   日间起始小时 0 ~ 23
     * @param dayMin    日间起始分钟 0 ~ 59
     * @param nightHour 夜间起始小时 0 ~ 23
     * @param nightMin  夜间起始分钟 0 ~ 59
     */
    void setSwitchTime(int dayHour, int dayMin, int nightHour, int nightMin);

    /** 模式变化与异常回调。 */
    interface Listener {

        /**
         * 模式已变更（同一模式不会重复回调）。
         *
         * @param newMode {@code 0} 日间 / {@code 1} 夜间
         */
        void onModeChanged(int newMode);

        /**
         * 设置非法、闹钟注册失败或能力降级时的人话说明。
         *
         * @param reason 已本地化文案，不含技术术语，不返回 null
         */
        void onError(String reason);
    }
}
