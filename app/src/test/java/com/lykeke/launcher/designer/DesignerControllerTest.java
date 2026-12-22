package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * 桌面设计器控制器单测（编辑行为面）。
 *
 * <p>覆盖：出厂清单、读接口边界、非编辑态立即落盘、编辑态攒到退出统一落盘、
 * 取消编辑整体回滚（顺序与显隐一起还回去）。全部跑在 JVM 上，
 * 用 {@link InMemorySharedPreferences} 顶替真实闪存。</p>
 *
 * <p>落盘恢复、能力门拦截与回调时序在同类 {@link DesignerControllerRestoreTest}。</p>
 */
public class DesignerControllerTest {

    /** 壁纸模式的落盘键；本类默认编辑壁纸模式。 */
    private static final String KEY = DesignerController.KEY_TILES_PREFIX
            + IDesignerController.MODE_WALLPAPER;

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DesignerController controller;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        controller = new DesignerController(storage, CapabilityGate.forTest(19));
    }

    /** 当前清单的 token 顺序，断言用（顺序即桌面显示顺序）。 */
    private String order() {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : controller.tiles()) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(tile.id());
        }
        return sb.toString();
    }

    /** 当前清单的显隐位，断言用。 */
    private String flags() {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : controller.tiles()) {
            sb.append(tile.visible() ? '1' : '0');
        }
        return sb.toString();
    }

    /** 当前清单的尺寸档，断言用。 */
    private String sizes() {
        return sizesOf(controller.tiles());
    }

    // ---------------- 1. 出厂清单 ----------------

    @Test
    public void defaultTilesAreThreeLargeCardsPlusHiddenClock() {
        // 首位是上排大卡位：出厂把播放磁贴放这里，底排左到右是天气 / 胎压，
        // 迷你时钟是小磁贴且出厂隐藏（顶部大字时钟已经显示同一时间，§9.4 第 3 条）
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined", order());
        assertEquals("11100000", flags());
        assertEquals("三块大卡 + 三块小卡 + 两块出厂隐藏大卡", "33311133", sizes());
        assertEquals(8, controller.tiles().size());
    }

    @Test
    public void defaultOrderIndexesMatchListPosition() {
        List<TileConfig> tiles = controller.tiles();
        for (int i = 0; i < tiles.size(); i++) {
            assertEquals(i, tiles.get(i).order());
        }
    }

    @Test
    public void defaultTilesAreAllKnownAndDistinct() {
        List<TileConfig> tiles = controller.tiles();
        for (int i = 0; i < tiles.size(); i++) {
            assertTrue("出厂磁贴必须已知: " + tiles.get(i).id(),
                    isKnown(tiles.get(i).id()));
            for (int j = 0; j < i; j++) {
                assertFalse("出厂磁贴不得重复", tiles.get(i).id().equals(tiles.get(j).id()));
            }
            assertFalse("出厂 label 必须是非空检索 key", tiles.get(i).label().isEmpty());
        }
    }

    @Test
    public void readOnlyStartupDoesNotTouchFlash() {
        // 只读启动不写盘，避免每次冷启动都白写一次闪存
        assertEquals(0, prefs.getCommitCount());
        assertNull(prefs.getString(KEY, null));
    }

    // ---------------- 2. 读接口边界 ----------------

    @Test
    public void tilesSnapshotCannotBeModifiedFromOutside() {
        List<TileConfig> snapshot = controller.tiles();
        try {
            snapshot.add(new TileConfig("x", "x", true, 9));
            fail("快照必须是不可修改的");
        } catch (UnsupportedOperationException expected) {
            // 期望：调用方只能看，不能改
        }
        assertEquals(8, controller.tiles().size());
    }

    @Test
    public void selectedIndexIsMinusOneBeforeEditing() {
        assertEquals(-1, controller.selectedIndex());
        assertFalse(controller.isEditMode());
    }

    @Test
    public void selectIgnoresOutOfRangeIndex() {
        controller.enterEditMode();
        controller.selectTile(-1);
        assertEquals(0, controller.selectedIndex());
        controller.selectTile(9);
        assertEquals(0, controller.selectedIndex());
        controller.selectTile(2);
        assertEquals(2, controller.selectedIndex());
    }

    @Test
    public void selectOutsideEditModeDoesNothing() {
        controller.selectTile(2);
        assertEquals(-1, controller.selectedIndex());
    }

    @Test
    public void moveIgnoresOutOfRangeAndSameIndex() {
        controller.moveTile(-1, 2);
        controller.moveTile(0, 9);
        controller.moveTile(1, 1);
        controller.moveTile(Integer.MIN_VALUE, Integer.MAX_VALUE);
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined", order());
    }

    @Test
    public void toggleIgnoresOutOfRangeIndex() {
        controller.toggleVisible(-1);
        controller.toggleVisible(9);
        assertEquals("11100000", flags());
    }

    /**
     *
     * <p>这条走的就是覆盖层确认键的那条路：{@code toggleSelected()} 取
     * {@code selectedIndex()} → {@link DesignerController#toggleVisible(int)}。
     * 出厂隐藏不是「藏起来不给」，而是「默认不占用户的屏」——本条把后半句钉死。
     */
    @Test
    public void hiddenCombinedCardCanBeTurnedOnThroughToggleVisible() {
        int index = -1;
        List<TileConfig> tiles = controller.tiles();
        for (int i = 0; i < tiles.size(); i++) {
            if (IDesignerController.TILE_COMBINED.equals(tiles.get(i).id())) {
                index = i;
            }
        }
        assertTrue("组合卡必须真的在清单里（不是没登记）", index >= 0);
        assertFalse("出厂隐藏", controller.tiles().get(index).visible());

        controller.enterEditMode();
        controller.toggleVisible(index);          // 覆盖层确认键的落点
        assertTrue("编辑态里能打开", controller.tiles().get(index).visible());

        controller.exitEditMode(true);
        DesignerController restarted = new DesignerController(storage, CapabilityGate.forTest(19));
        assertTrue("打开之后杀掉进程重开还是打开的",
                restarted.tiles().get(index).visible());
    }

    // ---------------- 3. 非编辑态：改一次落一次 ----------------

    @Test
    public void moveOutsideEditModeCommitsImmediately() {
        int before = prefs.getCommitCount();
        controller.moveTile(0, 2);

        assertTrue("非编辑态的换位必须立即落盘", prefs.getCommitCount() > before);
        assertEquals("改一次只写一次盘", before + 1, prefs.getCommitCount());
        assertEquals("weather:1:3,tire:1:3,music:1:3,clock:0:1,mileage:0:1,energy:0:1,widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
    }

    @Test
    public void moveForwardShiftsOthersLeft() {
        controller.moveTile(0, 1);
        assertEquals("weather,music,tire,clock,mileage,energy,widget,combined", order());
    }

    @Test
    public void moveBackwardShiftsOthersRight() {
        controller.moveTile(2, 0);
        assertEquals("tire,music,weather,clock,mileage,energy,widget,combined", order());
    }

    @Test
    public void toggleOutsideEditModeCommitsImmediately() {
        int before = prefs.getCommitCount();
        controller.toggleVisible(1);

        assertTrue("非编辑态的显隐切换必须立即落盘", prefs.getCommitCount() > before);
        assertEquals("10100000", flags());
        assertEquals("music:1:3,weather:0:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
    }

    @Test
    public void toggleBackRestoresFlag() {
        controller.toggleVisible(1);
        controller.toggleVisible(1);
        assertEquals("11100000", flags());
        assertEquals("music:1:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
    }

    // ---------------- 4. 编辑态：攒着、确认或回滚 ----------------

    @Test
    public void enterEditModeDoesNotPersistAndSelectsFirstTile() {
        int before = prefs.getCommitCount();
        controller.enterEditMode();

        assertTrue(controller.isEditMode());
        assertEquals(0, controller.selectedIndex());
        assertEquals("进入编辑态本身不写盘", before, prefs.getCommitCount());
        assertNull(prefs.getString(KEY, null));
    }

    @Test
    public void enterEditModeTwiceKeepsFirstRollbackPoint() {
        controller.enterEditMode();
        controller.moveTile(0, 2);
        controller.enterEditMode();          // 重复进入不得覆盖回滚点

        controller.exitEditMode(false);

        assertEquals("回滚点必须是第一次进入时的清单", "music,weather,tire,clock,mileage,energy,widget,combined", order());
    }

    @Test
    public void editsInsideEditModeAreNotPersistedUntilSave() {
        controller.enterEditMode();
        int before = prefs.getCommitCount();

        controller.moveTile(0, 1);
        controller.toggleVisible(2);
        controller.moveTile(1, 2);

        assertEquals("编辑态连续改动不得每次写盘", before, prefs.getCommitCount());
        assertNull(prefs.getString(KEY, null));
    }

    @Test
    public void exitEditModeWithSavePersistsOrderAndVisibility() {
        controller.enterEditMode();
        controller.moveTile(0, 2);
        controller.toggleVisible(1);
        int before = prefs.getCommitCount();

        controller.exitEditMode(true);

        assertFalse(controller.isEditMode());
        assertEquals(-1, controller.selectedIndex());
        assertTrue(prefs.getCommitCount() > before);
        assertEquals("退出确认只落一次盘，不逐条写", before + 1, prefs.getCommitCount());
        assertEquals("weather:1:3,tire:0:3,music:1:3,clock:0:1,mileage:0:1,energy:0:1,widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
        assertEquals("weather,tire,music,clock,mileage,energy,widget,combined", order());
    }

    @Test
    public void exitEditModeWithoutSaveRollsBackOrderAndVisibility() {
        controller.enterEditMode();
        controller.moveTile(0, 2);
        controller.toggleVisible(0);

        controller.exitEditMode(false);

        assertFalse(controller.isEditMode());
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined", order());
        assertEquals("取消编辑必须连显隐一起还原", "11100000", flags());
        assertNull("取消编辑不得落盘", prefs.getString(KEY, null));
    }

    @Test
    public void exitEditModeWithoutEnteringDoesNothing() {
        controller.exitEditMode(true);
        assertEquals(0, prefs.getCommitCount());
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined", order());
    }

    @Test
    public void rollbackKeepsTheClipTakenAtEnter() {
        controller.enterEditMode();
        controller.moveTile(0, 2);
        controller.toggleVisible(1);
        controller.exitEditMode(false);

        // 回滚后从还原态继续编辑，不得残留上一次的工作副本
        controller.enterEditMode();
        controller.toggleVisible(0);
        controller.exitEditMode(true);

        assertEquals("01100000", flags());
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined", order());
        assertEquals("music:0:3,weather:1:3,tire:1:3,clock:0:1,mileage:0:1,energy:0:1,widget:0:3,combined:0:3",
                prefs.getString(KEY, null));
    }

    @Test
    public void selectionFollowsMovedTile() {
        controller.enterEditMode();
        controller.selectTile(1);
        controller.moveTile(1, 2);

        assertEquals("选中态跟着被移动的磁贴走", 2, controller.selectedIndex());
        assertEquals("weather", controller.tiles().get(2).id());
    }

    @Test
    public void movingAnotherTileKeepsSelection() {
        controller.enterEditMode();
        controller.selectTile(0);
        controller.moveTile(2, 0);

        assertEquals(0, controller.selectedIndex());
        assertEquals("tire", controller.tiles().get(0).id());
    }

    // ---------------- 工具 ----------------

    private static boolean isKnown(String id) {
        return IDesignerController.TILE_MUSIC.equals(id)
                || IDesignerController.TILE_WEATHER.equals(id)
                || IDesignerController.TILE_TIRE.equals(id)
                || IDesignerController.TILE_CLOCK.equals(id)
                || IDesignerController.TILE_MILEAGE.equals(id)
                || IDesignerController.TILE_ENERGY.equals(id)
                || IDesignerController.TILE_WIDGET.equals(id)
                || IDesignerController.TILE_COMBINED.equals(id);
    }

    static String sizesOf(List<TileConfig> tiles) {
        StringBuilder sb = new StringBuilder();
        for (TileConfig tile : tiles) {
            sb.append(tile.size());
        }
        return sb.toString();
    }
}
