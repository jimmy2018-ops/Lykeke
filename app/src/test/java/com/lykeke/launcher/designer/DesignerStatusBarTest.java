package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * 设计器状态条内容模型（{@link DesignerStatusBar} / {@link DesignerStatus}）单测，
 *
 * <p><b>三段各要钉住什么</b>：
 * <ul>
 *   <li>模式名随控制器当前模式走，切模式后立刻变；</li>
 *   <li>选中项带「第几块 / 共几块」——方向键连按时用户靠这行数字知道还剩多远；</li>
 *   <li>保存结果三档各不相同，失败必须带原因、必须走警示色，放弃不算失败。</li>
 * </ul>
 *
 * <p>控制器用真实 {@link DesignerController} + 内存存储，不造假对象：
 * 状态条读的就是控制器真实返回的清单与选中下标。
 */
public class DesignerStatusBarTest {

    private DesignerController controller;

    @Before
    public void setUp() {
        controller = new DesignerController(
                new StorageRepository(new InMemorySharedPreferences()),
                CapabilityGate.forTest(19));
    }

    /** 假翻译口：key → 中文名，与界面层同一份映射口径。 */
    private static final DesignerStatusBar.LabelSource LABELS =
            new DesignerStatusBar.LabelSource() {
                @Override
                public String labelOf(String labelKey, String tileId) {
                    return "tile_tire".equals(labelKey) ? "胎压磁贴"
                            : "tile_music".equals(labelKey) ? "播放磁贴" : "磁贴-" + tileId;
                }
            };

    // ---------------- 1. 模式名 ----------------

    @Test
    public void modeNameFollowsControllerAndNeverGuesses() {
        assertEquals(DesignerStatusBar.MODE_NAME_WALLPAPER,
                DesignerStatusBar.modeName(IDesignerController.MODE_WALLPAPER));
        assertEquals(DesignerStatusBar.MODE_NAME_VEHICLE,
                DesignerStatusBar.modeName(IDesignerController.MODE_VEHICLE));
        assertEquals(DesignerStatusBar.MODE_NAME_MAP,
                DesignerStatusBar.modeName(IDesignerController.MODE_MAP));
        // 越界值如实写「未知模式」，不猜一个
        assertEquals("未知模式", DesignerStatusBar.modeName(99));

        controller.enterEditMode();
        assertTrue(DesignerStatusBar.of(controller, LABELS, null)
                .modeText().startsWith(DesignerStatusBar.MODE_NAME_WALLPAPER));
        controller.exitEditMode(false);
        controller.setMode(IDesignerController.MODE_VEHICLE);
        assertTrue(DesignerStatusBar.of(controller, LABELS, null)
                .modeText().startsWith(DesignerStatusBar.MODE_NAME_VEHICLE));
    }

    // ---------------- 2. 选中项 ----------------

    @Test
    public void selectionTextShowsNameAndPosition() {
        controller.enterEditMode();
        List<TileConfig> tiles = controller.tiles();
        // 出厂顺序：music, weather, tire, ...（见 DesignerTileCatalog.WALLPAPER）
        assertEquals("播放磁贴", LABELS.labelOf(tiles.get(0).label(), tiles.get(0).id()));
        assertEquals("胎压磁贴", LABELS.labelOf(tiles.get(2).label(), tiles.get(2).id()));
        assertEquals("播放磁贴 · 第 1 块 / 共 " + tiles.size() + " 块",
                DesignerStatusBar.selectionText(tiles, 0, LABELS));
        // 方向键往下：读数跟着走（这就是「方向键可达」在数据层面的断言）
        controller.selectTile(2);
        assertEquals("胎压磁贴 · 第 3 块 / 共 " + tiles.size() + " 块",
                DesignerStatusBar.selectionText(controller.tiles(),
                        controller.selectedIndex(), LABELS));
    }

    @Test
    public void selectionTextHandlesNoSelectionAndMissingLabels() {
        List<TileConfig> tiles = controller.tiles();
        assertEquals(DesignerStatusBar.NO_SELECTION,
                DesignerStatusBar.selectionText(tiles, -1, LABELS));
        assertEquals(DesignerStatusBar.NO_SELECTION,
                DesignerStatusBar.selectionText(tiles, tiles.size(), LABELS));
        assertEquals(DesignerStatusBar.NO_SELECTION,
                DesignerStatusBar.selectionText(null, 0, LABELS));
        // 没有翻译口时退化为 token 原文，不吞掉信息、不抛
        assertTrue(DesignerStatusBar.selectionText(tiles, 0, null).startsWith(tiles.get(0).id()));
    }

    // ---------------- 3. 保存结果 ----------------

    @Test
    public void saveTextDistinguishesThreeOutcomes() {
        assertEquals(DesignerStatusBar.NOT_SAVED_YET, DesignerStatusBar.saveText(null));
        assertEquals(DesignerStatus.TEXT_SAVED, DesignerStatusBar.saveText(DesignerStatus.saved()));
        assertEquals("已放弃本次修改", DesignerStatusBar.saveText(DesignerStatus.cancelled()));
        String failed = DesignerStatusBar.saveText(DesignerStatus.writeFailed("闪存只读"));
        assertTrue("失败必须带原因", failed.contains("闪存只读"));
        assertTrue("失败必须以「保存失败」开头", failed.startsWith("保存失败"));
    }

    @Test
    public void failedSaveUsesAlertRoleAndOthersDoNot() {
        assertEquals(DesignerPalette.Role.ALERT, DesignerStatusBar.saveRole(
                DesignerStatus.writeFailed("闪存只读")));
        assertEquals(DesignerPalette.Role.ALERT, DesignerStatusBar.saveRole(
                DesignerStatus.readBackMismatch("回读不一致")));
        assertEquals(DesignerPalette.Role.MUTED, DesignerStatusBar.saveRole(
                DesignerStatus.saved()));
        assertEquals(DesignerPalette.Role.MUTED, DesignerStatusBar.saveRole(
                DesignerStatus.cancelled()));
        assertEquals(DesignerPalette.Role.MUTED, DesignerStatusBar.saveRole(null));
    }

    @Test
    public void statusFlagsAreConsistent() {
        assertTrue(DesignerStatus.saved().isSaved());
        assertFalse(DesignerStatus.saved().failed());
        assertFalse("用户放弃不是失败", DesignerStatus.cancelled().failed());
        assertFalse(DesignerStatus.cancelled().isSaved());
        assertTrue(DesignerStatus.writeFailed("x").failed());
        assertTrue(DesignerStatus.readBackMismatch("x").failed());
        // 空白原因要兜一句通用说明，不能留半句「保存失败：」
        assertTrue(DesignerStatus.writeFailed("").text().contains("写入未成功"));
        assertTrue(DesignerStatus.writeFailed(null).text().contains("写入未成功"));
    }

    // ---------------- 4. 快照整体 ----------------

    @Test
    public void snapshotJoinsThreePartsAndHandlesMissingController() {
        controller.enterEditMode();
        DesignerStatusBar.Snapshot snapshot = DesignerStatusBar.of(
                controller, LABELS, DesignerStatus.saved());
        assertTrue(snapshot.modeText().endsWith("模式"));
        assertTrue(snapshot.selectionText().contains("第 1 块"));
        assertEquals(DesignerStatus.TEXT_SAVED, snapshot.saveText());
        assertTrue(snapshot.line().contains("｜"));

        // 控制器缺失：三段都给出「不可用 / 未选中 / 未保存」，不抛异常
        DesignerStatusBar.Snapshot none = DesignerStatusBar.of(null, LABELS, null);
        assertEquals(DesignerStatusBar.UNAVAILABLE, none.modeText());
        assertEquals(DesignerStatusBar.NO_SELECTION, none.selectionText());
        assertEquals(DesignerStatusBar.NOT_SAVED_YET, none.saveText());
    }
}
