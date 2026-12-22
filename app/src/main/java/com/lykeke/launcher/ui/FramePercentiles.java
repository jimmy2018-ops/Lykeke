package com.lykeke.launcher.ui;

import java.util.Arrays;

/**
 *
 * <p><b>为什么要有这一支</b>：{@link GlassFrameMeter} 原来只报「平均每帧玻璃耗时」。
 * 平均值看不见长尾——一屏十几块玻璃里偶发一两帧 30ms，平均下来只多 1~2ms，
 * 但那两帧就是用户看得见的卡顿。A2 要的是 <b>p50 / p90 / p99 / max</b>。
 *
 * <p><b>取法</b>：最近秩（nearest-rank）——把样本升序排，第 {@code ceil(p/100 * n)} 个。
 * 不插值：帧耗时本来就是整数纳秒，插值出来的数不对应任何一帧。
 *
 * <p><b>边界</b>：空数组返回 {@code -1}（「没有样本」与「0 纳秒」必须能分开）；
 * {@code p} 越界钳到 0~100。
 */
public final class FramePercentiles {

    private FramePercentiles() {
    }

    /**
     * 一个分位数。
     *
     * @param samples 逐帧样本；null / 空返回 -1
     * @param p       百分位（0~100，越界钳制）
     * @return 该分位上的帧耗时（纳秒）；无样本时 -1
     */
    public static long percentile(long[] samples, double p) {
        if (samples == null || samples.length == 0) {
            return -1L;
        }
        double clamped = p;
        if (clamped < 0.0) {
            clamped = 0.0;
        }
        if (clamped > 100.0) {
            clamped = 100.0;
        }
        long[] sorted = samples.clone();
        Arrays.sort(sorted);
        int rank = (int) Math.ceil(clamped / 100.0 * sorted.length);
        if (rank <= 0) {
            rank = 1;
        }
        if (rank > sorted.length) {
            rank = sorted.length;
        }
        return sorted[rank - 1];
    }

    /**
     * 最大值。
     *
     * @param samples 逐帧样本；null / 空返回 -1
     * @return 最大帧耗时（纳秒）
     */
    public static long max(long[] samples) {
        if (samples == null || samples.length == 0) {
            return -1L;
        }
        long best = samples[0];
        for (int i = 1; i < samples.length; i++) {
            if (samples[i] > best) {
                best = samples[i];
            }
        }
        return best;
    }

    /**
     * 平均值。
     *
     * @param samples 逐帧样本；null / 空返回 -1
     * @return 平均帧耗时（纳秒）
     */
    public static long average(long[] samples) {
        if (samples == null || samples.length == 0) {
            return -1L;
        }
        long sum = 0L;
        for (long value : samples) {
            sum += value;
        }
        return sum / samples.length;
    }
}
