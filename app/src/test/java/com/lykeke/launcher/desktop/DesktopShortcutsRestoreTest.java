package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
 * 桌面快捷方式单测（坏配置与落盘格式面）。
 *
 * <p>覆盖：坏 JSON 回落<b>空表</b>（不是默认表）、解析后仍需清理、恢复时截断到 8、
 * 缺 label 用包名兜底、落盘走同步 commit 且只存包名与名称。</p>
 *
 * <p>编辑行为面在同类 {@link DesktopShortcutsTest}。</p>
 */
public class DesktopShortcutsRestoreTest {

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

    /** 直接塞一份落盘串，用于构造恢复场景。 */
    private void seed(String raw) {
        prefs.edit().putString(DesktopShortcuts.KEY_SHORTCUTS, raw).commit();
    }

    // ---------------- 1. 坏 JSON 回落空表 ----------------

    @Test
    public void corruptedJsonFallsBackToAnEmptyTable() {
        String[] broken = {
                "", "   ", "not json", "{}", "{\"packageName\":\"a\"}", "[1,2,3]",
                "[{\"packageName\":", "null",
        };
        for (String raw : broken) {
            seed(raw);
            assertTrue("坏配置必须回落空表，不能凭空塞格子: " + raw,
                    restored().getShortcuts().isEmpty());
        }
    }

    // ---------------- 2. 解析后的清理与截断 ----------------

    @Test
    public void parsedEntriesAreCleanedOnRestore() {
        seed("[{\"packageName\":\"a\"},{\"packageName\":\"a\"},{\"packageName\":\" \"},"
                + "{\"packageName\":\"b\"},{\"packageName\":\"c\"},{\"packageName\":\"d\"}]");

        assertEquals(Arrays.asList("a", "b", "c", "d"), packages(restored().getShortcuts()));
    }

    @Test
    public void restoredEntriesAreTruncatedToEight() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < 12; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("{\"packageName\":\"pkg").append(i).append("\"}");
        }
        json.append(']');
        seed(json.toString());

        assertEquals(IDesktopShortcuts.MAX_SHORTCUTS, restored().getShortcuts().size());
    }

    @Test
    public void missingLabelOnRestoreFallsBackToPackageName() {
        seed("[{\"packageName\":\"a\"}]");

        List<AppItem> restoredShortcuts = restored().getShortcuts();
        assertEquals(1, restoredShortcuts.size());
        assertEquals("a", restoredShortcuts.get(0).getLabel());
    }

    @Test
    public void savedShortcutsAreRestoredInOrder() {
        shortcuts.saveShortcuts(list(app("x", "X"), app("y", "Y")));

        List<AppItem> restoredShortcuts = restored().getShortcuts();
        assertEquals(Arrays.asList("x", "y"), packages(restoredShortcuts));
        assertEquals("X", restoredShortcuts.get(0).getLabel());
    }

    // ---------------- 3. 落盘口径 ----------------

    @Test
    public void persistUsesCommitNotApply() {
        int before = prefs.getCommitCount();
        shortcuts.saveShortcuts(list(app("a", "A")));

        assertTrue("车机熄火即断电，必须同步 commit", prefs.getCommitCount() > before);
    }

    @Test
    public void persistUsesItsOwnKeySeparateFromDockSlots() {
        shortcuts.saveShortcuts(list(app("a", "A")));

        assertEquals("desktop_shortcuts", DesktopShortcuts.KEY_SHORTCUTS);
        assertFalse("不能和底栏共用 key",
                DesktopShortcuts.KEY_SHORTCUTS.equals(DockAppSlots.KEY_APP_SLOTS));
        assertNotNull(prefs.getString(DesktopShortcuts.KEY_SHORTCUTS, null));
        assertNull("写桌面不能顺手写底栏", prefs.getString(DockAppSlots.KEY_APP_SLOTS, null));
    }

    @Test
    public void persistStoresOnlyPackageNameAndLabel() {
        shortcuts.saveShortcuts(list(app("com.example.app", "示例")));

        String json = prefs.getString(DesktopShortcuts.KEY_SHORTCUTS, null);
        assertNotNull(json);
        assertTrue(json.contains("com.example.app"));
        assertTrue(json.contains("示例"));
        assertFalse("图标不落盘", json.contains("icon"));
        assertFalse("Intent 不落盘", json.contains("Intent"));
        assertFalse("不存任何用户身份字段", json.contains("vin") || json.contains("account"));
    }

    // ---------------- 4. 快照隔离与依赖缺失 ----------------

    @Test
    public void getShortcutsReturnsASnapshotCallersCannotMutate() {
        shortcuts.saveShortcuts(list(app("a", "A"), app("b", "B"), app("c", "C")));
        List<AppItem> snapshot = shortcuts.getShortcuts();
        snapshot.clear();

        assertEquals("调用方改快照不能影响内部状态", 3, shortcuts.getShortcuts().size());
    }

    @Test
    public void saveShortcutsReturnsItsOwnCopy() {
        List<AppItem> saved = shortcuts.saveShortcuts(list(app("a", "A")));
        saved.clear();

        assertEquals(1, shortcuts.getShortcuts().size());
    }

    @Test
    public void missingStorageStillWorksInMemory() {
        DesktopShortcuts memoryOnly = new DesktopShortcuts(null);
        assertTrue(memoryOnly.getShortcuts().isEmpty());

        memoryOnly.saveShortcuts(list(app("a", "A"), app("b", "B")));

        assertEquals(2, memoryOnly.getShortcuts().size());
        memoryOnly.clearAll();
        assertTrue(memoryOnly.getShortcuts().isEmpty());
    }

    // ---------------- 工具 ----------------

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
}
