package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 底栏一格一值排布算法的单测。
 *
 * <p>被测对象是 {@link DockRowLayout#distribute(int, int[], int[], float[])}——
 * 它是纯函数，不实例化任何 View（老车机 API 19 上没有 Robolectric）。
 * 覆盖五条规则：
 * <ol>
 *   <li>只有<b>第一个</b>权重 &gt; 0 的格子吃剩余，其余按基础宽固定；</li>
 *   <li>一格一值：640dp 档 8 格的宽度分配结果；</li>
 *   <li>剩余为负时固定项按同一系数等比收缩，不换行、不隐藏、不出现负宽；</li>
 *   <li>吃剩余那格不低于自己的最小宽；</li>
 *   <li>各格宽合计恒等于可用宽（除非全部缩到最小宽仍不够）。</li>
 * </ol>
 */
public class DockRowLayoutTest {

    /** 640dp 档：一格 48dp，组合格 96dp（与 values/dimens.xml 同口径，换算成 px 后以像素验算）。 */
    private static final int CELL = 48;

    private static final int COMBO = 96;

    /** 640dp 档内容宽：600dp（扣左右外边距 24 + 内边距 16）。 */
    private static final int CONTENT_640 = 600;

    /**
     * 8 格的基础宽：快捷 ×3（1 份）｜ 应用 ×2（1 份）｜ 组合 ×2（2 份）｜ 媒体（0，吃剩余）。
     *
     * <p>顺序与 {@link DockBarView} 的装配顺序一致，改装配顺序要同步改这里。
     */
    private static final int[] BASE_8 = {
            CELL * DockQuickSlotRow.MAX_CELLS, CELL * DockBarView.APP_CELLS,
            COMBO, COMBO, 0,
    };

    private static final int[] MIN_8 = {0, 0, 0, 0, CELL};

    private static final float[] WEIGHT_8 = {0f, 0f, 0f, 0f, 1f};

    // ---------------- 1. 一格吃剩余，其余固定 ----------------

    @Test
    public void firstWeightedCellTakesTheRemainingWidth() {
        int[] widths = DockRowLayout.distribute(600, new int[]{200, 200, 0},
                new int[]{0, 0, 0}, new float[]{0f, 0f, 1f});

        assertEquals("固定项按基础宽", 200, widths[0]);
        assertEquals("固定项按基础宽", 200, widths[1]);
        assertEquals("权重格吃剩余", 200, widths[2]);
    }

    @Test
    public void onlyTheFirstWeightedCellFlexes() {
        int[] widths = DockRowLayout.distribute(600, new int[]{100, 100, 0},
                new int[]{0, 0, 0}, new float[]{1f, 1f, 1f});

        assertEquals("第一个权重格吃剩余", 500, widths[0]);
        assertEquals("后面的权重不参与分配", 100, widths[1]);
        assertEquals("后面的权重不参与分配", 0, widths[2]);
    }

    @Test
    public void withoutAnyWeightEveryCellKeepsItsBaseWidth() {
        int[] widths = DockRowLayout.distribute(600, new int[]{100, 120},
                new int[]{0, 0}, new float[]{0f, 0f});

        assertEquals(100, widths[0]);
        assertEquals(120, widths[1]);
    }

    @Test
    public void nullOrEmptyInputSaysNothing() {
        assertEquals(0, DockRowLayout.distribute(600, null, null, null).length);
        assertEquals(0, DockRowLayout.distribute(600, new int[0], new int[0],
                new float[0]).length);
    }

    // ---------------- 2. 640dp 档的 8 格 ----------------

    /** 固定项合计 9 份 × 48 = 432，媒体宽格拿到 600 − 432 = 168。 */
    @Test
    public void eightCellsAt640dpLeaveTheMediaCellTheRest() {
        int[] widths = DockRowLayout.distribute(CONTENT_640, BASE_8, MIN_8, WEIGHT_8);

        assertEquals(5, widths.length);
        assertEquals("快捷段 3 格", CELL * 3, widths[0]);
        assertEquals("应用段 2 格", CELL * 2, widths[1]);
        assertEquals("主驾温度组合格 2 份", COMBO, widths[2]);
        assertEquals("风量组合格 2 份", COMBO, widths[3]);
        assertEquals("媒体宽格吃剩余", CONTENT_640 - (CELL * 9), widths[4]);
        assertEquals("媒体宽格宽到能放歌名", true, widths[4] >= CELL * 3);
    }

    @Test
    public void everyValueAt640dpFitsInsideTheContainer() {
        int[] widths = DockRowLayout.distribute(CONTENT_640, BASE_8, MIN_8, WEIGHT_8);

        int sum = 0;
        for (int width : widths) {
            assertTrue("不得出现负宽: " + width, width >= 0);
            sum += width;
        }
        assertEquals("合计正好铺满，不留缝也不溢出", CONTENT_640, sum);
    }

    // ---------------- 3. 剩余为负：等比收缩 ----------------

    /** 宽度不够时固定项按同一系数收缩，吃剩余那格先让到自己的下限。 */
    @Test
    public void negativeRemainderShrinksFixedCellsProportionally() {
        int[] widths = DockRowLayout.distribute(300, new int[]{200, 200, 0},
                new int[]{0, 0, 0}, new float[]{0f, 0f, 1f});

        assertEquals("两格按同一系数缩到 150", 150, widths[0]);
        assertEquals("两格按同一系数缩到 150", 150, widths[1]);
        assertEquals("吃剩余那格让到 0", 0, widths[2]);
        assertEquals(300, widths[0] + widths[1] + widths[2]);
    }

    @Test
    public void noCellEverGoesNegativeEvenWhenTheWidthIsTiny() {
        int[] widths = DockRowLayout.distribute(10, BASE_8, MIN_8, WEIGHT_8);

        for (int width : widths) {
            assertTrue("任何格都不得变成负数: " + width, width >= 0);
        }
    }

    @Test
    public void shrinkingStopsAtEachCellsMinimumWidth() {
        int[] widths = DockRowLayout.distribute(100, new int[]{200, 200, 0},
                new int[]{80, 80, 0}, new float[]{0f, 0f, 1f});

        assertTrue("不得低于最小宽", widths[0] >= 80);
        assertTrue("不得低于最小宽", widths[1] >= 80);
    }

    /**
     * 宽度为 0 时每格都落在 0 ~ 最小宽之间：绝不为负，也绝不靠「隐藏」省空间。
     *
     * <p>媒体宽格带一格宽的下限，所以它不会缩到 0——这是刻意的：
     * 再小的屏幕上媒体格也得留一格，否则那一格就成了一条看不见的缝。
     */
    @Test
    public void zeroWidthKeepsEveryCellNonNegative() {
        int[] widths = DockRowLayout.distribute(0, BASE_8, MIN_8, WEIGHT_8);

        assertEquals(5, widths.length);
        for (int i = 0; i < widths.length - 1; i++) {
            assertEquals("固定项没有空间就是 0 宽，但格子仍在", 0, widths[i]);
        }
        assertEquals("媒体格保底到一格宽", CELL, widths[4]);
    }

    @Test
    public void negativeTotalIsTreatedAsZero() {
        assertEquals(0, DockRowLayout.distribute(-100, new int[]{0}, new int[]{0},
                new float[]{1f})[0]);
    }

    // ---------------- 4. 吃剩余那格的下限 ----------------

    /** 剩余比媒体格的下限还小时，媒体格保底到下限，固定项让出这部分宽度。 */
    @Test
    public void flexCellNeverGoesBelowItsMinimum() {
        int[] widths = DockRowLayout.distribute(CELL + 390, BASE_8, MIN_8, WEIGHT_8);

        assertTrue("媒体格不低于一格宽", widths[4] >= CELL);
        int sum = 0;
        for (int width : widths) {
            sum += width;
        }
        assertEquals("合计仍铺满容器", CELL + 390, sum);
    }

    /** 没设下限的权重格可以缩到 0：它没有「最小可用宽」这回事。 */
    @Test
    public void flexCellWithoutMinimumCanCollapseToZero() {
        assertEquals(0, DockRowLayout.distribute(300, new int[]{200, 200, 0},
                new int[]{0, 0, 0}, new float[]{0f, 0f, 1f})[2]);
    }

    // ---------------- 5. 单格与边界 ----------------

    @Test
    public void singleCellTakesEverything() {
        assertEquals(500, DockRowLayout.distribute(500, new int[]{0}, new int[]{0},
                new float[]{1f})[0]);
    }

    @Test
    public void minWidthLongerThanArraysIsIgnored() {
        int[] widths = DockRowLayout.distribute(400, new int[]{200, 200}, new int[]{100},
                new float[]{0f, 0f});

        assertEquals(200, widths[0]);
        assertEquals(200, widths[1]);
    }

    @Test
    public void weightsLongerThanArraysIsIgnored() {
        int[] widths = DockRowLayout.distribute(400, new int[]{400}, new int[]{0},
                new float[]{0f, 1f});

        assertEquals("数组外的权重不参与判定", 400, widths[0]);
    }
}
