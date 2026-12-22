package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.designer.TileRowRules;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>钉的是什么</b>：设计器写的是<b>格数</b>（{@code designer_span_N} →
 * {@link TileConfig#spanOf()}），而壁纸模式的排布层原先只认两套旧算法——
 * 大卡行的固定权重表（大卡 3 / 胎压 2）与小卡行的 152dp 档位。两套都不读格数，
 * 于是用户把格数从 6 调到 2，屏幕上一个像素都没变。
 *
 * <p>这里只验纯整数逻辑（不碰 View，也就不需要真实 Context）：
 * 格数是否被读、分母算成多少、显式与非显式两档怎么分。
 */
public class TileSpanLayoutTest {

    /** 一条带按 6 格算。 */
    private static final int CELLS = IDesignerController.GRID_CELLS;

    private static TileConfig tile(String id, int size, int span) {
        return new TileConfig(id, "tile_" + id, true, 0, size, TileRowRules.NO_ROW,
                IDesignerController.COL_AUTO, span);
    }

    private static List<TileConfig> tiles(TileConfig... items) {
        List<TileConfig> list = new ArrayList<TileConfig>(items.length);
        for (TileConfig item : items) {
            list.add(item);
        }
        return list;
    }

    // ---------------- 1. 判据：谁算「用户设过格数」 ----------------

    /**
     * 只有 {@code span > SPAN_AUTO} 才算用户设过。
     *
     * <p>不能拿 {@code spanOf() > 0} 当判据：它对老配置会从尺寸档推导出 2/4/6 格，
     * 于是所有老用户的版式都会被判成「设过」，出厂 3:2 的两张卡会一起变成 1:1。
     */
    @Test
    public void explicitSpanOnlyCountsUserChosenSpans() {
        List<TileConfig> factory = tiles(
                tile(IDesignerController.TILE_MUSIC, TileConfig.SIZE_LARGE,
                        IDesignerController.SPAN_AUTO),
                tile(IDesignerController.TILE_WEATHER, TileConfig.SIZE_LARGE,
                        IDesignerController.SPAN_AUTO));
        assertFalse("出厂清单没有显式格数，必须走旧权重表", TileLayoutHelper.hasExplicitSpan(factory));

        List<TileConfig> custom = tiles(
                tile(IDesignerController.TILE_MUSIC, TileConfig.SIZE_LARGE, 2),
                tile(IDesignerController.TILE_WEATHER, TileConfig.SIZE_LARGE,
                        IDesignerController.SPAN_AUTO));
        assertTrue("只要有一块被设过就算", TileLayoutHelper.hasExplicitSpan(custom));
    }

    // ---------------- 2. 格数被真的读到 ----------------

    /** {@link TileLayoutHelper#spanCellsOf} 必须把用户选的格数原样交出来，并钳在 1~6。 */
    @Test
    public void spanCellsReadsTheUserChosenSpan() {
        assertEquals("设 2 格 → 2 格宽", 2,
                TileLayoutHelper.spanCellsOf(tile("a", TileConfig.SIZE_SMALL, 2)));
        assertEquals("设 5 格 → 5 格宽", 5,
                TileLayoutHelper.spanCellsOf(tile("a", TileConfig.SIZE_LARGE, 5)));
        assertEquals("越界值钳到整行", CELLS,
                TileLayoutHelper.spanCellsOf(tile("a", TileConfig.SIZE_LARGE, 99)));
    }

    @Test
    public void spanCellsFallsBackToLegacySize() {
        assertEquals(2, TileLayoutHelper.spanCellsOf(
                tile("a", TileConfig.SIZE_SMALL, IDesignerController.SPAN_AUTO)));
        assertEquals(4, TileLayoutHelper.spanCellsOf(
                tile("a", TileConfig.SIZE_WIDE, IDesignerController.SPAN_AUTO)));
        assertEquals(CELLS, TileLayoutHelper.spanCellsOf(
                tile("a", TileConfig.SIZE_LARGE, IDesignerController.SPAN_AUTO)));
    }

    // ---------------- 3. 分母：不足整行补到整行，超过就压缩 ----------------

    /**
     * <b>本条是修用户那句话的关键</b>：一行只有一张卡、设成 2 格时，
     * 若分母按「已用 2 格」算，它会依旧撑满整行——用户看到的就是「设了大小却没变」。
     * 分母补到 6 格之后，2 格真的只占三分之一屏宽。
     */
    @Test
    public void singleCardAtTwoCellsTakesOnlyOneThird() {
        int[] slots = {TileLayoutHelper.SLOT_ROW};
        int[] spans = {2};

        assertEquals("分母必须是整行，否则 2 格的卡还是撑满", CELLS,
                TileLayoutHelper.bandWeightSum(spans, slots));
    }

    /** 两张卡 2 + 4 格正好铺满：分母就是 6，各占 1/3 与 2/3。 */
    @Test
    public void twoCardsFillingTheRowUseTheFullRowAsDenominator() {
        int[] slots = {TileLayoutHelper.SLOT_ROW, TileLayoutHelper.SLOT_ROW};
        int[] spans = {2, 4};

        assertEquals(CELLS, TileLayoutHelper.bandWeightSum(spans, slots));
    }

    /** 超过整行时按已用格数压缩（一张卡都不丢），与 {@code CardGrid#basisOf} 同一取向。 */
    @Test
    public void overfullRowCompressesInsteadOfDroppingCards() {
        int[] slots = {TileLayoutHelper.SLOT_ROW, TileLayoutHelper.SLOT_ROW};
        int[] spans = {4, 4};

        assertEquals("4 + 4 = 8 格：分母 8，等比压缩铺满", 8,
                TileLayoutHelper.bandWeightSum(spans, slots));
    }

    /** 上排大卡位与小卡行的格数不参与大卡行的分母。 */
    @Test
    public void onlyTheMainRowContributesToTheBandDenominator() {
        int[] slots = {TileLayoutHelper.SLOT_HERO, TileLayoutHelper.SLOT_ROW,
                TileLayoutHelper.SLOT_SMALL};
        int[] spans = {6, 2, 5};

        assertEquals("上排 6 格与小卡行 5 格都不参与", CELLS,
                TileLayoutHelper.bandWeightSum(spans, slots));
    }

    // ---------------- 4. 每块磁贴分到几格 ----------------

    /** {@link TileLayoutHelper#bandSpansOf} 与清单等长，只有大卡行取真实格数。 */
    @Test
    public void bandSpansCarryTheRealCellCountForTheMainRow() {
        List<TileConfig> list = tiles(
                tile(IDesignerController.TILE_MUSIC, TileConfig.SIZE_LARGE, 6),
                tile(IDesignerController.TILE_WEATHER, TileConfig.SIZE_LARGE, 2),
                tile(IDesignerController.TILE_CLOCK, TileConfig.SIZE_SMALL, 3));
        int[] slots = TileLayoutHelper.slotsOf(list);

        int[] spans = TileLayoutHelper.bandSpansOf(list, slots);

        assertEquals(list.size(), spans.length);
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == TileLayoutHelper.SLOT_ROW) {
                assertEquals("大卡行取真实格数：" + list.get(i).id(),
                        TileLayoutHelper.spanCellsOf(list.get(i)), spans[i]);
            }
        }
    }

    // ---------------- 5. 小卡行：宽度口径与分母口径必须一致 ----------------

    /**
     * 小卡行的格数统计要跟宽度用同一份口径。
     *
     * <p>原来这里只按老尺寸档数（1×1 算一格），而宽度已经按显式格数算——
     * 一张设成 4 格的小卡按「4 格宽」画、分母里却只算 1 格，整行宽度对不上，
     * 用户看到的就是「显示的大小跟设置的大小不一致」。
     */
    @Test
    public void smallRowCellsUseTheSameSpanAsTheWidth() {
        List<TileConfig> list = tiles(
                tile(IDesignerController.TILE_CLOCK, TileConfig.SIZE_SMALL, 6),
                tile(IDesignerController.TILE_MILEAGE, TileConfig.SIZE_SMALL,
                        IDesignerController.SPAN_AUTO));
        int[] slots = TileLayoutHelper.slotsOf(list);

        assertEquals("6 格 = 3 个小格，老档 1×1 = 1 个小格，合计 4", 4,
                TileLayoutHelper.smallCellsOf(list, slots));
    }

    /**
     * 没有显式格数时，小卡行仍按老尺寸档数（1×1 一格、2×1 两格），出厂版式逐像素不变。
     *
     * <p>这条同时钉住 2 倍换算：老档 1×1 推出的 2 格必须换回 1 个小格，
     * 老档 2×1 推出的 4 格必须换回 2 个小格——换算错了，出厂那几块小卡的宽度就全变了。
     */
    @Test
    public void smallRowCellsKeepLegacyCountingWithoutExplicitSpan() {
        List<TileConfig> list = tiles(
                tile(IDesignerController.TILE_CLOCK, TileConfig.SIZE_SMALL,
                        IDesignerController.SPAN_AUTO),
                tile("wide", TileConfig.SIZE_WIDE, IDesignerController.SPAN_AUTO));
        int[] slots = TileLayoutHelper.slotsOf(list);

        assertEquals("1 + 2 = 3 个小格", 3, TileLayoutHelper.smallCellsOf(list, slots));
    }

    /** 每块小卡占几个小格：网格格数 ÷ 2（向上取整），至少有 1 格。 */
    @Test
    public void eachSmallTileOccupiesHalfTheGridCells() {
        assertEquals("老档 1×1（2 格）→ 1 个小格", 1, TileLayoutHelper.smallCellsOfTile(
                tile("a", TileConfig.SIZE_SMALL, IDesignerController.SPAN_AUTO)));
        assertEquals("老档 2×1（4 格）→ 2 个小格", 2, TileLayoutHelper.smallCellsOfTile(
                tile("a", TileConfig.SIZE_WIDE, IDesignerController.SPAN_AUTO)));
        assertEquals("整行 6 格 → 3 个小格", 3, TileLayoutHelper.smallCellsOfTile(
                tile("a", TileConfig.SIZE_LARGE, IDesignerController.SPAN_AUTO)));
        assertEquals("设 6 格 → 3 个小格", 3,
                TileLayoutHelper.smallCellsOfTile(tile("a", TileConfig.SIZE_SMALL, 6)));
        assertEquals("设 3 格 → 2 个小格（向上取整，不给一条缝）", 2,
                TileLayoutHelper.smallCellsOfTile(tile("a", TileConfig.SIZE_SMALL, 3)));
    }
}
