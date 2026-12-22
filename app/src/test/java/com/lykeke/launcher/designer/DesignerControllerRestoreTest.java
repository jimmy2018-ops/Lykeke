package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面设计器控制器单测（恢复与接线面）。
 *
 * <p>覆盖：落盘恢复（含旧串向后兼容与坏配置整体回落出厂）、能力门缺失时只读不写、
 * 回调时序与重复注册。全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。</p>
 *
 * <p>编辑行为面在同类 {@link DesignerControllerTest}；尺寸档专项在
 * {@link DesignerControllerSizeTest}，多模式隔离在 {@link DesignerControllerMultiModeTest}。</p>
 */
public class DesignerControllerRestoreTest {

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

    /** 直接往内存存储里塞一份落盘串，用于构造恢复场景。 */
    private void seed(String raw) {
        prefs.edit().putString(KEY, raw).commit();
    }

    // ---------------- 1. 落盘恢复 ----------------

    @Test
    public void restoreAppliesPersistedOrderAndVisibility() {
        seed("tire:0,music:1,weather:0");
        DesignerController restored = new DesignerController(storage, CapabilityGate.forTest(19));

        // 旧串没有 size 段：三块大卡按 SIZE_LARGE 解析，缺的迷你时钟按出厂补到末尾
        assertEquals("tire,music,weather,clock,mileage,energy,widget,combined",
                idsOf(restored.tiles()));
        assertEquals("01000000", flagsOf(restored.tiles()));
        assertEquals("33311133", DesignerControllerTest.sizesOf(restored.tiles()));
        for (int i = 0; i < restored.tiles().size(); i++) {
            assertEquals(i, restored.tiles().get(i).order());
        }
    }

    @Test
    public void restoreFallsBackOnBrokenConfigs() {
        String[] broken = {
                "",                                    // 空串
                "music:1:3,weather:1:3,tire:1:3,clock:0:1,extra:1:1",  // 多出一项
                "music:1:3,weather:1:3,unknown:1:3",   // 未知 token
                "music:1:3,weather:1:3,music:1:3",     // 重复磁贴
                "music:2:3,weather:1:3,tire:1:3",      // 显隐位非法
                "music:1:3,weather:1:3,tire:1:9",      // 尺寸档非法
                "music:1:x,weather:1:3,tire:1:3",      // 尺寸段非数字
                "music,weather,tire",                  // 缺显隐位
                "music:1:1:1,weather:1:3,tire:1:3",    // 键值段数不对
        };
        for (String raw : broken) {
            seed(raw);
            DesignerController restored = new DesignerController(storage, CapabilityGate.forTest(19));
            assertEquals("坏配置必须整体回落出厂: " + raw,
                    "music,weather,tire,clock,mileage,energy,widget,combined",
                    idsOf(restored.tiles()));
            assertEquals("坏配置必须整体回落出厂: " + raw, "11100000", flagsOf(restored.tiles()));
            assertEquals("坏配置必须整体回落出厂: " + raw, "33311133",
                    DesignerControllerTest.sizesOf(restored.tiles()));
        }
    }

    @Test
    public void restoreHandlesMissingStorage() {
        DesignerController memoryOnly = new DesignerController(null, CapabilityGate.forTest(19));
        assertEquals("music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(memoryOnly.tiles()));

        memoryOnly.toggleVisible(0);
        assertEquals("01100000", flagsOf(memoryOnly.tiles()));
    }

    // ---------------- 2. 能力门拦截 ----------------

    @Test
    public void gateMissingBlocksWritesButKeepsReadableDefaults() {
        DesignerController blocked = new DesignerController(storage, null);

        blocked.moveTile(0, 2);
        blocked.toggleVisible(1);
        blocked.enterEditMode();

        assertEquals("能力门不可用时读接口仍返回出厂清单",
                "music,weather,tire,clock,mileage,energy,widget,combined",
                idsOf(blocked.tiles()));
        assertEquals("11100000", flagsOf(blocked.tiles()));
        assertFalse(blocked.isEditMode());
        assertEquals("能力门不可用时写接口一律不落盘", 0, prefs.getCommitCount());
        assertNull(prefs.getString(KEY, null));
    }

    // ---------------- 3. 回调时序 ----------------

    @Test
    public void listenerReceivesCurrentTilesOnRegister() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);

        assertNotNull("注册即回灌一次当前清单", l.lastTiles);
        assertEquals(8, l.lastTiles.size());
        assertEquals(0, l.enters);
    }

    @Test
    public void listenerGetsEnterExitAndChangeEvents() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);

        controller.enterEditMode();
        assertEquals(1, l.enters);

        controller.moveTile(0, 1);
        assertEquals("weather,music,tire,clock,mileage,energy,widget,combined", idsOf(l.lastTiles));

        controller.exitEditMode(true);
        assertEquals(1, l.exits);
        assertTrue(l.lastSaved);

        controller.exitEditMode(true);      // 非编辑态重复退出不再回调
        assertEquals(1, l.exits);
    }

    @Test
    public void removedListenerStopsReceivingEvents() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);
        controller.removeListener(l);
        int changes = l.changes;

        controller.moveTile(0, 1);
        controller.toggleVisible(0);

        assertEquals(changes, l.changes);
    }

    @Test
    public void addSameListenerTwiceRegistersOnce() {
        RecordingListener l = new RecordingListener();
        controller.addListener(l);
        controller.addListener(l);
        int changes = l.changes;

        controller.moveTile(0, 1);

        assertEquals("重复注册不得回调两次", changes + 1, l.changes);
    }

    // ---------------- 工具 ----------------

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

    /** 只记事实的回调桩：不重排、不落盘，验证控制器回调时序。 */
    private static final class RecordingListener implements IDesignerController.Listener {

        private int enters;
        private int exits;
        private int changes;
        private boolean lastSaved;
        private List<TileConfig> lastTiles;

        @Override
        public void onEnterEditMode() {
            enters++;
        }

        @Override
        public void onExitEditMode(boolean saved) {
            exits++;
            lastSaved = saved;
        }

        @Override
        public void onTileChanged(List<TileConfig> tiles) {
            changes++;
            lastTiles = new ArrayList<TileConfig>(tiles);
        }
    }
}
