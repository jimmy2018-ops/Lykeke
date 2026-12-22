package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>守的是什么</b>：用户口径「白天是白、黑夜是黑」。
 * 深色照片壁纸上整屏读作「深灰底白字」，
 * 卡片区实测相对亮度只有 <b>0.2656</b>（远低于 0.6 的硬门槛）。
 *
 * <p><b>本类守三条</b>：
 * <ol>
 *   <li>日间档的卡面有效亮度<b>必须 ≥ 0.6</b>（含最坏那一块）；</li>
 *   <li>夜间档的卡面有效亮度<b>必须 ≤ 0.10</b>；</li>
 * </ol>
 *
 * <p>本类零 Android import，因此判定能在 JVM 上直接跑——
 */
public class DayNightSurfaceTest {

    /** 日间档卡面有效亮度的硬门槛（派单 §1 P0-1）。 */
    private static final double DAY_MIN = DayNightSurface.DAY_MIN_SURFACE_LUMINANCE;

    /** 夜间档卡面有效亮度的上限（用户口径「黑夜模式就是黑」）。 */
    private static final double NIGHT_MAX = DayNightSurface.NIGHT_MAX_SURFACE_LUMINANCE;

    // ------------------------------------------------------------ 1. 日间档：必须够亮

    @Test
    public void dayTierOnADarkPhotoWallpaperReachesTheBrightnessFloor() {
        double wallpaper = 0.043;
        int alpha = DayNightSurface.dayAlphaFor(wallpaper);
        double surface = DayNightSurface.surfaceLuminance(wallpaper, alpha, false);
        assertTrue("日间档卡面有效亮度 " + surface + " 必须 ≥ " + DAY_MIN,
                surface >= DAY_MIN);
    }

    @Test
    public void dayTierIsBrightEnoughOnEveryWallpaperFromBlackToWhite() {
        // 从纯黑到纯白逐档扫：每一档都必须落得住
        for (int step = 0; step <= 20; step++) {
            double wallpaper = step / 20.0;
            int alpha = DayNightSurface.dayAlphaFor(wallpaper);
            double surface = DayNightSurface.surfaceLuminance(wallpaper, alpha, false);
            assertTrue("壁纸亮度 " + wallpaper + " 下日间档卡面只有 " + surface,
                    surface >= DAY_MIN || alpha == DayNightSurface.ALPHA_MAX);
        }
    }

    @Test
    public void dayTierKeepsTheTenPercentFloorOnAPlainWallpaper() {
        // 纯白壁纸压 10% 白已经超过门槛 → 不许加厚。
        int alpha = DayNightSurface.dayAlphaFor(1.0);
        assertEquals("纯白壁纸下日间档仍是 10%（用户早期迭代口径不变）",
                CardBackdropOpacity.ALPHA_PLAIN, alpha);
    }

    // ------------------------------------------------------------ 2. 夜间档：必须够黑

    @Test
    public void nightTierOnABrightWallpaperReachesTheDarknessCeiling() {
        double wallpaper = 0.9;
        int alpha = DayNightSurface.nightAlphaFor(wallpaper);
        double surface = DayNightSurface.surfaceLuminance(wallpaper, alpha, true);
        assertTrue("夜间档卡面有效亮度 " + surface + " 必须 ≤ " + NIGHT_MAX,
                surface <= NIGHT_MAX);
    }

    @Test
    public void nightTierIsDarkEnoughOnEveryWallpaperFromBlackToWhite() {
        for (int step = 0; step <= 20; step++) {
            double wallpaper = step / 20.0;
            int alpha = DayNightSurface.nightAlphaFor(wallpaper);
            double surface = DayNightSurface.surfaceLuminance(wallpaper, alpha, true);
            assertTrue("壁纸亮度 " + wallpaper + " 下夜间档卡面是 " + surface,
                    surface <= NIGHT_MAX || alpha == DayNightSurface.ALPHA_MAX);
        }
    }

    @Test
    public void nightTierKeepsTheTenPercentFloorOnADarkWallpaper() {
        int alpha = DayNightSurface.nightAlphaFor(0.0);
        assertEquals("纯黑壁纸下夜间档仍是 10%（用户早期迭代口径不变）",
                CardBackdropOpacity.ALPHA_PLAIN, alpha);
    }

    // ------------------------------------------------------------ 3. 采样不到时的兜底

    @Test
    public void unknownWallpaperFallsBackToThePlainTenPercent() {
        assertEquals("采不到壁纸（视频 / 动态壁纸）→ 10%",
                CardBackdropOpacity.ALPHA_PLAIN, DayNightSurface.dayAlphaFor(Double.NaN));
        assertEquals("采不到壁纸（视频 / 动态壁纸）→ 10%",
                CardBackdropOpacity.ALPHA_PLAIN, DayNightSurface.nightAlphaFor(Double.NaN));
        assertEquals("无穷大也算采不到 → 10%",
                CardBackdropOpacity.ALPHA_PLAIN, DayNightSurface.dayAlphaFor(Double.POSITIVE_INFINITY));
    }

    // ------------------------------------------------------------ 4. 单调性：越暗越要厚

    @Test
    public void theBrighterTheWallpaperTheThinnerTheDayTierBacking() {
        // 遍历方向：壁纸由暗到亮。壁纸越亮，日间档要压的白越少（底越薄）。
        // 「不许变厚」= 单调不增。这条守的是「换壁纸时底厚不会来回跳」：
        // 早先那版是「10% 够亮就返回 10%、不够就另算一档」，
        // 两条分支的接缝处会出现「壁纸更亮、底反而更厚」。
        int previous = Integer.MAX_VALUE;
        for (int step = 0; step <= 20; step++) {
            double wallpaper = step / 20.0;
            int alpha = DayNightSurface.dayAlphaFor(wallpaper);
            assertTrue("壁纸越亮，日间档的底不许变厚（wallpaper=" + wallpaper + "）",
                    alpha <= previous);
            previous = alpha;
        }
    }

    @Test
    public void theDarkerTheWallpaperTheThickerTheNightTierBacking() {
        // 遍历方向：壁纸由暗到亮。壁纸越亮，夜间档要压的黑越多（底越厚）。
        int previous = -1;
        for (int step = 0; step <= 20; step++) {
            double wallpaper = step / 20.0;
            int alpha = DayNightSurface.nightAlphaFor(wallpaper);
            assertTrue("壁纸越亮，夜间档的底不许变薄（wallpaper=" + wallpaper + "）",
                    alpha >= previous);
            previous = alpha;
        }
    }

    @Test
    public void theBackingNeverGoesBelowThePlainTenPercent() {
        for (int step = 0; step <= 20; step++) {
            double wallpaper = step / 20.0;
            assertTrue("日间档底不许薄于 10%（用户早期迭代口径）",
                    DayNightSurface.dayAlphaFor(wallpaper) >= CardBackdropOpacity.ALPHA_PLAIN);
            assertTrue("夜间档底不许薄于 10%（用户早期迭代口径）",
                    DayNightSurface.nightAlphaFor(wallpaper) >= CardBackdropOpacity.ALPHA_PLAIN);
        }
    }

    @Test
    public void alphaNeverExceedsTheCeiling() {
        assertTrue("alpha 不许越出 0~255", DayNightSurface.dayAlphaFor(0.0) <= 255);
        assertTrue("alpha 不许越出 0~255", DayNightSurface.nightAlphaFor(1.0) <= 255);
        assertTrue("alpha 不许为负", DayNightSurface.dayAlphaFor(0.0) >= 0);
    }

    // ------------------------------------------------------------ 5. 合成公式本身

    @Test
    public void compositionFollowsTheSrgbAlphaFormula() {
        // a = 0 → 原样是壁纸；a = 255 → 原样是底色（纯白 / 纯黑）
        assertEquals("全透明时卡面就是壁纸本身", 0.0,
                DayNightSurface.surfaceLuminance(0.0, 0, false), 1e-9);
        assertEquals("全不透明时卡面就是纯白", 1.0,
                DayNightSurface.surfaceLuminance(0.0, 255, false), 1e-9);
        assertEquals("全不透明时夜间卡面就是纯黑", 0.0,
                DayNightSurface.surfaceLuminance(1.0, 255, true), 1e-9);
    }

    @Test
    public void theNightTierIsAlwaysDarkerThanTheDayTierOnTheSameWallpaper() {
        for (int step = 0; step <= 20; step++) {
            double wallpaper = step / 20.0;
            double day = DayNightSurface.surfaceLuminance(
                    wallpaper, DayNightSurface.dayAlphaFor(wallpaper), false);
            double night = DayNightSurface.surfaceLuminance(
                    wallpaper, DayNightSurface.nightAlphaFor(wallpaper), true);
            assertTrue("同一张壁纸上，日间档必须比夜间档亮（wallpaper=" + wallpaper + "）",
                    day >= night);
        }
    }

    // ------------------------------------------------------------ 6. 回归：浅色壁纸 + 夜间档

    /**
     * 回归：<b>浅色纯色壁纸 + 夜间档</b>必须是深色界面。
     *
     * 纯色壁纸一律 10%——于是<b>浅色纯色壁纸 + 夜间档</b>的卡片区有效亮度是
     * <b>0.63</b>（门槛 ≤ 0.10），差了一个数量级：
     * 那不是夜间观感，是日间观感漏到了夜里。
     *
     * <p><b>「是不是花壁纸」与「这一档要多亮多黑」是两件事</b>，
     * 后者不许被前者短路。
     */
    @Test
    public void theNightTierIsDarkEvenOnAPlainBrightWallpaper() {
        // 实拍那张浅色壁纸的卡片区平均相对亮度：约 0.72
        double wallpaper = 0.72;
        int alpha = DayNightSurface.nightAlphaFor(wallpaper);
        double surface = DayNightSurface.surfaceLuminance(wallpaper, alpha, true);
        assertTrue("浅色纯色壁纸 + 夜间档的卡面有效亮度 " + surface
                + " 必须 ≤ " + NIGHT_MAX, surface <= NIGHT_MAX);
    }

    @Test
    public void theDayTierIsBrightEvenOnAPlainDarkWallpaper() {
        // 实拍那张纯色深灰壁纸（#2E3034）的相对亮度：约 0.028
        double wallpaper = 0.028;
        int alpha = DayNightSurface.dayAlphaFor(wallpaper);
        double surface = DayNightSurface.surfaceLuminance(wallpaper, alpha, false);
        assertTrue("深色纯色壁纸 + 日间档的卡面有效亮度 " + surface
                + " 必须 ≥ " + DAY_MIN, surface >= DAY_MIN);
    }
}
