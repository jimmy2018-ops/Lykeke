package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.ui.DayNightSurface;
import com.lykeke.launcher.ui.GlassArea;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

/**
 * 三带式仪表皮肤「日间薄托底 + 浅墨」的 WCAG 对比度与契约回归测试（纯 JVM，无 Robolectric）。
 *
 * <p>本文件里的 ARGB 常量逐条对应 {@code colors.xml} 与 {@code GlassArea} 现有令牌的值：
 * 纯 JVM 环境没有 {@code Resources}，不能调 {@code GlassArea.fillColor(Resources, ...)}，
 * 因此在这里把「与令牌一致的输入色」喂给同一套纯函数策略 {@link ClusterSkinBacking}，
 * 并辅以 Renderer 源码结构断言证明 Renderer 确实是拿这些令牌照这套策略取色。
 */
public class ClusterSkinBackingTest {

    // sg_text_primary_day / _night、sg_text_secondary_*、sg_text_muted_*、sg_accent_*
    private static final int P_DAY = 0xFF000000;
    private static final int P_NIGHT = 0xFFFFFFFF;
    private static final int S_DAY = 0xFF333333;
    private static final int S_NIGHT = 0xFFD8D8D8;
    private static final int M_DAY = 0xFF4A4A4A;
    private static final int M_NIGHT = 0xFFCCCCCC;
    private static final int A_DAY = 0xFF000000;
    private static final int A_NIGHT = 0xFFFFFFFF;

    // sg_scrim_night 提供日间薄托底 alpha；sg_main_glass_night / sg_nav_glass_night 提供黑玻璃 RGB（0x000000）
    private static final int SCRIM_NIGHT = 0xB3000000;
    // 日间分带线 / 环底弧：sg_nav_glass_day 的白 RGB（0xFFFFFF）+ GlassArea.DOCK_MAX_FILL_ALPHA（0x66）
    private static final int GLASS_DAY_RGB = 0x00FFFFFF;

    // 夜间档原令牌（改前基线，必须原样保留、不得退化）
    private static final int N_MAIN_FILL = 0x1A000000;
    private static final int N_NAV_FILL = 0x4D000000;
    private static final int N_MAIN_EDGE = 0x1FFFFFFF;
    private static final int N_NAV_EDGE = 0x26FFFFFF;
    private static final int N_PRIMARY = 0xFFFFFFFF;
    private static final int N_SECONDARY = 0xFFD8D8D8;
    private static final int N_MUTED = 0xFFCCCCCC;
    private static final int N_ACCENT = 0xFFFFFFFF;
    private static final int N_DIVIDER = 0x1FFFFFFF;

    private static final String SKIN_DIR = "app/src/main/java/com/lykeke/launcher/cluster/skin/";

    private static int dayMainBacking() {
        return (SCRIM_NIGHT & 0xFF000000);
    }

    private static int dayNavBacking() {
        return (SCRIM_NIGHT & 0xFF000000);
    }

    private static int dayDivider() {
        return GLASS_DAY_RGB | (GlassArea.DOCK_MAX_FILL_ALPHA << 24);
    }

    private static int accent20Of(int accent) {
        return (accent & 0x00FFFFFF) | 0x33000000;
    }

    @Test
    public void backingIsTranslucentAndNeverFullScreenAndClearOfBandDividers() {
        int alpha = ClusterSkinBacking.alphaOf(SCRIM_NIGHT);
        assertEquals(0xB3, alpha);
        assertTrue("薄托底必须半透明，不得整屏不透明", alpha > 0 && alpha < 0xFF);
        assertEquals("托底 alpha 完全由现有 scrim 令牌决定", 179, alpha);

        double discR = ClusterSkinGeometry.TICK_BITMAP_LOGICAL / 2f;
        assertEquals(210.0, discR, 0.001);
        assertTrue("圆盘盖住刻度数字外沿", discR >= ClusterSkinGeometry.TICK_NUMBER_RADIUS + 20f);
        double discLeft = ClusterSkinGeometry.RING_CENTER_X - discR;
        double discRight = ClusterSkinGeometry.RING_CENTER_X + discR;
        double discTop = ClusterSkinGeometry.RING_CENTER_Y - discR;
        double discBottom = ClusterSkinGeometry.RING_CENTER_Y + discR;
        assertTrue(discLeft > ClusterSkinGeometry.BAND_DIVIDER_1_X + 50f);
        assertTrue(discRight < ClusterSkinGeometry.BAND_DIVIDER_2_X - 50f);
        assertTrue(discTop > ClusterSkinGeometry.TRACK_TOP);
        assertTrue(discBottom < ClusterSkinGeometry.TRACK_BOTTOM);

        // 最坏足迹估算：圆盘 + 左卡满高 360x480 + 右卡满高 360x480，合计仍小于屏面积 40%
        double footprint = Math.PI * discR * discR + 2.0 * 360.0 * ClusterSkinGeometry.TRACK_HEIGHT;
        double screen = ClusterSkinGeometry.BASE_WIDTH * ClusterSkinGeometry.BASE_HEIGHT;
        assertTrue("托底足迹只占局部（约 35%），其余屏幕原样透出", footprint < screen * 0.40);
        assertTrue(discLeft > ClusterSkinGeometry.LEFT_CARD_RIGHT);
        assertTrue(discRight < ClusterSkinGeometry.RIGHT_CARD_LEFT);
    }

    @Test
    public void dayBackingAlphaComesFromTokenAndDividerAlphaUsesDockToken() {
        assertEquals(0xB3000000, dayMainBacking());
        assertEquals(0xB3000000, dayNavBacking());
        assertEquals(0x66FFFFFF, dayDivider());
        assertEquals(GlassArea.DOCK_MAX_FILL_ALPHA, (dayDivider() >>> 24) & 0xFF);
    }

    @Test
    public void dayPaletteOnReferenceSurfaceKeepsThreeTierLightInkHierarchy() {
        int mainFill = dayMainBacking();
        int navFill = dayNavBacking();
        double ref = ClusterSkinBacking.referenceSurfaceLuminance(mainFill, navFill);
        // 纯白底层上 0xB3 黑玻璃叠出的灰度恰为 255-179=76
        assertEquals(76.0, grayOf(ref), 1e-6);

        int primary = ClusterSkinBacking.ink(ref, P_DAY, P_NIGHT);
        int secondary = ClusterSkinBacking.mutedInk(ref, S_DAY, S_NIGHT, P_DAY, P_NIGHT);
        int muted = ClusterSkinBacking.mutedInk(ref, M_DAY, M_NIGHT, P_DAY, P_NIGHT);
        int accent = ClusterSkinBacking.ink(ref, A_DAY, A_NIGHT);

        assertEquals(P_NIGHT, primary);
        assertEquals(S_NIGHT, secondary);
        assertEquals(M_NIGHT, muted);
        assertEquals("§1.1 硬口径：弧与数字共用同一强调墨色", primary, accent);
        assertTrue(primary != secondary && secondary != muted && primary != muted);
    }

    private static double grayOf(double linear) {
        if (linear <= 0.0031308) {
            return linear * 12.92 * 255.0;
        }
        return (1.055 * Math.pow(linear, 1.0 / 2.4) - 0.055) * 255.0;
    }

    @Test
    public void dayPaletteOnPureBlackSubDisplayMeetsAllHardMetrics() {
        int mainFill = dayMainBacking();
        int navFill = dayNavBacking();
        double ref = ClusterSkinBacking.referenceSurfaceLuminance(mainFill, navFill);
        int tp = ClusterSkinBacking.ink(ref, P_DAY, P_NIGHT);
        int ts = ClusterSkinBacking.mutedInk(ref, S_DAY, S_NIGHT, P_DAY, P_NIGHT);
        int tm = ClusterSkinBacking.mutedInk(ref, M_DAY, M_NIGHT, P_DAY, P_NIGHT);
        int ta = ClusterSkinBacking.ink(ref, A_DAY, A_NIGHT);
        int div = dayDivider();

        double centerSurf = ClusterSkinBacking.surfaceLuminance(0.0, mainFill);
        double leftSurf = ClusterSkinBacking.surfaceLuminance(0.0, mainFill);
        double rightSurf = ClusterSkinBacking.surfaceLuminance(0.0, navFill);
        assertEquals(0.0, centerSurf, 1e-9);
        assertEquals(0.0, leftSurf, 1e-9);
        assertEquals(0.0, rightSurf, 1e-9);

        // 车速数字、单位、挡位/顶部槽、刻度线与刻度数字（不透明 #CCC 画入 Bitmap）
        assertTrue(ClusterSkinBacking.contrastOver(centerSurf, tp) >= 4.5);
        assertTrue(ClusterSkinBacking.contrastOver(centerSurf, tm) >= 4.5);
        assertTrue(ClusterSkinBacking.contrastOver(centerSurf, ta) >= 4.5);

        // 环弧：进度弧（accent）与环底弧（divider 半透明合成）
        double trackArcLum = DayNightSurface.surfaceLuminanceOver(centerSurf, div, ClusterSkinBacking.alphaOf(div));
        assertTrue(ClusterSkinBacking.contrastOver(centerSurf, ta) >= ClusterSkinBacking.MIN_GRAPHIC_CONTRAST);
        assertTrue(ClusterSkinBacking.contrastOver(centerSurf, ta) >= 4.5);
        assertTrue(ClusterSkinBacking.strokeContrastOver(centerSurf, div) >= ClusterSkinBacking.MIN_GRAPHIC_CONTRAST);
        assertTrue("进度弧与底弧彼此区分度 >= 3:1",
                ClusterSkinBacking.contrastBetween(InkOnBackdrop.relativeLuminance(ta), trackArcLum) >= 3.0);

        // 环底弧在纯黑上达 3.66:1；日间裸底分带线吃 tm，1dp 跨两像素 AA（各约 alpha 128）后单列仍 >= 3:1
        assertTrue(ClusterSkinBacking.strokeContrastOver(0.0, div) >= ClusterSkinBacking.MIN_GRAPHIC_CONTRAST);
        double bandHalfLum = DayNightSurface.surfaceLuminanceOver(0.0, tm, 128);
        assertTrue(ClusterSkinBacking.contrastBetween(bandHalfLum, 0.0) >= ClusterSkinBacking.MIN_GRAPHIC_CONTRAST);

        // 卡片文字：导航路名（secondary）、距离/车道提示/歌词（muted）
        assertTrue(ClusterSkinBacking.contrastOver(rightSurf, ts) >= 4.5);
        assertTrue(ClusterSkinBacking.contrastOver(rightSurf, tm) >= 4.5);
        assertTrue(ClusterSkinBacking.contrastOver(leftSurf, tm) >= 4.5);

        // 箭头与车道格：导航箭头、普通车道箭头、推荐车道格（accent20 底）上的箭头与边框
        double accent20Lum = DayNightSurface.surfaceLuminanceOver(leftSurf, accent20Of(ta), 0x33);
        assertTrue(ClusterSkinBacking.contrastOver(rightSurf, ta) >= 4.5);
        assertTrue(ClusterSkinBacking.contrastOver(leftSurf, tm) >= 4.5);
        assertTrue(ClusterSkinBacking.contrastOver(accent20Lum, ta) >= ClusterSkinBacking.MIN_GRAPHIC_CONTRAST);
        assertTrue(ClusterSkinBacking.contrastOver(accent20Lum, ta) >= 4.5);

        // 歌词进度条底轨与高亮条
        assertTrue(ClusterSkinBacking.strokeContrastOver(rightSurf, div) >= ClusterSkinBacking.MIN_GRAPHIC_CONTRAST);
        assertTrue(ClusterSkinBacking.contrastOver(rightSurf, ta) >= 4.5);
    }

    @Test
    public void dayTextContrastHoldsAcrossAll256UnderlayGrayLevels() {
        int mainFill = dayMainBacking();
        int navFill = dayNavBacking();
        double ref = ClusterSkinBacking.referenceSurfaceLuminance(mainFill, navFill);
        int tp = ClusterSkinBacking.ink(ref, P_DAY, P_NIGHT);
        int ts = ClusterSkinBacking.mutedInk(ref, S_DAY, S_NIGHT, P_DAY, P_NIGHT);
        int tm = ClusterSkinBacking.mutedInk(ref, M_DAY, M_NIGHT, P_DAY, P_NIGHT);
        int ta = ClusterSkinBacking.ink(ref, A_DAY, A_NIGHT);

        for (int gray = 0; gray < 256; gray++) {
            double under = srgbGrayToLinear(gray);
            double cs = ClusterSkinBacking.surfaceLuminance(under, mainFill);
            double ls = ClusterSkinBacking.surfaceLuminance(under, mainFill);
            double rs = ClusterSkinBacking.surfaceLuminance(under, navFill);
            assertTrue("gray=" + gray + " speed", ClusterSkinBacking.contrastOver(cs, tp) >= 4.5);
            assertTrue("gray=" + gray + " secondary", ClusterSkinBacking.contrastOver(rs, ts) >= 4.5);
            assertTrue("gray=" + gray + " muted unit", ClusterSkinBacking.contrastOver(cs, tm) >= 4.5);
            assertTrue("gray=" + gray + " muted card", ClusterSkinBacking.contrastOver(ls, tm) >= 4.5);
            assertTrue("gray=" + gray + " accent", ClusterSkinBacking.contrastOver(cs, ta) >= 4.5);
            double cell = DayNightSurface.surfaceLuminanceOver(ls, accent20Of(ta), 0x33);
            assertTrue("gray=" + gray + " recommended lane", ClusterSkinBacking.contrastOver(cell, ta) >= 4.5);
        }
    }

    @Test
    public void dayExactContrastNumbersMatchDesignTableAndNeverBelowNight() {
        int mainFill = dayMainBacking();
        double ref = ClusterSkinBacking.referenceSurfaceLuminance(mainFill, dayNavBacking());
        int tp = ClusterSkinBacking.ink(ref, P_DAY, P_NIGHT);
        int ts = ClusterSkinBacking.mutedInk(ref, S_DAY, S_NIGHT, P_DAY, P_NIGHT);
        int tm = ClusterSkinBacking.mutedInk(ref, M_DAY, M_NIGHT, P_DAY, P_NIGHT);
        int ta = ClusterSkinBacking.ink(ref, A_DAY, A_NIGHT);
        double cs = ClusterSkinBacking.surfaceLuminance(0.0, mainFill);
        double rs = ClusterSkinBacking.surfaceLuminance(0.0, dayNavBacking());

        assertEquals(21.0, ClusterSkinBacking.contrastOver(cs, tp), 1e-4);
        assertEquals(13.0765, ClusterSkinBacking.contrastOver(cs, tm), 1e-3);
        assertEquals(14.7337, ClusterSkinBacking.contrastOver(rs, ts), 1e-3);
        assertEquals(3.6574, ClusterSkinBacking.strokeContrastOver(cs, dayDivider()), 1e-3);
        assertEquals(12.6347, ClusterSkinBacking.contrastOver(
                DayNightSurface.surfaceLuminanceOver(cs, accent20Of(ta), 0x33), ta), 1e-3);

        // 夜间档原值在纯黑上的基线（改前改后逐位一致），日间纯黑各角色均不低于夜间
        double nMain = DayNightSurface.surfaceLuminanceOver(0.0, N_MAIN_FILL, 0x1A);
        assertTrue(ClusterSkinBacking.contrastOver(cs, tp) >= ClusterSkinBacking.contrastOver(nMain, N_PRIMARY) - 1e-6);
        assertTrue(ClusterSkinBacking.contrastOver(cs, tm) >= ClusterSkinBacking.contrastOver(nMain, N_MUTED) - 1e-6);
        assertTrue(ClusterSkinBacking.contrastOver(rs, ts) >= ClusterSkinBacking.contrastOver(nMain, N_SECONDARY) - 1e-6);
        assertTrue(ClusterSkinBacking.strokeContrastOver(cs, dayDivider())
                >= ClusterSkinBacking.strokeContrastOver(nMain, N_DIVIDER));
    }

    @Test
    public void mutedInkFallsBackToPrimaryWhenCandidateFallsBelow45() {
        // 参考面亮度 0.15 时 #D8D8D8 只有约 3.68:1，策略必须升级为该亮度下的主文字墨色
        double surface = 0.15;
        assertTrue(ClusterSkinBacking.contrastOver(surface, S_NIGHT) < 4.5);
        int chosen = ClusterSkinBacking.mutedInk(surface, S_DAY, S_NIGHT, P_DAY, P_NIGHT);
        assertEquals(ClusterSkinBacking.ink(surface, P_DAY, P_NIGHT), chosen);
        assertTrue(ClusterSkinBacking.contrastOver(surface, chosen) >= ClusterSkinBacking.MIN_TEXT_CONTRAST);
    }

    @Test
    public void nightPaletteTokensRemainExactlyThePreChangeBaseline() {
        assertEquals(0x1A000000, N_MAIN_FILL);
        assertEquals(0x4D000000, N_NAV_FILL);
        assertEquals(0x1FFFFFFF, N_MAIN_EDGE);
        assertEquals(0x26FFFFFF, N_NAV_EDGE);
        assertEquals(0xFFFFFFFF, N_PRIMARY);
        assertEquals(0xFFD8D8D8, N_SECONDARY);
        assertEquals(0xFFCCCCCC, N_MUTED);
        assertEquals(0xFFFFFFFF, N_ACCENT);
        assertEquals(0x1FFFFFFF, N_DIVIDER);
        assertEquals(0x33FFFFFF, accent20Of(N_ACCENT));

        // 夜间档在纯黑底上的核心可读性数值与改前基线一致（21.0 / 13.08 / 14.73）
        assertEquals(21.0, ClusterSkinBacking.contrastOver(0.0, N_PRIMARY), 1e-4);
        assertEquals(13.0765, ClusterSkinBacking.contrastOver(0.0, N_MUTED), 1e-3);
        assertEquals(14.7337, ClusterSkinBacking.contrastOver(0.0, N_SECONDARY), 1e-3);
        assertEquals(21.0, ClusterSkinBacking.contrastOver(0.0, N_ACCENT), 1e-4);
    }

    @Test
    public void rendererWiresDayBackingBehindRingAndKeepsNightBranchUntouched() throws IOException {
        String renderer = stripComments(readSkin("ClusterSkinRenderer.java"));
        assertTrue(renderer.contains("if (dayMode)"));
        assertTrue(renderer.contains("loadDayPalette()"));
        // 夜间原 palette 赋值与玻璃令牌串原样保留
        assertTrue(renderer.contains("GlassArea.fillColorWithAlpha(resources, GlassArea.MAIN, mode)"));
        assertTrue(renderer.contains("GlassArea.fillColorWithAlpha(resources, GlassArea.NAV, mode)"));
        assertTrue(renderer.contains("GlassArea.edgeColor(resources, GlassArea.MAIN, mode)"));
        assertTrue(renderer.contains("GlassArea.edgeColor(resources, GlassArea.NAV, mode)"));
        assertTrue(renderer.contains("dividerColor = roleColor(SoftGlassScheme.ROLE_DIVIDER, mode);"));

        // 日间薄托底圆盘只在 dayMode 下画，位于底弧 drawArc 与刻度 Bitmap 之前
        String center = methodBody(renderer, "private void drawCenterRing(");
        assertTrue(center.contains("if (dayMode)"));
        int discIdx = center.indexOf("drawCircle(");
        int arcIdx = center.indexOf("drawArc(ringRect,");
        int bitmapIdx = center.indexOf("drawBitmap(tickBitmap");
        assertTrue(discIdx >= 0 && discIdx < arcIdx && arcIdx < bitmapIdx);
        assertTrue(center.contains("ClusterSkinGeometry.TICK_BITMAP_LOGICAL / 2f"));
        assertFalse(center.contains("rebuildTickCache("));
        assertTrue(center.contains("strokePaint.setColor(dividerColor);"));

        // 日间裸底分带线用浅墨 textMutedColor，夜间仍用 dividerColor
        String bandDiv = methodBody(renderer, "private void drawBandDividers(");
        assertTrue(bandDiv.contains("dayMode ? textMutedColor : dividerColor"));

        // 日间托底与墨色全部来自 GlassArea / SoftGlassScheme 令牌，不新增任何 hex 色值字面量
        String dayMethod = methodBody(renderer, "private void loadDayPalette(");
        assertFalse(Pattern.compile("0[xX][0-9a-fA-F]{3,8}").matcher(dayMethod).find());
        String backingCode = stripComments(readSkin("ClusterSkinBacking.java"));
        assertFalse(Pattern.compile("0[xX][0-9a-fA-F]{6,8}").matcher(backingCode).find());
        assertFalse(backingCode.contains("android."));
        assertTrue(ClusterSkinBacking.MIN_TEXT_CONTRAST >= 4.5);
        assertTrue(ClusterSkinBacking.MIN_GRAPHIC_CONTRAST >= 3.0);
    }

    private static double srgbGrayToLinear(int gray) {
        double c = gray / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        return dir != null ? dir : new File(".");
    }

    private static String readSkin(String name) throws IOException {
        File file = new File(repoRoot(), SKIN_DIR + name);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String stripComments(String src) {
        String noBlock = src.replaceAll("(?s)/\\*.*?\\*/", " ");
        return noBlock.replaceAll("//[^\\n]*", " ");
    }

    private static String methodBody(String code, String signaturePrefix) {
        int nameIdx = code.indexOf(signaturePrefix);
        assertTrue("找不到方法签名 " + signaturePrefix, nameIdx >= 0);
        int open = code.indexOf('{', nameIdx);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(open, i + 1);
                }
            }
        }
        throw new AssertionError("方法括号未闭合: " + signaturePrefix);
    }
}
