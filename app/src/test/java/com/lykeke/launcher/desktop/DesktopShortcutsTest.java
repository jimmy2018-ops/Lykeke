package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 桌面快捷方式单测（编辑与落盘面，契约见 {@link IDesktopShortcuts}）。
 *
 * <p>覆盖派单 §4.1 要求的编辑侧纯逻辑：上限 8、截断、去重、去空包名、空表合法、
 * {@code clearAll} 落盘。全部跑在 JVM 上，用 {@link InMemorySharedPreferences} 顶替真实闪存。</p>
 *
 * <p>坏 JSON 回落与落盘格式在同类 {@link DesktopShortcutsRestoreTest}，
 * 回调时序在 {@link DesktopShortcutsListenerTest}，与底栏共用清理函数在
 * {@link DesktopSharedCleanRuleTest}。</p>
 */
public class DesktopShortcutsTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private DesktopShortcuts shortcuts;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        shortcuts = new DesktopShortcuts(SettingsStores.adapt(storage));
    }

    private DesktopShortcuts restored() {
        return new DesktopShortcuts(SettingsStores.adapt(storage));
    }

    // ---------------- 1. 出厂态与上限 ----------------

    @Test
    public void freshInstallStartsWithAnEmptyList() {
        assertTrue("桌面快捷方式出厂就是空的", shortcuts.getShortcuts().isEmpty());
    }

    @Test
    public void readingTheEmptyTableDoesNotWriteFlash() {
        assertEquals("只读启动不写盘", 0, prefs.getCommitCount());
    }

    @Test
    public void maxShortcutsIsEight() {
        assertEquals(8, IDesktopShortcuts.MAX_SHORTCUTS);
    }

    @Test
    public void saveTruncatesToEight() {
        List<AppItem> saved = shortcuts.saveShortcuts(many(10));

        assertEquals(IDesktopShortcuts.MAX_SHORTCUTS, saved.size());
        assertEquals(Arrays.asList("pkg0", "pkg1", "pkg2", "pkg3", "pkg4", "pkg5", "pkg6", "pkg7"),
                packages(saved));
        assertEquals("落盘的必须是截断后的清单", 8, restored().getShortcuts().size());
    }

    // ---------------- 2. 清理：去重 / 去空 / 去空白 ----------------

    @Test
    public void saveDropsDuplicatePackageNamesKeepingTheFirst() {
        List<AppItem> saved = shortcuts.saveShortcuts(
                list(app("a", "第一个"), app("b", "B"), app("a", "第二个")));

        assertEquals(2, saved.size());
        assertEquals(Arrays.asList("a", "b"), packages(saved));
        assertEquals("重复包名保留第一次出现的名称", "第一个", saved.get(0).getLabel());
    }

    @Test
    public void saveDropsBlankAndNullPackageNames() {
        List<AppItem> saved = shortcuts.saveShortcuts(list(
                app(null, "无包名"), app("", "空包名"), app("   ", "全空格"),
                null, app("keep", "保留")));

        assertEquals(1, saved.size());
        assertEquals("keep", saved.get(0).getPackageName());
    }

    @Test
    public void saveTrimsPackageNameAndFallsBackToPackageAsLabel() {
        List<AppItem> saved = shortcuts.saveShortcuts(list(app("  pkg.name  ", "   ")));

        assertEquals(1, saved.size());
        assertEquals("pkg.name", saved.get(0).getPackageName());
        assertEquals("名称空白时用包名兜底", "pkg.name", saved.get(0).getLabel());
    }

    @Test
    public void saveKeepsTheUserOrder() {
        List<AppItem> saved = shortcuts.saveShortcuts(
                list(app("z", "Z"), app("a", "A"), app("m", "M")));

        assertEquals(Arrays.asList("z", "a", "m"), packages(saved));
    }

    @Test
    public void uninstalledAppsAreNotValidatedOnSave() {
        List<AppItem> saved = shortcuts.saveShortcuts(list(app("com.not.installed", "没装")));

        assertEquals(1, saved.size());
        assertEquals(1, restored().getShortcuts().size());
    }

    // ---------------- 3. 空表合法 ----------------

    @Test
    public void emptyListIsLegalAndStaysEmptyAfterRestart() {
        List<AppItem> saved = shortcuts.saveShortcuts(new ArrayList<AppItem>());

        assertTrue("全删光是合法操作", saved.isEmpty());
        assertTrue("重启后仍是空表，不回落任何默认", restored().getShortcuts().isEmpty());
    }

    @Test
    public void emptyListIsPersistedAsAnEmptyJsonArray() {
        shortcuts.saveShortcuts(new ArrayList<AppItem>());

        assertEquals("[]", prefs.getString(DesktopShortcuts.KEY_SHORTCUTS, null));
    }

    @Test
    public void nullListIsTreatedAsEmpty() {
        assertTrue(shortcuts.saveShortcuts(null).isEmpty());
        assertTrue(restored().getShortcuts().isEmpty());
    }

    // ---------------- 4. clearAll ----------------

    @Test
    public void clearAllEmptiesTheListAndPersists() {
        shortcuts.saveShortcuts(many(3));
        int before = prefs.getCommitCount();

        shortcuts.clearAll();

        assertTrue(shortcuts.getShortcuts().isEmpty());
        assertTrue("清空必须落盘，熄火后重启仍为空", restored().getShortcuts().isEmpty());
        assertTrue("清空走同步 commit", prefs.getCommitCount() > before);
        assertEquals("[]", prefs.getString(DesktopShortcuts.KEY_SHORTCUTS, null));
    }

    @Test
    public void clearAllOnAnEmptyListStillPersistsAnEmptyArray() {
        shortcuts.clearAll();

        assertEquals("[]", prefs.getString(DesktopShortcuts.KEY_SHORTCUTS, null));
        assertTrue(restored().getShortcuts().isEmpty());
    }

    @Test
    public void clearAllDoesNotTouchTheDockSlots() {
        DockAppSlots dock = new DockAppSlots(SettingsStores.adapt(storage), null);
        dock.saveSlots(list(app("dock.app", "底栏应用")));
        shortcuts.saveShortcuts(many(2));

        shortcuts.clearAll();

        assertEquals("清桌面不能把底栏一起清掉", 1, dock.getSlots().size());
        assertEquals(1, new DockAppSlots(SettingsStores.adapt(storage), null).getSlots().size());
    }

    // ---------------- 工具 ----------------

    private static AppItem app(String pkg, String label) {
        return new AppItem(pkg, null, label);
    }

    private static List<AppItem> list(AppItem... apps) {
        return new ArrayList<AppItem>(Arrays.asList(apps));
    }

    /** 造 n 个互不相同的应用（pkg0 … pkg{n-1}）。 */
    private static List<AppItem> many(int n) {
        List<AppItem> result = new ArrayList<AppItem>();
        for (int i = 0; i < n; i++) {
            result.add(app("pkg" + i, "应用" + i));
        }
        return result;
    }

    private static List<String> packages(List<AppItem> items) {
        List<String> result = new ArrayList<String>();
        for (AppItem item : items) {
            result.add(item.getPackageName());
        }
        return result;
    }
}
