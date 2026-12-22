package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * <p>锁四件事：
 * <ol>
 *   <li><b>老存档兼容</b>：只有 {@code designer_tiles_N} 的老配置读回来必须是
 *       默认档（中 / 居中 / 标准），且版式与升级前逐像素相同；</li>
 *   <li><b>落盘</b>：{@code designer_style_N} 只记<b>调过</b>的磁贴，
 *   <li><b>冷启动还原</b>：写进去什么，重开读回来就是什么；</li>
 *   <li><b>脏数据不连坐</b>：坏一位只丢那一位，磁贴的顺序 / 显隐 / 尺寸全都保住。</li>
 * </ol>
 *
 * <p>全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。
 */
public class DesignerStyleStoreTest {

    private static final int WALLPAPER = IDesignerController.MODE_WALLPAPER;
    private static final int VEHICLE = IDesignerController.MODE_VEHICLE;

    private static final String TILES = DesignerController.KEY_TILES_PREFIX + VEHICLE;
    private static final String STYLES = DesignerController.KEY_STYLES_PREFIX + VEHICLE;

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DesignerController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new DesignerController(storage, CapabilityGate.forTest(19));
        controller.setMode(VEHICLE);
    }

    /** 重新构造一次控制器 = 冷启动。 */
    private DesignerController boot() {
        return new DesignerController(storage, CapabilityGate.forTest(19));
    }

    private void seed(String key, String value) {
        prefs.edit().putString(key, value).commit();
    }

    /** 取某块磁贴的配置；找不到返回 null。 */
    private static TileConfig tileOf(List<TileConfig> tiles, String id) {
        for (TileConfig tile : tiles) {
            if (tile.id().equals(id)) {
                return tile;
            }
        }
        return null;
    }

    private static int indexOf(List<TileConfig> tiles, String id) {
        for (int i = 0; i < tiles.size(); i++) {
            if (tiles.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    // ---------------- 1. 老存档兼容 ----------------

    @Test
    public void oldConfigWithoutStyleKeyReadsBackDefaults() {
        seed(TILES, "tire:1:3,vehicle:1:3");

        DesignerController fresh = boot();
        fresh.setMode(VEHICLE);

        TileConfig tire = tileOf(fresh.tiles(), IDesignerController.TILE_TIRE);
        assertEquals(TileTextStyle.TEXT_MEDIUM, tire.textStyle());
        assertEquals(TileTextStyle.ALIGN_CENTER, tire.alignStyle());
        assertEquals(TileTextStyle.PADDING_STANDARD, tire.paddingStyle());
        assertTrue("三项全默认才算「没调过」", tire.hasDefaultStyle());
    }

    @Test
    public void oldConfigStillKeepsOrderVisibilityAndSize() {
        seed(TILES, "vehicle:0:3,tire:1:2");

        DesignerController fresh = boot();
        fresh.setMode(VEHICLE);
        List<TileConfig> tiles = fresh.tiles();

        assertEquals("顺序必须原样", IDesignerController.TILE_VEHICLE, tiles.get(0).id());
        assertFalse("显隐必须原样", tiles.get(0).visible());
        assertEquals("尺寸必须原样", IDesignerController.SIZE_WIDE, tiles.get(1).size());
        assertEquals("补默认档不影响老串解析", 4, tiles.size());
    }

    // ---------------- 2. 落盘：只记调过的 ----------------

    @Test
    public void defaultStyleIsNotWrittenToStorage() {
        controller.setSpan(indexOf(controller.tiles(), IDesignerController.TILE_TIRE), 4);

        assertNull("一点都没调过时不许出现这个键",
                prefs.getString(STYLES, null));
    }

    @Test
    public void changedStyleIsWrittenWithThreeDigitCode() {
        int index = indexOf(controller.tiles(), IDesignerController.TILE_TIRE);
        controller.setTextStyle(index, TileTextStyle.TEXT_LARGE);
        controller.setAlignStyle(index, TileTextStyle.ALIGN_BOTTOM);
        controller.setPaddingStyle(index, TileTextStyle.PADDING_COMPACT);

        String written = prefs.getString(STYLES, null);
        assertEquals("只记调过的那一块，编码是「大/下/紧凑」",
                IDesignerController.TILE_TIRE + ":" + TileTextStyle.TEXT_LARGE
                        + TileTextStyle.ALIGN_BOTTOM + TileTextStyle.PADDING_COMPACT,
                written);
    }

    @Test
    public void backToDefaultsDropsTheKeyAgain() {
        int index = indexOf(controller.tiles(), IDesignerController.TILE_TIRE);
        controller.setTextStyle(index, TileTextStyle.TEXT_LARGE);
        assertFalse("先确认写进去了", prefs.getString(STYLES, null) == null);

        controller.setTextStyle(index, TileTextStyle.TEXT_MEDIUM);
        assertNull("调回默认档之后该键必须删掉，别在闪存里留一条没意义的记录",
                prefs.getString(STYLES, null));
    }

    // ---------------- 3. 冷启动还原 ----------------

    @Test
    public void styleSurvivesColdBoot() {
        int index = indexOf(controller.tiles(), IDesignerController.TILE_TIRE);
        controller.setTextStyle(index, TileTextStyle.TEXT_SMALL);
        controller.setAlignStyle(index, TileTextStyle.ALIGN_TOP);
        controller.setPaddingStyle(index, TileTextStyle.PADDING_COMPACT);

        DesignerController fresh = boot();
        fresh.setMode(VEHICLE);

        TileConfig tire = tileOf(fresh.tiles(), IDesignerController.TILE_TIRE);
        assertEquals(TileTextStyle.TEXT_SMALL, tire.textStyle());
        assertEquals(TileTextStyle.ALIGN_TOP, tire.alignStyle());
        assertEquals(TileTextStyle.PADDING_COMPACT, tire.paddingStyle());
    }

    @Test
    public void twoModesKeepTheirOwnStyle() {
        seed(DesignerController.KEY_TILES_PREFIX + WALLPAPER,
                "music:1:3,weather:1:3,tire:1:3");

        int vehicleIndex = indexOf(controller.tiles(VEHICLE), IDesignerController.TILE_TIRE);
        controller.setTextStyle(vehicleIndex, TileTextStyle.TEXT_LARGE);

        DesignerController fresh = boot();
        TileConfig wallpaperTire = tileOf(fresh.tiles(WALLPAPER), IDesignerController.TILE_TIRE);
        assertEquals("壁纸模式那份不该被车辆模式的改动带偏",
                TileTextStyle.TEXT_MEDIUM, wallpaperTire.textStyle());
        TileConfig vehicleTire = tileOf(fresh.tiles(VEHICLE), IDesignerController.TILE_TIRE);
        assertEquals(TileTextStyle.TEXT_LARGE, vehicleTire.textStyle());
    }

    // ---------------- 4. 脏数据不连坐 ----------------

    @Test
    public void corruptStyleEntryKeepsTheTilesIntact() {
        seed(TILES, "tire:1:3,vehicle:1:3");
        seed(STYLES, "tire:not-a-code,unknown:112");

        DesignerController fresh = boot();
        fresh.setMode(VEHICLE);
        List<TileConfig> tiles = fresh.tiles();

        assertEquals("坏一项不许丢磁贴", 4, tiles.size());
        TileConfig tire = tileOf(tiles, IDesignerController.TILE_TIRE);
        assertEquals("坏值降到默认档", TileTextStyle.TEXT_MEDIUM, tire.textStyle());
        assertEquals("未知 token 只跳过，不新建磁贴",
                1, countId(tiles, IDesignerController.TILE_TIRE));
    }

    @Test
    public void outOfRangeDigitsFallBackPerPosition() {
        seed(TILES, "tire:1:3,vehicle:1:3");
        seed(STYLES, "tire:9" + TileTextStyle.ALIGN_TOP + "9");

        DesignerController fresh = boot();
        fresh.setMode(VEHICLE);
        TileConfig tire = tileOf(fresh.tiles(), IDesignerController.TILE_TIRE);

        assertEquals("字号越界回落中档", TileTextStyle.TEXT_MEDIUM, tire.textStyle());
        assertEquals("偏移合法位要保留", TileTextStyle.ALIGN_TOP, tire.alignStyle());
        assertEquals("内边距越界回落标准", TileTextStyle.PADDING_STANDARD, tire.paddingStyle());
    }

    @Test
    public void shortStyleCodeKeepsWhatItHas() {
        seed(TILES, "tire:1:3,vehicle:1:3");
        seed(STYLES, "tire:2");

        DesignerController fresh = boot();
        fresh.setMode(VEHICLE);
        TileConfig tire = tileOf(fresh.tiles(), IDesignerController.TILE_TIRE);

        assertEquals("只有一位时字号生效", TileTextStyle.TEXT_LARGE, tire.textStyle());
        assertEquals(TileTextStyle.ALIGN_CENTER, tire.alignStyle());
        assertEquals(TileTextStyle.PADDING_STANDARD, tire.paddingStyle());
    }

    @Test
    public void emptyStyleKeyIsHarmless() {
        seed(TILES, "tire:1:3,vehicle:1:3");
        seed(STYLES, "");

        DesignerController fresh = boot();
        fresh.setMode(VEHICLE);
        assertTrue("空串等同于「没有这一项」",
                tileOf(fresh.tiles(), IDesignerController.TILE_TIRE).hasDefaultStyle());
    }

    // ---------------- 5. 编辑态回滚 ----------------

    @Test
    public void cancelRollsBackStyleChanges() {
        controller.enterEditMode();
        int index = indexOf(controller.tiles(), IDesignerController.TILE_TIRE);
        controller.setTextStyle(index, TileTextStyle.TEXT_LARGE);
        assertEquals("编辑态下工作副本已改",
                TileTextStyle.TEXT_LARGE,
                tileOf(controller.tiles(), IDesignerController.TILE_TIRE).textStyle());

        controller.exitEditMode(false);       // 放弃
        assertEquals("放弃必须把字号一起回滚",
                TileTextStyle.TEXT_MEDIUM,
                tileOf(controller.tiles(), IDesignerController.TILE_TIRE).textStyle());
        assertNull("回滚之后闪存里也不该有记录", prefs.getString(STYLES, null));
    }

    @Test
    public void saveKeepsStyleChanges() {
        controller.enterEditMode();
        int index = indexOf(controller.tiles(), IDesignerController.TILE_TIRE);
        controller.setTextStyle(index, TileTextStyle.TEXT_SMALL);

        controller.exitEditMode(true);        // 保存
        DesignerController fresh = boot();
        assertEquals(TileTextStyle.TEXT_SMALL,
                tileOf(fresh.tiles(VEHICLE), IDesignerController.TILE_TIRE).textStyle());
    }

    // ---------------- 6. 越界与非法值 ----------------

    @Test
    public void invalidIndexAndValueAreSilentlyIgnored() {
        controller.setTextStyle(99, TileTextStyle.TEXT_LARGE);
        controller.setTextStyle(0, 99);
        assertEquals("越界下标与非法档都不许改到任何东西",
                TileTextStyle.TEXT_MEDIUM,
                tileOf(controller.tiles(), tiles(0)).textStyle());
    }

    @Test
    public void sameValueDoesNotWriteAgain() {
        int index = indexOf(controller.tiles(), IDesignerController.TILE_TIRE);
        controller.setTextStyle(index, TileTextStyle.TEXT_MEDIUM);   // 本来就是中档
        assertNull("同档不该写盘（长按连按不能一直写闪存）", prefs.getString(STYLES, null));
    }

    /** 第 index 块磁贴的 id（越界返回空串，测试里用来避免硬编 token）。 */
    private String tiles(int index) {
        List<TileConfig> all = controller.tiles();
        return index >= 0 && index < all.size() ? all.get(index).id() : "";
    }

    /** 清单里某个 token 出现了几次。 */
    private static int countId(List<TileConfig> tiles, String id) {
        int count = 0;
        for (TileConfig tile : tiles) {
            if (tile.id().equals(id)) {
                count++;
            }
        }
        return count;
    }
}
