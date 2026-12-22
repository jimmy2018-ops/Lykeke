package com.lykeke.launcher.altitude;

import java.util.Arrays;

/**
 * 滑动中位数滤波，专治 GPS 海拔的抖动。纯函数，零 {@code android.*}。
 *
 * <p><b>为什么不是滑动平均</b>：GPS 海拔的误差不是白噪声，而是「连着几帧都对、
 * 突然某一帧飘出去二三十米」的形态。滑动平均会把那次跳变稀释成「全都偏了几个米」，
 * 五个值摊下来每个都受污染；中位数直接把那一帧当成离群点丢掉，其余四帧原样输出。
 * 车机上「显示值不许自己跳」比「数值连续平滑」更重要，所以取中位数。
 *
 * <p><b>窗口 5 的含义</b>：中位数在窗口 5 下最多需要 3 帧同向样本才会移动，
 * 也就是「一次 ±30 m 的尖峰最多推不动显示值」。这条由单测钉死
 * （{@code AltitudeSmootherTest#aSingleThirtyMeterSpikeNeverMovesTheDisplay}）。
 *
 * <p><b>只在样本充足后才输出</b>：窗口没填满时输出已有样本的中位数——不padding 0、
 * 也不返回「平均一下先凑个数」。0 米在陆地上是错的，用 0 填充会让第一次显示就是个假海拔。
 *
 * <p>本类<b>有状态但可单测</b>：状态只有那一个窗口，{@link #reset()} 可清空。
 * 非线程安全——车机上它只被一条定位回调线程碰，调用方不要跨线程共用。
 */
public final class AltitudeSmoother {

    /** 默认窗口长度：5 帧。 */
    public static final int DEFAULT_WINDOW = 5;

    private final double[] window;

    private final double[] sorted;

    private int filled;

    private int next;

    public AltitudeSmoother() {
        this(DEFAULT_WINDOW);
    }

    /**
     * @param windowSize 窗口长度，必须 ≥ 1；{@link #DEFAULT_WINDOW} 是产品口径
     */
    public AltitudeSmoother(int windowSize) {
        if (windowSize < 1) {
            throw new IllegalArgumentException("窗口长度必须 ≥ 1，收到 " + windowSize);
        }
        this.window = new double[windowSize];
        this.sorted = new double[windowSize];
    }

    /**
     * 喂一个原始海拔，取回滤波后的海拔。
     *
     * @param meters 原始海拔，单位米；{@code NaN} / 无穷大这类脏样本直接忽略
     * @return 滤波后的海拔；窗口内一个有效样本都没有时返回 {@code NaN}
     */
    public double push(double meters) {
        if (Double.isNaN(meters) || Double.isInfinite(meters)) {
            return current();
        }
        window[next] = meters;
        next = (next + 1) % window.length;
        if (filled < window.length) {
            filled++;
        }
        return current();
    }

    /**
     * 当前滤波值（不改状态）。
     *
     * @return 窗口内有效样本的中位数；没有样本时为 {@code NaN}
     */
    public double current() {
        if (filled == 0) {
            return Double.NaN;
        }
        System.arraycopy(window, 0, sorted, 0, filled);
        Arrays.sort(sorted, 0, filled);
        int mid = filled / 2;
        if (filled % 2 == 1) {
            return sorted[mid];
        }
        // 偶数个样本取中间两个的平均：窗口还没填满时也只有这样才能给出唯一确定值
        return (sorted[mid - 1] + sorted[mid]) / 2.0;
    }

    /** 已经攒到的有效样本数（≤ 窗口长度）。 */
    public int size() {
        return filled;
    }

    /** 窗口长度。 */
    public int capacity() {
        return window.length;
    }

    /** 窗口是否已填满——界面可据此决定要不要标记「还在收敛」。 */
    public boolean isFull() {
        return filled == window.length;
    }

    /** 清空窗口（换了定位来源、或用户重新打开海拔卡时调）。 */
    public void reset() {
        filled = 0;
        next = 0;
        Arrays.fill(window, 0.0);
    }
}
