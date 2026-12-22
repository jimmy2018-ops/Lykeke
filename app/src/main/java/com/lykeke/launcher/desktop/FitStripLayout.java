package com.lykeke.launcher.desktop;

/**
 * 比例适配条的布局算术（纯计算，零 Android import，差距表 #13）。
 *
 * <p><b>为什么不用 {@code layout_weight}</b>：{@code LinearLayout} 的权重是「先量内容、
 * 再把剩余宽度按权重分」，两个后果在车机上都是实在的缺陷：
 * <ol>
 *   <li><b>余数丢了</b>：三段 1:1:1 分 1000px，每段 333px，最后 1px 谁也不要——
 *       画出来右边空一格，肉眼可见没对齐；</li>
 *   <li><b>没法设下限</b>：某一段内容只有 12px 宽时，权重照样给它 333px；
 *       反过来内容要 400px 时权重只给 333px，文字被裁。权重只管比例，不管「放不放得下」。</li>
 * </ol>
 * 本类把这两件事一次算清：先按权重比例分配，再把余数按「小数部分从大到小」逐像素补齐
 * （{@link #fractionalParts}），宽度不足时先保证每段拿到 {@code minWidth}、剩下的按权重缩。
 *
 * <p><b>为什么单独一个类</b>：这段算术有四条边界（份额不足下限 / 余数分配 / 间距吃掉宽度 /
 * 总宽为 0），每条都要单测。埋在 {@code onMeasure} 里就只能靠真机截图判断。
 *
 * <p><b>确定性</b>：余数分配的并列按<b>下标小的优先</b>，同一输入永远得到同一结果——
 * 否则每次重绘宽度可能在两段之间跳一个像素。
 */
public final class FitStripLayout {

    /** 一段的最小宽度（像素），低于它这一段就不该存在；由调用方按内容定，这里只收数字。 */
    public static final int NO_MIN_WIDTH = 0;

    private FitStripLayout() {
    }

    /**
     * 按权重分配可用宽度（含余数补齐）。
     *
     * <p>三段处理顺序：①非正权重与 0 宽度的段直接给 0；②按权重算精确份额；
     * ③余数按小数部分从大到小逐像素补齐，直到总宽正好等于 {@code available}。
     *
     * @param available 可用总宽（像素，已扣掉间距）；≤0 时全体返回 0
     * @param weights   各段权重；≤0 视为该段不占宽度。null 或空表返回空数组
     * @return 与 {@code weights} 等长的宽度数组，其和正好等于 {@code available}
     *         （除非可用宽度太小、无法给每个正权重段至少 1px）
     */
    public static int[] distribute(int available, int[] weights) {
        if (weights == null || weights.length == 0) {
            return new int[0];
        }
        int[] widths = new int[weights.length];
        if (available <= 0) {
            return widths;
        }
        long totalWeight = 0L;
        for (int weight : weights) {
            if (weight > 0) {
                totalWeight += weight;
            }
        }
        if (totalWeight <= 0L) {
            return widths;
        }
        // 每一段的精确份额（用 long 算乘积，避免 1024 * 1000 这类乘法溢出 int）
        long[] remainders = new long[weights.length];
        int assigned = 0;
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] <= 0) {
                continue;
            }
            long scaled = (long) available * weights[i];
            widths[i] = (int) (scaled / totalWeight);
            remainders[i] = scaled % totalWeight;
            assigned += widths[i];
        }
        distributeRemainder(widths, remainders, weights, available - assigned);
        return widths;
    }

    /**
     * 把整段宽度算成「每段该画多宽」：先扣间距，再按权重分，最后逐段抬到最小宽度。
     *
     * <p><b>扣间距的顺序</b>：间距是每两段之间的一条空隙，{@code n} 段有 {@code n-1} 条。
     * 先扣再分，分出来的份额就是「净内容宽」，不会出现「分完才发现加起来加间距超了」。
     *
     * <p><b>低于最小宽度时怎么办</b>：按「先把每段压到恰好放下」处理——总宽连
     * {@code minWidth × n + gap × (n-1)} 都不够时，本方法<b>不再压低</b>，
     * 而是按 {@code minWidth} 原样给出（总宽会超出，由调用方裁剪或滚动）。
     * 理由：把文字压到看不清比溢出更糟，溢出至少还有机会被裁剪逻辑救回来。
     *
     * @param totalWidth 整条可用总宽（像素）
     * @param weights    各段权重
     * @param gapPx      段间距（像素，非负）
     * @param minWidth   每段最小宽度（像素；{@link #NO_MIN_WIDTH} 表示不设下限）
     * @return 与 {@code weights} 等长的宽度数组
     */
    public static int[] measure(int totalWidth, int[] weights, int gapPx, int minWidth) {
        if (weights == null || weights.length == 0) {
            return new int[0];
        }
        int gaps = Math.max(0, weights.length - 1) * Math.max(0, gapPx);
        int content = totalWidth - gaps;
        int floor = Math.max(0, minWidth);
        if (floor > 0 && content < floor * weights.length) {
            // 放不下：宁可溢出也不压到看不清（理由见方法注释）
            int[] widths = new int[weights.length];
            for (int i = 0; i < weights.length; i++) {
                widths[i] = weights[i] > 0 ? floor : 0;
            }
            return widths;
        }
        int[] widths = distribute(content, weights);
        return raiseToFloor(widths, weights, floor);
    }

    /**
     * 每段该占的像素再加上左侧的累计偏移（给 {@code onLayout} 用）。
     *
     * @param widths 各段宽度（{@code measure} 的结果）
     * @param left0  第一段的左边界（像素）
     * @param gapPx  段间距
     * @return 每段的左边界数组，长度与 {@code widths} 一致
     */
    public static int[] lefts(int[] widths, int left0, int gapPx) {
        if (widths == null || widths.length == 0) {
            return new int[0];
        }
        int[] lefts = new int[widths.length];
        int cursor = left0;
        for (int i = 0; i < widths.length; i++) {
            lefts[i] = cursor;
            cursor += widths[i] + (widths[i] > 0 ? Math.max(0, gapPx) : 0);
        }
        return lefts;
    }

    /**
     * 整条的最小总宽（各段下限 + 间距），给 {@code onMeasure} 报 {@code getSuggestedMinimumWidth}。
     *
     * @param weights  各段权重
     * @param gapPx    段间距
     * @param minWidth 每段最小宽度
     * @return 最小总宽；空表返回 0
     */
    public static int minTotalWidth(int[] weights, int gapPx, int minWidth) {
        if (weights == null || weights.length == 0) {
            return 0;
        }
        int segments = 0;
        for (int weight : weights) {
            if (weight > 0) {
                segments++;
            }
        }
        int gaps = Math.max(0, segments - 1) * Math.max(0, gapPx);
        return Math.max(0, minWidth) * segments + gaps;
    }

    /** 余数逐像素补齐：按小数部分从大到小，并列时按下标从小到大（确定性）。 */
    private static void distributeRemainder(int[] widths, long[] remainders, int[] weights,
                                            int remainder) {
        if (remainder <= 0) {
            return;
        }
        int guard = 0;
        int limit = remainder + weights.length + 1;
        while (remainder > 0 && guard < limit) {
            guard++;
            int pick = -1;
            for (int i = 0; i < widths.length; i++) {
                if (weights[i] <= 0) {
                    continue;
                }
                if (pick < 0 || remainders[i] > remainders[pick]) {
                    pick = i;               // 严格大于：并列时保留下标更小的那个
                }
            }
            if (pick < 0) {
                return;
            }
            widths[pick]++;
            remainders[pick] = -1L;         // 本轮已补过，下一轮让它排到最后
            remainder--;
            if (remainder > 0 && allConsumed(remainders, weights)) {
                resetRemainders(remainders, weights);   // 段数少于余数：允许再来一轮
            }
        }
    }

    private static boolean allConsumed(long[] remainders, int[] weights) {
        for (int i = 0; i < remainders.length; i++) {
            if (weights[i] > 0 && remainders[i] >= 0L) {
                return false;
            }
        }
        return true;
    }

    private static void resetRemainders(long[] remainders, int[] weights) {
        for (int i = 0; i < remainders.length; i++) {
            remainders[i] = weights[i] > 0 ? 0L : -1L;
        }
    }

    /** 低于下限的段抬到下限；抬出来的宽度按权重从最宽的段里扣，保证总和不变。 */
    private static int[] raiseToFloor(int[] widths, int[] weights, int floor) {
        if (floor <= 0) {
            return widths;
        }
        int deficit = 0;
        for (int i = 0; i < widths.length; i++) {
            if (weights[i] > 0 && widths[i] < floor) {
                deficit += floor - widths[i];
                widths[i] = floor;
            }
        }
        if (deficit <= 0) {
            return widths;
        }
        // 从最宽的段里扣回来：扣到恰好 floor 为止，扣不完就算了（宁可溢 1px 也不压到看不清）
        int guard = 0;
        while (deficit > 0 && guard < widths.length * 2) {
            guard++;
            int widest = -1;
            for (int i = 0; i < widths.length; i++) {
                if (weights[i] > 0 && widths[i] > floor
                        && (widest < 0 || widths[i] > widths[widest])) {
                    widest = i;
                }
            }
            if (widest < 0) {
                return widths;
            }
            int take = Math.min(deficit, widths[widest] - floor);
            widths[widest] -= take;
            deficit -= take;
        }
        return widths;
    }
}
