package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * {@link TileLayoutHelper#slotsOf(List)} 单测：尺寸档 → 容器的分派规则。
 *
 * <p>只验纯整数逻辑（不碰 LayoutParams，也就不需要真实 Context）：大卡首块进上排大卡位、
 * 其余大卡进下排、小卡一律进小卡行。出厂清单的期望结果就是加尺寸档之前的版式。
 */
public class TileLayoutHelperTest {

    private static TileConfig tile(String id, int size) {
        return new TileConfig(id, "tile_" + id, true, 0, size);
    }

    private static List<TileConfig> tiles(TileConfig... items) {
        List<TileConfig> list = new ArrayList<TileConfig>(items.length);
        for (TileConfig item : items) {
            list.add(item);
        }
        return list;
    }

    @Test
    public void factoryLayoutKeepsTheOriginalThreeLargeCards() {
        List<TileConfig> factory = tiles(
                tile(IDesignerController.TILE_MUSIC, TileConfig.SIZE_LARGE),
                tile(IDesignerController.TILE_WEATHER, TileConfig.SIZE_LARGE),
                tile(IDesignerController.TILE_TIRE, TileConfig.SIZE_LARGE),
                tile(IDesignerController.TILE_CLOCK, TileConfig.SIZE_SMALL));

        assertArrayEquals(new int[]{
                TileLayoutHelper.SLOT_HERO,
                TileLayoutHelper.SLOT_ROW,
                TileLayoutHelper.SLOT_ROW,
                TileLayoutHelper.SLOT_SMALL}, TileLayoutHelper.slotsOf(factory));
    }

    @Test
    public void firstLargeTileWinsTheHeroSlot() {
        List<TileConfig> misplaced = tiles(
                tile(IDesignerController.TILE_CLOCK, TileConfig.SIZE_SMALL),
                tile(IDesignerController.TILE_WEATHER, TileConfig.SIZE_LARGE));

        assertArrayEquals("小卡排前面也不能把大卡位让给大卡之后的项",
                new int[]{TileLayoutHelper.SLOT_SMALL, TileLayoutHelper.SLOT_HERO},
                TileLayoutHelper.slotsOf(misplaced));
    }

    @Test
    public void wideTilesGoToTheSmallRow() {
        List<TileConfig> wide = tiles(
                tile(IDesignerController.TILE_MUSIC, TileConfig.SIZE_WIDE),
                tile(IDesignerController.TILE_WEATHER, TileConfig.SIZE_LARGE));

        assertArrayEquals("2×1 档是小卡行里的宽卡，不占大卡位",
                new int[]{TileLayoutHelper.SLOT_SMALL, TileLayoutHelper.SLOT_HERO},
                TileLayoutHelper.slotsOf(wide));
    }

    @Test
    public void onlyOneHeroSlotEvenWithManyLargeTiles() {
        List<TileConfig> many = tiles(
                tile("a", TileConfig.SIZE_LARGE),
                tile("b", TileConfig.SIZE_LARGE),
                tile("c", TileConfig.SIZE_LARGE));

        int[] slots = TileLayoutHelper.slotsOf(many);
        assertEquals(TileLayoutHelper.SLOT_HERO, slots[0]);
        assertEquals(TileLayoutHelper.SLOT_ROW, slots[1]);
        assertEquals(TileLayoutHelper.SLOT_ROW, slots[2]);
    }

    @Test
    public void allSmallTilesLeaveTheLargeSlotsEmpty() {
        List<TileConfig> small = tiles(
                tile("a", TileConfig.SIZE_SMALL),
                tile("b", TileConfig.SIZE_SMALL));

        assertArrayEquals(new int[]{TileLayoutHelper.SLOT_SMALL, TileLayoutHelper.SLOT_SMALL},
                TileLayoutHelper.slotsOf(small));
    }

    @Test
    public void emptyListYieldsEmptyPlan() {
        assertEquals(0, TileLayoutHelper.slotsOf(new ArrayList<TileConfig>()).length);
    }
}
