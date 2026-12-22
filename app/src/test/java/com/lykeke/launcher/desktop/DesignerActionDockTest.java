package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.designer.DesignerController;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 *
 * <p><b>为什么值得单测</b>：用户实报「小部件没办法删除」「小部件没办法调大小」。
 * 本轮把这两件事做成屏幕上可见的按钮，按钮背后落到 {@link IDesignerController} 的
 * 既有写原语。这里要钉住的不是按钮画在哪，而是<b>按下去真的改了配置、退出时真的落盘、
 * 重启后真的还在</b>——三条缺一条，用户看到的仍是「点了没反应」。
 *
 * <p>全程走内存版 {@link StorageRepository}，不碰真实 SharedPreferences。
 */
public class DesignerActionDockTest {

    private DesignerController controller;
    private StorageRepository storage;

    @Before
    public void setUp() {
        storage = new StorageRepository(new InMemorySharedPreferences());
        controller = new DesignerController(storage, CapabilityGate.forTest(19));
        controller.setMode(IDesignerController.MODE_WALLPAPER);
    }

    /** 「移除」= 把选中的卡置为未启用：卡还在清单里，但桌面上不再显示。 */
    @Test
    public void removeMarksTileHiddenButKeepsItInCatalog() {
        controller.enterEditMode();
        int index = indexOf(IDesignerController.TILE_WEATHER);
        assertTrue("前提：天气卡出厂是显示的", controller.tiles().get(index).visible());

        controller.toggleVisible(index);

        assertFalse("移除后不再显示", controller.tiles().get(index).visible());
        assertEquals("卡仍留在清单里（添加时能拿回来）",
                IDesignerController.TILE_WEATHER, controller.tiles().get(index).id());
    }

    /** 「添加」把一张出厂隐藏的卡打开——用户实报要加的是天气 / 电量 / 里程这一档。 */
    @Test
    public void addTurnsAHiddenTileBackOn() {
        controller.enterEditMode();
        int index = indexOf(IDesignerController.TILE_MILEAGE);
        assertFalse("前提：里程卡出厂隐藏", controller.tiles().get(index).visible());

        controller.toggleVisible(index);

        assertTrue("添加后显示", controller.tiles().get(index).visible());
    }

    /**
     * 调大格数后退出编辑并重新读盘：尺寸还是调过的那一档。
     *
     * <p>这条覆盖验收里「能把卡片从 1 格拉到 2 格，重启后还是 2 格」的<b>落盘部分</b>
     * （重启的视图重建由 {@code VehicleModeView} 按配置排布负责）。
     */
    @Test
    public void resizedSpanSurvivesSaveAndReload() {
        controller.enterEditMode();
        int index = indexOf(IDesignerController.TILE_WEATHER);
        int before = controller.tiles().get(index).spanOf();

        // 天气卡可能已经在上限（6 格），此时再调大仍是 6——所以自适应方向：
        // 没到上限就调大一格，已到上限就调小一格，两种都能验证「改了并落了盘」。
        int max = IDesignerController.GRID_CELLS;
        int target = before < max ? before + 1 : before - 1;
        assertTrue("前提：目标格数与起点不同", target != before);

        controller.setSpan(index, target);
        assertEquals("编辑态里格数已变更", target, controller.tiles().get(index).spanOf());

        controller.exitEditMode(true);      // 保存

        DesignerController reloaded = new DesignerController(storage, CapabilityGate.forTest(19));
        int after = indexOf(reloaded, IDesignerController.TILE_WEATHER);
        assertEquals("重新读盘后格数保持", target, reloaded.tiles().get(after).spanOf());
    }

    /** 放弃编辑（返回键语义）时，移除与调大小一并回滚——两条改动在同一份工作副本上。 */
    @Test
    public void rollbackRevertsRemoveAndResize() {
        int index = indexOf(IDesignerController.TILE_TIRE);
        boolean visibleBefore = controller.tiles().get(index).visible();
        int spanBefore = controller.tiles().get(index).spanOf();

        controller.enterEditMode();
        controller.toggleVisible(index);                                  // 移除
        controller.setSpan(index, Math.min(spanBefore + 1, IDesignerController.GRID_CELLS));
        controller.exitEditMode(false);                                   // 放弃

        assertEquals("显隐回滚", visibleBefore, controller.tiles().get(index).visible());
        assertEquals("格数回滚", spanBefore, controller.tiles().get(index).spanOf());
    }

    /** 下标越界的增删 / 调大小都不抛异常、不改清单（屏幕按钮绝不会把界面点崩）。 */
    @Test
    public void outOfRangeIndexIsIgnored() {
        controller.enterEditMode();
        List<TileConfig> before = controller.tiles();
        controller.toggleVisible(999);
        controller.setSpan(999, 3);
        assertEquals("清单一字未改", before, controller.tiles());
    }

    // ---------------- 辅助 ----------------

    private int indexOf(String token) {
        return indexOf(controller, token);
    }

    private static int indexOf(IDesignerController controller, String token) {
        List<TileConfig> tiles = controller.tiles();
        for (int i = 0; i < tiles.size(); i++) {
            if (token.equals(tiles.get(i).id())) {
                return i;
            }
        }
        throw new AssertionError("注册表里没有 " + token);
    }
}
