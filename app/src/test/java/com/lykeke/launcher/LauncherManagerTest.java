package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.desktop.LauncherManager;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 桌面应用管理与 Dock 路由单元测试。
 * 验证 Dock 应用默认生成、自定义排列持久化与应用启动参数校验。
 */
public class LauncherManagerTest {

    private StorageRepository storage;
    private LauncherManager launcherManager;

    @Before
    public void setUp() {
        storage = new StorageRepository(new InMemorySharedPreferences());
        launcherManager = new LauncherManager(null, SettingsStores.adapt(storage), null);
    }

    @Test
    public void testDefaultDockAppsGeneration() {
        List<AppItem> defaultDocks = launcherManager.getDockApps();
        assertNotNull(defaultDocks);
        assertEquals("出厂 4 格，正好装满底栏应用槽位段", 4, defaultDocks.size());

        assertEquals("com.autonavi.amapauto", defaultDocks.get(0).getPackageName());
        assertEquals("com.ecarx.avm", defaultDocks.get(1).getPackageName());
        assertEquals("com.android.settings", defaultDocks.get(2).getPackageName());
        assertEquals("com.lykeke.launcher", defaultDocks.get(3).getPackageName());
    }

    /**
     * 出厂槽位里不许出现与快捷段重名的「音乐」。
     *
     * <p>快捷段第 3 格是 {@link com.lykeke.launcher.desktop.INavBarController#ACTION_MEDIA}「音乐」，
     * 应用槽位段再放一个同名的第三方音乐 App，底栏上就并排两个「音乐」。
     * 第三方音乐 App 只是不进出厂表，用户仍可在槽位选择弹层里自己加。
     */
    @Test
    public void testDefaultDockAppsDoNotRepeatTheQuickMediaLabel() {
        for (AppItem item : launcherManager.getDockApps()) {
            assertNotEquals("出厂槽位不得与快捷段的「音乐」重名: " + item.getPackageName(),
                    "音乐", item.getLabel());
        }
    }

    @Test
    public void testSaveAndRestoreCustomDockApps() {
        List<AppItem> customList = new ArrayList<AppItem>();
        customList.add(new AppItem("com.custom.nav", null, "自定义导航"));
        customList.add(new AppItem("com.custom.radio", null, "车载广播"));

        launcherManager.saveDockApps(customList);

        // 重新初始化 Manager 读取存储
        LauncherManager newManager = new LauncherManager(null, SettingsStores.adapt(storage), null);
        List<AppItem> restored = newManager.getDockApps();

        assertNotNull(restored);
        assertEquals(2, restored.size());
        assertEquals("com.custom.nav", restored.get(0).getPackageName());
        assertEquals("自定义导航", restored.get(0).getLabel());
        assertEquals("com.custom.radio", restored.get(1).getPackageName());
    }

    @Test
    public void testAppItemEquality() {
        AppItem item1 = new AppItem("com.test.pkg", "com.test.pkg.MainActivity", "测试应用");
        AppItem item2 = new AppItem("com.test.pkg", "com.test.pkg.MainActivity", "测试应用");
        AppItem item3 = new AppItem("com.other.pkg", "com.other.pkg.MainActivity", "其他应用");

        assertEquals(item1, item2);
        assertEquals(item1.hashCode(), item2.hashCode());
        assertFalse(item1.equals(item3));
    }

    @Test
    public void testLaunchAppValidation() {
        assertFalse(launcherManager.launchApp(null, null, null));
        assertFalse(launcherManager.launchApp(null, "", ""));
    }
}
