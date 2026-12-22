package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 小卡行横向排版单测（车机分辨率适配）。
 *
 * <p>锁的是一条真实会踩的账：固定 152dp 一格时，迷你时钟 + 8 个桌面快捷方式
 * 是 9 格 = 1368dp，而车机常见屏宽只有 1024（扣内边距只剩 996）。
 * 那一行没有横向滚动，溢出部分既看不见也摸不到——用户会以为放进去的快捷方式丢了。
 *
 * <p>这里只验纯算术（{@link TileLayoutHelper#cellWidthPx}），不碰 View。
 */
public class TileLayoutWidthTest {

    /** 车机最小屏 1024dp（密度 160 时 1dp = 1px）。 */
    private static final int SCREEN_1024 = 1024;
    /** 内边距由 dimens 决定，这里取 14dp × 2。 */
    private static final int PADDING = 28;
    /** 小卡间距（px）。 */
    private static final int GAP = 6;

    private static int widthFor(int totalCells, int screenWidthPx) {
        return TileLayoutHelper.cellWidthPx(totalCells, screenWidthPx - PADDING, GAP, 1f);
    }

    /** 9 格在 1024 屏上必须缩到能放下，总宽小于可用宽度。 */
    @Test
    public void nineCellsFitOnA1024Screen() {
        int cell = widthFor(9, SCREEN_1024);
        int total = cell * 9 + GAP * 8;
        int available = SCREEN_1024 - PADDING;

        assertTrue("9 格总宽 " + total + " 必须放得进可用宽度 " + available, total <= available);
    }

    /** 不缩到看不清：无论多少格，一格都不低于最小可读宽度。 */
    @Test
    public void cellNeverGoesBelowReadableMinimum() {
        int cell = widthFor(20, SCREEN_1024);
        int min = Math.round(TileLayoutHelper.CELL_MIN_WIDTH_DP * 1f);

        assertEquals("格宽必须停在最小可读宽度上", min, cell);
    }

    /** 格子少时不放大：出厂版式的固定格宽就是上限。 */
    @Test
    public void fewCellsKeepFactoryWidth() {
        int cell = widthFor(2, SCREEN_1024);
        int factory = Math.round(152f * 1f);

        assertEquals("两块卡不该被拉宽", factory, cell);
    }

    /** 还不知道宽度（首次排版）时按固定格宽兜底，不能算出 0。 */
    @Test
    public void unknownWidthFallsBackToFactoryWidth() {
        assertEquals(152, TileLayoutHelper.cellWidthPx(9, 0, GAP, 1f));
        assertEquals(152, TileLayoutHelper.cellWidthPx(0, 996, GAP, 1f));
    }

    /**
     * 高密度屏（2400×1080、密度 3）按像素算，不能把 dp 当 px 用。
     *
     * <p>2400 宽扣内边距约 2316px，9 格均分约 255px/格（≈85dp）。
     * 这个值低于最小可读宽度 96dp×3=288px，所以实际会停在 288px 并把 9 格挤出去——
     * 这正是「密度高但屏窄」时该有的行为：宁可挤/超出，也不把格子压成一条缝。
     * 断言改为「按像素量级，且不低于最小可读宽度」。
     */
    @Test
    public void highDensityScreenUsesPixels() {
        int cell = TileLayoutHelper.cellWidthPx(9, 2400 - 84, 18, 3f);
        int minPx = Math.round(TileLayoutHelper.CELL_MIN_WIDTH_DP * 3f);
        int maxPx = Math.round(152f * 3f);

        assertTrue("高密度屏上一格必须按像素算（≥ " + minPx + "）", cell >= minPx);
        assertTrue("但不超过固定格宽 " + maxPx, cell <= maxPx);
        assertEquals("放不下时停在最小可读宽度", minPx, cell);
    }

    /** 格数统计：WIDE 占两格、SMALL 占一格、大卡不计入小卡行。 */
    @Test
    public void smallCellsCountsWideAsTwo() {
        List<TileConfig> tiles = new ArrayList<TileConfig>();
        tiles.add(new TileConfig(IDesignerController.TILE_CLOCK, "tile_clock", true, 0,
                IDesignerController.SIZE_SMALL));
        tiles.add(new TileConfig("a", "a", true, 1, IDesignerController.SIZE_WIDE));
        tiles.add(new TileConfig("b", "b", true, 2, IDesignerController.SIZE_SMALL));
        tiles.add(new TileConfig(IDesignerController.TILE_MUSIC, "tile_music", true, 3,
                IDesignerController.SIZE_LARGE));

        int[] slots = TileLayoutHelper.slotsOf(tiles);

        assertEquals("1 + 2 + 1 = 4 格，大卡不计", 4, TileLayoutHelper.smallCellsOf(tiles, slots));
    }
}
