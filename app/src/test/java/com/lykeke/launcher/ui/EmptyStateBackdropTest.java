package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>守的是什么</b>：桌面空表时那行「桌面还没有快捷方式 / 按这里添加」
 * 改前直接压壁纸（底只有 10% 白 / 10% 黑），在深色照片壁纸上实测几乎读不出来，
 *
 * （内部像素 {@code (243,243,244)}，壁纸一点没透出来），
 * 而 {@code 界面规范.md} §7 对「快捷方式空态格」规定的就是 {@code 0x1A}
 * <b>硬上限</b>。可读性不再用「压厚底」换，改由
 * {@code ui/BackdropLuminance#inkOnGlass} 按实测面亮度挑纯黑 / 纯白——
 * 与桌面时钟、卡片主文字同一条链。
 *
 * <p><b>判据因此变成三条</b>：
 * ① 底严格等于规范上限 {@code 0x1A}，且与卡片同一个值；
 * ② 底色仍是 {@code sg_main_glass_*} 那一支（白 / 黑），不新增色值；
 * ③ <b>字压自己的底</b>时，用「按面亮度挑出来的那支字色」算，
 *    两档对<b>纯黑 / 纯白壁纸</b>都 ≥ 4.5:1。
 */
public class EmptyStateBackdropTest {

    /** WCAG 2.x AA 正文门槛。 */
    private static final double AA = 4.5;

    /** 界面规范 §7 alpha 上限表给的硬上限（快捷方式空态格 / 桌面卡片 / Dock 同值）。 */
    private static final int SPEC_ALPHA = 0x1A;

    /** sRGB 相对亮度（与 daynight/InkOnBackdrop 同一套公式）。 */
    private static double relativeLuminance(int rgb) {
        return 0.2126 * channel((rgb >> 16) & 0xFF)
                + 0.7152 * channel((rgb >> 8) & 0xFF)
                + 0.0722 * channel(rgb & 0xFF);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static double contrast(double first, double second) {
        double hi = Math.max(first, second);
        double lo = Math.min(first, second);
        return (hi + 0.05) / (lo + 0.05);
    }

    /** 半透明底压到壁纸上的合成色（sRGB 空间，与 Canvas 一致）。 */
    private static double[] composite(int rgb, int alpha, double[] wallpaper) {
        double a = alpha / 255.0;
        return new double[]{
                (rgb >> 16 & 0xFF) * a + wallpaper[0] * (1 - a),
                (rgb >> 8 & 0xFF) * a + wallpaper[1] * (1 - a),
                (rgb & 0xFF) * a + wallpaper[2] * (1 - a)};
    }

    private static double luminanceOf(int rgb) {
        return 0.2126 * channel((rgb >> 16) & 0xFF)
                + 0.7152 * channel((rgb >> 8) & 0xFF)
                + 0.0722 * channel(rgb & 0xFF);
    }

    /** 按「面亮度」选出来的那支字色：纯黑（日间档令牌）或纯白（夜间档令牌）。 */
    private static int inkFor(double surfaceLuminance) {
        double dark = relativeLuminance(0x000000);
        double light = relativeLuminance(0xFFFFFF);
        return contrast(dark, surfaceLuminance) >= contrast(light, surfaceLuminance)
                ? 0x000000 : 0xFFFFFF;
    }

    // ------------------------------------------------------------ 1. 底色按档定

    @Test
    public void theDayTierUsesAWhiteBackingAndTheNightTierABlackOne() {
        assertEquals("日间档底是白", 0xFFFFFF, EmptyStateBackdrop.baseRgb(false));
        assertEquals("夜间档底是黑", 0x000000, EmptyStateBackdrop.baseRgb(true));
    }

    @Test
    public void bothTiersUseTheirOwnAlpha() {
        assertEquals("日间档底不透明度", EmptyStateBackdrop.DAY_ALPHA,
                EmptyStateBackdrop.alphaFor(false));
        assertEquals("夜间档底不透明度", EmptyStateBackdrop.NIGHT_ALPHA,
                EmptyStateBackdrop.alphaFor(true));
        assertTrue("底不透明度必须在 0~255", EmptyStateBackdrop.alphaFor(false) <= 255);
    }


    /**
     *
     * <p>改前是 {@code 0xF2}（95%），实拍那一格内部 {@code (243,243,244)}——
     * 几乎纯白、壁纸一点没透出来。规范第 381 行写的是 10% 硬上限，
     * 代码与规范差 9.5 倍，这条断言就是钉住那次偏差的。
     */
    @Test
    public void bothTiersMatchTheSpecAlphaCap() {
        assertEquals("日间档必须等于界面规范 §7 的硬上限 0x1A",
                SPEC_ALPHA, EmptyStateBackdrop.DAY_ALPHA);
        assertEquals("夜间档必须等于界面规范 §7 的硬上限 0x1A",
                SPEC_ALPHA, EmptyStateBackdrop.NIGHT_ALPHA);
        assertEquals("空态格与桌面卡片必须是同一档底厚（同一种玻璃）",
                CardBackdropOpacity.ALPHA_PLAIN, EmptyStateBackdrop.DAY_ALPHA);
    }

    /**
     * 壁纸必须透得出来：合成后的面要<b>明显跟着壁纸走</b>，不是一块常数板。
     *
     * <p>判据：同一张壁纸的明暗两端，合成面亮度差必须 ≥ 一半——
     * 95% 的底只差 5%，那是「白板」；10% 的底差 90%，壁纸原样透出。
     */
    @Test
    public void theBackdropShowsThroughTheEmptyStateCell() {
        double[] black = {0, 0, 0};
        double[] white = {255, 255, 255};
        for (boolean night : new boolean[]{false, true}) {
            int rgb = EmptyStateBackdrop.baseRgb(night);
            int alpha = EmptyStateBackdrop.alphaFor(night);
            int onBlack = (int) Math.round(composite(rgb, alpha, black)[0]);
            int onWhite = (int) Math.round(composite(rgb, alpha, white)[0]);
            assertTrue("档 night=" + night + " 的底把壁纸压没了：合成 " + onBlack
                            + " vs " + onWhite,
                    Math.abs(onWhite - onBlack) >= 127);
        }
    }

    // ------------------------------------------------------------ 3. 字压自己的底：两档都 ≥ 4.5:1

    /**
     * 两档在<b>纯黑 / 纯白壁纸</b>这两个极值上都读得清——<b>按面亮度挑字色之后</b>。
     *
     * 而是「先算面亮度、再在纯黑 / 纯白里挑更清楚的那个」。
     * 底薄了，但字色跟着壁纸走，两档照样过 4.5:1。
     */
    @Test
    public void textStillReachesAaOnTheThinGlassOverAnyWallpaper() {
        double[][] wallpapers = {{0, 0, 0}, {255, 255, 255}, {128, 128, 128}};
        for (boolean night : new boolean[]{false, true}) {
            int rgb = EmptyStateBackdrop.baseRgb(night);
            int alpha = EmptyStateBackdrop.alphaFor(night);
            for (double[] wallpaper : wallpapers) {
                double[] surface = composite(rgb, alpha, wallpaper);
                double surfaceLuminance = luminanceOf((int) Math.round(surface[0]) << 16
                        | (int) Math.round(surface[1]) << 8 | (int) Math.round(surface[2]));
                int ink = inkFor(surfaceLuminance);
                double ratio = contrast(relativeLuminance(ink), surfaceLuminance);
                assertTrue("档 night=" + night + " 压在壁纸 " + (int) wallpaper[0]
                                + " 上，挑出来的字色实测 " + String.format("%.2f", ratio)
                                + ":1，必须 ≥ " + AA, ratio >= AA);
            }
        }
    }
}
