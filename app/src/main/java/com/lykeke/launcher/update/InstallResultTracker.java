package com.lykeke.launcher.update;

/**
 * 安装尝试的记账与结果追踪（domain 层，纯 Java，零 android 依赖）。
 *
 * <p>与 {@link InstallOutcome} 分工：那个只回答「这次算成没成」，本类负责
 * 「记下这次尝试 → 过一会儿再问一次」。判据全部委托 {@link InstallOutcome#evaluate}，
 * 本类不另写一套规则。
 *
 * <p><b>为什么要记账</b>：安装被交给系统安装器之后，本应用拿不到任何回调
 * （理由见 {@link InstallOutcome} 的类注释）。唯一能判定的办法是「装之前记一笔
 * 本包 {@code lastUpdateTime}，之后比一次」。这份账因此必须落在这里，
 * 而且必须能跨页面存活——用户可能在更新页发起安装、切走、再回来。
 *
 * <p><b>不落盘</b>：这份账只在本次进程内有效。落盘反而是错的——车机熄火时会
 * 直接断电，下次启动读到一个「上次安装还没结论」的旧尝试，会把用户引到一句
 * 与现状无关的提示上。进程重启后状态回到 {@link InstallOutcome#NONE}，
 * 而那时本包到底换没换，看版本号就知道。
 *
 * <p><b>线程</b>：调用方都在主线程（安装按钮点击 / 页面刷新），本类不加同步。
 */
public final class InstallResultTracker {

    /** 等待窗口：默认 3 分钟。 */
    public static final long DEFAULT_WINDOW_MS = 3L * 60L * 1000L;

    /**
     * 读本包 {@code lastUpdateTime} 的口子。
     *
     * <p>抽成接口：production 实现要碰 {@code PackageManager}（平台层），
     * 而判定逻辑要在 JVM 单测里跑。
     */
    public interface Probe {
        /**
         * 本包最近一次被安装 / 更新时的系统时间。
         *
         * @return 毫秒时间戳；读不到返回 0（本类据此判「无法证明装成了」）
         */
        long lastUpdateTimeMs();
    }

    /** 时间源，单测注入固定时钟用。只用于算「过去了多久」，不用于任何日期显示。 */
    public interface Clock {
        /**
         * 单调递增的毫秒读数（与挂钟无关）。
         *
         * @return 毫秒；两次读数之差即经过时间
         */
        long nowMs();
    }

    private final Probe probe;
    private final Clock clock;
    private final long windowMs;

    /** 本次尝试发起时刻（单调时钟读数）；只有 {@link #active} 为 true 时才有意义。 */
    private long startedMs;

    /** 尝试发起前记下的 {@code lastUpdateTime}。 */
    private long beforeMs;

    /**
     * 有没有一次进行中的尝试。
     *
     * <p><b>为什么不用 {@code startedMs > 0} 当判据</b>：单调时钟的基准点是任意的，
     * 它完全可能在某个时刻读到 0（单测注入的假时钟就多数从 0 开始）。
     * 拿「时刻是不是 0」当「有没有尝试」，在那一刻会把刚发起的尝试当成没发起，
     * 结论永远停在 {@link InstallOutcome#NONE}。所以这里用一个独立的布尔。
     */
    private boolean active;

    /** 当前结论，取值见 {@link InstallOutcome}。 */
    private int outcome = InstallOutcome.NONE;

    /**
     * @param probe    读本包安装时间的口子；null 时永远判不出成功（按「没装成」处理，不编造）
     * @param clock    时间源；null 用系统时钟
     * @param windowMs 等待窗口；{@code <= 0} 时退化为「立刻判结论」，仍按 {@link InstallOutcome} 的规则走
     */
    public InstallResultTracker(Probe probe, Clock clock, long windowMs) {
        this.probe = probe;
        this.clock = clock != null ? clock : SYSTEM_CLOCK;
        this.windowMs = windowMs > 0L ? windowMs : DEFAULT_WINDOW_MS;
    }

    /**
     * 记一次新的安装尝试：先把当前 {@code lastUpdateTime} 记成基线，再置等待态。
     *
     * <p>重复调用会<b>重置</b>基线——用户点了「重新安装」就是一次新尝试，
     * 拿上一轮的基线去比只会把结论算错。
     */
    public void begin() {
        beforeMs = probe == null ? 0L : probe.lastUpdateTimeMs();
        startedMs = clock.nowMs();
        active = true;
        outcome = InstallOutcome.WAITING;
    }

    /**
     * 交给安装器时就已经失败（没有安装器 / 没放行未知来源）：不必再等。
     *
     * <p>这种失败与「装成了没有」是两回事，但界面要的是同一句「现在怎么样」，
     * 所以也进同一条结果通道，省掉第二条状态机。
     */
    public void markRejected() {
        active = false;
        outcome = InstallOutcome.REJECTED;
    }

    /**
     * 重新判一次当前尝试。
     *
     * <p>已经定型的结果不再变（成功就是成功，失败就是失败）：反复查询不该让
     * 一句「装成了」在下次刷新时自己退回「没装成」。
     *
     * @return 取值见 {@link InstallOutcome}
     */
    public int refresh() {
        if (!active || InstallOutcome.isFinal(outcome)) {
            return outcome;
        }
        long nowUpdate = probe == null ? 0L : probe.lastUpdateTimeMs();
        outcome = InstallOutcome.evaluate(beforeMs, nowUpdate,
                clock.nowMs() - startedMs, windowMs);
        if (InstallOutcome.isFinal(outcome)) {
            active = false;
        }
        return outcome;
    }

    /** 当前结论，不重新判。 */
    public int outcome() {
        return outcome;
    }

    /** 是否还有一次没定型的尝试（界面据此决定要不要再轮询一次）。 */
    public boolean isPending() {
        return outcome == InstallOutcome.WAITING;
    }

    /** 清账：换版本、重新检查更新时调，避免旧结论污染新一轮。 */
    public void clear() {
        active = false;
        startedMs = 0L;
        beforeMs = 0L;
        outcome = InstallOutcome.NONE;
    }

    /**
     * 生产时间源：{@link System#nanoTime()} 折算成毫秒。
     *
     * <p>用单调时钟而不是 {@code currentTimeMillis()}：车机上的系统时间会跟着 GPS
     * 对时跳一下，那一跳会让「过去了多久」算出负数或几十小时，把等待窗口判穿。
     * 这个值只参与减法，不参与任何日期显示，所以基准点在哪里都无所谓。
     */
    private static final Clock SYSTEM_CLOCK = new Clock() {
        @Override
        public long nowMs() {
            return System.nanoTime() / 1000000L;
        }
    };
}
