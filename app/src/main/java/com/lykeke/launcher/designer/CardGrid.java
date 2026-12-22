package com.lykeke.launcher.designer;

/**
 * 算成「每张卡实际从第几格起」。
 *
 * <p><b>为什么单独一个类</b>：碰撞调整只有这一处实现。控制器算「方向键左移一格要移到哪」
 * 需要它，卡片带算「这张卡摆在哪」也需要它——两处各写一遍必然会有一天算出两个答案，
 * 用户就会看到「按方向键卡片没动，或者跳了两格」。
 *
 * <p><b>排布规则</b>（按清单顺序逐张过）：
 * <pre>
 * x = (col >= 0) ? col : 上一张的右边
 * 如果 x 与上一张重叠（x &lt; 上一张右边），把 x 推到上一张右边
 * </pre>
 * 用户把卡拖到左边、但左边已被占时，卡片自动让到空位上，不会出现两张卡叠在一起
 * 看不出谁在上面的情况。
 *
 * <p><b>为什么不让总宽超过网格就报错</b>：用户可能把六张卡都设成占 6 格。
 * 那时按 {@link #basisOf} 把总宽放大（相当于等比压缩铺满），一张都不丢——
 *
 * <p>本类不持有状态、不碰存储、不碰 View，全部静态纯函数，可在 JVM 单测里直验。
 */
public final class CardGrid {

    /** 一条带的格数，与 {@link IDesignerController#GRID_CELLS} 同一份数字。 */
    public static final int CELLS = IDesignerController.GRID_CELLS;

    private CardGrid() {
    }

    /**
     * 算每张卡实际从第几格起（碰撞调整的唯一实现）。
     *
     * <p><b>排布规则</b>（逐张过，与项目经理的裁决一致）：
     * <pre>
     * x = (col >= 0) ? col : 上一张的右边
     * 如果 x 与上一张重叠（x &lt; 上一张右边），把 x 推到上一张右边
     * </pre>
     * 用户把卡拖到左边、但左边已被占时，卡片自动让到空位上，不会叠在一起。
     *
     * <p><b>显式列先按卡宽钳</b>：占 4 格的卡写「第 5 格」，加上宽度就出了 6 格网格。
     * 这种脏值在落地前按 {@link #clampColForSpan} 退到放得下的最右格，
     * 免得一张卡的脏数据把整条带撑成「超出网格」而整体缩水。
     *
     * <p><b>总宽超过 6 格不报错</b>：{@link #basisOf} 会把分母放大（等比压缩铺满），
     *
     * @param cols  每张卡想要的起始格号，{@link IDesignerController#COL_AUTO} 表示自动排在上一张右边；
     *              可为 null（全部当自动），长度不足的按自动处理
     * @param spans 每张卡占几格，非正数按 1 格算；长度即卡数
     * @return 与 {@code spans} 等长的起始格号数组，一定不小于 0、且互不重叠
     */
    public static int[] resolveCols(int[] cols, int[] spans) {
        int count = spans == null ? 0 : spans.length;
        int[] resolved = new int[count];
        int right = 0;
        for (int i = 0; i < count; i++) {
            int span = spanOf(spans, i);
            int wanted = wantedCol(cols, i, right);
            int bounded = cols != null && i < cols.length && cols[i] >= 0
                    ? clampColForSpan(wanted, span) : wanted;
            resolved[i] = Math.max(bounded, right);     // 碰撞：推到上一张右边
            right = resolved[i] + span;
        }
        return resolved;
    }

    /**
     * 把起始格号钳到「加上格数之后仍在网格内」的范围。
     *
     * <p><b>为什么单靠 {@link #clampCol} 不够</b>：占 4 格的卡放第 4 格，右边缘到第 7 格，
     * 已经出了 6 格网格；后面自动排的卡会被顶到第 8 格，整条带于是被判成「超出网格」
     * 而整体等比压缩——用户只是把一张卡拖到右边，所有卡却一起缩水了。
     * 因此拖动的目标格必须按这张卡自己的宽度来钳：最右只能到「末格 − 格数 + 1」。
     *
     * @param col   想要的起始格号
     * @param span  这张卡占几格
     * @return 0 ~ {@value #CELLS}-1 且保证右边缘不出网格的值
     */
    public static int clampColForSpan(int col, int span) {
        int width = Math.max(1, Math.min(span, CELLS));
        int max = CELLS - width;
        if (col < 0) {
            return 0;
        }
        return col > max ? max : col;
    }

    /**
     * 全带共分几格（等比压缩的分母）。
     *
     * @param resolvedCols 已解好的起始格号数组
     * @param spans        每张卡占几格
     * @return 至少 {@value #CELLS}；总格数或最右边界更大时跟着变大，保证一张卡都不溢出
     */
    public static int basisOf(int[] resolvedCols, int[] spans) {
        int count = spans == null ? 0 : spans.length;
        if (count == 0) {
            return CELLS;
        }
        int sum = 0;
        int maxEnd = 0;
        for (int i = 0; i < count; i++) {
            int span = spanOf(spans, i);
            sum += span;
            int end = colAt(resolvedCols, i) + span;
            if (end > maxEnd) {
                maxEnd = end;
            }
        }
        return Math.max(CELLS, Math.max(sum, maxEnd));
    }

    /** 第 i 张卡占几格；越界或非正数按 1 格。 */
    private static int spanOf(int[] spans, int i) {
        if (spans == null || i < 0 || i >= spans.length) {
            return 1;
        }
        return Math.max(1, spans[i]);
    }

    /** 第 i 张卡想从哪一格起；没指定（含契约里的自动值）就跟在上一张右边。 */
    private static int wantedCol(int[] cols, int i, int right) {
        if (cols == null || i < 0 || i >= cols.length || cols[i] < 0) {
            return right;
        }
        return cols[i];
    }

    /** 第 i 张卡的起始格号；数组短了按 0 算。 */
    private static int colAt(int[] resolvedCols, int i) {
        return resolvedCols == null || i < 0 || i >= resolvedCols.length ? 0 : resolvedCols[i];
    }
}
