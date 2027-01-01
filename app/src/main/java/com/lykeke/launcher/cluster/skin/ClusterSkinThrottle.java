package com.lykeke.launcher.cluster.skin;

/**
 * 皮肤刷新节流（纯逻辑，零 Android 依赖，可 JVM 单测）。
 *
 * <p><b>要解决什么</b>：车机上有一类信号是「高频、连续、几乎每帧都变」的——
 * 车速来自车控回调、歌词进度来自取词计时器。它们的刷新率与屏幕帧率同量级，
 * 而三带式皮肤的中环是个 270° 弧 + 缓存刻度位图，每一次 {@code invalidate()}
 * 就是一次整块重绘。放任它们按回调来多少帧就重绘多少帧，结果是
 * <b>老车机上中控/副屏掉帧、CPU 常驻偏高、耗电上升</b>，而肉眼根本看不出 60Hz 与 10Hz 的差别。
 *
 * <p><b>为什么 10Hz</b>：{@link #MIN_INTERVAL_MS} = 100ms 是本轮验收口径（「车速/歌词进度 ≤10Hz」）。
 * 人的视觉对弧线长度变化的分辨率远低于 10Hz 的粒度，再快只是烧电。
 *
 * <p><b>为什么节流器要按「通道」分别计时</b>：车速与歌词进度是两条独立的来源，
 * 共用一份时间戳时，车速的密集回调会把歌词的额度吃掉（或者反过来），
 * 于是「车速在变，歌词进度看起来卡住」。{@link Channel} 一通道一份计时。
 *
 * <p><b>为什么必须能「最后一帧必到」</b>：纯丢弃式节流（到点才放行、其余全扔）会让
 * 停止变化前的最后一帧丢掉——车速从 62 掉到 0 时，0 恰好落在窗口内被扔掉，
 * 屏幕上就一直停在 62 直到下一次变化。{@link #admit} 因此返回
 * {@link Verdict#DROP} 时调用方仍要记下这一帧，由 {@link #dueNow} 在窗口到期时补发。
 *
 * <p><b>时钟由调用方给</b>：本类不读 {@code SystemClock}、不 sleep、不起线程，
 * 单测可以把时间随意推进，不必真的等 100ms。
 */
public final class ClusterSkinThrottle {

    /** 最小刷新间隔：100ms ＝ 10Hz（车速与歌词进度共用这条口径）。 */
    public static final long MIN_INTERVAL_MS = 100L;

    /** 两条高频通道，各自计时、互不挤占额度。 */
    public enum Channel {
        /** 车速（含挡位等随车信号）。 */
        SPEED,
        /** 歌词行与进度。 */
        LYRIC
    }

    /** 一次 {@link #admit} 的裁决。 */
    public enum Verdict {
        /** 放行：立刻渲染。 */
        EMIT,
        /** 丢弃：记下这一帧，窗口到期时由 {@link #dueNow} 补发。 */
        DROP
    }

    private final long intervalMs;
    private final long[] lastEmitMs = new long[Channel.values().length];
    private final boolean[] everEmitted = new boolean[Channel.values().length];
    private final boolean[] hasPending = new boolean[Channel.values().length];

    /** 生产用：默认 10Hz。 */
    public ClusterSkinThrottle() {
        this(MIN_INTERVAL_MS);
    }

    /**
     * @param intervalMs 最小间隔，单位毫秒；{@code <= 0} 表示不节流（每帧都放行，单测/调试用）
     */
    public ClusterSkinThrottle(long intervalMs) {
        this.intervalMs = intervalMs;
    }

    /** 本实例的最小间隔（毫秒）；0 或负值表示不节流。 */
    public long intervalMs() {
        return intervalMs;
    }

    /**
     * 申请一次刷新额度。
     *
     * @param channel 通道；null 视为 {@link Channel#SPEED}
     * @param nowMs   当前时刻（毫秒，单调递增；由调用方提供）
     * @return {@link Verdict#EMIT} 立刻渲染；{@link Verdict#DROP} 记下待发
     */
    public Verdict admit(Channel channel, long nowMs) {
        int i = indexOf(channel);
        if (intervalMs <= 0L || !everEmitted[i] || nowMs - lastEmitMs[i] >= intervalMs) {
            lastEmitMs[i] = nowMs;
            everEmitted[i] = true;
            hasPending[i] = false;
            return Verdict.EMIT;
        }
        hasPending[i] = true;
        return Verdict.DROP;
    }

    /**
     * 窗口是否已到期、且有被丢弃的帧等着补发。
     *
     * <p>{@link #admit} 返回 {@link Verdict#DROP} 之后，调用方把「要渲染的状态」记在自己那儿，
     * 下次有动静（或宿主自己排的延时任务到点）时问一句本方法：true 就渲染一帧。
     *
     * @param channel 通道
     * @param nowMs   当前时刻
     * @return true 表示该补发
     */
    public boolean dueNow(Channel channel, long nowMs) {
        int i = indexOf(channel);
        return hasPending[i] && intervalMs > 0L && nowMs - lastEmitMs[i] >= intervalMs;
    }

    /**
     * 真的渲染了一帧：记时并清掉待发标记。
     *
     * <p>与 {@link #admit} 分开是因为「补发」路径不经过 {@code admit}：
     * 补发时不许再被裁决一次，否则窗口刚好又没到、这一帧永远发不出去。
     *
     * @param channel 通道
     * @param nowMs   当前时刻
     */
    public void emitted(Channel channel, long nowMs) {
        int i = indexOf(channel);
        lastEmitMs[i] = nowMs;
        everEmitted[i] = true;
        hasPending[i] = false;
    }

    /** 该通道有没有被丢弃、还没补发的帧。 */
    public boolean hasPending(Channel channel) {
        return hasPending[indexOf(channel)];
    }

    /**
     * 清空全部计时与待发标记。
     *
     * <p>皮肤从 show 进到 hide 时必须调：下一次 show 是一次全新的呈现，
     * 不该被上一次的窗口期挡住第一帧（车主看到的是「皮肤亮起来那一下是空的」）。
     */
    public void reset() {
        for (int i = 0; i < lastEmitMs.length; i++) {
            lastEmitMs[i] = 0L;
            everEmitted[i] = false;
            hasPending[i] = false;
        }
    }

    private int indexOf(Channel channel) {
        Channel c = channel == null ? Channel.SPEED : channel;
        return c.ordinal();
    }
}
