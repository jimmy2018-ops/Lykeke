package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么必须单测</b>：用户在 2 列档下拖一张卡到第二排，
 * 「落位」与「命中」若各算一遍，最容易出现的症状是「拖到第二排却掉回第一排」。
 * 这两条在 {@link TileColumnGrid} 里同出一源，这里逐条钉住：
 * <ol>
 *   <li>1 列档与加本功能之前逐像素相同（整条带宽度、上偏移恒 0）；</li>
 *   <li>2 列档的列号 / 排号 / 宽度 / 偏移；</li>
 *   <li>命中反查按<b>排</b>先定位（这正是「只改视觉不改命中」的病灶）；</li>
 *   <li>命中结果恒落在 {@code [0, 卡数]}，不越界。</li>
 * </ol>
 */
public class TileColumnGridTest {

    private static final int WIDTH = 1000;
    private static final int GAP = 16;
    private static final int CELL_H = 200;

    // ---------------- 档位 ----------------

    @Test
    public void onlyOneAndTwoColumnsAreValid() {
        assertTrue(TileColumnGrid.isValid(TileColumnGrid.ONE));
        assertTrue(TileColumnGrid.isValid(TileColumnGrid.TWO));
        assertFalse("0 列会把卡全挤到一格", TileColumnGrid.isValid(0));
        assertFalse(TileColumnGrid.isValid(3));
        assertFalse(TileColumnGrid.isValid(-1));
    }

    @Test
    public void defaultIsOneColumnSoOldLayoutIsUnchanged() {
        assertEquals("出厂保持现状", TileColumnGrid.ONE, TileColumnGrid.DEFAULT);
        assertEquals(TileColumnGrid.DEFAULT, TileColumnGrid.clamp(99));
        assertEquals(TileColumnGrid.DEFAULT, TileColumnGrid.clamp(0));
    }

    @Test
    public void nextTogglesBetweenTheTwoTiers() {
        assertEquals(TileColumnGrid.TWO, TileColumnGrid.next(TileColumnGrid.ONE));
        assertEquals(TileColumnGrid.ONE, TileColumnGrid.next(TileColumnGrid.TWO));
        assertEquals("非法档先收敛再取另一档", TileColumnGrid.TWO, TileColumnGrid.next(7));
    }

    // ---------------- 落位 ----------------

    @Test
    public void singleColumnKeepsTheOldFullWidthBand() {
        assertEquals("1 列：一张卡吃满整行", WIDTH,
                TileColumnGrid.cellWidth(WIDTH, TileColumnGrid.ONE, GAP));
        for (int i = 0; i < 4; i++) {
            assertEquals("1 列：左边缘恒 0（不分左右两格）", 0,
                    TileColumnGrid.leftOffset(i, WIDTH, TileColumnGrid.ONE, GAP));
            assertEquals("1 列：一次只放一张", 0,
                    TileColumnGrid.columnOf(i, TileColumnGrid.ONE));
        }
    }

    /**
     * 1 列档下「不换排」的口径：宿主<b>根本不用网格带</b>，老的三行容器各管一段。
     *
     * <p>这条把「默认保持现状」钉死：{@link TileColumnGrid#ONE} 是<b>不用网格带</b>的开关，
     * 不是「用网格带排成一列」。网格算术本身在 1 列时会一张一行地往下叠，
     * 那是 2 列档去掉右半边的退化形态，不是出厂版式。
     */
    @Test
    public void oneColumnIsTheSwitchToTheOldThreeRowLayout() {
        assertEquals(TileColumnGrid.ONE, TileColumnGrid.DEFAULT);
        assertEquals("1 列的排数 = 卡数（退化形态，出厂版式不走这条路）",
                4, TileColumnGrid.gridRows(4, TileColumnGrid.ONE));
        assertEquals("2 列才是双排：4 张排成两排",
                2, TileColumnGrid.gridRows(4, TileColumnGrid.TWO));
    }

    @Test
    public void twoColumnsSplitTheBandWithOneGap() {
        int cell = TileColumnGrid.cellWidth(WIDTH, TileColumnGrid.TWO, GAP);
        assertEquals((WIDTH - GAP) / 2, cell);
        assertEquals(0, TileColumnGrid.leftOffset(0, WIDTH, TileColumnGrid.TWO, GAP));
        assertEquals(cell + GAP, TileColumnGrid.leftOffset(1, WIDTH, TileColumnGrid.TWO, GAP));
    }

    @Test
    public void gridPositionWrapsEveryTwoCards() {
        assertEquals(0, TileColumnGrid.columnOf(0, TileColumnGrid.TWO));
        assertEquals(1, TileColumnGrid.columnOf(1, TileColumnGrid.TWO));
        assertEquals(0, TileColumnGrid.columnOf(2, TileColumnGrid.TWO));
        assertEquals(1, TileColumnGrid.columnOf(3, TileColumnGrid.TWO));
        assertEquals(0, TileColumnGrid.gridRowOf(0, TileColumnGrid.TWO));
        assertEquals(0, TileColumnGrid.gridRowOf(1, TileColumnGrid.TWO));
        assertEquals(1, TileColumnGrid.gridRowOf(2, TileColumnGrid.TWO));
        assertEquals(1, TileColumnGrid.gridRowOf(3, TileColumnGrid.TWO));
    }

    @Test
    public void topOffsetMovesByCellHeightPlusGap() {
        assertEquals(0, TileColumnGrid.topOffset(1, CELL_H, TileColumnGrid.TWO, GAP));
        assertEquals(CELL_H + GAP, TileColumnGrid.topOffset(2, CELL_H, TileColumnGrid.TWO, GAP));
        assertEquals((CELL_H + GAP) * 2,
                TileColumnGrid.topOffset(5, CELL_H, TileColumnGrid.TWO, GAP));
    }

    @Test
    public void gridRowsRoundUp() {
        assertEquals(0, TileColumnGrid.gridRows(0, TileColumnGrid.TWO));
        assertEquals(1, TileColumnGrid.gridRows(2, TileColumnGrid.TWO));
        assertEquals("3 张排成两排", 2, TileColumnGrid.gridRows(3, TileColumnGrid.TWO));
        assertEquals(4, TileColumnGrid.gridRows(4, TileColumnGrid.ONE));
    }

    @Test
    public void bandHeightCountsEveryRowAndTheGapsBetween() {
        assertEquals(0, TileColumnGrid.bandHeight(0, CELL_H, TileColumnGrid.TWO, GAP));
        assertEquals(CELL_H, TileColumnGrid.bandHeight(2, CELL_H, TileColumnGrid.TWO, GAP));
        assertEquals(CELL_H * 2 + GAP,
                TileColumnGrid.bandHeight(3, CELL_H, TileColumnGrid.TWO, GAP));
    }

    // ---------------- 命中反查 ----------------

    @Test
    public void hitTestPicksTheInsertSlotBeforeTheCardUnderTheFinger() {
        // 第一排：卡 0 在 [0, 492)，卡 1 在 [508, 1000)
        assertEquals("落在一张卡的左半边 → 插到它前面", 0,
                TileColumnGrid.indexAt(100, 100, 4, TileColumnGrid.TWO, WIDTH, CELL_H, GAP));
        assertEquals(1,
                TileColumnGrid.indexAt(700, 100, 4, TileColumnGrid.TWO, WIDTH, CELL_H, GAP));
    }

    @Test
    public void hitTestUsesYToPickTheRow() {
        // 同样的 x=100：第一排 → 0，第二排 → 2
        assertEquals(0,
                TileColumnGrid.indexAt(100, 50, 4, TileColumnGrid.TWO, WIDTH, CELL_H, GAP));
        assertEquals("拖到第二排第一个，不能判回第一排",
                2, TileColumnGrid.indexAt(100, CELL_H + GAP + 50,
                        4, TileColumnGrid.TWO, WIDTH, CELL_H, GAP));
    }

    @Test
    public void hitTestRewritesTheSameAnswerForTrailingCards() {
        // 第二排只有 1 张（3 张卡时排尾在第 2 位之后）
        assertEquals("拖到第二排右侧 → 插到它在后面",
                3, TileColumnGrid.indexAt(700, CELL_H + GAP + 50,
                        3, TileColumnGrid.TWO, WIDTH, CELL_H, GAP));
    }

    @Test
    public void hitTestStaysInRangeForOutOfBoundsTouches() {
        int[] xs = {-500, 0, 500, 2000};
        int[] ys = {-500, 0, 300, 5000};
        for (int x : xs) {
            for (int y : ys) {
                int at = TileColumnGrid.indexAt(x, y, 3, TileColumnGrid.TWO,
                        WIDTH, CELL_H, GAP);
                assertTrue("落点不许越界: x=" + x + " y=" + y + " → " + at,
                        at >= 0 && at <= 3);
            }
        }
    }

    @Test
    public void emptyBandHasASingleLegalDropSlot() {
        assertEquals(0, TileColumnGrid.indexAt(500, 500, 0,
                TileColumnGrid.TWO, WIDTH, CELL_H, GAP));
    }

    @Test
    public void rowAtClampsToTheLastRealRow() {
        assertEquals("负数高度落在第 0 排", 0,
                TileColumnGrid.gridRowOfAt(-10, CELL_H, TileColumnGrid.TWO, GAP, 4));
        assertEquals("远低于带子也停在最后一排", 1,
                TileColumnGrid.gridRowOfAt(99999, CELL_H, TileColumnGrid.TWO, GAP, 4));
        assertEquals("带子比内容高时不会算出空排", 0,
                TileColumnGrid.gridRowOfAt(50, CELL_H, TileColumnGrid.TWO, GAP, 2));
    }

    @Test
    public void zeroCellHeightNeverCrashes() {
        assertEquals("零排高时落在第 0 排", 0,
                TileColumnGrid.gridRowOfAt(120, 0, TileColumnGrid.TWO, 0, 4));
        int at = TileColumnGrid.indexAt(1, 1, 2, TileColumnGrid.TWO, 0, 0, 0);
        assertTrue("零宽度时落点仍合法（0 ~ 卡数）", at >= 0 && at <= 2);
    }

    @Test
    public void narrowScreenFallsBackToZeroWidthInsteadOfNegative() {
        assertEquals(0, TileColumnGrid.cellWidth(0, TileColumnGrid.TWO, GAP));
        assertEquals(0, TileColumnGrid.cellWidth(-10, TileColumnGrid.TWO, GAP));
        assertEquals("间距比屏还宽时不给负宽度", 0,
                TileColumnGrid.cellWidth(10, TileColumnGrid.TWO, 100));
    }

    /**
     *
     * <p>网格带在单列档只是 {@code GONE}，高度 0 但仍在视图树上；
     * 如果按「带子非 null」判，拖拽就会盯着一个 0 高的带子反查——
     * 越界恒 −1，落点冻在拿起那一刻，**出厂默认档直接拖不动**。
     * 所以这一条必须按列数判，这里把它钉死。
     */
    @Test
    public void singleColumnNeverUsesGridForDrag() {
        assertFalse("出厂默认档（1 列）必须走原来的行内反查",
                TileColumnGrid.usesGridForDrag(TileColumnGrid.ONE));
        assertFalse("0 列收敛回 1 列，同样不走网格",
                TileColumnGrid.usesGridForDrag(0));
        assertFalse(TileColumnGrid.usesGridForDrag(-1));
        assertFalse("3 列不是合法档，收敛回 1 列（只有 1 / 2 两档）",
                TileColumnGrid.usesGridForDrag(3));
        assertTrue("双排档才走网格反查",
                TileColumnGrid.usesGridForDrag(TileColumnGrid.TWO));
    }
}
