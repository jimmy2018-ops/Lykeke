package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * {@link WallpaperDimOverlay} 显隐与不透明度单测。
 *
 * <p>android 框架类在 JVM 上是桩实现，{@code setVisibility} 的字段不一定落值，
 * 所以断言读本类自己记的状态；这正好也是「判定只看一个来源」的口径。
 */
public class WallpaperDimOverlayTest {

    private WallpaperDimOverlay overlay;

    @Before
    public void setUp() {
        overlay = new WallpaperDimOverlay(null);   // 桩 View：不挂窗口也能切状态
    }

    @Test
    public void startsHidden() {
        assertFalse("首帧不该先闪一层黑", overlay.isDimmed());
    }

    @Test
    public void setDimTogglesVisibility() {
        overlay.setDim(true);
        assertTrue(overlay.isDimmed());

        overlay.setDim(false);
        assertFalse(overlay.isDimmed());

        overlay.setDim(false);                     // 幂等：重复关不抖
        assertFalse(overlay.isDimmed());
    }

    @Test
    public void alphaFractionIsClampedToUnitRange() {
        overlay.setAlphaFraction(0.35f);
        assertEquals(0.35f, overlay.alphaFraction(), 0.001f);

        overlay.setAlphaFraction(-2f);
        assertEquals("负数按全透明处理", 0f, overlay.alphaFraction(), 0.001f);

        overlay.setAlphaFraction(7f);
        assertEquals("超过 1 会把画面压成纯黑", 1f, overlay.alphaFraction(), 0.001f);
    }

    @Test
    public void dimmingDoesNotChangeAlpha() {
        overlay.setAlphaFraction(0.5f);
        overlay.setDim(true);
        overlay.setDim(false);

        assertEquals("显隐与不透明度是两件事，互不覆盖", 0.5f, overlay.alphaFraction(), 0.001f);
    }
}
