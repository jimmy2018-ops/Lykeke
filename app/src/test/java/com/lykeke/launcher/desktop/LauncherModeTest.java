package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * 桌面模式的落盘与钳制规则。
 *
 * <p>覆盖：{@link LauncherMode} 常量与边界校验、
 * {@link LauncherManager} 的默认启动模式落盘、跨实例恢复、越界钳制、无存储容错。</p>
 */
public class LauncherModeTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    private LauncherManager manager;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        manager = new LauncherManager(null, SettingsStores.adapt(storage), null);
    }

    @Test
    public void defaultsAreWallpaperMode() {
        assertEquals(LauncherMode.MODE_WALLPAPER, manager.getLauncherMode());
    }

    @Test
    public void modePersistsAcrossInstances() {
        manager.setLauncherMode(LauncherMode.MODE_MAP);
        LauncherManager reopened = new LauncherManager(null, SettingsStores.adapt(storage), null);
        assertEquals(LauncherMode.MODE_MAP, reopened.getLauncherMode());
    }

    @Test
    public void launcherModeFallsBackToDefaultWhenNeverSwitched() {
        manager.setDefaultLauncherMode(LauncherMode.MODE_VEHICLE);
        // 未切过模式时，读上次切的回落默认启动模式
        assertEquals(LauncherMode.MODE_VEHICLE, manager.getLauncherMode());
    }

    @Test
    public void switchingModeDoesNotOverwriteDefault() {
        manager.setDefaultLauncherMode(LauncherMode.MODE_VEHICLE);
        manager.setLauncherMode(LauncherMode.MODE_MAP);
        // 切模式只写上次切的，不动用户设的默认
        assertEquals(LauncherMode.MODE_MAP, manager.getLauncherMode());
        assertEquals(LauncherMode.MODE_VEHICLE, manager.getDefaultLauncherMode());
    }

    @Test
    public void defaultModePersistsAcrossInstances() {
        manager.setDefaultLauncherMode(LauncherMode.MODE_VEHICLE);
        LauncherManager reopened = new LauncherManager(null, SettingsStores.adapt(storage), null);
        assertEquals(LauncherMode.MODE_VEHICLE, reopened.getDefaultLauncherMode());
    }

    @Test
    public void outOfRangeModeIsClampedBeforePersist() {
        manager.setLauncherMode(99);
        assertEquals(LauncherMode.MODE_MAP, manager.getLauncherMode());
        manager.setLauncherMode(-3);
        assertEquals(LauncherMode.MODE_WALLPAPER, manager.getLauncherMode());
    }

    @Test
    public void persistedGarbageModeIsClampedOnRead() {
        prefs.edit().putInt(LauncherManager.KEY_DEFAULT_LAUNCHER_MODE, 42).commit();
        assertEquals(LauncherMode.MODE_MAP, manager.getLauncherMode());
        prefs.edit().putInt(LauncherManager.KEY_DEFAULT_LAUNCHER_MODE, -7).commit();
        assertEquals(LauncherMode.MODE_WALLPAPER, manager.getLauncherMode());
    }

    @Test
    public void storagelessManagerIsSafeAndKeepsDefaults() {
        LauncherManager empty = new LauncherManager(null, null, null);
        assertEquals(LauncherMode.MODE_WALLPAPER, empty.getLauncherMode());
        // 无存储时写入按设计丢弃，读恒为安全默认值（不建临时文件、不回写）
        empty.setLauncherMode(LauncherMode.MODE_VEHICLE);
        assertEquals(LauncherMode.MODE_WALLPAPER, empty.getLauncherMode());
    }
}
