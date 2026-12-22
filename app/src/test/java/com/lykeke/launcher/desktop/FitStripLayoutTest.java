package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么这些必须单测</b>：权重法的两个缺陷（余数丢了、没法设下限）在真机上
 * 只是「右边空一点」「文字被裁」，肉眼很难判定是布局错还是内容长。算成纯函数之后，
 * 每条边界都有一条断言钉着。
 */
public class FitStripLayoutTest {

    // ---------------- 1. 余数补齐：和必须正好等于可用宽度 ----------------

    /** 三段均分 1000px：334 / 333 / 333，和正好 1000（权重法会剩 1px 没人要）。 */
    @Test
    public void equalWeightsDistributeTheRemainder() {
        int[] widths = FitStripLayout.distribute(1000, new int[]{1, 1, 1});
        assertEquals(3, widths.length);
        assertEquals(1000, sum(widths));
        // 三段余数相同（都是 1/3），并列时下标小的先拿那 1px
        assertEquals(334, widths[0]);
        assertEquals(333, widths[1]);
        assertEquals(333, widths[2]);
    }

    /** 权重 2:1 分 1000：667 / 333，和 1000。 */
    @Test
    public void weightedSplitKeepsTotal() {
        int[] widths = FitStripLayout.distribute(1000, new int[]{2, 1});
        assertEquals(1000, sum(widths));
        assertEquals(667, widths[0]);
        assertEquals(333, widths[1]);
    }

    /** 两段均分奇数宽度：499 / 500。 */
    @Test
    public void oddWidthGoesToTheFirstSegment() {
        int[] widths = FitStripLayout.distribute(999, new int[]{1, 1});
        assertEquals(999, sum(widths));
        assertEquals(500, widths[0]);
        assertEquals(499, widths[1]);
    }

    /** 七段分 1080：和必须仍是 1080，且每段误差不超过 1px。 */
    @Test
    public void manyEqualSegmentsStillSumExactly() {
        int[] weights = {1, 1, 1, 1, 1, 1, 1};
        int[] widths = FitStripLayout.distribute(1080, weights);
        assertEquals(1080, sum(widths));
        int even = 1080 / 7;
        for (int width : widths) {
            assertTrue("每段与均分差不超过 1px：even=" + even + " got=" + width,
                    Math.abs(width - even) <= 1);
        }
    }

    /** 0 权重的段拿 0 宽，不会因为别的段分完还剩 0px 就分到 1px。 */
    @Test
    public void zeroWeightSegmentGetsNothing() {
        int[] widths = FitStripLayout.distribute(1000, new int[]{1, 0, 1});
        assertEquals(1000, sum(widths));
        assertEquals(0, widths[1]);
    }

    /** 负权重按「不占宽」处理，不出现负宽度。 */
    @Test
    public void negativeWeightIsTreatedAsZero() {
        int[] widths = FitStripLayout.distribute(600, new int[]{-3, 1});
        assertEquals(600, sum(widths));
        assertEquals(0, widths[0]);
        assertEquals(600, widths[1]);
    }

    /** 可用宽度 ≤0：全体 0，不返回负数也不除零。 */
    @Test
    public void nonPositiveAvailableGivesZeroWidths() {
        assertEquals(0, sum(FitStripLayout.distribute(0, new int[]{1, 1})));
        assertEquals(0, sum(FitStripLayout.distribute(-50, new int[]{1, 1, 1})));
    }

    /** 全 0 权重：没有可分配的对象，全体 0。 */
    @Test
    public void allZeroWeightsYieldZeros() {
        int[] widths = FitStripLayout.distribute(800, new int[]{0, 0});
        assertEquals(0, sum(widths));
    }

    /** 空表 / null 返回空数组，不崩。 */
    @Test
    public void emptyWeightsYieldEmptyArray() {
        assertEquals(0, FitStripLayout.distribute(800, null).length);
        assertEquals(0, FitStripLayout.distribute(800, new int[0]).length);
    }

    /** 权重很大也不溢出（用 long 算乘积）。 */
    @Test
    public void hugeWeightsDoNotOverflow() {
        int[] widths = FitStripLayout.distribute(1024, new int[]{1000000, 1000000});
        assertEquals(1024, sum(widths));
        assertEquals(512, widths[0]);
    }

    // ---------------- 2. 间距先扣再分 ----------------

    /** 三段 + 两条 10px 间距：净内容 980，和三段宽度之和正好 980。 */
    @Test
    public void gapsAreSubtractedBeforeSplitting() {
        int[] widths = FitStripLayout.measure(1000, new int[]{1, 1, 1}, 10, FitStripLayout.NO_MIN_WIDTH);
        assertEquals(980, sum(widths));
        assertEquals(3, widths.length);
    }

    /** 单段没有间距可扣。 */
    @Test
    public void singleSegmentHasNoGap() {
        int[] widths = FitStripLayout.measure(500, new int[]{1}, 10, FitStripLayout.NO_MIN_WIDTH);
        assertEquals(500, widths[0]);
    }

    /** 负间距按 0 处理，不会把总宽算多。 */
    @Test
    public void negativeGapIsTreatedAsZero() {
        int[] widths = FitStripLayout.measure(600, new int[]{1, 1}, -20, FitStripLayout.NO_MIN_WIDTH);
        assertEquals(600, sum(widths));
    }

    // ---------------- 3. 最小宽度下限 ----------------

    /** 宽够时每段都不低于下限，且和仍是可用宽度。 */
    @Test
    public void floorHoldsWhenThereIsRoom() {
        int[] widths = FitStripLayout.measure(1000, new int[]{1, 1, 1}, 0, 200);
        for (int width : widths) {
            assertTrue("下限 200 必须守住，got " + width, width >= 200);
        }
        assertEquals(1000, sum(widths));
    }

    /** 宽不够时按下限原样给出（宁可溢出也不压到看不清），不会给出小于下限的值。 */
    @Test
    public void tooNarrowStillHonorsTheFloor() {
        int[] widths = FitStripLayout.measure(300, new int[]{1, 1, 1}, 0, 200);
        for (int width : widths) {
            assertEquals(200, width);
        }
        assertTrue("总宽会超出 300，这是有意的", sum(widths) > 300);
    }

    /** 下限 0 表示不限：矮到 1px 也照分。 */
    @Test
    public void noMinWidthAllowsTinySegments() {
        int[] widths = FitStripLayout.measure(3, new int[]{1, 1, 1}, 0, FitStripLayout.NO_MIN_WIDTH);
        assertEquals(3, sum(widths));
    }

    /** 一段被抬到下限时，多出来的宽度从最宽的段里扣，总和保持不变。 */
    @Test
    public void raisingOneSegmentTakesWidthFromTheWidest() {
        // 1:9 分 1000 且下限 200 → 窄段抬到 200，宽段扣回 100
        int[] widths = FitStripLayout.measure(1000, new int[]{1, 9}, 0, 200);
        assertEquals(1000, sum(widths));
        assertTrue("窄段必须抬到下限", widths[0] >= 200);
        assertTrue("宽段必须还足够宽", widths[1] > widths[0]);
    }

    /** 下限参数为负数按 0 处理。 */
    @Test
    public void negativeFloorIsTreatedAsZero() {
        int[] widths = FitStripLayout.measure(600, new int[]{1, 1}, 0, -50);
        assertEquals(600, sum(widths));
    }

    // ---------------- 4. 摆放偏移（onLayout 用） ----------------

    /** 三段 100 + 两条 10px 间距：左边界 0 / 110 / 220。 */
    @Test
    public void leftsAccountForGap() {
        int[] lefts = FitStripLayout.lefts(new int[]{100, 100, 100}, 0, 10);
        assertEquals(0, lefts[0]);
        assertEquals(110, lefts[1]);
        assertEquals(220, lefts[2]);
    }

    /** 起始左边界非 0 时整体平移。 */
    @Test
    public void leftsStartFromGivenOffset() {
        int[] lefts = FitStripLayout.lefts(new int[]{50, 50}, 20, 0);
        assertEquals(20, lefts[0]);
        assertEquals(70, lefts[1]);
    }

    /** 0 宽的段不加间距（它不占位），后一段不会因此错开一格。 */
    @Test
    public void zeroWidthSegmentDoesNotConsumeGap() {
        int[] lefts = FitStripLayout.lefts(new int[]{100, 0, 100}, 0, 10);
        assertEquals(0, lefts[0]);
        assertEquals(110, lefts[1]);
        assertEquals(110, lefts[2]);
    }

    /** 空表返回空数组。 */
    @Test
    public void emptyWidthsYieldEmptyLefts() {
        assertEquals(0, FitStripLayout.lefts(null, 0, 10).length);
        assertEquals(0, FitStripLayout.lefts(new int[0], 0, 10).length);
    }

    // ---------------- 5. 最小总宽 ----------------

    /** 三段下限 200 + 两条 10px 间距 = 620。 */
    @Test
    public void minTotalWidthCountsFloorsAndGaps() {
        assertEquals(620, FitStripLayout.minTotalWidth(new int[]{1, 1, 1}, 10, 200));
    }

    /** 0 权重的段不计入下限与间距。 */
    @Test
    public void minTotalWidthSkipsZeroWeightSegments() {
        assertEquals(200, FitStripLayout.minTotalWidth(new int[]{1, 0}, 10, 200));
    }

    /** 空表最小总宽 0。 */
    @Test
    public void minTotalWidthOfEmptyIsZero() {
        assertEquals(0, FitStripLayout.minTotalWidth(new int[0], 10, 200));
        assertEquals(0, FitStripLayout.minTotalWidth(null, 10, 200));
    }

    private static int sum(int[] values) {
        int total = 0;
        for (int value : values) {
            total += value;
        }
        return total;
    }
}
