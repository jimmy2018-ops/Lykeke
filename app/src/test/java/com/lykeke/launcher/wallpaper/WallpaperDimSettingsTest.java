package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * {@link WallpaperDimSettings} 落盘单测：默认值、越界钳制、往返读回、关闭后保留 alpha。
 *
 * <p>跑在 JVM 上，用内存 SharedPreferences 代替闪存，但写入路径仍是
 * {@link StorageRepository} 的同步 commit——车机熄火断电前落盘这条红线靠它保证。
 */
public class WallpaperDimSettingsTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private WallpaperDimSettings settings() {
        return new WallpaperDimSettings(SettingsStores.adapt(storage));
    }

    @Test
    public void freshInstallIsOnAtDefaultAlpha() {
        WallpaperDimSettings s = settings();

        assertTrue("出厂默认开启，用户不必先去找开关", s.isEnabled());
        assertEquals(40, s.alphaPercent());
        assertEquals(0.4f, s.alphaFraction(), 0.001f);
    }

    @Test
    public void alphaIsClampedIntoConfiguredRange() {
        WallpaperDimSettings s = settings();

        s.setAlphaPercent(5);
        assertEquals("低于下限看不出来在压暗", WallpaperDimSettings.MIN_PERCENT, s.alphaPercent());

        s.setAlphaPercent(99);
        assertEquals("高于上限弱光下车机屏细节全丢", WallpaperDimSettings.MAX_PERCENT, s.alphaPercent());

        s.setAlphaPercent(-1);
        assertEquals(WallpaperDimSettings.MIN_PERCENT, s.alphaPercent());

        s.setAlphaPercent(50);
        assertEquals(50, s.alphaPercent());
    }

    @Test
    public void alphaSurvivesRestart() {
        settings().setAlphaPercent(55);

        assertEquals("新实例（模拟熄火重启）读回同一档", 55, settings().alphaPercent());
        assertTrue("写入走的是 commit，不是 apply", prefs.getCommitCount() > 0);
    }

    @Test
    public void alphaWrittenOutOfRangeIsClampedOnRead() {
        prefs.edit().putInt(WallpaperDimSettings.KEY_ALPHA_PERCENT, 95).commit();

        assertEquals("脏配置也不许把画面压成纯黑", WallpaperDimSettings.MAX_PERCENT,
                settings().alphaPercent());
    }

    @Test
    public void disablingKeepsAlpha() {
        WallpaperDimSettings s = settings();
        s.setAlphaPercent(30);
        s.setEnabled(false);

        assertFalse(s.isEnabled());
        assertEquals("关掉遮罩不该顺手把用户调好的档位抹掉", 30, s.alphaPercent());
        assertFalse("重启后仍然关闭", settings().isEnabled());
    }

    @Test
    public void nullStorageFallsBackToDefaultsInsteadOfCrashing() {
        WallpaperDimSettings s = new WallpaperDimSettings(null);

        assertTrue(s.isEnabled());
        assertEquals(WallpaperDimSettings.DEFAULT_PERCENT, s.alphaPercent());
        s.setEnabled(false);
        s.setAlphaPercent(50);
        assertEquals("没有存储源时只读默认值，不抛异常", WallpaperDimSettings.DEFAULT_PERCENT,
                s.alphaPercent());
    }

    // ---------------- 压暗判定：三种组合必须都对 ----------------

    @Test
    public void dimsOnlyWhenNightAndVideoAndActive() {
        WallpaperDimSettings s = settings();

        assertTrue("夜间 + 视频 + 激活：压暗", s.shouldDim(true, true, true));
    }

    @Test
    public void staticWallpaperIsNeverDimmed() {
        WallpaperDimSettings s = settings();

        assertFalse("静态壁纸自带夜间图，不该再压一层", s.shouldDim(true, true, false));
    }

    @Test
    public void dayTimeVideoIsNeverDimmed() {
        WallpaperDimSettings s = settings();

        assertFalse("白天不压暗", s.shouldDim(true, false, true));
    }

    @Test
    public void inactiveBackdropIsNeverDimmed() {
        WallpaperDimSettings s = settings();

        assertFalse("非激活底座（另一模式正在用）不压暗", s.shouldDim(false, true, true));
    }

    @Test
    public void disabledSettingSuppressesDim() {
        WallpaperDimSettings s = settings();
        s.setEnabled(false);

        assertFalse("用户关掉开关就不压", s.shouldDim(true, true, true));
    }
}
