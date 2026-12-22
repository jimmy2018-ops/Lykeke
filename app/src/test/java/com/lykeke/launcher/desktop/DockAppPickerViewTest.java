package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 应用选择弹层的草稿逻辑单测（P1-1 起，P1-2 起覆盖注入上限）。
 *
 * <p>照 {@code DayNightSettingsPageTest} 的口径：不测 Android View 本身，
 * 只测 {@link DockAppPickerView.Draft}（纯 Java，零 android import）——
 * 候选合并、勾选 / 取消、上限拦截、已卸载槽位排最前。
 * 落盘链路由 {@code DockAppSlotsTest} / {@code DesktopShortcutsTest} 覆盖，本类不重复测。
 */
public class DockAppPickerViewTest {

    /** 底栏槽位上限的草稿（P1-1 原口径）。 */
    private static DockAppPickerView.Draft draft(List<AppItem> installed, List<AppItem> slots) {
        return new DockAppPickerView.Draft(installed, slots, IDockAppSlots.MAX_APP_SLOTS);
    }

    /** 桌面快捷方式上限的草稿（P1-2 注入点）。 */
    private static DockAppPickerView.Draft shortcutDraft(List<AppItem> installed,
                                                         List<AppItem> slots) {
        return new DockAppPickerView.Draft(installed, slots, IDesktopShortcuts.MAX_SHORTCUTS);
    }

    private static AppItem app(String pkg, String label) {
        return new AppItem(pkg, null, label);
    }

    private static List<AppItem> list(AppItem... apps) {
        return new ArrayList<AppItem>(Arrays.asList(apps));
    }

    private static List<String> packages(List<AppItem> items) {
        List<String> result = new ArrayList<String>();
        for (AppItem item : items) {
            result.add(item.getPackageName());
        }
        return result;
    }

    // ---------------- 1. 候选合并 ----------------

    @Test
    public void candidatesAreTheInstalledAppsWhenNoSlotsExist() {
        DockAppPickerView.Draft draft = draft(list(app("a", "A"), app("b", "B")), null);

        assertEquals(2, draft.size());
        assertEquals("a", draft.entryAt(0).packageName());
        assertEquals(0, draft.selectedCount());
    }

    @Test
    public void slotsArePreSelected() {
        DockAppPickerView.Draft draft = draft(
                list(app("a", "A"), app("b", "B"), app("c", "C")),
                list(app("c", "C"), app("a", "A")));

        assertTrue(draft.isSelected(0));
        assertFalse(draft.isSelected(1));
        assertTrue(draft.isSelected(2));
        assertEquals(2, draft.selectedCount());
    }

    @Test
    public void uninstalledSlotsComeFirstAndAreMarkedMissing() {
        DockAppPickerView.Draft draft = draft(
                list(app("a", "A")), list(app("gone", "已删应用"), app("a", "A")));

        assertEquals("已卸载的排最前，等用户取消", 2, draft.size());
        assertEquals("gone", draft.entryAt(0).packageName());
        assertFalse("已卸载的必须标出来", draft.entryAt(0).installed());
        assertEquals("已删应用", draft.entryAt(0).label());
        assertTrue(draft.entryAt(1).installed());
    }

    @Test
    public void uninstalledSlotStaysSelectedSoTheUserCanCancelIt() {
        DockAppPickerView.Draft draft = draft(list(app("a", "A")), list(app("gone", "已删应用")));

        assertTrue("未安装槽位默认仍是选中的，用户才看得见并取消", draft.isSelected(0));
        assertEquals(1, draft.selectedCount());
    }

    @Test
    public void duplicateInstalledEntriesCollapseToOneRow() {
        // 一个应用可能有多个可启动 Activity，列表里就会出现两条同包名记录
        DockAppPickerView.Draft draft = draft(
                list(app("a", "A"), app("a", "A 的第二个入口"), app("b", "B")), null);

        assertEquals(2, draft.size());
        assertEquals("a", draft.entryAt(0).packageName());
    }

    @Test
    public void blankAndNullEntriesAreDropped() {
        DockAppPickerView.Draft draft = draft(
                list(null, app("", "空"), app("  ", "空白"), app("keep", "保留")), null);

        assertEquals(1, draft.size());
        assertEquals("keep", draft.entryAt(0).packageName());
    }

    @Test
    public void nullInputsYieldAnEmptyDraft() {
        DockAppPickerView.Draft draft = draft(null, null);

        assertEquals(0, draft.size());
        assertEquals(0, draft.selectedCount());
        assertNull(draft.entryAt(0));
        assertTrue(draft.selectedItems().isEmpty());
    }

    @Test
    public void selectedItemsKeepTheSlotOrderNotTheListOrder() {
        // 槽位顺序是 c / a，候选列表顺序是 a / b / c
        DockAppPickerView.Draft draft = draft(
                list(app("a", "A"), app("b", "B"), app("c", "C")),
                list(app("c", "C"), app("a", "A")));

        assertEquals("显示顺序 = 用户挑的顺序", Arrays.asList("c", "a"),
                packages(draft.selectedItems()));
    }

    // ---------------- 2. 勾选 / 取消 ----------------

    @Test
    public void toggleAddsThenRemoves() {
        DockAppPickerView.Draft draft = draft(list(app("a", "A"), app("b", "B")), null);

        assertEquals(DockAppPickerView.Draft.RESULT_ADDED, draft.toggle(0));
        assertTrue(draft.isSelected(0));
        assertEquals(1, draft.selectedCount());

        assertEquals(DockAppPickerView.Draft.RESULT_REMOVED, draft.toggle(0));
        assertFalse(draft.isSelected(0));
        assertEquals(0, draft.selectedCount());
    }

    @Test
    public void toggledItemIsAppendedToTheEnd() {
        DockAppPickerView.Draft draft = draft(
                list(app("a", "A"), app("b", "B"), app("c", "C")),
                list(app("b", "B")));

        draft.toggle(2);            // 勾 c
        draft.toggle(0);            // 勾 a

        assertEquals("新勾的追加到末尾", Arrays.asList("b", "c", "a"),
                packages(draft.selectedItems()));
    }

    @Test
    public void toggleRejectsWhenFourAreAlreadySelected() {
        DockAppPickerView.Draft draft = draft(
                list(app("a", "A"), app("b", "B"), app("c", "C"), app("d", "D"), app("e", "E")),
                null);
        draft.toggle(0);
        draft.toggle(1);
        draft.toggle(2);
        draft.toggle(3);

        assertEquals(DockAppPickerView.Draft.RESULT_FULL, draft.toggle(4));
        assertEquals("上限就是 MAX_APP_SLOTS", IDockAppSlots.MAX_APP_SLOTS, draft.selectedCount());
        assertFalse(draft.isSelected(4));
    }

    @Test
    public void cancellingOneFreesASlotForAnother() {
        DockAppPickerView.Draft draft = draft(
                list(app("a", "A"), app("b", "B"), app("c", "C"), app("d", "D"), app("e", "E")),
                null);
        for (int i = 0; i < IDockAppSlots.MAX_APP_SLOTS; i++) {
            draft.toggle(i);
        }
        assertEquals(DockAppPickerView.Draft.RESULT_FULL, draft.toggle(4));

        draft.toggle(0);            // 取消 a

        assertEquals(DockAppPickerView.Draft.RESULT_ADDED, draft.toggle(4));
        assertEquals(IDockAppSlots.MAX_APP_SLOTS, draft.selectedCount());
    }

    @Test
    public void toggleIgnoresOutOfRangeIndexes() {
        DockAppPickerView.Draft draft = draft(list(app("a", "A")), null);

        assertEquals(DockAppPickerView.Draft.RESULT_INVALID, draft.toggle(-1));
        assertEquals(DockAppPickerView.Draft.RESULT_INVALID, draft.toggle(1));
        assertEquals(DockAppPickerView.Draft.RESULT_INVALID, draft.toggle(Integer.MAX_VALUE));
        assertEquals(0, draft.selectedCount());
    }

    @Test
    public void removingAnUninstalledSlotEmptiesTheSelection() {
        DockAppPickerView.Draft draft = draft(list(app("a", "A")), list(app("gone", "已删应用")));

        assertEquals(DockAppPickerView.Draft.RESULT_REMOVED, draft.toggle(0));

        assertEquals(0, draft.selectedCount());
        assertTrue(draft.selectedItems().isEmpty());
    }

    // ---------------- 3. 选中项内容 ----------------

    @Test
    public void selectedItemsCarryTheDisplayedLabel() {
        DockAppPickerView.Draft draft = draft(list(app("com.example.app", "示例应用")), null);
        draft.toggle(0);

        List<AppItem> items = draft.selectedItems();
        assertEquals(1, items.size());
        assertEquals("com.example.app", items.get(0).getPackageName());
        assertEquals("示例应用", items.get(0).getLabel());
    }

    @Test
    public void labelFallsBackToPackageNameWhenBlank() {
        DockAppPickerView.Draft draft = draft(list(app("com.example.app", "   ")), null);

        assertEquals("com.example.app", draft.entryAt(0).label());
    }

    @Test
    public void entryAtOutOfRangeReturnsNull() {
        DockAppPickerView.Draft draft = draft(list(app("a", "A")), null);

        assertNull(draft.entryAt(-1));
        assertNull(draft.entryAt(99));
        assertNotNull(draft.entryAt(0));
    }

    // ---------------- 4. 注入上限（P1-2：同一份弹层服务两条清单） ----------------

    @Test
    public void injectedLimitIsReportedBack() {
        assertEquals(IDockAppSlots.MAX_APP_SLOTS, draft(null, null).limit());
        assertEquals(IDesktopShortcuts.MAX_SHORTCUTS, shortcutDraft(null, null).limit());
    }

    @Test
    public void shortcutDraftAcceptsEightAndRejectsTheNinth() {
        List<AppItem> nine = new ArrayList<AppItem>();
        for (int i = 0; i < 9; i++) {
            nine.add(app("pkg" + i, "应用" + i));
        }
        DockAppPickerView.Draft draft = shortcutDraft(nine, null);

        for (int i = 0; i < IDesktopShortcuts.MAX_SHORTCUTS; i++) {
            assertEquals(DockAppPickerView.Draft.RESULT_ADDED, draft.toggle(i));
        }

        assertEquals("上限注入 8：第 9 个被拒", DockAppPickerView.Draft.RESULT_FULL,
                draft.toggle(8));
        assertEquals(IDesktopShortcuts.MAX_SHORTCUTS, draft.selectedCount());
    }

    @Test
    public void shortcutDraftPreSelectsAtMostTheInjectedLimit() {
        // 落盘串里被塞了 10 条（外部改盘 / 旧版本留下的），草稿只认前 8 条
        List<AppItem> ten = new ArrayList<AppItem>();
        for (int i = 0; i < 10; i++) {
            ten.add(app("pkg" + i, "应用" + i));
        }
        DockAppPickerView.Draft draft = shortcutDraft(ten, ten);

        assertEquals(IDesktopShortcuts.MAX_SHORTCUTS, draft.selectedCount());
    }

    @Test
    public void zeroLimitMakesEveryToggleFull() {
        DockAppPickerView.Draft draft = new DockAppPickerView.Draft(list(app("a", "A")), null, 0);

        assertEquals(DockAppPickerView.Draft.RESULT_FULL, draft.toggle(0));
        assertEquals(0, draft.selectedCount());
    }

    @Test
    public void negativeLimitIsClampedToZero() {
        DockAppPickerView.Draft draft = new DockAppPickerView.Draft(
                list(app("a", "A")), list(app("a", "A")), -3);

        assertEquals(0, draft.limit());
        assertEquals(0, draft.selectedCount());
    }

    @Test
    public void dockAndShortcutDraftsBehaveIdenticallyUpToTheirOwnLimit() {
        // 两条清单共用一份弹层逻辑：同样的输入，前 4 个勾选结果必须完全一致
        List<AppItem> installed = list(app("a", "A"), app("b", "B"), app("c", "C"),
                app("d", "D"), app("e", "E"));
        DockAppPickerView.Draft dock = draft(installed, null);
        DockAppPickerView.Draft shortcut = shortcutDraft(installed, null);

        for (int i = 0; i < IDockAppSlots.MAX_APP_SLOTS; i++) {
            assertEquals(dock.toggle(i), shortcut.toggle(i));
        }

        assertEquals(packages(dock.selectedItems()), packages(shortcut.selectedItems()));
        assertEquals("第 5 个：底栏已满，桌面还能放", DockAppPickerView.Draft.RESULT_FULL,
                dock.toggle(4));
        assertEquals(DockAppPickerView.Draft.RESULT_ADDED, shortcut.toggle(4));
    }
}
