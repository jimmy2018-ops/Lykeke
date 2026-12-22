package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * {@link DesignerController} 尺寸档单测：出厂尺寸映射、{@code token:显隐:size} 落盘串、
 * 旧串（无 size 段）向后兼容解析、坏尺寸回落出厂，以及换位 / 显隐不会把尺寸弄丢。
 */
public class DesignerControllerSizeTest {

    /** 壁纸模式的落盘键；本类默认编辑壁纸模式。 */
    private static final String KEY = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_WALLPAPER;

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private DesignerController newController() {
        return new DesignerController(storage, CapabilityGate.forTest(19));
    }

    /** 直接往内存存储里塞一份落盘串，用于构造恢复场景。 */
    private void seed(String raw) {
        prefs.edit().putString(KEY, raw).commit();
    }

    private static String idsOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(tile.id());
        }
        return sb.toString();
    }

    private static String sizesOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.size());
        }
        return sb.toString();
    }

    // ---------------- 1. 出厂尺寸映射 ----------------

    @Test
    public void factoryThreeLargeCardsAndOneSmallClock() {
        DesignerController controller = newController();
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(controller.tiles()));
        assertEquals("三块大卡 + 三块小卡 + 两块出厂隐藏大卡", "33311133",
                sizesOf(controller.tiles()));
    }

    @Test
    public void factoryClockIsSmallAndHidden() {
        List<TileConfig> tiles = newController().tiles();
        // 改为按 token 取，断言内容（id / 尺寸 / 出厂隐藏 / label）一字未改
        TileConfig clock = tiles.get(3);

        assertEquals(IDesignerController.TILE_CLOCK, clock.id());
        assertEquals(TileConfig.SIZE_SMALL, clock.size());
        assertFalse("迷你时钟出厂隐藏：顶部已有大字时钟，同一屏重复显示同一时间"
                + "违反「信息只说一次」（§9.4 第 3 条）", clock.visible());
        assertEquals("tile_clock", clock.label());
    }

    @Test
    public void factoryLargeCardsKeepTheirOriginalSize() {
        for (TileConfig tile : newController().tiles()) {
            if (IDesignerController.TILE_CLOCK.equals(tile.id())
                    || IDesignerController.TILE_MILEAGE.equals(tile.id())
                    || IDesignerController.TILE_ENERGY.equals(tile.id())
                    || IDesignerController.TILE_WIDGET.equals(tile.id())
                    || IDesignerController.TILE_COMBINED.equals(tile.id())) {
                continue;
            }
            assertEquals("现有三块大卡行为不变: " + tile.id(),
                    TileConfig.SIZE_LARGE, tile.size());
            assertTrue("现有三块大卡出厂可见: " + tile.id(), tile.visible());
        }
    }
    // ---------------- 2. 落盘串含 size ----------------

    @Test
    public void persistWritesThreeSegmentsPerTile() {
        newController().toggleVisible(0);
        assertEquals("music:0:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,"
                        + "widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
    }

    @Test
    public void persistKeepsSizeWhenOrderChanges() {
        DesignerController controller = newController();
        controller.moveTile(3, 0);          // 把小磁贴时钟提到首位

        assertEquals("clock,music,weather,tire,mileage,energy,widget,combined",
                idsOf(controller.tiles()));
        assertEquals("尺寸档跟着磁贴走，不跟着下标", "13331133", sizesOf(controller.tiles()));
        assertEquals("clock:0:1,music:1:3,weather:1:3,tire:1:3,mileage:0:1,energy:0:1,"
                        + "widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
    }

    @Test
    public void serializeRestoreRoundTripKeepsSizes() {
        DesignerController controller = newController();
        controller.moveTile(3, 1);
        controller.toggleVisible(0);
        String persisted = prefs.getString(KEY, null);

        DesignerController restored = newController();
        assertEquals(persisted, prefs.getString(KEY, null));
        assertEquals("music,clock,weather,tire,mileage,energy,widget,combined",
                idsOf(restored.tiles()));
        assertEquals("31331133", sizesOf(restored.tiles()));
        assertEquals("0", restored.tiles().get(0).visible() ? "1" : "0");
    }

    // ---------------- 3. 新串解析 ----------------

    @Test
    public void restoreHonoursPersistedSizes() {
        seed("clock:1:1,weather:1:3,music:1:2,tire:1:3");
        DesignerController restored = newController();

        assertEquals("clock,weather,music,tire,mileage,energy,widget,combined",
                idsOf(restored.tiles()));
        assertEquals("13231133", sizesOf(restored.tiles()));
        assertTrue("clock 落盘为显示时就要显示", restored.tiles().get(0).visible());
    }

    @Test
    public void restoreAcceptsWideTiles() {
        seed("weather:1:2,music:1:1,tire:1:3,clock:1:1");
        DesignerController restored = newController();

        assertEquals("weather,music,tire,clock,mileage,energy,widget,combined",
                idsOf(restored.tiles()));
        assertEquals("21311133", sizesOf(restored.tiles()));
    }

    // ---------------- 4. 旧串向后兼容 ----------------

    @Test
    public void legacyStringWithoutSizeParsesAsLarge() {
        seed("music:1,weather:1,tire:1");
        DesignerController restored = newController();

        assertEquals("旧串原顺序保留，缺的迷你时钟补到末尾",
                "music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(restored.tiles()));
        assertEquals("旧串没写 size 就是大卡，迷你时钟按出厂小卡", "33311133",
                sizesOf(restored.tiles()));
        assertEquals("旧串没有 clock 段，按出厂隐藏补上（顶部大字时钟已有时间）", "11100000",
                visibleFlags(restored.tiles()));
    }

    @Test
    public void legacyStringKeepsUserOrderAndVisibility() {
        seed("tire:0,weather:1,music:0");
        DesignerController restored = newController();

        assertEquals("tire,weather,music,clock,mileage,energy,widget,combined",
                idsOf(restored.tiles()));
        assertEquals("33311133", sizesOf(restored.tiles()));
        assertEquals("01000000", visibleFlags(restored.tiles()));
    }

    @Test
    public void mixedLegacyAndNewSegmentsAreAccepted() {
        seed("weather:1,clock:1:1,music:1:3");
        DesignerController restored = newController();

        assertEquals("weather,clock,music,tire,mileage,energy,widget,combined",
                idsOf(restored.tiles()));
        assertEquals("混合串：无 size 的大卡 + 显式 1×1 的时钟 + 缺项按出厂", "31331133",
                sizesOf(restored.tiles()));
    }

    @Test
    public void legacyStringWithoutAnySizeSurvivesOneEditAndKeepsLarge() {
        seed("weather:1,music:1,tire:1");
        DesignerController restored = newController();
        restored.toggleVisible(0);

        assertEquals("写完还是大卡，只多了 size 段",
                "weather:0:3,music:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,"
                        + "widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
    }

    // ---------------- 5. 坏尺寸回落 ----------------

    @Test
    public void illegalSizeFallsBackToFactory() {
        String[] broken = {
                "music:1:0,weather:1:3,tire:1:3,clock:0:1",   // 0 不是档位
                "music:1:4,weather:1:3,tire:1:3,clock:0:1",   // 越界档位
                "music:1:-1,weather:1:3,tire:1:3,clock:0:1",  // 负数档位
                "music:1:x,weather:1:3,tire:1:3,clock:0:1",   // 非数字
                "music:1:,weather:1:3,tire:1:3,clock:0:1",    // 空段
        };
        for (String raw : broken) {
            seed(raw);
            DesignerController restored = newController();
            assertEquals("坏尺寸必须整体回落出厂: " + raw,
                    "music,weather,tire,clock,mileage,energy,widget,combined",
                    idsOf(restored.tiles()));
            assertEquals("坏尺寸必须整体回落出厂: " + raw, "33311133", sizesOf(restored.tiles()));
        }
    }

    @Test
    public void failedRestoreDoesNotWriteFlash() {
        seed("music:1:9,weather:1:3,tire:1:3,clock:0:1");
        int before = prefs.getCommitCount();
        newController();

        assertEquals("回落出厂只在内存里，不白写一次闪存", before, prefs.getCommitCount());
    }

    @Test
    public void missingStorageFallsBackToFactorySizes() {
        DesignerController memoryOnly = new DesignerController(null, CapabilityGate.forTest(19));
        assertEquals("33311133", sizesOf(memoryOnly.tiles()));
    }

    private static String visibleFlags(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.visible() ? '1' : '0');
        }
        return sb.toString();
    }

    /** 能力门缺失时尺寸档仍然可读（界面保留只置灰）。 */
    @Test
    public void gateMissingStillReadsFactorySizes() {
        ICapabilityGate noGate = null;
        DesignerController blocked = new DesignerController(storage, noGate);

        assertEquals("33311133", sizesOf(blocked.tiles()));
        assertNull(prefs.getString(KEY, null));
    }
}
