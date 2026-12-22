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
 * 设计器多模式单测：每模式一份清单、每模式一个落盘键、编辑态快照按模式分。
 *
 * <p>覆盖：{@link DesignerController#setMode(int)} 切换后 {@code tiles()} 返回对应清单、
 * 换位 / 显隐只改当前模式、落盘键 {@code designer_tiles_0} / {@code designer_tiles_1} 分家、
 * 编辑态快照只回滚进入时那个模式、地图模式拒绝切换、车辆模式出厂清单与坏配置回落、
 * 以及加多模式之前的旧键 {@code designer_tiles} 仍能读成壁纸模式清单。
 * 全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。
 */
public class DesignerControllerMultiModeTest {

    private static final String KEY_WALLPAPER = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_WALLPAPER;
    private static final String KEY_VEHICLE = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_VEHICLE;

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DesignerController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = newController();
    }

    private DesignerController newController() {
        return new DesignerController(storage, CapabilityGate.forTest(19));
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

    private static String flagsOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.visible() ? '1' : '0');
        }
        return sb.toString();
    }

    /** 直接往内存存储里塞一份落盘串，用于构造恢复场景。 */
    private void seed(String key, String raw) {
        prefs.edit().putString(key, raw).commit();
    }

    // ---------------- 1. 出厂清单按模式分 ----------------

    @Test
    public void defaultModeIsWallpaper() {
        assertEquals(IDesignerController.MODE_WALLPAPER, controller.currentMode());
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined", idsOf(controller.tiles()));
    }

    @Test
    public void vehicleModeShipsTireAndVehicleBothVisible() {
        controller.setMode(IDesignerController.MODE_VEHICLE);

        assertEquals(IDesignerController.MODE_VEHICLE, controller.currentMode());
        assertEquals("tire,vehicle,widget,embed", idsOf(controller.tiles()));
        assertEquals("两块卡出厂都显示，早期迭代追加的两块出厂隐藏", "1100", flagsOf(controller.tiles()));
        for (TileConfig tile : controller.tiles()) {
            assertTrue("车辆模式出厂 card 都是大卡档: " + tile.id(),
                    TileConfig.isValidSize(tile.size()));
            assertFalse("label 必须是非空检索 key", tile.label().isEmpty());
        }
    }

    @Test
    public void tilesOfModeIgnoresCurrentEditMode() {
        controller.setMode(IDesignerController.MODE_VEHICLE);

        assertEquals("壁纸清单不受当前编辑模式影响",
                "music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(controller.tiles(IDesignerController.MODE_WALLPAPER)));
        assertEquals("tire,vehicle,widget,embed", idsOf(controller.tiles(IDesignerController.MODE_VEHICLE)));
        assertTrue("地图模式没有清单", controller.tiles(IDesignerController.MODE_MAP).isEmpty());
    }

    @Test
    public void mapModeIsNotSupportedAndRefused() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.setMode(IDesignerController.MODE_MAP);

        assertFalse(controller.supportsMode(IDesignerController.MODE_MAP));
        assertTrue(controller.supportsMode(IDesignerController.MODE_WALLPAPER));
        assertTrue(controller.supportsMode(IDesignerController.MODE_VEHICLE));
        assertEquals("地图模式不切换：停在原模式", IDesignerController.MODE_VEHICLE,
                controller.currentMode());
    }

    @Test
    public void setModeIgnoresOutOfRangeValues() {
        controller.setMode(-1);
        controller.setMode(9);
        assertEquals(IDesignerController.MODE_WALLPAPER, controller.currentMode());
    }

    @Test
    public void setModeNotifiesListenersWithNewList() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);

        controller.setMode(IDesignerController.MODE_VEHICLE);

        assertEquals("切模式要回灌一次新清单，覆盖层据此重绘",
                "tire,vehicle,widget,embed", idsOf(l.lastTiles));
    }

    // ---------------- 2. 改动只影响当前模式 ----------------

    @Test
    public void moveTileOnlyTouchesCurrentModeList() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.moveTile(0, 1);

        assertEquals("车辆模式内换位生效", "vehicle,tire,widget,embed", idsOf(controller.tiles()));
        assertEquals("壁纸模式清单原封不动", "music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(controller.tiles(IDesignerController.MODE_WALLPAPER)));
    }

    @Test
    public void toggleVisibleOnlyTouchesCurrentModeList() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.toggleVisible(0);            // 车辆模式清单首位是胎压

        assertEquals("0100", flagsOf(controller.tiles()));
        assertEquals("壁纸模式显隐原封不动", "11100000",
                flagsOf(controller.tiles(IDesignerController.MODE_WALLPAPER)));
    }

    @Test
    public void sameTireTokenKeepsSeparateConfigPerMode() {
        // 同一 token 跨模式复用：壁纸模式隐藏胎压，车辆模式的胎压仍是显示的
        controller.toggleVisible(2);
        controller.setMode(IDesignerController.MODE_VEHICLE);

        assertEquals("11000000", flagsOf(controller.tiles(IDesignerController.MODE_WALLPAPER)));
        assertEquals("1100", flagsOf(controller.tiles()));
    }

    // ---------------- 3. 落盘键按模式分 ----------------

    @Test
    public void vehicleEditsWriteVehicleKeyOnly() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.toggleVisible(0);

        assertEquals("tire:0:3,vehicle:1:3,widget:0:3,embed:0:3", prefs.getString(KEY_VEHICLE, null));
        assertNull("改车辆模式不得顺手写壁纸模式的键", prefs.getString(KEY_WALLPAPER, null));
    }

    @Test
    public void wallpaperEditsWriteWallpaperKeyOnly() {
        controller.toggleVisible(1);

        assertEquals("music:1:3,weather:0:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,"
                        + "widget:0:3,combined:0:3",
                prefs.getString(KEY_WALLPAPER, null));
        assertNull(prefs.getString(KEY_VEHICLE, null));
    }

    @Test
    public void twoModesPersistIndependentlyAndRestore() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.toggleVisible(1);
        controller.setMode(IDesignerController.MODE_WALLPAPER);
        controller.moveTile(0, 2);

        DesignerController restored = newController();

        assertEquals("壁纸模式按自己的键恢复", "weather,tire,music,clock,mileage,energy,widget,combined",
                idsOf(restored.tiles(IDesignerController.MODE_WALLPAPER)));
        assertEquals("车辆模式按自己的键恢复", "tire,vehicle,widget,embed",
                idsOf(restored.tiles(IDesignerController.MODE_VEHICLE)));
        assertEquals("车辆模式显隐独立", "1000",
                flagsOf(restored.tiles(IDesignerController.MODE_VEHICLE)));
    }

    @Test
    public void brokenVehicleConfigFallsBackToVehicleFactory() {
        seed(KEY_VEHICLE, "music:1:3,vehicle:1:3");
        int before = prefs.getCommitCount();
        DesignerController restored = newController();

        assertEquals("车辆模式不认壁纸模式的 token，整体回落出厂",
                "tire,vehicle,widget,embed", idsOf(restored.tiles(IDesignerController.MODE_VEHICLE)));
        assertEquals("1100", flagsOf(restored.tiles(IDesignerController.MODE_VEHICLE)));
        assertEquals("坏配置只在内存里回落，不白写闪存", before, prefs.getCommitCount());
    }

    @Test
    public void vehicleConfigWithDuplicateTileFallsBack() {
        seed(KEY_VEHICLE, "tire:1:3,tire:0:3");
        assertEquals("tire,vehicle,widget,embed", idsOf(newController().tiles(IDesignerController.MODE_VEHICLE)));
    }

    @Test
    public void legacySingleKeyStillRestoresWallpaperMode() {
        seed(DesignerController.KEY_TILES_LEGACY, "tire:0,music:1,weather:0");

        DesignerController restored = newController();

        assertEquals("多模式之前的旧键按壁纸模式读回来", "tire,music,weather,clock,mileage,energy,widget,combined",
                idsOf(restored.tiles(IDesignerController.MODE_WALLPAPER)));
        assertEquals("01000000", flagsOf(restored.tiles(IDesignerController.MODE_WALLPAPER)));
        assertEquals("车辆模式没有旧键，走出厂清单", "tire,vehicle,widget,embed",
                idsOf(restored.tiles(IDesignerController.MODE_VEHICLE)));
    }

    @Test
    public void newKeyWinsOverLegacyKey() {
        seed(DesignerController.KEY_TILES_LEGACY, "tire:0,music:1,weather:0");
        seed(KEY_WALLPAPER, "weather:1:3,music:0:3,tire:1:3,clock:0:1");

        assertEquals("新模式键存在时不再看旧键",
                "weather,music,tire,clock,mileage,energy,widget,combined",
                idsOf(newController().tiles(IDesignerController.MODE_WALLPAPER)));
    }

    @Test
    public void keyOfMapsModeToStorageKey() {
        assertEquals("designer_tiles_0", DesignerController.keyOf(IDesignerController.MODE_WALLPAPER));
        assertEquals("designer_tiles_1", DesignerController.keyOf(IDesignerController.MODE_VEHICLE));
        assertNull("地图模式没有落盘键", DesignerController.keyOf(IDesignerController.MODE_MAP));
    }

    // ---------------- 4. 编辑态快照按模式分 ----------------

    @Test
    public void rollbackOnlyRestoresTheEditedMode() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.enterEditMode();
        controller.moveTile(0, 1);
        controller.toggleVisible(0);
        controller.exitEditMode(false);

        assertEquals("车辆模式回滚到进入前的清单", "tire,vehicle,widget,embed", idsOf(controller.tiles()));
        assertEquals("1100", flagsOf(controller.tiles()));
        assertNull("取消编辑不得落盘", prefs.getString(KEY_VEHICLE, null));
    }

    @Test
    public void savePersistsOnlyTheEditedMode() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.enterEditMode();
        controller.toggleVisible(1);
        int before = prefs.getCommitCount();

        controller.exitEditMode(true);

        assertEquals("退出确认只落一次盘", before + 1, prefs.getCommitCount());
        assertEquals("tire:1:3,vehicle:0:3,widget:0:3,embed:0:3", prefs.getString(KEY_VEHICLE, null));
        assertNull("确认车辆模式不得写壁纸模式的键", prefs.getString(KEY_WALLPAPER, null));
    }

    @Test
    public void setModeIsRefusedWhileEditing() {
        controller.enterEditMode();
        controller.setMode(IDesignerController.MODE_VEHICLE);

        assertEquals("编辑态不切模式，回滚快照不串模式", IDesignerController.MODE_WALLPAPER,
                controller.currentMode());
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined", idsOf(controller.tiles()));
    }

    @Test
    public void editingSnapshotRecordsTheModeItWasTakenFrom() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.enterEditMode();
        controller.moveTile(0, 1);
        controller.exitEditMode(false);

        // 回滚后仍停在车辆模式，可以接着编辑同一份清单
        assertEquals(IDesignerController.MODE_VEHICLE, controller.currentMode());
        controller.enterEditMode();
        controller.toggleVisible(0);
        controller.exitEditMode(true);
        assertEquals("0100", flagsOf(controller.tiles(IDesignerController.MODE_VEHICLE)));
    }

    @Test
    public void gateMissingStillReadsVehicleFactory() {
        DesignerController blocked = new DesignerController(storage, null);
        blocked.setMode(IDesignerController.MODE_VEHICLE);
        blocked.toggleVisible(0);

        assertEquals("能力门不可用时读接口仍返回出厂清单", "tire,vehicle,widget,embed",
                idsOf(blocked.tiles()));
        assertEquals("1100", flagsOf(blocked.tiles()));
        assertEquals("写接口一律不落盘", 0, prefs.getCommitCount());
    }

    @Test
    public void storagelessControllerKeepsBothModesInMemory() {
        DesignerController memoryOnly = new DesignerController(null, CapabilityGate.forTest(19));

        memoryOnly.setMode(IDesignerController.MODE_VEHICLE);
        memoryOnly.moveTile(0, 1);

        assertEquals("vehicle,tire,widget,embed", idsOf(memoryOnly.tiles()));
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(memoryOnly.tiles(IDesignerController.MODE_WALLPAPER)));
    }

    /** 只记事实的回调桩：验证切模式与改清单的回灌时序。 */
    private static final class RecordingListener implements IDesignerController.Listener {

        private List<TileConfig> lastTiles;

        @Override
        public void onEnterEditMode() {
        }

        @Override
        public void onExitEditMode(boolean saved) {
        }

        @Override
        public void onTileChanged(List<TileConfig> tiles) {
            lastTiles = tiles;
            changes++;
        }

        /** 收到几次 onTileChanged。 */
        private int changes;
    }


    @Test
    public void selectingAnotherTileNotifiesListeners() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.enterEditMode();
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        listener.changes = 0;              // 进入编辑态自己会发一次，不计入本次

        controller.selectTile(1);

        assertEquals("选到第二张卡，覆盖层必须收到通知才会重画高亮框", 1, listener.changes);
        assertEquals(1, controller.selectedIndex());
    }

    @Test
    public void selectingTheSameTileAgainDoesNotNotify() {
        controller.setMode(IDesignerController.MODE_VEHICLE);
        controller.enterEditMode();
        RecordingListener listener = new RecordingListener();
        controller.addListener(listener);
        listener.changes = 0;              // 进入编辑态自己会发一次，不计入本次

        controller.selectTile(0);

        assertEquals("选中态没变就不重画，避免手指按在已选中卡上白刷一帧", 0, listener.changes);
    }
}
