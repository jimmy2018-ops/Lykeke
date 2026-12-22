package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link TileConfig} 尺寸档单测。
 *
 * <p>覆盖：旧四参构造默认大卡（向后兼容）、非法档位收敛、{@code withSize} 只改尺寸、
 * 相等性与哈希纳入尺寸、尺寸常量与接口常量同源。
 */
public class TileConfigSizeTest {

    @Test
    public void legacyConstructorDefaultsToLarge() {
        TileConfig tile = new TileConfig(IDesignerController.TILE_WEATHER, "tile_weather", true, 0);
        assertEquals(TileConfig.SIZE_LARGE, tile.size());
    }

    @Test
    public void sizeIsReadBackAsGiven() {
        assertEquals(1, new TileConfig("a", "a", true, 0, TileConfig.SIZE_SMALL).size());
        assertEquals(2, new TileConfig("a", "a", true, 0, TileConfig.SIZE_WIDE).size());
        assertEquals(3, new TileConfig("a", "a", true, 0, TileConfig.SIZE_LARGE).size());
    }

    @Test
    public void sizeConstantsAreTheSameAsTheContract() {
        assertEquals(IDesignerController.SIZE_SMALL, TileConfig.SIZE_SMALL);
        assertEquals(IDesignerController.SIZE_WIDE, TileConfig.SIZE_WIDE);
        assertEquals(IDesignerController.SIZE_LARGE, TileConfig.SIZE_LARGE);
    }

    @Test
    public void invalidSizeFallsBackToLarge() {
        assertEquals("0 不是档位", TileConfig.SIZE_LARGE,
                new TileConfig("a", "a", true, 0, 0).size());
        assertEquals("负数是坏值", TileConfig.SIZE_LARGE,
                new TileConfig("a", "a", true, 0, -5).size());
        assertEquals("越界数字是坏值", TileConfig.SIZE_LARGE,
                new TileConfig("a", "a", true, 0, 9).size());
    }

    @Test
    public void isValidSizeOnlyAcceptsThreeLevels() {
        assertTrue(TileConfig.isValidSize(TileConfig.SIZE_SMALL));
        assertTrue(TileConfig.isValidSize(TileConfig.SIZE_WIDE));
        assertTrue(TileConfig.isValidSize(TileConfig.SIZE_LARGE));
        assertFalse(TileConfig.isValidSize(0));
        assertFalse(TileConfig.isValidSize(4));
        assertFalse(TileConfig.isValidSize(-1));
    }

    @Test
    public void withSizeOnlyChangesSize() {
        TileConfig before = new TileConfig(IDesignerController.TILE_CLOCK, "tile_clock", true, 2);
        TileConfig after = before.withSize(TileConfig.SIZE_SMALL);

        assertEquals(TileConfig.SIZE_SMALL, after.size());
        assertEquals(before.id(), after.id());
        assertEquals(before.label(), after.label());
        assertEquals(before.visible(), after.visible());
        assertEquals(before.order(), after.order());
        assertEquals("原实例不可变", TileConfig.SIZE_LARGE, before.size());
    }

    @Test
    public void withSizeRejectsInvalidValue() {
        TileConfig tile = new TileConfig("a", "a", true, 0, TileConfig.SIZE_SMALL);
        assertEquals(TileConfig.SIZE_LARGE, tile.withSize(42).size());
    }

    @Test
    public void withVisibleAndOrderKeepSize() {
        TileConfig tile = new TileConfig("a", "a", true, 0, TileConfig.SIZE_WIDE);
        assertEquals(TileConfig.SIZE_WIDE, tile.withVisible(false).size());
        assertEquals(TileConfig.SIZE_WIDE, tile.withOrder(3).size());
    }

    @Test
    public void equalityAndHashIncludeSize() {
        TileConfig large = new TileConfig("a", "a", true, 0, TileConfig.SIZE_LARGE);
        TileConfig small = new TileConfig("a", "a", true, 0, TileConfig.SIZE_SMALL);

        assertNotEquals("尺寸不同就不相等", large, small);
        assertNotEquals("尺寸不同哈希应大概率不同", large.hashCode(), small.hashCode());
        assertEquals(large, new TileConfig("a", "a", true, 0, TileConfig.SIZE_LARGE));
        assertEquals(large.hashCode(), new TileConfig("a", "a", true, 0, TileConfig.SIZE_LARGE).hashCode());
    }

    @Test
    public void toStringShowsSize() {
        String text = new TileConfig(IDesignerController.TILE_CLOCK, "tile_clock", false, 3,
                TileConfig.SIZE_SMALL).toString();
        assertTrue(text.contains(IDesignerController.TILE_CLOCK));
        assertTrue("尺寸档要出现在 toString 里，排查落盘问题时才看得见", text.contains("size="));
    }

    @Test
    public void nullIdAndLabelTolerated() {
        TileConfig tile = new TileConfig(null, null, false, 0, TileConfig.SIZE_SMALL);
        assertEquals("", tile.id());
        assertEquals("", tile.label());
        assertEquals(TileConfig.SIZE_SMALL, tile.size());
    }
}
