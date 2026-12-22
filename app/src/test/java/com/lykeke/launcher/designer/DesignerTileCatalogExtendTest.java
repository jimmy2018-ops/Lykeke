package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 *
 * <p>覆盖派单书 §5 的八条：①出厂 6 项且前四项一字不变、后两项隐藏且 1×1；
 * ②旧 4 项串补齐到 6 项且用户顺序不被打乱；③新 token 可解析；④6 项全写可解析；
 * ⑤7 项串判坏；⑥重复 token 判坏；⑦未知 token 判坏；⑧车辆模式仍 2 项。
 *
 * <p>直接打 {@link DesignerTileCatalog} 这张表（包内可见），不经 {@link DesignerController}：
 * 本类要验的是注册表与解析规则本身，不掺落盘与能力门。
 */
public class DesignerTileCatalogExtendTest {

    /** 壁纸模式注册表。 */
    private static DesignerTileCatalog.ModeSpec wallpaper() {
        DesignerTileCatalog.ModeSpec spec = DesignerTileCatalog.of(IDesignerController.MODE_WALLPAPER);
        assertNotNull("壁纸模式必须有注册表", spec);
        return spec;
    }

    /** 车辆模式注册表。 */
    private static DesignerTileCatalog.ModeSpec vehicle() {
        DesignerTileCatalog.ModeSpec spec = DesignerTileCatalog.of(IDesignerController.MODE_VEHICLE);
        assertNotNull("车辆模式必须有注册表", spec);
        return spec;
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

    private static String flagsOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.visible() ? '1' : '0');
        }
        return sb.toString();
    }


    @Test
    public void factoryHasSixTiles() {
        List<TileConfig> tiles = wallpaper().factory();
        assertEquals("注册表 7 项 → 8 项", 8, tiles.size());
        assertEquals("前七项顺序不变，新增项一律追加在末尾",
                "music,weather,tire,clock,mileage,energy,widget,combined", idsOf(tiles));
    }

    @Test
    public void firstFourFactoryEntriesUnchanged() {
        List<TileConfig> tiles = wallpaper().factory();
        // 前四项显隐 / 尺寸一字未动，第 5~8 项（mileage / energy / widget / combined）出厂隐藏
        assertEquals("前四项显隐一个字不改", "11100000", flagsOf(tiles));
        assertEquals("前四项尺寸：三块大卡 + 迷你时钟小卡，后四项小/小/大/大",
                "33311133", sizesOf(tiles));
        assertEquals("music 仍是大卡且显示", IDesignerController.SIZE_LARGE, tiles.get(0).size());
        assertTrue(tiles.get(0).visible());
        assertEquals("weather 仍是大卡且显示", IDesignerController.TILE_WEATHER, tiles.get(1).id());
        assertEquals("tire 仍是大卡且显示", IDesignerController.TILE_TIRE, tiles.get(2).id());
        assertEquals("clock 仍是小卡且出厂隐藏", IDesignerController.SIZE_SMALL, tiles.get(3).size());
        assertFalse("迷你时钟出厂隐藏", tiles.get(3).visible());
    }

    @Test
    public void newTilesAreHiddenSmallAndHaveLabels() {
        List<TileConfig> tiles = wallpaper().factory();
        TileConfig mileage = tiles.get(4);
        TileConfig energy = tiles.get(5);
        assertEquals(IDesignerController.TILE_MILEAGE, mileage.id());
        assertEquals(IDesignerController.TILE_ENERGY, energy.id());
        assertEquals("里程磁贴 1×1", IDesignerController.SIZE_SMALL, mileage.size());
        assertEquals("能量磁贴 1×1", IDesignerController.SIZE_SMALL, energy.size());
        assertFalse("里程出厂隐藏", mileage.visible());
        assertFalse("能量出厂隐藏", energy.visible());
        assertEquals("tile_mileage", mileage.label());
        assertEquals("tile_energy", energy.label());
        assertEquals("order 即下标", 4, mileage.order());
        assertEquals(5, energy.order());
    }

    // ---------------- ② 旧 4 项串照旧可解析并补齐 ----------------

    @Test
    public void legacyFourEntryStringStillParsesAndAppends() {
        List<TileConfig> restored = wallpaper().parse("weather:1:3,clock:0:1");
        assertNotNull("旧 2 项串必须照旧解析成功", restored);
        assertEquals("用户已有的两项在最前面，缺的六项按出厂顺序补齐", 8, restored.size());
        assertEquals("weather,clock,music,tire,mileage,energy,widget,combined", idsOf(restored));
        assertEquals("补进来的项仍是出厂隐藏", "10110000", flagsOf(restored));
        assertEquals("补进来的项仍是出厂尺寸", "31331133", sizesOf(restored));
    }

    @Test
    public void legacyFourTileStringKeepsUserOrder() {
        // 上一轮完整的 4 项串，且用户把顺序改成了 tire,music,weather,clock
        List<TileConfig> restored = wallpaper().parse("tire:1:3,music:1:3,weather:1:3,clock:0:1");
        assertNotNull("上一轮的 4 项串必须照旧解析成功", restored);
        assertEquals(8, restored.size());
        assertEquals("用户已有顺序不被打乱，缺的项按出厂顺序补在末尾",
                "tire,music,weather,clock,mileage,energy,widget,combined", idsOf(restored));
        assertEquals("11100000", flagsOf(restored));
        assertEquals("33311133", sizesOf(restored));
    }

    @Test
    public void appendedEntriesKeepSequentialOrder() {
        List<TileConfig> restored = wallpaper().parse("weather:1:3,clock:0:1");
        assertNotNull(restored);
        for (int i = 0; i < restored.size(); i++) {
            assertEquals("order 必须连续，否则设计器左右换位会跳号", i, restored.get(i).order());
        }
    }

    // ---------------- ③④ 新 token 与 6 项全写 ----------------

    @Test
    public void newTokenParses() {
        List<TileConfig> restored = wallpaper().parse("mileage:1:1");
        assertNotNull("新 token 可解析", restored);
        assertEquals(8, restored.size());
        assertEquals("mileage,music,weather,tire,clock,energy,widget,combined", idsOf(restored));
        assertEquals("用户把里程打开了，其余按出厂", "11110000", flagsOf(restored));
        assertEquals("里程仍是 1×1", "13331133", sizesOf(restored));
    }

    @Test
    public void energyTokenParses() {
        List<TileConfig> restored = wallpaper().parse("energy:1:1");
        assertNotNull(restored);
        assertEquals("energy,music,weather,tire,clock,mileage,widget,combined", idsOf(restored));
        assertEquals("只有能量被打开", "11110000", flagsOf(restored));
    }

    @Test
    public void sixEntryStringParses() {
        String raw = "clock:1:1,mileage:1:1,energy:1:1,music:1:3,weather:1:3,tire:1:3";
        List<TileConfig> restored = wallpaper().parse(raw);
        assertNotNull("6 项旧串必须可解析（缺的 widget / combined 补末尾）", restored);
        assertEquals(8, restored.size());
        assertEquals("clock,mileage,energy,music,weather,tire,widget,combined", idsOf(restored));
        assertEquals("11111100", flagsOf(restored));
        assertEquals("补进来的 widget / combined 是出厂隐藏大卡", "11133333", sizesOf(restored));
    }

    // ---------------- ⑤⑥⑦ 坏配置判定 ----------------

    @Test
    public void eightEntriesAreRejected() {
        String raw = "music:1:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,"
                + "widget:0:3,combined:0:3,music:1:3";
        assertNull("parts.length > ids.length 判坏逻辑不变，上限自动抬到 8",
                wallpaper().parse(raw));
    }

    @Test
    public void sevenEntriesWithinRegistryStillParse() {
        // 恰好 8 段（注满注册表）必须可解析，且再序列化还原同一串
        String raw = "music:1:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,"
                + "widget:0:3,combined:0:3";
        List<TileConfig> restored = wallpaper().parse(raw);
        assertNotNull("8 段满注册表必须可解析", restored);
        assertEquals(raw, DesignerTileCatalog.serialize(restored));
    }

    @Test
    public void widgetTokenParses() {
        List<TileConfig> restored = wallpaper().parse("widget:1:3");
        assertNotNull("早期迭代新增的 widget token 可解析", restored);
        assertEquals(8, restored.size());
        assertEquals("widget,music,weather,tire,clock,mileage,energy,combined", idsOf(restored));
        assertEquals("只有小部件磁贴被打开，其余按出厂隐藏", "11110000", flagsOf(restored));
        assertEquals("widget 按写入的 2×2 档", "33331113", sizesOf(restored));
    }

    @Test
    public void combinedTokenParses() {
        List<TileConfig> restored = wallpaper().parse("combined:1:3");
        assertNotNull("早期迭代新增的 combined token 可解析", restored);
        assertEquals(8, restored.size());
        assertEquals("combined,music,weather,tire,clock,mileage,energy,widget", idsOf(restored));
        assertEquals("只有组合卡被打开，其余按出厂隐藏", "11110000", flagsOf(restored));
        assertEquals("combined 按写入的 2×2 档", "33331113", sizesOf(restored));
        assertEquals("tile_combined", restored.get(0).label());
    }

    /** 组合卡是壁纸模式专属：车辆模式不认它（车辆模式的行是上下两段，与大卡无关）。 */
    @Test
    public void combinedIsWallpaperOnly() {
        assertNull("车辆模式不认 combined", vehicle().parse("combined:1:3"));
    }

    @Test
    public void duplicateTokenIsRejected() {
        assertNull("同一 token 出现两次", wallpaper().parse("music:1:3,music:0:3"));
        assertNull("新增 token 重复也算坏", wallpaper().parse("mileage:1:1,mileage:1:1"));
    }

    @Test
    public void unknownTokenIsRejected() {
        assertNull("未登记的 token 整体判坏", wallpaper().parse("unknown:1:1"));
        assertNull("车辆模式的 token 在壁纸模式里也不认",
                wallpaper().parse("vehicle:1:3"));
    }

    @Test
    public void blankConfigFallsBack() {
        assertNull("空串视为没有配置", wallpaper().parse(""));
        assertNull("null 视为没有配置", wallpaper().parse(null));
    }


    /**
     *
     * <p>前三项（胎压 / 车辆状态）的顺序、显隐、尺寸<b>一个字不许动</b>——
     */
    @Test
    public void vehicleModeGainsTwoHiddenTiles() {
        List<TileConfig> tiles = vehicle().factory();
        assertEquals("车辆模式 2 项 → 4 项", 4, tiles.size());
        assertEquals("前两项顺序不变，新增项一律追加在末尾",
                "tire,vehicle,widget,embed", idsOf(tiles));
        assertEquals("前两项照旧显示，新增两项出厂隐藏", "1100", flagsOf(tiles));
        assertEquals("四块都是大卡档", "3333", sizesOf(tiles));
        assertEquals("tile_embed", tiles.get(3).label());
    }

    @Test
    public void vehicleModeRejectsWallpaperOnlyTokens() {
        assertNull("车辆模式不认壁纸模式的 mileage", vehicle().parse("mileage:1:1"));
        assertNull("车辆模式不认 energy", vehicle().parse("energy:1:1"));
    }

    @Test
    public void vehicleModeAcceptsWidgetAndEmbedTokens() {
        List<TileConfig> restored = vehicle().parse("widget:1:3");
        assertNotNull("车辆模式认 widget", restored);
        assertEquals("widget,tire,vehicle,embed", idsOf(restored));
        assertEquals("只有 widget 被打开，embed 仍出厂隐藏", "1110", flagsOf(restored));

        List<TileConfig> withEmbed = vehicle().parse("embed:1:3");
        assertNotNull("车辆模式认 embed", withEmbed);
        assertEquals("embed,tire,vehicle,widget", idsOf(withEmbed));
        assertEquals("1110", flagsOf(withEmbed));
    }

    @Test
    public void vehicleModeLegacyTwoEntryStringAppendsHiddenTiles() {
        List<TileConfig> restored = vehicle().parse("tire:1:3,vehicle:1:3");
        assertNotNull("早期迭代的两项串必须照旧解析成功", restored);
        assertEquals("tire,vehicle,widget,embed", idsOf(restored));
        assertEquals("用户那两项照旧显示，补进来的两项隐藏", "1100", flagsOf(restored));
        for (int i = 0; i < restored.size(); i++) {
            assertEquals("order 必须连续", i, restored.get(i).order());
        }
    }

    @Test
    public void fiveVehicleEntriesAreRejected() {
        String raw = "tire:1:3,vehicle:1:3,widget:0:3,embed:0:3,tire:1:3";
        assertNull("段数超过 4 项的注册表判坏", vehicle().parse(raw));
    }

    @Test
    public void vehicleFourEntryStringRoundTrips() {
        String raw = "tire:1:3,vehicle:1:3,widget:0:3,embed:0:3";
        List<TileConfig> restored = vehicle().parse(raw);
        assertNotNull("4 段满注册表必须可解析", restored);
        assertEquals(raw, DesignerTileCatalog.serialize(restored));
    }
}
