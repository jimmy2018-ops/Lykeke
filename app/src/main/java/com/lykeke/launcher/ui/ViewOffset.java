package com.lykeke.launcher.ui;

import android.view.View;

/**
 * 视图坐标换算：把某个子视图的坐标换算到它某个祖先的坐标系里（UI 表现层，纯静态）。
 *
 * <p><b>为什么需要它</b>：自绘的辉光 / 环形进度画在<b>画布持有者</b>（就是调
 * {@code dispatchDraw} 的那个 View）的坐标系里，而 {@link View#getLeft()} /
 * {@link View#getTop()} 返回的是<b>相对父容器</b>的坐标。封面嵌在
 * 「封面容器 → 正在播放块 → 左栏 → 主体 → 内容层」好几层里，直接拿
 * {@code anchor.getLeft()} 当画布坐标，等于把整圈光画到封面上方一百多像素处
 *
 * <p><b>本类只做换算，不做绘制</b>：把「逐级累加父链偏移」这一件事收在一处，
 * 两个画笔（{@link CoverGlowPainter} / {@link LyricRingPainter}）与两个调用点
 * （音乐页 / 桌面卡）都走同一套口径，不留第二份偏移算法。
 *
 * <p><b>API 19 可用</b>：只读 {@link View#getLeft()} / {@link View#getTop()} /
 * {@link View#getParent()}，均为 API 1 起提供。
 */
public final class ViewOffset {

    private ViewOffset() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * child 左上角在 ancestor 坐标系里的坐标。
     *
     * <p>从 child 起逐级累加 {@code getLeft()} / {@code getTop()}，走到 ancestor 为止
     * （ancestor 自己的偏移不计入——它正是坐标系的原点）。child 与 ancestor 是同一个
     * 视图时返回 {@code {0,0}}。
     *
     * <p><b>取不到返回 {@code {0,0}}</b>：ancestor 为 null，或 child 根本不在 ancestor
     * 的子树里（父链走到根都没遇到它）时，返回零偏移而不是半截累加值——半截值会让人
     * 以为坐标是对的，实际上漏掉了上面几层的偏移，比直接返回零更难查。
     *
     * @param child    子视图（要换算的视图）
     * @param ancestor 坐标系持有者（一般是画布所属的 View）
     * @return 长度为 2 的数组 {@code {x, y}}；任何异常路径都返回 {@code {0,0}}
     */
    public static int[] in(View child, View ancestor) {
        if (child == null || ancestor == null) {
            return zero();
        }
        int x = 0;
        int y = 0;
        View node = child;
        while (node != null) {
            if (node == ancestor) {
                return new int[]{x, y};
            }
            x += node.getLeft();
            y += node.getTop();
            node = parentOf(node);
        }
        return zero();
    }

    /** 取父视图；父不是 View（如 ViewRootImpl）时返回 null，循环自然结束。 */
    private static View parentOf(View view) {
        Object parent = view.getParent();
        return parent instanceof View ? (View) parent : null;
    }

    /** 零偏移（每次返回新数组，避免调用方改到共享实例）。 */
    private static int[] zero() {
        return new int[]{0, 0};
    }
}
