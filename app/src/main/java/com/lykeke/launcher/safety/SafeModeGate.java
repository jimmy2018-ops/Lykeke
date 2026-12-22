package com.lykeke.launcher.safety;

/**
 * 崩溃安全模式的判定与出口（safety 层，纯逻辑，零 android 依赖）。
 *
 * <p><b>它解决什么</b>：应用陷进「起来就崩 → 被拉起 → 又崩」时，越自动重启越糟。
 * 本类在连续 {@value CrashLoopCounter#MAX_STREAK} 次「刚启动就崩」之后，让本轮
 * <b>不再自动拉起后台服务 / 不再自动进自启流程</b>，等车主自己按一下「继续启动」。
 *
 * <p><b>可见出口：启动页一行提示 + 一个「继续启动」按钮</b>，可选通知。选启动页而不是通知，
 * 理由三条：
 * <ol>
 *   <li>目标车机是<b>常驻桌面</b>，用户一上车第一眼就是启动页；通知在车机下拉才看得见，
 *       很多人一辈子没打开过通知栏；</li>
 *   <li>通知在 API 19 要走 {@code NotificationCompat} 还得有渠道（26+），
 *       而「安全模式」是低频状态，为它多养一条通知通路不值；</li>
 *   <li>提示放在启动页只在<b>真进了安全模式</b>时出现，正常启动一行都不多，
 *       不占冷启动预算。</li>
 * </ol>
 *
 * <p><b>和保活的关系</b>：本类<b>不</b>改 {@code keepalive/} 的任何一行，也不调用它。
 * 它只在启动编排的入口回答一句「这一轮要不要拉起后台服务」——是就照原样拉，
 * 否则跳过。既有保活逻辑一个字节不动，因此保活自己的 {@code BOOT_COMPLETED} 恢复、
 * 周期自检、常驻服务语义全部保持不变。
 */
public final class SafeModeGate {

    /** 自启编排的探针：真实启动流程与单测都用它，安全模式只决定「调不调它」。 */
    public interface AutoStart {

        /**
         * 跑一遍自启流程（拉起后台服务之类）。
         *
         * @return true 表示这一轮真的跑了
         */
        boolean run();
    }

    /** 探针记录：真正的拉起动作在这里被拦下或放行。 */
    private final CrashLoopCounter counter;

    /**
     * @param counter 连续崩溃计数；null 时一律按「非安全模式」放行（降级不误锁）
     */
    public SafeModeGate(CrashLoopCounter counter) {
        this.counter = counter;
    }

    /**
     * 这一轮该不该自动拉起。
     *
     * @return true 表示处于安全模式，自启必须跳过
     */
    public boolean isSafeMode() {
        return counter != null && counter.isSafeMode();
    }

    /**
     * 启动编排的唯一入口：非安全模式才执行 {@code autoStart}。
     *
     * @param action  自启动作；null 视为「没有可跑的」返回 false
     * @return true 表示真的执行了
     */
    public boolean autoStartUnlessSafe(AutoStart action) {
        if (action == null || isSafeMode()) {
            return false;
        }
        return action.run();
    }

    /**
     * 进程刚起来时调用一次：记启动时刻，并在崩溃次数已到阈值时进入安全模式。
     *
     * <p>为什么不在这里清零：门槛是「稳定运行 5 分钟」，不是「这次起来了」。
     * 一起来就清零，等于每次重启都会把死循环的账抹掉，安全模式永远进不去。
     *
     * @param nowMs 当前时刻
     * @return true 表示本轮进入（或已在）安全模式
     */
    public boolean onProcessStart(long nowMs) {
        if (counter == null) {
            return false;
        }
        counter.markBoot(nowMs);
        if (counter.streak() >= CrashLoopCounter.MAX_STREAK) {
            counter.setSafeMode(true);
        }
        return counter.isSafeMode();
    }

    /**
     * 车主手动「继续启动」：解除安全模式并把计数清零，然后跑一次自启。
     *
     * @param nowMs  当前时刻
     * @param action 自启动作；null 表示只解除不启动
     * @return true 表示真的执行了自启
     */
    public boolean continueStart(long nowMs, AutoStart action) {
        if (counter != null) {
            counter.reset(nowMs);
        }
        return action != null && action.run();
    }

    /**
     * 稳定运行检查：过了阈值就把计数清零（在后台线程里周期调，主线程不碰）。
     *
     * @param nowMs 当前时刻
     * @return true 表示这一次把计数清了
     */
    public boolean settleIfStable(long nowMs) {
        return counter != null && counter.clearIfStable(nowMs);
    }

    /**
     * 记一次崩溃（由 {@code log/CrashHandler} 的落盘通路调用，不改变它原有的落盘与交还行为）。
     *
     * @param nowMs 当前时刻
     * @return 记完之后的连续次数
     */
    public int onCrash(long nowMs) {
        return counter == null ? 0 : counter.recordCrash(nowMs);
    }

    /**
     * 连续次数是否已经够进安全模式（只看计数，不看标志）。
     *
     * @return true 表示下次启动该进安全模式
     */
    public boolean shouldEnterSafeMode() {
        return counter != null && counter.streak() >= CrashLoopCounter.MAX_STREAK;
    }
}
