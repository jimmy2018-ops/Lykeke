package com.lykeke.launcher.ui;

import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;

/**
 *
 * {@link Choreographer} 相邻两帧的<b>时间戳之差</b>，想用它代表「这台机器吐帧的节奏」。
 * 实测立刻发现这条<b>必然误判</b>：满帧运行时帧间隔恒等于 <b>16.67ms</b>，
 * 而预算是 16ms——健康的机器会被判成「每帧都超」，开屏 8 帧就把真折射关掉。
 * 帧间隔里有「等下一帧的睡眠时间」，它不是成本。
 *
 * <p>现在量的是<b>每帧从开始绘制到绘制返回的实际耗时</b>（{@code System.nanoTime} 夹住
 * {@code View#draw} 的那一段），并且<b>按帧累加</b>：同一帧里画了几块玻璃就把它们的耗时加起来。
 * 这才是「这一帧一共花了多少 CPU 时间在玻璃上」，也才是预算该比的那个数——
 * 一屏十几块玻璃各 2~3ms，单看都没超，加起来 30ms 掉帧，正是要抓的情况。
 *
 * <p><b>帧号怎么知道换了新的一帧</b>：用 {@link Choreographer} 的帧回调记一个递增的帧号，
 * 绘制时读到当前帧号；帧号变了就把上一帧的累计交给降级闸并清零。
 * 帧回调不参与预算判定，只负责「报数」。
 *
 * <p><b>什么时候装</b>：第一次有折射层真的要画时懒装一次（可重入、只装一个回调）。
 * 没有折射层的机器（视频壁纸 / 内存不够）一行都走不到，也就不装回调——
 * 不在启动路径上加任何成本。
 *
 * <p><b>分层</b>：UI 表现层的短生命周期工具（只持一个帧号与一个累计量），
 * 判定状态仍全部在 {@link GlassRefractionStats}（纯标量、可 JVM 单测）。
 */
public final class GlassFrameMeter {

    private static final String TAG = "GlassRefraction";

    /** 已经装过帧回调（只装一次；随进程存活）。 */
    private static boolean installed;

    /** 当前帧号（由 Choreographer 回调递增）。 */
    private static volatile long frameSerial;

    /** 上一帧累计到的玻璃绘制耗时（纳秒）。 */
    private static long pendingNanos;

    /** 累计值属于哪一帧。 */
    private static long pendingSerial;

    /** 计过的帧数（取证读）。 */
    private static volatile int frames;

    /** 逐帧样本的容量（600 帧 ≈ 10 秒满帧，足够算分位数）。 */
    private static final int SAMPLE_CAPACITY = 600;

    /** 逐帧样本（环形缓冲）。 */
    private static final long[] samples = new long[SAMPLE_CAPACITY];

    /** 已写入的样本数（满后等于容量）。 */
    private static int sampleCount;

    /** 下一个写入位置。 */
    private static int sampleNext;

    private GlassFrameMeter() {
    }

    /**
     * 装一次帧号回调（可重入，只会真的装一次）。
     *
     * <p><b>必须在主线程调</b>：{@link Choreographer} 要 Looper。折射层都在
     * {@code View#draw} 里，主线程天然满足；非主线程调用直接安静返回。
     */
    public static void install() {
        if (installed || Looper.myLooper() != Looper.getMainLooper()) {
            return;
        }
        installed = true;
        pendingSerial = -1L;
        pendingNanos = 0L;
        Choreographer.getInstance().postFrameCallback(new FrameCallback());
    }

    /**
     * 记一块玻璃在<b>本帧</b>画了多久。
     *
     * <p>帧号一变，说明上一帧已经画完：把它的累计交给降级闸，再开新的一帧。
     *
     * @param elapsedNanos 这一块玻璃本帧的绘制耗时（纳秒）
     */
    public static void record(long elapsedNanos) {
        if (elapsedNanos <= 0L || !GlassRefractionStats.enabled()) {
            return;
        }
        long serial = frameSerial;
        if (serial != pendingSerial) {
            flush();
            pendingSerial = serial;
        }
        pendingNanos += elapsedNanos;
    }

    /** 把上一帧的累计交给降级闸并清零。 */
    private static void flush() {
        if (pendingNanos <= 0L) {
            return;
        }
        long total = pendingNanos;
        pendingNanos = 0L;
        lastFrameNanos = total;
        frames++;
        samples[sampleNext] = total;
        sampleNext = (sampleNext + 1) % SAMPLE_CAPACITY;
        if (sampleCount < SAMPLE_CAPACITY) {
            sampleCount++;
        }
        if (GlassRefractionStats.note(total)) {
            //
            // 改前那句 `degraded: drawing plain (un-bent) backdrop from now on`
            // 在 {@code GlassRefractionDrawable#draw} 里打——而那一支同时被
            // 「真降级」与「取证挂起」两条路走到（{@code enabled()} 同时看两者），
            // 于是**取证 A/B 自己在日志里留下了 `degraded`**，
            // 验收判据「`degraded` 出现 0 次」就永远不成立。
            //
            // 现在降级日志只在这里打——**这里是唯一知道降级闸真的翻了的地方**
            // （{@code GlassRefractionStats#note} 返回 true = 刚刚翻成降级）。
            // 取证挂起那条另走一句 `suspended (evidence switch)`。
            Log.w(TAG, "degraded: drawing plain (un-bent) backdrop from now on"
                    + " (slowStreak=" + GlassRefractionStats.slowStreak()
                    + " budgetUs=" + (GlassRefractionStats.budgetNanos() / 1000L) + ")");
        }
    }

    /**
     * 打印一帧玻璃耗时的统计（取证用：给「全屏多卡」那个数字）。
     *
     * <p>由 debug 探针在采够帧之后调一次，把它写进 logcat——真桌面没有别的量法
     * （{@code dumpsys gfxinfo} 在 API 19 上什么都不给）。
     *
     * @param avgNanos 平均每帧玻璃耗时（纳秒）
     * @param frames   采样帧数
     */
    public static void reportAverage(long avgNanos, int frames) {
        Log.i(TAG, "GLASSFRAME frames=" + frames + " avgGlass="
                + (avgNanos / 1000L) + "us budget="
                + (GlassRefractionStats.budgetNanos() / 1000L) + "us enabled="
                + GlassRefractionStats.enabled());
    }

    /**
     *
     * <p>p50 / p90 / p99 / max 一次打全；样本不足时如实报 {@code samples=N}，
     * 不把「没有样本」写成 0。
     */
    public static void reportDistribution() {
        long[] values = samples();
        Log.i(TAG, "GLASSFRAME samples=" + values.length
                + " p50=" + (FramePercentiles.percentile(values, 50) / 1000L) + "us"
                + " p90=" + (FramePercentiles.percentile(values, 90) / 1000L) + "us"
                + " p99=" + (FramePercentiles.percentile(values, 99) / 1000L) + "us"
                + " max=" + (FramePercentiles.max(values) / 1000L) + "us"
                + " avg=" + (FramePercentiles.average(values) / 1000L) + "us"
                + " budget=" + (GlassRefractionStats.budgetNanos() / 1000L) + "us");
    }

    /**
     * 最近一批逐帧样本（拷贝）。
     *
     * @return 按采集顺序的样本；没有样本时长度 0
     */
    public static long[] samples() {
        int count = sampleCount;
        long[] copy = new long[count];
        if (count == 0) {
            return copy;
        }
        int start = count == SAMPLE_CAPACITY ? sampleNext : 0;
        for (int i = 0; i < count; i++) {
            copy[i] = samples[(start + i) % SAMPLE_CAPACITY];
        }
        return copy;
    }

    /**
     * 一个分位数（转发 {@link FramePercentiles}）。
     *
     * @param p 百分位 0~100
     * @return 帧耗时（纳秒）；无样本时 -1
     */
    public static long percentile(double p) {
        return FramePercentiles.percentile(samples(), p);
    }

    /** 计过的帧数（取证与单测读）。 */
    public static int frames() {
        return frames;
    }

    /** 上一帧累计到的玻璃耗时（纳秒）。取证用：没有重绘时读到的是最后一次的真值。 */
    public static long lastFrameNanos() {
        return lastFrameNanos;
    }

    /** 最近一帧玻璃占用的耗时（纳秒）。 */
    private static volatile long lastFrameNanos;

    /** 回到未装状态（单测之间要能重置；生产路径不会调）。 */
    public static void reset() {
        installed = false;
        frameSerial = 0L;
        pendingNanos = 0L;
        pendingSerial = -1L;
        frames = 0;
        sampleCount = 0;
        sampleNext = 0;
    }

    /** 帧号回调：只负责递增帧号，不参与预算判定。 */
    private static final class FrameCallback implements Choreographer.FrameCallback {

        @Override
        public void doFrame(long frameTimeNanos) {
            frameSerial++;
            if (GlassRefractionStats.enabled()) {
                Choreographer.getInstance().postFrameCallback(this);
            }
        }
    }
}
