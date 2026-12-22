package com.lykeke.launcher.desktop;

import android.view.View;

/**
 * 「最多这么高」的测量口径，供 {@link MaxHeightScrollView} 与 {@link MaxHeightLinearLayout} 共用。
 *
 * <p><b>为什么抽出来</b>：这两个类要问的是同一句话——「父容器给的高度跟我的上限，取小的那个」。
 * 夹高逻辑各写一遍的话，改边界就得记得改两处，而这类测量代码的错误在单测里看不出来、
 * 只会在真机上表现为「面板少一截」。
 *
 * <p>除 {@code View.MeasureSpec} 外零依赖，纯算术，可直接单测。
 *
 * <p><b>为什么对外方法收的是 int 而不是 MeasureSpec 对象</b>：{@code MeasureSpec} 在
 * Android 里就是一个打包成 int 的 32 位数（高 2 位模式、低 30 位尺寸），本类只用这两个分量，
 * 没有任何理由在方法签名上持有它。这样 JVM 单测可以自己拼规范（见下面的 {@link #spec}），
 * 不必依赖 {@code MeasureSpec.makeMeasureSpec}——它在不加载 Android 运行时的单测里返回 0。
 */
final class MaxHeightMeasure {

    /** 不夹高：上限未设（≤0）或父容器给的确定高度本来就不超过上限。 */
    static final int NO_CAP = -1;

    private static final int MODE_SHIFT = 30;
    private static final int MODE_MASK = 0x3 << MODE_SHIFT;

    /**
     * 本类认的模式常量。
     *
     * <p><b>为什么不直接用 {@code View.MeasureSpec.UNSPECIFIED}</b>：那三个常量是
     * {@code View.MeasureSpec} 的<b>编译期常量</b>，内联进字节码，取值稳定（0/1/2），
     * 所以这里再写一遍不会跟平台漂移；好处是单测不起 Android 运行时也能跑。
     * 下面 {@link #spec} 把「打包」这件平台小事也自己做一次，供单测构造规范用。
     */
    static final int UNSPECIFIED = 0;
    static final int EXACTLY = 1;
    static final int AT_MOST = 2;

    /**
     * 拼一个高度规范（与 {@code View.MeasureSpec.makeMeasureSpec} 同编码）。
     *
     * <p>只在单测里用得到：生产代码的规范由父容器给进来。
     */
    static int spec(int size, int mode) {
        return (size & ~MODE_MASK) | (mode << MODE_SHIFT);
    }

    /**
     * 算出本次测量该用的高度上限。
     *
     * <p>三种父容器模式的处理：
     * <ul>
     *   <li>{@code AT_MOST} / {@code UNSPECIFIED}：上限就是 {@code maxHeightPx}；
     *       父容器已经给了更小的 AT_MOST 时取更小的那个（不能撑破父容器）；</li>
     *   <li>{@code EXACTLY} 且没超过上限：返回 {@link #NO_CAP}，按父容器的尺寸走；</li>
     *       菜单面板写 {@code match_parent}、屏幕（384dp）比上限（346dp）高，
     *       原来的实现遇到 EXACTLY 直接 {@code return}，于是上限从没生效过，
     *       面板一直撑满整屏。</li>
     * </ul>
     *
     * @param maxHeightPx       调用方设的上限像素；≤0 表示不限制
     * @param heightMeasureSpec 父容器给的高度规范
     * @return 该用的上限像素；{@link #NO_CAP} 表示不用夹
     */
    static int capOf(int maxHeightPx, int heightMeasureSpec) {
        if (maxHeightPx <= 0) {
            return NO_CAP;
        }
        return capOfPacked(maxHeightPx, View.MeasureSpec.getMode(heightMeasureSpec),
                View.MeasureSpec.getSize(heightMeasureSpec));
    }

    /**
     * {@link #capOf} 的纯算术版：模式与尺寸由调用方拆好后传进来。
     *
     * <p>拆成两份只为可测：单测走这里，生产走 {@link #capOf}。两者判据必须一字不差，
     * 所以生产版本除了解包之外不多做任何判断。
     */
    static int capOfPacked(int maxHeightPx, int mode, int given) {
        if (maxHeightPx <= 0) {
            return NO_CAP;
        }
        if (mode == EXACTLY && given <= maxHeightPx) {
            return NO_CAP;
        }
        if (mode == AT_MOST || mode == EXACTLY) {
            return Math.min(maxHeightPx, given);
        }
        return maxHeightPx;
    }

    /**
     * 给「按上限重算一次」用的高度规范。
     *
     * <p>父容器原本是 EXACTLY 的，这里仍给 EXACTLY：上限已经算进 {@code cap} 了，
     * 再降成 AT_MOST 会让内容比上限矮时悄悄变矮（面板会随内容抖动）。
     */
    static int heightSpecFor(int cap, int heightMeasureSpec) {
        int platformMode = View.MeasureSpec.getMode(heightMeasureSpec) == View.MeasureSpec.EXACTLY
                ? View.MeasureSpec.EXACTLY
                : View.MeasureSpec.AT_MOST;
        return View.MeasureSpec.makeMeasureSpec(cap, platformMode);
    }

    /** 量完之后要不要把结果压到上限：只有「量出来比上限高」才压。 */
    static boolean overflows(int measuredHeight, int cap) {
        return cap != NO_CAP && measuredHeight > cap;
    }

    /** 工具类不实例化。 */
    private MaxHeightMeasure() {
    }
}
