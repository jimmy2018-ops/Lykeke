package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>钉住两件事：
 * <ol>
 *   <li><b>不能整图平均</b>——同一张图上「深树林那一片」与「高光水面那一片」必须给出
 *       两个不同的结论，否则压在深树林上的字还会被判成该用深字，等于没修；</li>
 *   <li><b>不能让极端像素决定结论</b>——一块区域里几个镜面高光或纯黑阴影不该把均值拉偏。</li>
 * </ol>
 *
 * <p>另外覆盖 {@link BackdropInk#bitmapSpan} 的坐标系换算：centerCrop 会把位图放大并居中裁切，
 * 视图坐标与位图坐标不是 1:1，换算错了就等于测错了地方。
 */
public class BackdropInkTest {

    /** 深树林那一片：接近 #101010。 */
    private static final int DARK_FOREST = 0xFF101010;

    /** 高光水面那一片：接近 #F0F0F0。 */
    private static final int BRIGHT_WATER = 0xFFF0F0F0;

    // ---------------- 1. 掐头去尾的均值 ----------------

    @Test
    public void uniformDarkStaysDark() {
        int[] pixels = fill(100, DARK_FOREST);
        double luminance = BackdropInk.trimmedMeanLuminance(pixels, pixels.length);
        assertEquals("整块都是深色时结论必须是深色",
                com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(DARK_FOREST),
                luminance, 1e-9);
    }

    @Test
    public void uniformBrightStaysBright() {
        int[] pixels = fill(100, BRIGHT_WATER);
        double luminance = BackdropInk.trimmedMeanLuminance(pixels, pixels.length);
        assertEquals(com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(BRIGHT_WATER),
                luminance, 1e-9);
    }

    @Test
    public void darkRegionAndBrightRegionGiveDifferentAnswers() {
        // 同一张图上两块区域必须判出两个结论 —— 这条就是「不许整图平均」的断言
        double dark = BackdropInk.trimmedMeanLuminance(fill(400, DARK_FOREST), 400);
        double bright = BackdropInk.trimmedMeanLuminance(fill(400, BRIGHT_WATER), 400);
        assertTrue("深树林那片必须显著暗于水面那片", dark + 0.5 < bright);
    }

    @Test
    public void wholeImageAverageWouldHaveBeenWrong() {
        // 复现「整图平均会选错色」这个反例：半深半亮的整图平均落在中间，
        // 于是深底那片与亮底那片都会被判成同一个色；分区采样则一个深一个亮
        int[] whole = new int[400];
        for (int i = 0; i < 200; i++) {
            whole[i] = DARK_FOREST;
        }
        for (int i = 200; i < 400; i++) {
            whole[i] = BRIGHT_WATER;
        }
        double average = BackdropInk.trimmedMeanLuminance(whole, whole.length);
        double darkPatch = BackdropInk.trimmedMeanLuminance(fill(200, DARK_FOREST), 200);
        double brightPatch = BackdropInk.trimmedMeanLuminance(fill(200, BRIGHT_WATER), 200);
        assertTrue("整图平均落在两块之间", average > darkPatch && average < brightPatch);
        assertTrue("分区采样要能区分开这两块（差值至少 0.5 亮度）",
                brightPatch - darkPatch > 0.5);
    }

    @Test
    public void aFewExtremePixelsDoNotFlipTheVerdict() {
        // 一块以深色为主的区域里混进 10% 的高光像素：掐头去尾后结论仍是深色
        int[] pixels = fill(100, DARK_FOREST);
        for (int i = 0; i < 10; i++) {
            pixels[i] = 0xFFFFFFFF;
        }
        double luminance = BackdropInk.trimmedMeanLuminance(pixels, pixels.length);
        double threshold = com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(DARK_FOREST);
        assertTrue("10% 高光不许把深底判成亮底，实际 " + luminance,
                Math.abs(luminance - threshold) < 0.05);
    }

    @Test
    public void oneShadowPixelDoesNotFlipTheVerdict() {
        // 反向：以亮色为主的区域里混进纯黑阴影
        int[] pixels = fill(100, BRIGHT_WATER);
        for (int i = 0; i < 10; i++) {
            pixels[i] = 0xFF000000;
        }
        double luminance = BackdropInk.trimmedMeanLuminance(pixels, pixels.length);
        double threshold = com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(BRIGHT_WATER);
        assertTrue("10% 纯黑不许把亮底判成深底，实际 " + luminance,
                Math.abs(luminance - threshold) < 0.05);
    }

    // ---------------- 2. 非法 / 边界入参：只返回「采不到」，绝不抛 ----------------

    @Test
    public void noPixelsMeansNoAnswer() {
        // NaN 是契约的一部分：调用方据此走日夜档兜底，而不是拿编出来的数字选色
        assertTrue(Double.isNaN(BackdropInk.trimmedMeanLuminance(null, 0)));
        assertTrue(Double.isNaN(BackdropInk.trimmedMeanLuminance(new int[0], 0)));
        assertTrue(Double.isNaN(BackdropInk.trimmedMeanLuminance(new int[10], 0)));
        assertTrue(Double.isNaN(BackdropInk.trimmedMeanLuminance(new int[10], -5)));
        assertTrue(Double.isNaN(BackdropInk.trimmedMeanLuminance(new int[10], 11)));
    }

    @Test
    public void singlePixelStillAnswers() {
        double luminance = BackdropInk.trimmedMeanLuminance(
                new int[]{BRIGHT_WATER}, 1);
        assertEquals("只有 1 个像素时退回整组均值（掐完就空了）",
                com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(BRIGHT_WATER),
                luminance, 1e-9);
    }

    @Test
    public void onlyTheFirstCountPixelsAreRead() {
        // count 小于数组长度时，尾巴上那些像素不参与（采样缓冲区复用时会这样）
        int[] pixels = {DARK_FOREST, DARK_FOREST, BRIGHT_WATER, BRIGHT_WATER};
        double luminance = BackdropInk.trimmedMeanLuminance(pixels, 2);
        assertEquals(com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(DARK_FOREST),
                luminance, 1e-9);
    }

    @Test
    public void medianResistsAsymmetricHighlightStripe() {
        // 85% 深底 + 15% 高光带：掐头去尾只切 10% 时均值会被高光拉偏，中位数仍落在深底侧
        int[] pixels = fill(100, DARK_FOREST);
        for (int i = 0; i < 15; i++) {
            pixels[i] = 0xFFFFFFFF;
        }
        double median = BackdropInk.medianLuminance(pixels, pixels.length);
        double dark = com.lykeke.launcher.daynight.InkOnBackdrop.relativeLuminance(DARK_FOREST);
        assertEquals("多数像素为深底时中位数应忠实反映深底", dark, median, 1e-9);
    }

    @Test
    public void medianHandlesEvenAndInvalidCounts() {
        int[] two = {0xFF000000, 0xFFFFFFFF};
        assertEquals(0.5, BackdropInk.medianLuminance(two, 2), 1e-9);
        assertTrue(Double.isNaN(BackdropInk.medianLuminance(null, 0)));
        assertTrue(Double.isNaN(BackdropInk.medianLuminance(two, 0)));
        assertTrue(Double.isNaN(BackdropInk.medianLuminance(two, 3)));
    }

    // ---------------- 3. centerCrop 坐标系换算 ----------------

    @Test
    public void identicalAspectMapsOneToOne() {
        // 1080×600 的图铺 1080×600 的屏：不缩放，视图坐标就是位图坐标
        int[] span = BackdropInk.bitmapSpan(0, 100, 0, 1080, 1080);
        assertNotNull(span);
        assertEquals(0, span[0]);
        assertEquals("100 个视图像素对应 100 个位图像素", 100, span[1]);
    }

    @Test
    public void upscaledBitmapMapsProportionally() {
        // 1080×600 的图铺 1024×600：按高铺满，宽度溢出居中裁切，缩放比 = 1080/1024
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(1080, 600, 1024, 600);
        int[] span = BackdropInk.bitmapSpan(10, 110, dst.left, dst.width(), 1080);
        assertNotNull(span);
        double expected = 100 * (1080.0 / dst.width());
        assertEquals("视图上 100 像素要换算成位图上的等比长度",
                expected, span[1], 1.0);
    }

    @Test
    public void spanIsClampedInsideTheBitmap() {
        // 区域贴到视图最左边 / 最右边：换算后不许越出 [0, bitmapSize]
        int[] left = BackdropInk.bitmapSpan(-50, 10, 0, 1024, 1080);
        assertNotNull(left);
        assertEquals("越界起点钳到 0", 0, left[0]);
        int[] right = BackdropInk.bitmapSpan(1000, 2000, 0, 1024, 1080);
        assertNotNull(right);
        assertTrue("终点不许超出位图宽", right[0] + right[1] <= 1080);
    }

    @Test
    public void degenerateSpanMeansNoRegion() {
        // 布局没测量完 / 位图还没解出来：返回 null，调用方走兜底
        assertNull(BackdropInk.bitmapSpan(0, 100, 0, 1024, 0));
        assertNull(BackdropInk.bitmapSpan(0, 100, 0, 0, 1080));
        assertNull(BackdropInk.bitmapSpan(100, 100, 0, 1024, 1080));
        assertNull(BackdropInk.bitmapSpan(200, 100, 0, 1024, 1080));
    }

    @Test
    public void everySpanHasAtLeastOnePixel() {
        // 极窄的区域也不许算出长度 0：长度 0 的采样永远得不到结论
        for (int width = 1; width <= 8; width++) {
            int[] span = BackdropInk.bitmapSpan(100, 100 + width, 0, 1024, 1080);
            assertNotNull(span);
            assertTrue("宽 " + width + " 的视图区域换算后至少 1 个位图像素", span[1] >= 1);
        }
    }

    // ---------------- 工具 ----------------

    private static int[] fill(int count, int argb) {
        int[] pixels = new int[count];
        java.util.Arrays.fill(pixels, argb);
        return pixels;
    }
}
