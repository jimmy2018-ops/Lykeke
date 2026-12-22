package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>锁四件事：
 * <ol>
 *   <li>{@link TileConfig#spanOf()} 是<b>唯一</b>的「占几格」推导入口：有 span 用 span，
 *       没有才按老 size 推——老字段永远只是兜底，绝不复写用户的选择；</li>
 *   <li>脏值只丢那一个字段（列 → 自动、格数 → 自动），不连累别的字段；</li>
 *   <li>{@code with*} 方法与相等性把两个新字段一并带上。</li>
 * </ol>
 */
public class TileConfigGridTest {

    private static final int AUTO_COL = IDesignerController.COL_AUTO;
    private static final int AUTO_SPAN = IDesignerController.SPAN_AUTO;

    private static TileConfig of(int col, int span) {
        return new TileConfig("a", "a", true, 0, TileConfig.SIZE_SMALL,
                TileRowRules.NO_ROW, col, span);
    }

    // ---------------- 1. 默认值：老路径全是自动 ----------------

    @Test
    public void legacyConstructorsDefaultToAutoGrid() {
        assertEquals("四参构造没有网格信息", AUTO_COL,
                new TileConfig("a", "a", true, 0).col());
        assertEquals(AUTO_SPAN, new TileConfig("a", "a", true, 0).span());
        assertEquals(AUTO_COL,
                new TileConfig("a", "a", true, 0, TileConfig.SIZE_WIDE).col());
        assertEquals(AUTO_SPAN,
                new TileConfig("a", "a", true, 0, TileConfig.SIZE_WIDE).span());
    }

    // ---------------- 2. spanOf：单一推导入口 ----------------

    @Test
    public void autoSpanDerivesFromLegacySize() {
        assertEquals("1×1 → 2 格", 2, of(AUTO_COL, AUTO_SPAN).spanOf());
        assertEquals("2×1 → 4 格", 4,
                new TileConfig("a", "a", true, 0, TileConfig.SIZE_WIDE).spanOf());
        assertEquals("2×2 → 6 格", 6,
                new TileConfig("a", "a", true, 0, TileConfig.SIZE_LARGE).spanOf());
    }

    /** 有 span 时用 span，老 size 只是兜底——冲突时 span 优先。 */
    @Test
    public void explicitSpanWinsOverLegacySize() {
        TileConfig tile = new TileConfig("a", "a", true, 0, TileConfig.SIZE_SMALL,
                TileRowRules.NO_ROW, 0, 5);

        assertEquals("显式 5 格压过 1×1 推出的 2 格", 5, tile.spanOf());
        assertEquals("老字段本身不被改写", TileConfig.SIZE_SMALL, tile.size());
    }

    @Test
    public void spanOfSizeCoversAllThreeLegacyLevels() {
        assertEquals(2, TileConfig.spanOfSize(TileConfig.SIZE_SMALL));
        assertEquals(4, TileConfig.spanOfSize(TileConfig.SIZE_WIDE));
        assertEquals(6, TileConfig.spanOfSize(TileConfig.SIZE_LARGE));
        assertEquals("非法档回落整行，与读坏配置时「宁大不小」一致",
                IDesignerController.GRID_CELLS, TileConfig.spanOfSize(0));
    }

    // ---------------- 3. 格数换算回老档位（写盘同步用） ----------------

    @Test
    public void sizeOfSpanBucketsIntoTiers() {
        assertEquals(TileConfig.SIZE_SMALL, TileConfig.sizeOfSpan(1, TileConfig.SIZE_LARGE));
        assertEquals(TileConfig.SIZE_SMALL, TileConfig.sizeOfSpan(2, TileConfig.SIZE_LARGE));
        assertEquals(TileConfig.SIZE_WIDE, TileConfig.sizeOfSpan(3, TileConfig.SIZE_LARGE));
        assertEquals(TileConfig.SIZE_WIDE, TileConfig.sizeOfSpan(4, TileConfig.SIZE_LARGE));
        assertEquals(TileConfig.SIZE_LARGE, TileConfig.sizeOfSpan(5, TileConfig.SIZE_SMALL));
        assertEquals(TileConfig.SIZE_LARGE, TileConfig.sizeOfSpan(6, TileConfig.SIZE_SMALL));
    }

    /** 自动格数（0）时保留当前档位，不擅自改老字段。 */
    @Test
    public void sizeOfAutoSpanKeepsCurrentSize() {
        assertEquals(TileConfig.SIZE_WIDE, TileConfig.sizeOfSpan(AUTO_SPAN, TileConfig.SIZE_WIDE));
        assertEquals(TileConfig.SIZE_SMALL, TileConfig.sizeOfSpan(0, TileConfig.SIZE_SMALL));
    }

    /** 换算与推导互为逆映射：老档 → 格数 → 老档，必须回到原值。 */
    @Test
    public void spanOfSizeAndSizeOfSpanAreInverse() {
        int[] levels = {TileConfig.SIZE_SMALL, TileConfig.SIZE_WIDE, TileConfig.SIZE_LARGE};
        for (int size : levels) {
            assertEquals("档 " + size + " 来回换算必须回到原档", size,
                    TileConfig.sizeOfSpan(TileConfig.spanOfSize(size), TileConfig.SIZE_LARGE));
        }
    }

    // ---------------- 4. 脏值只丢一个字段 ----------------

    @Test
    public void illegalColFallsBackToAuto() {
        assertEquals(AUTO_COL, of(-2, 3).col());
        assertEquals(AUTO_COL, of(99, 3).col());
        assertEquals("自动列本身合法", AUTO_COL, of(AUTO_COL, 3).col());
        assertEquals("边界 5 合法", 5, of(5, 3).col());
    }

    @Test
    public void illegalSpanFallsBackToAuto() {
        assertEquals(AUTO_SPAN, of(0, -1).span());
        assertEquals(AUTO_SPAN, of(0, 99).span());
        assertEquals("边界 2 合法（最小格数）", 2, of(0, 2).span());
        assertEquals("边界 6 合法", 6, of(0, 6).span());
    }

    /** 列脏了，格数必须原样保住——两个字段互不连坐。 */
    @Test
    public void oneDirtyGridFieldDoesNotAffectTheOther() {
        TileConfig tile = of(99, 4);

        assertEquals(AUTO_COL, tile.col());
        assertEquals("列脏不连累格数", 4, tile.span());
        assertEquals(4, tile.spanOf());
    }

    @Test
    public void validityChecksMatchTheGrid() {
        assertTrue(TileConfig.isValidCol(0));
        assertTrue(TileConfig.isValidCol(5));
        assertTrue(TileConfig.isValidCol(AUTO_COL));
        assertFalse(TileConfig.isValidCol(6));
        assertFalse(TileConfig.isValidCol(-2));

        assertTrue(TileConfig.isValidSpan(2));
        assertTrue(TileConfig.isValidSpan(6));
        assertTrue(TileConfig.isValidSpan(AUTO_SPAN));
        assertFalse(TileConfig.isValidSpan(1));
        assertFalse(TileConfig.isValidSpan(7));
        assertFalse(TileConfig.isValidSpan(-1));
    }

    // ---------------- 5. with* 与相等性 ----------------

    @Test
    public void withColAndSpanOnlyChangeTheirOwnField() {
        TileConfig base = new TileConfig(IDesignerController.TILE_TIRE, "tile_tire", true, 1,
                TileConfig.SIZE_WIDE, TileRowRules.ROW_MAIN, 2, 3);

        TileConfig moved = base.withCol(5).withSpan(6);
        assertEquals(5, moved.col());
        assertEquals(6, moved.span());
        assertEquals("换了网格字段之后其余一律不动", base.id(), moved.id());
        assertEquals(base.label(), moved.label());
        assertEquals(base.visible(), moved.visible());
        assertEquals(base.order(), moved.order());
        assertEquals(base.size(), moved.size());
        assertEquals(base.row(), moved.row());
        assertEquals("原实例不可变", 2, base.col());
    }

    @Test
    public void withSizeKeepsExplicitSpan() {
        TileConfig tile = of(1, 5);
        TileConfig resized = tile.withSize(TileConfig.SIZE_SMALL);

        assertEquals("显式格数不会因为改老档位被清掉", 5, resized.span());
        assertEquals(5, resized.spanOf());
    }

    @Test
    public void withRowAndVisibleKeepGridFields() {
        TileConfig tile = of(3, 4);

        assertEquals(3, tile.withRow(TileRowRules.ROW_TOP).col());
        assertEquals(4, tile.withRow(TileRowRules.ROW_TOP).span());
        assertEquals(3, tile.withVisible(false).col());
        assertEquals(4, tile.withOrder(7).span());
    }

    @Test
    public void equalityAndHashIncludeGridFields() {
        TileConfig one = of(1, 3);
        TileConfig otherCol = of(2, 3);
        TileConfig otherSpan = of(1, 4);

        assertNotEquals("列不同就不相等", one, otherCol);
        assertNotEquals("格数不同就不相等", one, otherSpan);
        assertEquals(one, of(1, 3));
        assertEquals(one.hashCode(), of(1, 3).hashCode());
    }

    @Test
    public void toStringShowsGridFields() {
        String text = of(2, 4).toString();
        assertTrue("列要出现在 toString 里，排查落盘问题时才看得见", text.contains("col=2"));
        assertTrue(text.contains("span=4"));
    }
}
