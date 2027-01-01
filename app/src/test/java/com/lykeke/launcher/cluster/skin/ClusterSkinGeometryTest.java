package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinGeometry} 纯几何 / 角度 / 缩放 / 卡片可见坐标单测（全用 float[]，不碰 Android 类型）。
 */
public class ClusterSkinGeometryTest {

    private static final float EPS = 1e-3f;
    private static final float[] EMPTY_RECT = {0f, 0f, 0f, 0f};

    @Test
    public void scaleIsUniformContainAndCentersWithLetterboxPadding() {
        // 1920×720：基准画布，比值 1，零偏移
        assertEquals(1f, ClusterSkinGeometry.scaleFor(1920, 720), EPS);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1920, 720), EPS);
        assertEquals(0f, ClusterSkinGeometry.offsetYFor(1920, 720), EPS);

        // 1280×720：宽比 0.6667 < 高比 1，按宽缩，水平无留白、纵向居中留白
        assertEquals(1280f / 1920f, ClusterSkinGeometry.scaleFor(1280, 720), EPS);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1280, 720), EPS);
        assertEquals((720f - 720f * (1280f / 1920f)) / 2f,
                ClusterSkinGeometry.offsetYFor(1280, 720), EPS);

        // 1024×600：宽比 0.5333 = 高比 0.8333 中的小者，按宽缩，横向刚好满、纵向留白
        float expectedScale = 1024f / 1920f;
        assertEquals(expectedScale, ClusterSkinGeometry.scaleFor(1024, 600), EPS);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1024, 600), EPS);
        assertEquals((600f - 720f * expectedScale) / 2f,
                ClusterSkinGeometry.offsetYFor(1024, 600), EPS);

        // 1600×720：宽比 0.8333 < 高比 1，按宽缩，纵向居中留白
        assertEquals(1600f / 1920f, ClusterSkinGeometry.scaleFor(1600, 720), EPS);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(1600, 720), EPS);
        assertEquals((720f - 720f * (1600f / 1920f)) / 2f,
                ClusterSkinGeometry.offsetYFor(1600, 720), EPS);

        // 非正尺寸一律归零（不除零、不返回负 scale）
        assertEquals(0f, ClusterSkinGeometry.scaleFor(0, 720), EPS);
        assertEquals(0f, ClusterSkinGeometry.scaleFor(1920, 0), EPS);
        assertEquals(0f, ClusterSkinGeometry.offsetXFor(0, 0), EPS);
        assertEquals(0f, ClusterSkinGeometry.offsetYFor(-5, 10), EPS);
    }

    @Test
    public void bothSideCardsStayInsideTheVisibleWidthOnEverySupportedDisplay() {
        int[][] displays = {{1920, 720}, {1280, 720}, {1024, 600}, {1600, 720}};
        float[] out = new float[3];
        for (int[] d : displays) {
            int w = d[0];
            int h = d[1];
            assertTrue("支持的副屏必须能算变换：" + w + "x" + h,
                    ClusterSkinGeometry.viewportTransform(w, h, out));
            float scale = out[0];
            float dx = out[1];
            float dy = out[2];
            String tag = w + "x" + h;

            assertTrue(tag + " 的 scale 必须为正", scale > 0f);
            assertTrue(tag + " 的 dx 必须非负（不裁切）", dx >= -EPS);
            assertTrue(tag + " 的 dy 必须非负（不裁切）", dy >= -EPS);
            assertTrue(tag + " 逻辑画布不得比屏宽更宽",
                    ClusterSkinGeometry.BASE_WIDTH * scale <= w + EPS);
            assertTrue(tag + " 逻辑画布不得比屏高更高",
                    ClusterSkinGeometry.BASE_HEIGHT * scale <= h + EPS);

            // 左右卡（60..420 与 1500..1860）缩完加偏移必须全部落在 [0, w] 内
            float leftCardLeft = dx + ClusterSkinGeometry.LEFT_CARD_LEFT * scale;
            float leftCardRight = dx + ClusterSkinGeometry.LEFT_CARD_RIGHT * scale;
            float rightCardLeft = dx + ClusterSkinGeometry.RIGHT_CARD_LEFT * scale;
            float rightCardRight = dx + ClusterSkinGeometry.RIGHT_CARD_RIGHT * scale;
            assertEquals(tag + " 左卡左缘", 60f * scale + dx, leftCardLeft, EPS);
            assertEquals(tag + " 左卡右缘", 420f * scale + dx, leftCardRight, EPS);
            assertEquals(tag + " 右卡左缘", 1500f * scale + dx, rightCardLeft, EPS);
            assertEquals(tag + " 右卡右缘", 1860f * scale + dx, rightCardRight, EPS);
            assertTrue(tag + " 左卡左缘越界：" + leftCardLeft, leftCardLeft >= -EPS);
            assertTrue(tag + " 右卡右缘越界：" + rightCardRight, rightCardRight <= w + EPS);
            assertTrue(tag + " 左卡右缘必须仍在右卡左缘左侧", leftCardRight < rightCardLeft);

            // 轨道带（120..600）纵向同样不得越界
            float bandTop = dy + ClusterSkinGeometry.TRACK_TOP * scale;
            float bandBottom = dy + ClusterSkinGeometry.TRACK_BOTTOM * scale;
            assertTrue(tag + " 轨道带上缘越界", bandTop >= -EPS);
            assertTrue(tag + " 轨道带下缘越界：" + bandBottom, bandBottom <= h + EPS);
        }
    }

    @Test
    public void viewportTransformWritesTripleAndGuardsBadBuffers() {
        float[] out = new float[3];
        assertTrue(ClusterSkinGeometry.viewportTransform(1280, 720, out));
        assertArrayEquals(new float[]{1280f / 1920f, 0f, 120f}, out, EPS);
        assertTrue(ClusterSkinGeometry.viewportTransform(1024, 600, out));
        assertEquals(1024f / 1920f, out[0], EPS);
        assertEquals(0f, out[1], EPS);
        assertEquals((600f - 720f * (1024f / 1920f)) / 2f, out[2], EPS);
        assertFalse(ClusterSkinGeometry.viewportTransform(100, 100, new float[2]));
        assertFalse(ClusterSkinGeometry.viewportTransform(100, 100, null));
        assertTrue(ClusterSkinGeometry.viewportTransform(100, 100, out));
        assertEquals(100f / 1920f, out[0], EPS);
        assertEquals(0f, out[1], EPS);
        assertEquals((100f - 720f * (100f / 1920f)) / 2f, out[2], EPS);
    }

    @Test
    public void tickBitmapCacheAndLogicalTextSizeShareTheSameScale() {
        int[][] displays = {{1920, 720}, {1280, 720}, {1024, 600}, {1600, 720}};
        for (int[] d : displays) {
            float scale = ClusterSkinGeometry.scaleFor(d[0], d[1]);
            String tag = d[0] + "x" + d[1];

            // 刻度缓存位图边长 = 420 * scale，封顶 TICK_BITMAP_MAX_PX；4MB 是 ARGB_8888 的硬上限
            int px = Math.max(1, Math.min(ClusterSkinGeometry.TICK_BITMAP_MAX_PX,
                    Math.round(ClusterSkinGeometry.TICK_BITMAP_LOGICAL * scale)));
            long bytes = 4L * px * px;
            assertTrue(tag + " 刻度缓存 " + bytes + " 字节超出 4MB",
                    bytes <= 4L * 1024 * 1024);
            assertTrue(tag + " 刻度缓存边长必须 <= 1024px",
                    px <= ClusterSkinGeometry.TICK_BITMAP_MAX_PX);

            // 折字号与画布同口径：逻辑字号 * scale 必须回到原始 sp 对应的物理像素
            float physical = 52f;
            float logical = ClusterSkinGeometry.logicalTextSize(physical, scale);
            assertEquals(tag + " 折字号与缩放必须同口径", physical, logical * scale, EPS);
        }
        assertEquals(52f, ClusterSkinGeometry.logicalTextSize(52f, 0f), EPS);
    }

    @Test
    public void displaySupportThresholdIsExactly1024By600() {
        assertTrue(ClusterSkinGeometry.isDisplaySupported(1024, 600));
        assertTrue(ClusterSkinGeometry.isDisplaySupported(1920, 720));
        assertFalse(ClusterSkinGeometry.isDisplaySupported(1023, 600));
        assertFalse(ClusterSkinGeometry.isDisplaySupported(1024, 599));
        assertFalse(ClusterSkinGeometry.isDisplaySupported(0, 0));
    }

    @Test
    public void arcAngleConventionOpensUpwardAndClockwiseAt270Span() {
        assertEquals(270f, ClusterSkinGeometry.ARC_SPAN_DEG, EPS);
        assertEquals(-90f, ClusterSkinGeometry.OPENING_CENTER_DEG, EPS);
        assertEquals(280f, ClusterSkinGeometry.RING_DIAMETER, EPS);
        assertEquals(10f, ClusterSkinGeometry.RING_STROKE, EPS);
        assertEquals(0f, ClusterSkinGeometry.progressSweepDegrees(0f), EPS);
        assertEquals(135f, ClusterSkinGeometry.progressSweepDegrees(100f), EPS);
        assertEquals(270f, ClusterSkinGeometry.progressSweepDegrees(200f), EPS);
        assertEquals(270f, ClusterSkinGeometry.progressSweepDegrees(250f), EPS);
        assertEquals(270f, ClusterSkinGeometry.progressSweepDegrees(1000f), EPS);
        assertEquals(0f, ClusterSkinGeometry.progressSweepDegrees(-30f), EPS);
        assertEquals(0f, ClusterSkinGeometry.progressSweepDegrees(Float.NaN), EPS);

        float[] pt = new float[2];
        float start = ClusterSkinGeometry.arcEndAngleDegrees(0f);
        ClusterSkinGeometry.pointOnCircle(960f, 360f, 140f, start, pt);
        assertTrue("起点在右上（x>cx 且 y<cy）", pt[0] > 960f && pt[1] < 360f);

        float mid = ClusterSkinGeometry.arcEndAngleDegrees(0.5f);
        assertEquals(90f, mid, EPS);
        ClusterSkinGeometry.pointOnCircle(960f, 360f, 140f, mid, pt);
        assertEquals(960f, pt[0], EPS);
        assertTrue("半量程在正下 6 点方向", pt[1] > 360f);

        float full = ClusterSkinGeometry.arcEndAngleDegrees(1f);
        assertEquals(225f, full, EPS);
        ClusterSkinGeometry.pointOnCircle(960f, 360f, 140f, full, pt);
        assertTrue("终点在左上，与右上起点关于竖直中线对称", pt[0] < 960f && pt[1] < 360f);

        ClusterSkinGeometry.pointOnCircle(960f, 360f, 140f, ClusterSkinGeometry.OPENING_CENTER_DEG, pt);
        assertEquals(960f, pt[0], EPS);
        assertEquals(220f, pt[1], EPS);
        assertFalse(ClusterSkinGeometry.pointOnCircle(0, 0, 1, 0, new float[1]));
    }

    @Test
    public void allElevenTicksStayOutsideTopOpeningAndMajorsAre12Dp() {
        float[] pt = new float[2];
        for (int speed = 0; speed <= 200; speed += 20) {
            float angle = ClusterSkinGeometry.angleForSpeed(speed);
            ClusterSkinGeometry.pointOnCircle(960f, 360f, 160f, angle, pt);
            boolean nearTopCenter = Math.abs(pt[0] - 960f) < 60f && pt[1] < 360f;
            assertFalse("刻度不得落在正上 90° 开口内: speed=" + speed, nearTopCenter);
            assertEquals(ClusterSkinGeometry.TICK_OUTER_RADIUS - (ClusterSkinGeometry.isMajorTickKmh(speed) ? 12f : 6f),
                    ClusterSkinGeometry.tickInnerRadius(ClusterSkinGeometry.isMajorTickKmh(speed)), EPS);
        }
        assertTrue(ClusterSkinGeometry.isMajorTickKmh(0));
        assertTrue(ClusterSkinGeometry.isMajorTickKmh(40));
        assertTrue(ClusterSkinGeometry.isMajorTickKmh(200));
        assertFalse(ClusterSkinGeometry.isMajorTickKmh(20));
        assertFalse(ClusterSkinGeometry.isMajorTickKmh(100));
        assertFalse(ClusterSkinGeometry.isMajorTickKmh(-40));
        assertEquals(6f, ClusterSkinGeometry.TICK_MINOR_LENGTH, EPS);
        assertEquals(2f, ClusterSkinGeometry.TICK_WIDTH, EPS);
        long maxBitmapBytes = (long) ClusterSkinGeometry.TICK_BITMAP_MAX_PX * ClusterSkinGeometry.TICK_BITMAP_MAX_PX * 4L;
        assertTrue("刻度缓存 Bitmap 字节数不得超过 §6.3 的 8 MB 上限", maxBitmapBytes <= 8L * 1024L * 1024L);
        assertEquals(4L * 1024L * 1024L, maxBitmapBytes);
    }

    @Test
    public void laneCellRectsAre96By160Gap12AndRespect24DpInnerInset() {
        assertEquals(0, ClusterSkinGeometry.visibleLaneCount(0));
        assertEquals(1, ClusterSkinGeometry.visibleLaneCount(1));
        assertEquals(3, ClusterSkinGeometry.visibleLaneCount(3));
        assertEquals(3, ClusterSkinGeometry.visibleLaneCount(5));
        assertEquals(3, ClusterSkinGeometry.MAX_VISIBLE_LANES);

        float[] cell = new float[4];
        for (int n = 1; n <= 5; n++) {
            int count = ClusterSkinGeometry.visibleLaneCount(n);
            float lastRight = Float.NaN;
            for (int i = 0; i < count; i++) {
                assertTrue(ClusterSkinGeometry.laneCellRect(n, i, cell));
                assertEquals(96f, cell[2] - cell[0], EPS);
                assertEquals(160f, cell[3] - cell[1], EPS);
                assertTrue(cell[0] >= ClusterSkinGeometry.LANE_INNER_LEFT - EPS);
                assertTrue(cell[2] <= ClusterSkinGeometry.LEFT_CARD_RIGHT - ClusterSkinGeometry.LANE_INNER_INSET + EPS);
                assertTrue(cell[1] >= ClusterSkinGeometry.LEFT_CARD_TOP);
                assertTrue(cell[3] <= ClusterSkinGeometry.TRACK_BOTTOM);
                if (i > 0) {
                    assertEquals(12f, cell[0] - lastRight, EPS);
                }
                lastRight = cell[2];
            }
        }
        float[] three0 = new float[4];
        float[] three2 = new float[4];
        ClusterSkinGeometry.laneCellRect(3, 0, three0);
        ClusterSkinGeometry.laneCellRect(3, 2, three2);
        assertEquals(ClusterSkinGeometry.LANE_INNER_LEFT, three0[0], EPS);
        assertEquals(ClusterSkinGeometry.LEFT_CARD_RIGHT - ClusterSkinGeometry.LANE_INNER_INSET, three2[2], EPS);
    }

    @Test
    public void laneCellRectGuardsOutOfRangeAndBadBuffers() {
        assertFalse(ClusterSkinGeometry.laneCellRect(0, 0, new float[4]));
        assertFalse(ClusterSkinGeometry.laneCellRect(3, -1, new float[4]));
        float[] out = {1f, 2f, 3f, 4f};
        assertFalse(ClusterSkinGeometry.laneCellRect(3, 3, out));
        assertArrayEquals(EMPTY_RECT, out, EPS);
        out[0] = 9f;
        assertFalse(ClusterSkinGeometry.laneCellRect(3, 0, new float[3]));
        assertFalse(ClusterSkinGeometry.laneCellRect(3, 0, null));
        assertTrue(ClusterSkinGeometry.isLaneRecommended(0b10, 1));
        assertFalse(ClusterSkinGeometry.isLaneRecommended(0b10, 0));
        assertFalse(ClusterSkinGeometry.isLaneRecommended(0b10, -1));
        assertFalse(ClusterSkinGeometry.isLaneRecommended(0b10, 31));
    }

    @Test
    public void cardRectsMatch260_200_480AndCenteredLyricOnlyLayout() {
        float[] r = new float[4];
        ClusterSkinState both = ClusterSkinState.builder().navActive(true).lyricText("la").build();
        assertTrue(ClusterSkinGeometry.leftCardRect(both, r));
        assertArrayEquals(new float[]{60f, 120f, 420f, 600f}, r, EPS);
        assertTrue(ClusterSkinGeometry.navCardRect(both, r));
        assertArrayEquals(new float[]{1500f, 120f, 1860f, 380f}, r, EPS);
        float[] navBottom = {r[0], r[1], r[2], r[3]};
        assertTrue(ClusterSkinGeometry.lyricCardRect(both, r));
        assertArrayEquals(new float[]{1500f, 400f, 1860f, 600f}, r, EPS);
        assertEquals(20f, r[1] - navBottom[3], EPS);

        ClusterSkinState navOnly = both.toBuilder().lyricText("").build();
        assertTrue(ClusterSkinGeometry.navCardRect(navOnly, r));
        assertArrayEquals(new float[]{1500f, 120f, 1860f, 600f}, r, EPS);
        assertFalse(ClusterSkinGeometry.lyricCardRect(navOnly, r));
        assertArrayEquals(EMPTY_RECT, r, EPS);

        ClusterSkinState lyricOnly = both.toBuilder().navActive(false).build();
        assertFalse(ClusterSkinGeometry.leftCardRect(lyricOnly, r));
        assertArrayEquals(EMPTY_RECT, r, EPS);
        assertFalse(ClusterSkinGeometry.navCardRect(lyricOnly, r));
        assertTrue(ClusterSkinGeometry.lyricCardRect(lyricOnly, r));
        assertArrayEquals(new float[]{1500f, 230f, 1860f, 490f}, r, EPS);
        assertEquals(360f, (r[1] + r[3]) / 2f, EPS);

        ClusterSkinState neither = lyricOnly.toBuilder().lyricText("").build();
        assertEquals(0, ClusterSkinGeometry.cardVisibilityMask(neither));
        assertFalse(ClusterSkinGeometry.leftCardRect(neither, r));
        assertFalse(ClusterSkinGeometry.navCardRect(neither, r));
        assertFalse(ClusterSkinGeometry.lyricCardRect(neither, r));
        assertFalse(ClusterSkinGeometry.leftCardRect(null, r));
        assertFalse(ClusterSkinGeometry.navCardRect(both, new float[2]));
        assertFalse(ClusterSkinGeometry.lyricCardRect(both, null));
    }

    @Test
    public void cardVisibilityMaskAndFadeAlphaFactorBehaveCorrectly() {
        ClusterSkinState both = ClusterSkinState.builder().navActive(true).lyricText("la").build();
        assertEquals(7, ClusterSkinGeometry.cardVisibilityMask(both));
        assertEquals(7, ClusterSkinGeometry.cardVisibilityMask(both.toBuilder().laneCount(0).build()));
        assertEquals(3, ClusterSkinGeometry.cardVisibilityMask(both.toBuilder().lyricText("").build()));
        assertEquals(4, ClusterSkinGeometry.cardVisibilityMask(both.toBuilder().navActive(false).build()));

        int argb = 0x80408020;
        int half = ClusterSkinGeometry.applyAlphaFactor(argb, 0.5f);
        assertEquals(argb & 0x00FFFFFF, half & 0x00FFFFFF);
        assertEquals(0x40, (half >>> 24) & 0xFF);
        assertEquals(argb, ClusterSkinGeometry.applyAlphaFactor(argb, 1f));
        assertEquals(0x00408020, ClusterSkinGeometry.applyAlphaFactor(argb, 0f));
        assertEquals(argb, ClusterSkinGeometry.applyAlphaFactor(argb, 2f));
    }

    @Test
    public void fontScaleCompensationKeepsPhysicalSpUnscaledAndMeasureStable() {
        float[] scales = {0.5f, 600f / 720f, 1f, 1.5f};
        for (float s : scales) {
            float logical52 = ClusterSkinGeometry.logicalTextSize(52f, s);
            assertEquals(52f, logical52 * s, EPS);
        }
        assertEquals(52f, ClusterSkinGeometry.logicalTextSize(52f, 0f), EPS);
        assertEquals(52f, ClusterSkinGeometry.SPEED_TEXT_SP, EPS);
        assertEquals(32f, ClusterSkinGeometry.TOP_SLOT_SP, EPS);
        assertEquals(16f, ClusterSkinGeometry.UNIT_SP, EPS);
        assertEquals(20f, ClusterSkinGeometry.ROAD_NAME_SP, EPS);
        assertEquals(16f, ClusterSkinGeometry.LYRIC_SP, EPS);

        assertEquals(800, ClusterSkinGeometry.stableMeasureSize(800, true, false, 1920));
        assertEquals(800, ClusterSkinGeometry.stableMeasureSize(800, false, true, 1920));
        assertEquals(1920, ClusterSkinGeometry.stableMeasureSize(800, false, false, 1920));
        assertEquals(0, ClusterSkinGeometry.stableMeasureSize(-5, false, true, 1920));
    }

    @Test
    public void baselinesAndLyricProgressBarHonorSpacingAndClamping() {
        assertEquals(108f, ClusterSkinGeometry.centerBaseline(100f, -20f, 4f), EPS);
        float unitBase = ClusterSkinGeometry.unitBaselineBelow(130f, 5f, -12f);
        assertEquals(151f, unitBase, EPS);
        assertEquals(4f, (unitBase + (-12f)) - (130f + 5f), EPS);

        float[] card = {1500f, 400f, 1860f, 600f};
        float[] track = new float[4];
        float[] fill = new float[4];
        assertTrue(ClusterSkinGeometry.lyricBarRects(card, 0.5f, track, fill));
        assertEquals(1516f, track[0], EPS);
        assertEquals(1844f, track[2], EPS);
        assertEquals(328f, track[2] - track[0], EPS);
        assertEquals(4f, track[3] - track[1], EPS);
        assertEquals(track[0] + 164f, fill[2], EPS);
        assertTrue(ClusterSkinGeometry.lyricBarRects(card, Float.NaN, track, fill));
        assertEquals(track[0], fill[2], EPS);
        assertTrue(ClusterSkinGeometry.lyricBarRects(card, 5f, track, fill));
        assertEquals(track[2], fill[2], EPS);
        assertFalse(ClusterSkinGeometry.lyricBarRects(card, 0.5f, track, new float[2]));
        assertTrue(track[1] > card[1] && track[3] < card[3]);
        assertTrue(track[1] > ClusterSkinGeometry.lyricTextCenterY(card[1], 200f));
    }
}
