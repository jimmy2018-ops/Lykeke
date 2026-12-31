package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 壁纸模式「显示桌面快捷方式」开关的单测（契约见 {@link DesktopShortcutVisibility}）。
 *
 * <p>覆盖派单验收的三件事：
 * <ol>
 *   <li><b>默认关</b>：新装车读到的是隐藏，且读的时候不写闪存；</li>
 *   <li><b>持久化</b>：打开 / 关掉都同步落盘，重建实例（等价于重启）读回同一个值；</li>
 *   <li><b>显隐切换不动数据</b>：关掉开关之后，用户已配的 {@code desktop_shortcuts}
 *       清单一个字节都不变——这是派单里「保留已有数据不丢」那一条的可测形态。</li>
 * </ol>
 *
 * <p><b>为什么不做 Android View 单测</b>：本工程单测无 Robolectric（见 {@code app/build.gradle}），
 * 显隐那一段（{@code WallpaperModeView#syncSmallRow}）的真机行为另由 API 19 模拟器实测记录覆盖，
 * 这里只钉住纯 Java 的判定与落盘。
 */
public class DesktopShortcutVisibilityTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private DesktopShortcutVisibility visibility() {
        // 每次新建 = 等价于一次重启（不靠实例内的缓存）
        return new DesktopShortcutVisibility(SettingsStores.adapt(storage));
    }

    // ---------------- 1. 出厂态：隐藏 ----------------

    @Test
    public void freshInstallHidesTheShortcutRow() {
        assertFalse("壁纸模式出厂不显示快捷方式段", visibility().isVisible());
        assertFalse("出厂档常量本身也必须是隐藏", DesktopShortcutVisibility.DEFAULT_VISIBLE);
    }

    @Test
    public void readingTheDefaultDoesNotWriteFlash() {
        visibility().isVisible();
        assertEquals("只读启动不写盘", 0, prefs.getCommitCount());
    }

    @Test
    public void noStorageMeansFactoryDefaultAndSilentWrites() {
        DesktopShortcutVisibility none = new DesktopShortcutVisibility(null);
        assertFalse("没有落盘口时按出厂档回答", none.isVisible());
        assertFalse("没有落盘口时写一定失败（不抛）", none.setVisible(true));
        assertFalse("解释失败之后内存态不许变", none.isVisible());
    }

    // ---------------- 2. 打开 / 关掉都落盘 ----------------

    @Test
    public void togglingOnPersistsAcrossRestart() {
        assertTrue("写入成功", visibility().setVisible(true));
        assertTrue("重建实例（= 重启）读回同一个值", visibility().isVisible());
    }

    @Test
    public void togglingOffPersistsAcrossRestart() {
        visibility().setVisible(true);
        assertTrue(visibility().setVisible(false));
        assertFalse("关掉之后重启也还是关着", visibility().isVisible());
    }

    @Test
    public void showIsTheOneShotEntryUsedByTheQuickMenu() {
        DesktopShortcutVisibility v = visibility();
        assertTrue("快捷菜单那一路直接把开关打开", v.show());
        assertTrue("打开之后桌面该显示那一段", visibility().isVisible());
    }

    @Test
    public void repeatedWritesAreIdempotentAndDoNotWearFlash() {
        DesktopShortcutVisibility v = visibility();
        v.setVisible(true);
        int commitsAfterFirst = prefs.getCommitCount();
        assertTrue("已经是开着的，再打开一次仍算成功", v.setVisible(true));
        assertEquals("同值不写，省一次闪存写入",
                commitsAfterFirst, prefs.getCommitCount());
    }

    @Test
    public void stateIsStoredUnderOneKeyOnly() {
        visibility().setVisible(true);
        assertTrue("键名与实现常量同值",
                prefs.getAll().containsKey(DesktopShortcutVisibility.KEY_VISIBLE));
        assertEquals("桌面快捷方式这一段只许有一个显示开关键",
                "desktop_shortcuts_visible", DesktopShortcutVisibility.KEY_VISIBLE);
        assertNotEquals("与清单键严格分开：显示开关不许落在清单键上",
                DesktopShortcuts.KEY_SHORTCUTS, DesktopShortcutVisibility.KEY_VISIBLE);
    }

    // ---------------- 3. 显隐切换不动清单数据 ----------------

    @Test
    public void hidingDoesNotTouchTheShortcutList() {
        DesktopShortcuts shortcuts = new DesktopShortcuts(SettingsStores.adapt(storage));
        List<AppItem> wanted = new ArrayList<AppItem>();
        wanted.add(new AppItem("com.example.one", null, "一"));
        wanted.add(new AppItem("com.example.two", null, "二"));
        shortcuts.saveShortcuts(wanted);

        DesktopShortcutVisibility v = visibility();
        v.setVisible(false);
        assertFalse("关掉开关之后不显示", v.isVisible());
        assertEquals("关掉开关不许动用户配的清单", 2,
                new DesktopShortcuts(SettingsStores.adapt(storage)).getShortcuts().size());

        v.show();
        assertTrue("重新打开之后原样回来", v.isVisible());
        assertEquals("打开开关也不许动清单", "com.example.one",
                new DesktopShortcuts(SettingsStores.adapt(storage))
                        .getShortcuts().get(0).getPackageName());
    }

    @Test
    public void hidingAnEmptyListStaysEmptyAndLegal() {
        DesktopShortcutVisibility v = visibility();
        v.setVisible(false);
        assertTrue("空表 + 隐藏是最平常的一档，不崩",
                new DesktopShortcuts(SettingsStores.adapt(storage)).getShortcuts().isEmpty());
    }
}
