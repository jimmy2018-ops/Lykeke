package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 设计器编辑态状态机单测。
 *
 * <p>覆盖：进入 / 退出编辑态、重复进入不覆盖回滚点、选中下标边界钳制、
 * 回滚快照与工作副本互不影响、空清单的兜底。纯状态类，不需要存储与能力门。
 */
public class DesignerModeTest {

    private DesignerMode mode;
    private List<TileConfig> current;

    @Before
    public void setUp() {
        mode = new DesignerMode();
        current = new ArrayList<TileConfig>();
        current.add(new TileConfig(IDesignerController.TILE_MUSIC, "tile_music", true, 0));
        current.add(new TileConfig(IDesignerController.TILE_WEATHER, "tile_weather", true, 1));
        current.add(new TileConfig(IDesignerController.TILE_TIRE, "tile_tire", false, 2));
    }

    // ---------------- 1. 进入 / 退出 ----------------

    @Test
    public void startsOutsideEditModeWithoutSelection() {
        assertFalse(mode.isEditing());
        assertEquals(-1, mode.selectedIndex());
    }

    @Test
    public void enterSetsEditingAndSelectsFirstTile() {
        assertTrue(mode.enter(current));

        assertTrue(mode.isEditing());
        assertEquals(0, mode.selectedIndex());
    }

    @Test
    public void enterOnEmptyListSelectsNothing() {
        assertTrue(mode.enter(new ArrayList<TileConfig>()));

        assertTrue(mode.isEditing());
        assertEquals(-1, mode.selectedIndex());
    }

    @Test
    public void enterWithNullListIsTreatedAsEmpty() {
        assertTrue(mode.enter(null));

        assertTrue(mode.isEditing());
        assertEquals(-1, mode.selectedIndex());
        assertNull(mode.leave(true));
    }

    @Test
    public void enterTwiceKeepsTheFirstRollbackPoint() {
        mode.enter(current);
        mode.leave(false);

        // 第二次进入必须重新拍快照，回滚到的是这一次进入前的清单
        List<TileConfig> changed = new ArrayList<TileConfig>(current);
        changed.remove(0);
        assertTrue(mode.enter(changed));
        assertFalse(mode.enter(changed));
        assertEquals(0, mode.selectedIndex());
    }

    @Test
    public void leaveWithSaveKeepsEditsAndReturnsNoRollback() {
        mode.enter(current);

        assertNull(mode.leave(true));
        assertFalse(mode.isEditing());
        assertEquals(-1, mode.selectedIndex());
    }

    @Test
    public void leaveWithoutSaveReturnsRollbackSnapshot() {
        mode.enter(current);

        List<TileConfig> rollback = mode.leave(false);

        assertNotNull(rollback);
        assertEquals(3, rollback.size());
        assertEquals(IDesignerController.TILE_MUSIC, rollback.get(0).id());
        assertFalse(mode.isEditing());
    }

    @Test
    public void leaveWhenNotEditingReturnsNull() {
        assertNull(mode.leave(true));
        assertNull(mode.leave(false));
    }

    // ---------------- 2. 回滚快照独立性 ----------------

    @Test
    public void snapshotIsNotAffectedByLaterChangesToSourceList() {
        mode.enter(current);
        current.clear();
        current.add(new TileConfig("other", "other", true, 0));

        List<TileConfig> rollback = mode.leave(false);

        assertNotNull(rollback);
        assertEquals("快照必须是独立副本", 3, rollback.size());
        assertEquals(IDesignerController.TILE_WEATHER, rollback.get(1).id());
    }

    @Test
    public void snapshotIsDroppedAfterLeave() {
        mode.enter(current);
        assertNotNull(mode.leave(false));

        // 退出后快照作废，再次进入用的是新清单
        assertTrue(mode.enter(new ArrayList<TileConfig>()));
        assertTrue(mode.leave(false).isEmpty());
    }

    // ---------------- 3. 选中下标 ----------------

    @Test
    public void selectIgnoresOutOfRangeAndNegativeIndex() {
        mode.enter(current);

        assertFalse(mode.select(-1, 3));
        assertEquals(0, mode.selectedIndex());
        assertFalse(mode.select(3, 3));
        assertEquals(0, mode.selectedIndex());
        assertTrue(mode.select(2, 3));
        assertEquals(2, mode.selectedIndex());
    }

    @Test
    public void selectOutsideEditModeDoesNothing() {
        assertFalse(mode.select(1, 3));
        assertEquals(-1, mode.selectedIndex());
    }

    @Test
    public void stepMovesSelectionAndStopsAtEdges() {
        mode.enter(current);

        assertEquals(1, mode.step(1, 3));
        assertEquals(2, mode.step(1, 3));
        assertEquals("到尾部原地不动", 2, mode.step(1, 3));
        assertEquals(1, mode.step(-1, 3));
        assertEquals(0, mode.step(-1, 3));
        assertEquals("到头部原地不动", 0, mode.step(-1, 3));
    }

    @Test
    public void stepOnEmptyListKeepsNoSelection() {
        mode.enter(new ArrayList<TileConfig>());

        assertEquals(-1, mode.step(1, 0));
        assertEquals(-1, mode.step(-1, 0));
    }

    @Test
    public void stepOutsideEditModeKeepsNoSelection() {
        assertEquals(-1, mode.step(1, 3));
    }

    // ---------------- 4. 按模式分快照 ----------------

    @Test
    public void enterRecordsTheModeItWasTakenFrom() {
        mode.enter(current, IDesignerController.MODE_VEHICLE);

        assertEquals("快照要记住自己属于哪个模式", IDesignerController.MODE_VEHICLE, mode.mode());
    }

    @Test
    public void enterWithoutModeDefaultsToWallpaper() {
        mode.enter(current);

        assertEquals(IDesignerController.MODE_WALLPAPER, mode.mode());
    }

    @Test
    public void repeatedEnterKeepsTheFirstMode() {
        mode.enter(current, IDesignerController.MODE_VEHICLE);
        assertFalse("编辑态重复进入不得覆盖快照", mode.enter(current, IDesignerController.MODE_WALLPAPER));

        assertEquals("回滚点连同模式一起保持第一次进入时的值",
                IDesignerController.MODE_VEHICLE, mode.mode());
    }

    @Test
    public void leaveKeepsModeReadableForTheController() {
        mode.enter(current, IDesignerController.MODE_VEHICLE);
        mode.leave(false);

        // 退出后控制器还要拿这个模式号决定把快照还回哪个清单
        assertEquals(IDesignerController.MODE_VEHICLE, mode.mode());
    }
}
