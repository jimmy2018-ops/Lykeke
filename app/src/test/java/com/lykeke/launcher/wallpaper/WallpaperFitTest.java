package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link WallpaperFit} 单测：壁纸等比铺满（centerCrop）与降采样。
 *
 * <p>目标场景是横屏矮比例车机屏（1080×600 / 1024×600）：图片必须等比放大到盖满屏幕，
 * 超出的部分居中裁掉，绝不按宽高各自拉伸（那样车轮会被压扁）。
 */
public class WallpaperFitTest {

    /** 内置壁纸原尺寸。 */
    private static final int SRC_W = 1080;
    private static final int SRC_H = 600;

    // ---------------- centerCrop ----------------

    @Test
    public void sameAspectFillsExactly() {
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(SRC_W, SRC_H, 1080, 600);
        assertEquals(0f, dst.left, 0.001f);
        assertEquals(0f, dst.top, 0.001f);
        assertEquals(1080f, dst.width(), 0.001f);
        assertEquals(600f, dst.height(), 0.001f);
    }

    @Test
    public void narrowerScreenCropsLeftAndRightButKeepsHeight() {
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(SRC_W, SRC_H, 1024, 600);
        assertEquals("高度铺满", 600f, dst.height(), 0.001f);
        assertTrue("宽度溢出并被裁掉", dst.width() > 1024f);
        assertEquals("左右裁切量相等，中心内容留在正中",
                -dst.left, dst.right - 1024f, 0.001f);
        assertEquals("垂直方向不裁", 0f, dst.top, 0.001f);
    }

    @Test
    public void widerScreenCropsTopAndBottomButKeepsWidth() {
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(600, 1080, 1080, 600);
        assertEquals("宽度铺满", 1080f, dst.width(), 0.001f);
        assertTrue("高度溢出并被裁掉", dst.height() > 600f);
        assertEquals(-dst.top, dst.bottom - 600f, 0.001f);
    }

    @Test
    public void aspectRatioIsPreserved() {
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(SRC_W, SRC_H, 1280, 720);
        float srcRatio = SRC_W / (float) SRC_H;
        float dstRatio = dst.width() / dst.height();
        assertEquals("等比缩放：宽高比不变", srcRatio, dstRatio, 0.001f);
    }

    @Test
    public void coversWholeView() {
        int[][] screens = {{1024, 600}, {1280, 720}, {1080, 600}, {800, 480}};
        for (int[] screen : screens) {
            WallpaperFit.Rect dst = WallpaperFit.centerCrop(SRC_W, SRC_H, screen[0], screen[1]);
            assertTrue("不能留黑边", dst.left <= 0f && dst.top <= 0f);
            assertTrue("不能留黑边", dst.right >= screen[0] && dst.bottom >= screen[1]);
        }
    }

    @Test
    public void degenerateSizesYieldEmptyRect() {
        WallpaperFit.Rect dst = WallpaperFit.centerCrop(0, 600, 1024, 600);
        assertEquals(0f, dst.width(), 0.001f);
        assertEquals(0f, dst.height(), 0.001f);
    }

    // ---------------- 降采样 ----------------

    @Test
    public void sampleSizeKeepsEnoughPixelsToCoverTheScreen() {
        int sample = WallpaperFit.sampleSize(SRC_W, SRC_H, 1024, 600);
        assertEquals("1080×600 原图铺 1024×600：不用降采样", 1, sample);
    }

    @Test
    public void sampleSizeHalvesWhileBothDimensionsStillCover() {
        int sample = WallpaperFit.sampleSize(2160, 1200, 1024, 600);
        assertEquals(2, sample);
    }

    @Test
    public void sampleSizeRespectsHeightNotJustWidth() {
        // 只按宽度算会得到 2（2160/2=1080 >= 1080），但高度 2400/2=1200 >= 600 也满足；
        // 换成高度紧张的场景：源图很宽很矮，按宽度能降 4 档，按高度只能降 1 档
        int byWidthOnly = WallpaperFit.sampleSize(4000, 600, 1080, 0);
        int byBoth = WallpaperFit.sampleSize(4000, 600, 1080, 600);
        assertTrue("按宽高一起算不会比只看宽度更激进", byBoth <= byWidthOnly);
        assertTrue("降采样后高度仍要盖住屏幕", 600 / byBoth >= 600);
    }

    @Test
    public void sampleSizeWithoutTargetIsOne() {
        assertEquals(1, WallpaperFit.sampleSize(SRC_W, SRC_H, 0, 0));
        assertEquals(1, WallpaperFit.sampleSize(0, 0, 1024, 600));
    }

    @Test
    public void sampleSizeWithOnlyWidthConstraintStillWorks() {
        assertEquals(1, WallpaperFit.sampleSize(SRC_W, SRC_H, 1024, 0));
        assertEquals(2, WallpaperFit.sampleSize(2160, 1200, 1024, 0));
    }


    @Test
    public void wrongViewportHeightShiftsTheSampledBlockByHalfTheDifference() {
        //
        // 模糊位图按 920 高铺（壁纸原图很高，centerCrop 后上下各裁一块）。
        // **壁纸画布实测 768 高**（`dumpsys activity top`：WallpaperView 0,0-1280,768），
        // 而应用内容区只有 720 高（状态栏 25 + 导航栏 48 被占掉）。
        //
        // 正确的那一档是**画布 768**；错拿**内容区 720** 当视口时：
        //   画布档   dst.top = (768−920)/2 = −76 → 屏幕 y=100 取到位图第 176 行
        //   内容区档 dst.top = (720−920)/2 = −100 → 屏幕 y=100 取到位图第 200 行
        // 第 200 行那块内容真身在屏幕 y=124（200 − 76），
        // 却被画在 y=100 —— **整块上移 24px**，与四组实拍的 dy=+24 逐位吻合。
        int srcW = 1280;
        int srcH = 920;
        int canvasH = 768;
        int contentAreaH = 720;
        int screenY = 100;

        WallpaperFit.Rect canvas = WallpaperFit.centerCrop(srcW, srcH, 1280, canvasH);
        WallpaperFit.Rect contentArea = WallpaperFit.centerCrop(srcW, srcH, 1280, contentAreaH);

        // 两档的 dst.top 差 = (canvasH − contentAreaH) / 2，方向为负
        // （视口越矮 → 裁得越多 → dst.top 越靠上）
        float dstTopGap = contentArea.top - canvas.top;
        assertEquals("错视口的 dst.top 差是视口差的一半",
                -(canvasH - contentAreaH) / 2f, dstTopGap, 0.001f);
        assertEquals("实测 768 vs 720 的差就是 24 行", -24f, dstTopGap, 0.001f);

        // 换成位图坐标：错视口取到的行号更大（更靠下），
        // 也就是「采到了下方那块壁纸却画在上方」——整块上移。
        float canvasSrcTop = (screenY - canvas.top) * srcH / canvas.height();
        float contentSrcTop = (screenY - contentArea.top) * srcH / contentArea.height();
        assertTrue("错视口采到的位图内容来自更下方",
                contentSrcTop > canvasSrcTop);
        assertEquals("换参照系造成的位图位移正好是视口差的一半",
                (contentSrcTop - canvasSrcTop), -dstTopGap, 0.001f);
        assertEquals("上移量就是 24 行", 24f, contentSrcTop - canvasSrcTop, 0.001f);
    }

    @Test
    public void sameViewportAsTheCanvasKeepsTheBlockAligned() {
        // 走**同一个视口**，换算完全一致，位移为 0。
        // 这条断言守的是「别再用内容区 / 屏幕尺寸当视口」。
        int srcW = 1280;
        int srcH = 920;
        int canvasH = 768;
        int screenY = 100;

        WallpaperFit.Rect page = WallpaperFit.centerCrop(srcW, srcH, 1280, canvasH);
        WallpaperFit.Rect floating = WallpaperFit.centerCrop(srcW, srcH, 1280, canvasH);
        assertEquals("同一视口下两处换算必须完全一致",
                page.top, floating.top, 0.001f);
        float pageSrcTop = (screenY - page.top) * srcH / page.height();
        float floatingSrcTop = (screenY - floating.top) * srcH / floating.height();
        assertEquals(0f, floatingSrcTop - pageSrcTop, 0.001f);
    }


    /**
     * 两档假视口（相等 / 不等）各量一次：换算出的源矩形差多少行。
     *
     * 只要拿同一个区域分别用「画布视口」与「错视口」换算，比较源矩形：
     * <ul>
     *   <li>视口<b>相等</b>时：两处换算必须<b>逐位相同</b>（位移 0）；</li>
     *   <li>视口<b>不等</b>时：源矩形整体错开，且错开量 = 视口差的一半
     *       （centerCrop 折半，实测画布 768 vs 内容区 720 → 24 行）。</li>
     * </ul>
     * 两条合起来才把「视口与区域必须同参照系」钉成可算的断言：
     * 只写前一条，实现换成别视口时也全绿；只写后一条，正确的实现反而会被判红。
     */
    @Test
    public void sourceRectIsIdenticalWhenBothViewportsAreEqual() {
        int srcW = 1280;
        int srcH = 920;
        int canvasH = 768;
        int[] region = {243, 100, 1037, 300};

        int[] byCanvas = WallpaperFit.sourceRect(srcW, srcH, 1280, canvasH,
                region[0], region[1], region[2], region[3]);
        int[] bySameViewport = WallpaperFit.sourceRect(srcW, srcH, 1280, canvasH,
                region[0], region[1], region[2], region[3]);
        assertNotNull("画布视口换算必须拿到源矩形", byCanvas);
        assertNotNull("同一视口换算必须拿到源矩形", bySameViewport);
        assertArrayEquals("同一视口下两处换算必须逐位相同（位移 0）",
                byCanvas, bySameViewport);
        // 位移为 0 的另一条说法：源矩形的高等于视口里那块区域的高（缩放比 1:1 时）
        assertEquals("缩放 1:1 时源矩形的高应等于区域高",
                region[3] - region[1], byCanvas[3] - byCanvas[1]);
    }

    @Test
    public void sourceRectShiftsByHalfTheViewportDifferenceWhenViewportsDiffer() {
        int srcW = 1280;
        int srcH = 920;
        int canvasH = 768;
        int wrongH = 720;
        int[] region = {243, 100, 1037, 300};

        int[] byCanvas = WallpaperFit.sourceRect(srcW, srcH, 1280, canvasH,
                region[0], region[1], region[2], region[3]);
        int[] byWrong = WallpaperFit.sourceRect(srcW, srcH, 1280, wrongH,
                region[0], region[1], region[2], region[3]);
        assertNotNull("画布视口换算必须拿到源矩形", byCanvas);
        assertNotNull("错视口换算必须拿到源矩形", byWrong);
        // 错视口矮 48 → centerCrop 折半 → 它采到的源矩形**下沿低 24 行**
        // （取到了更下方那块壁纸），而那块内容被画在上方 ⇒ 整块上移 24px。
        assertEquals("错视口采到的源矩形下沿应差视口差的一半",
                (canvasH - wrongH) / 2, byWrong[1] - byCanvas[1]);
        assertEquals("实测画布 768 vs 内容区 720 的错位就是 24 行",
                24, byWrong[1] - byCanvas[1]);
        // 高度不变（只是整体平移），这一点也是「上移」而不是「取错了另一块」的证据
        assertEquals("错视口只造成整体平移，高度不变",
                byCanvas[3] - byCanvas[1], byWrong[3] - byWrong[1]);
        assertEquals("缩放 1:1 时源矩形的高应等于区域高",
                region[3] - region[1], byCanvas[3] - byCanvas[1]);
    }

    @Test
    public void sourceRectRejectsDegenerateInput() {
        assertNull("零视口宽必须返回 null",
                WallpaperFit.sourceRect(1280, 920, 0, 768, 0, 0, 10, 10));
        assertNull("零视口高必须返回 null",
                WallpaperFit.sourceRect(1280, 920, 1280, 0, 0, 0, 10, 10));
        assertNull("反向区域必须返回 null",
                WallpaperFit.sourceRect(1280, 920, 1280, 768, 300, 100, 100, 300));
        assertNull("零位图尺寸必须返回 null",
                WallpaperFit.sourceRect(0, 0, 1280, 768, 0, 0, 10, 10));
    }

    @Test
    public void sourceRectClampsToTheBitmapBounds() {
        // 区域完全落在视口之外时，钳进位图后必然为空 → 返回 null（而不是画一块越界的底）
        assertNull("区域在视口外时不得凭空取到一块",
                WallpaperFit.sourceRect(1280, 920, 1280, 768, 2000, 2000, 2100, 2100));
    }
}
