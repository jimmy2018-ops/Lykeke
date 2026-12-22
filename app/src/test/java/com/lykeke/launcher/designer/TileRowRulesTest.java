package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link TileRowRules} 单测：行号模型、容量、尺寸收敛与老配置的推导规则。
 *
 * 因此边界（越界行号、容量撞车、空清单）必须逐条钉住。
 */
public class TileRowRulesTest {

    private static TileConfig tile(String id, int size) {
        return new TileConfig(id, "tile_" + id, true, 0, size);
    }

    private static TileConfig placed(String id, int size, int row) {
        return new TileConfig(id, "tile_" + id, true, 0, size, row);
    }

    private static List<TileConfig> list(TileConfig... items) {
        return new ArrayList<TileConfig>(Arrays.asList(items));
    }

    // ---------------- 1. 行数与容量 ----------------

    @Test
    public void wallpaperHasThreeRowsAndVehicleHasTwo() {
        assertEquals(3, TileRowRules.rowCount(IDesignerController.MODE_WALLPAPER));
        assertEquals(2, TileRowRules.rowCount(IDesignerController.MODE_VEHICLE));
    }

    @Test
    public void topRowAndVehicleRowsHoldExactlyOneTile() {
        assertEquals("上排大卡位只放一块",
                1, TileRowRules.capacity(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_TOP));
        assertEquals("下排不限块数", TileRowRules.UNBOUNDED,
                TileRowRules.capacity(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_MAIN));
        assertEquals("小卡行不限块数", TileRowRules.UNBOUNDED,
                TileRowRules.capacity(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_SMALL));
        assertEquals("车辆模式两段各一块",
                1, TileRowRules.capacity(IDesignerController.MODE_VEHICLE, TileRowRules.ROW_TOP));
        assertEquals(1, TileRowRules.capacity(IDesignerController.MODE_VEHICLE, 1));
    }

    @Test
    public void rowValidationRejectsOutOfRange() {
        assertTrue(TileRowRules.isValidRow(IDesignerController.MODE_WALLPAPER, 0));
        assertTrue(TileRowRules.isValidRow(IDesignerController.MODE_WALLPAPER, 2));
        assertFalse("壁纸模式只有三行", TileRowRules.isValidRow(IDesignerController.MODE_WALLPAPER, 3));
        assertFalse(TileRowRules.isValidRow(IDesignerController.MODE_WALLPAPER, -1));
        assertFalse("车辆模式只有两段", TileRowRules.isValidRow(IDesignerController.MODE_VEHICLE, 2));
    }

    // ---------------- 2. 尺寸随行 ----------------

    @Test
    public void smallRowDowngradesLargeTiles() {
        assertEquals("2×2 塞不进 76dp 的小卡行，收成 1×1", TileConfig.SIZE_SMALL,
                TileRowRules.fitSize(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_SMALL,
                        TileConfig.SIZE_LARGE));
        assertEquals("2×1 本来就是小卡行的宽卡，原样保留", TileConfig.SIZE_WIDE,
                TileRowRules.fitSize(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_SMALL,
                        TileConfig.SIZE_WIDE));
        assertEquals(TileConfig.SIZE_SMALL,
                TileRowRules.fitSize(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_SMALL,
                        TileConfig.SIZE_SMALL));
    }

    @Test
    public void largeRowsUpgradeSmallTiles() {
        assertEquals("1×1 搬进大卡行要升到 2×2，否则会留一条空缝", TileConfig.SIZE_LARGE,
                TileRowRules.fitSize(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_MAIN,
                        TileConfig.SIZE_SMALL));
        assertEquals(TileConfig.SIZE_LARGE,
                TileRowRules.fitSize(IDesignerController.MODE_WALLPAPER, TileRowRules.ROW_TOP,
                        TileConfig.SIZE_WIDE));
    }

    @Test
    public void vehicleModeDoesNotTouchSize() {
        assertEquals("车辆模式尺寸档不参与排版", TileConfig.SIZE_SMALL,
                TileRowRules.fitSize(IDesignerController.MODE_VEHICLE, 0, TileConfig.SIZE_SMALL));
    }

    @Test
    public void rowForSizeMapsLargeToMainRowAndSmallToSmallRow() {
        assertEquals(TileRowRules.ROW_MAIN,
                TileRowRules.rowForSize(IDesignerController.MODE_WALLPAPER, TileConfig.SIZE_LARGE));
        assertEquals(TileRowRules.ROW_SMALL,
                TileRowRules.rowForSize(IDesignerController.MODE_WALLPAPER, TileConfig.SIZE_SMALL));
        assertEquals(TileRowRules.ROW_SMALL,
                TileRowRules.rowForSize(IDesignerController.MODE_WALLPAPER, TileConfig.SIZE_WIDE));
        assertEquals("车辆模式回到推导口径", TileRowRules.NO_ROW,
                TileRowRules.rowForSize(IDesignerController.MODE_VEHICLE, TileConfig.SIZE_LARGE));
    }

    // ---------------- 3. 老配置的推导规则（加行号之前的行为一个字不改） ----------------

    @Test
    public void unplacedTilesDeriveRowsExactlyLikeBeforeRowNumbers() {
        List<TileConfig> factory = list(
                tile("music", TileConfig.SIZE_LARGE),
                tile("weather", TileConfig.SIZE_LARGE),
                tile("tire", TileConfig.SIZE_LARGE),
                tile("clock", TileConfig.SIZE_SMALL));

        assertEquals("首块大卡进上排、其余进下排、小卡进小卡行",
                "[0, 1, 1, 2]", Arrays.toString(
                        TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, factory)));
    }

    @Test
    public void smallTileBeforeLargeDoesNotStealTheTopRow() {
        List<TileConfig> mixed = list(
                tile("clock", TileConfig.SIZE_SMALL),
                tile("weather", TileConfig.SIZE_LARGE));

        assertEquals("小卡排前面也不能把大卡位让给大卡之后的项",
                "[2, 0]", Arrays.toString(
                        TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, mixed)));
    }

    @Test
    public void wideTileIsSmallRow() {
        List<TileConfig> tiles = list(tile("music", TileConfig.SIZE_WIDE));
        assertEquals("[2]", Arrays.toString(
                TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, tiles)));
    }

    @Test
    public void vehicleModeDerivesAlternatingRows() {
        List<TileConfig> tiles = list(
                tile("tire", TileConfig.SIZE_LARGE),
                tile("vehicle", TileConfig.SIZE_LARGE));

        assertEquals("车辆模式两段各一块，与出厂一致",
                "[0, 1]", Arrays.toString(
                        TileRowRules.resolveRows(IDesignerController.MODE_VEHICLE, tiles)));
    }

    // ---------------- 4. 显式行号优先 ----------------

    @Test
    public void explicitRowWins() {
        List<TileConfig> tiles = list(
                placed("clock", TileConfig.SIZE_LARGE, TileRowRules.ROW_TOP),
                tile("weather", TileConfig.SIZE_LARGE));

        assertEquals("用户把迷你时钟显式摆到上排，就按上排解析",
                "[0, 1]", Arrays.toString(
                        TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, tiles)));
    }

    @Test
    public void outOfRangeExplicitRowFallsBackToDerivation() {
        List<TileConfig> tiles = list(placed("clock", TileConfig.SIZE_SMALL, 9));

        assertEquals("越界行号不硬塞，退回按尺寸推导",
                "[" + TileRowRules.ROW_SMALL + "]", Arrays.toString(
                        TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, tiles)));
    }

    // ---------------- 5. 容量兜底：一格不塞两块 ----------------

    @Test
    public void secondExplicitTopTileOverflowsToNextRow() {
        List<TileConfig> tiles = list(
                placed("music", TileConfig.SIZE_LARGE, TileRowRules.ROW_TOP),
                placed("weather", TileConfig.SIZE_LARGE, TileRowRules.ROW_TOP));

        int[] rows = TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, tiles);
        assertEquals("上排只容一块", TileRowRules.ROW_TOP, rows[0]);
        assertEquals("第二块退到下排，不叠在一起", TileRowRules.ROW_MAIN, rows[1]);
    }

    @Test
    public void overflowKeepsAllTilesWhenEveryRowIsFull() {
        List<TileConfig> tiles = list(
                placed("music", TileConfig.SIZE_LARGE, TileRowRules.ROW_TOP),
                placed("weather", TileConfig.SIZE_LARGE, TileRowRules.ROW_TOP));

        assertEquals("每块磁贴都还在，只是退了一行", 2,
                TileRowRules.resolveRows(IDesignerController.MODE_WALLPAPER, tiles).length);
    }

    @Test
    public void emptyListYieldsEmptyRows() {
        assertEquals(0, TileRowRules.resolveRows(
                IDesignerController.MODE_WALLPAPER, new ArrayList<TileConfig>()).length);
        assertEquals(0, TileRowRules.resolveRows(
                IDesignerController.MODE_WALLPAPER, null).length);
    }

    // ---------------- 6. 行内位置换算 ----------------

    @Test
    public void countInRowCountsOnlyThatRow() {
        int[] rows = {0, 1, 1, 2, 1};
        assertEquals(1, TileRowRules.countInRow(rows, 0));
        assertEquals(3, TileRowRules.countInRow(rows, 1));
        assertEquals(1, TileRowRules.countInRow(rows, 2));
        assertEquals(0, TileRowRules.countInRow(rows, 5));
    }

    @Test
    public void indexInRowReturnsListIndexOrMinusOne() {
        int[] rows = {0, 1, 1, 2, 1};
        assertEquals(1, TileRowRules.indexInRow(rows, 1, 0));
        assertEquals(2, TileRowRules.indexInRow(rows, 1, 1));
        assertEquals(4, TileRowRules.indexInRow(rows, 1, 2));
        assertEquals(-1, TileRowRules.indexInRow(rows, 1, 3));
        assertEquals(-1, TileRowRules.indexInRow(rows, 1, -1));
    }

    @Test
    public void positionInRowIsZeroBasedWithinItsRow() {
        int[] rows = {0, 1, 1, 2, 1};
        assertEquals(0, TileRowRules.positionInRow(rows, 1));
        assertEquals(1, TileRowRules.positionInRow(rows, 2));
        assertEquals("跨过小卡后仍是下排的第 3 块", 2, TileRowRules.positionInRow(rows, 4));
        assertEquals(-1, TileRowRules.positionInRow(rows, 9));
    }

    // ---------------- 7. fitRow：只在真的要改时才换实例 ----------------

    @Test
    public void fitRowKeepsTheSameInstanceWhenNothingChanges() {
        TileConfig tile = placed("weather", TileConfig.SIZE_LARGE, TileRowRules.ROW_MAIN);

        assertSame("同行同档：原样返回，不会白写一个显式行号",
                tile, TileRowRules.fitRow(IDesignerController.MODE_WALLPAPER,
                        TileRowRules.ROW_MAIN, tile, TileRowRules.ROW_MAIN));
    }

    @Test
    public void fitRowConvergesSizeAndRowWhenMoving() {
        TileConfig tile = tile("clock", TileConfig.SIZE_SMALL);
        TileConfig fitted = TileRowRules.fitRow(IDesignerController.MODE_WALLPAPER,
                TileRowRules.ROW_TOP, tile, TileRowRules.ROW_SMALL);

        assertEquals(TileRowRules.ROW_TOP, fitted.row());
        assertEquals("进上排要升成 2×2", TileConfig.SIZE_LARGE, fitted.size());
        assertEquals("原实例不受影响", TileConfig.SIZE_SMALL, tile.size());
        assertEquals("未指定行仍是 NO_ROW", TileRowRules.NO_ROW, tile.row());
    }

    @Test
    public void fitRowDowngradesWhenMovingIntoSmallRow() {
        TileConfig fitted = TileRowRules.fitRow(IDesignerController.MODE_WALLPAPER,
                TileRowRules.ROW_SMALL, tile("weather", TileConfig.SIZE_LARGE),
                TileRowRules.ROW_MAIN);

        assertEquals(TileConfig.SIZE_SMALL, fitted.size());
        assertEquals(TileRowRules.ROW_SMALL, fitted.row());
    }
}
