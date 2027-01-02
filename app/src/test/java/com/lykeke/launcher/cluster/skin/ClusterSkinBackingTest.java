package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.DayNightSurface;

/**
 * 日间局部薄底板与夜间零底板的对比度、台阶剖面、外边缘零 alpha、占地比例与避让几何单测。
 *
 * <p>纯 Java 路径真跑：{@link ClusterSkinBacking}、{@link DayNightSurface}、
 * {@link InkOnBackdrop}、{@link CardBackdropOpacity} 均可在 JVM 直接执行。
 */
public class ClusterSkinBackingTest {

    private static final int SCRIM_DAY = (0xB3 << 24) | (255 << 16) | (255 << 8) | 255;
    private static final int INK_DAY = (0xFF << 24) | (0x11 << 16) | (0x16 << 8) | 0x1D;

    @Test
    public void constantsAndAlphaExtractionMatchContract() {
        assertEquals(4.5d, ClusterSkinBacking.MIN_TEXT_CONTRAST, 0.0d);
        assertEquals(3.0d, ClusterSkinBacking.MIN_GRAPHIC_CONTRAST, 0.0d);
        assertEquals(179, ClusterSkinBacking.alphaOf(SCRIM_DAY));
        assertEquals(255, ClusterSkinBacking.alphaOf(INK_DAY));
        assertEquals(0, ClusterSkinBacking.alphaOf(255));
        assertEquals(179, ClusterSkinBacking.dayPlateauAlpha(SCRIM_DAY));
        assertEquals(0, ClusterSkinBacking.nightBackingAlpha());
    }

    @Test
    public void surfaceLuminanceMatchesDayNightSurfaceOverFormula() {
        for (int g = 0; g <= 255; g += 17) {
            double underLum = CardBackdropOpacity.srgbGrayToLinear(g);
            double a = ClusterSkinBacking.surfaceLuminance(underLum, SCRIM_DAY, 179);
            double b = DayNightSurface.surfaceLuminanceOver(underLum, SCRIM_DAY, 179);
            assertEquals(b, a, 1e-12d);
        }
    }

    @Test
    public void dayInkContrastExceeds859OnWorstDarkAndAllGrayUnderlays() {
        double worstDarkSurface = ClusterSkinBacking.referenceSurfaceLuminance(SCRIM_DAY);
        double darkContrast = ClusterSkinBacking.contrastOver(worstDarkSurface, INK_DAY);
        assertTrue("最坏深底上日间 ink 对比度须 ≥ 8.59:1，实测 " + darkContrast, darkContrast >= 8.59d);

        double inkLum = ClusterSkinBacking.relativeLuminance(INK_DAY);
        assertEquals(inkLum, InkOnBackdrop.relativeLuminance(INK_DAY), 1e-12d);
        for (int g = 0; g <= 255; g += 5) {
            double underLum = CardBackdropOpacity.srgbGrayToLinear(g);
            double surfaceLum = ClusterSkinBacking.surfaceLuminance(underLum, SCRIM_DAY, 179);
            double ratio = ClusterSkinBacking.contrastOver(surfaceLum, INK_DAY);
            assertTrue("灰阶 g=" + g + " 上对比度 " + ratio + " 须 ≥ 8.59", ratio >= 8.59d);
            assertTrue(ratio >= ClusterSkinBacking.MIN_TEXT_CONTRAST);
        }
    }

    @Test
    public void plateauProfileExactInsideSmoothMonotonicAndZeroBeyondFeather() {
        float il = 80f;
        float it = 58f;
        float ir = 366f;
        float ib = 480f;
        float feather = 24f;
        assertEquals(179, ClusterSkinBacking.plateauAlphaAt(223f, 269f, il, it, ir, ib, feather, 179));
        assertEquals(179, ClusterSkinBacking.plateauAlphaAt(il, it, il, it, ir, ib, feather, 179));
        assertEquals(179, ClusterSkinBacking.plateauAlphaAt(ir, ib, il, it, ir, ib, feather, 179));
        assertEquals(0, ClusterSkinBacking.plateauAlphaAt(il - feather, 269f, il, it, ir, ib, feather, 179));
        assertEquals(0, ClusterSkinBacking.plateauAlphaAt(ir + feather + 1f, ib, il, it, ir, ib, feather, 179));

        int prev = 179;
        for (int step = 0; step <= 52; step++) {
            float x = il - step * 0.5f;
            int a = ClusterSkinBacking.plateauAlphaAt(x, 269f, il, it, ir, ib, feather, 179);
            assertTrue("远离内芯方向 alpha 必须单调不增", a <= prev);
            assertTrue(a >= 0 && a <= 179);
            prev = a;
        }
        assertEquals(0, prev);
    }

    @Test
    public void allEightPlatesOuterEdgePixelsAreZeroAlpha() {
        int plateau = ClusterSkinBacking.dayPlateauAlpha(SCRIM_DAY);
        for (int i = 0; i < ClusterSkinGeometry.BACKING_PLATE_COUNT; i++) {
            float[] outer = new float[4];
            assertTrue(ClusterSkinGeometry.backingOuterLtrb(i, outer));
            float[] xs = {outer[0] + 0.5f, (outer[0] + outer[2]) * 0.5f, outer[2] - 0.5f};
            float[] ys = {outer[1] + 0.5f, (outer[1] + outer[3]) * 0.5f, outer[3] - 0.5f};
            for (int k = 0; k < 3; k++) {
                assertEquals(0, ClusterSkinBacking.plateAlphaAt(i, xs[k], outer[1] + 0.5f, plateau));
                assertEquals(0, ClusterSkinBacking.plateAlphaAt(i, xs[k], outer[3] - 0.5f, plateau));
                assertEquals(0, ClusterSkinBacking.plateAlphaAt(i, outer[0] + 0.5f, ys[k], plateau));
                assertEquals(0, ClusterSkinBacking.plateAlphaAt(i, outer[2] - 0.5f, ys[k], plateau));
            }
        }
    }

    @Test
    public void rawBackingSourceHasNoAndroidOrHexLiterals() {
        String raw = SourceProbe.read("cluster/skin/ClusterSkinBacking.java");
        assertFalse(raw.contains("android."));
        assertFalse(raw.contains("0x"));
    }

    @Test
    public void dayFootprintStaysBelow40PercentAndDropsWhenOptionalZonesHide() {
        ClusterSkinState full = ClusterSkinState.builder().navActive(true).build();
        float dayFull = ClusterSkinGeometry.backingFootprintRatio(true, full);
        assertTrue("日间薄底板总面积须 < 40%，实测 " + dayFull, dayFull > 0.1f && dayFull < 0.40f);

        ClusterSkinState noNav = full.toBuilder().navActive(false).build();
        float dayNoNav = ClusterSkinGeometry.backingFootprintRatio(true, noNav);
        assertTrue(dayNoNav < dayFull && dayNoNav < 0.40f);

        ClusterSkinState noTpms = full.toBuilder().musicCasting(true).build();
        float dayNoTpms = ClusterSkinGeometry.backingFootprintRatio(true, noTpms);
        assertTrue(dayNoTpms < dayFull && dayNoTpms < 0.40f);

        ClusterSkinState minimal = noTpms.toBuilder().navActive(false).build();
        assertTrue(ClusterSkinGeometry.backingFootprintRatio(true, minimal) < dayNoTpms);
        assertEquals(0f, ClusterSkinGeometry.backingFootprintRatio(false, full), 0f);
        assertEquals(0f, ClusterSkinGeometry.backingFootprintRatio(false, null), 0f);
    }

    @Test
    public void nightDrawsNoBackingRectangles() {
        ClusterSkinState s = ClusterSkinState.builder().navActive(true).build();
        for (int i = 0; i < ClusterSkinGeometry.BACKING_PLATE_COUNT; i++) {
            assertFalse(ClusterSkinGeometry.backingRectVisible(i, false, s));
            assertTrue(ClusterSkinGeometry.backingRectVisible(i, true, s) || i == ClusterSkinGeometry.BACKING_NAV);
        }
        assertFalse(ClusterSkinGeometry.backingRectVisible(ClusterSkinGeometry.BACKING_NAV, true,
                s.toBuilder().navActive(false).build()));
        assertFalse(ClusterSkinGeometry.backingRectVisible(4, true,
                s.toBuilder().musicCasting(true).build()));
    }

    @Test
    public void allBackingOuterRectsStayInsideScreenAndNeverTouchCenterCar() {
        float[] car = new float[4];
        assertTrue(ClusterSkinGeometry.centerCarRect(car));
        for (int i = 0; i < ClusterSkinGeometry.BACKING_PLATE_COUNT; i++) {
            float[] outer = new float[4];
            assertTrue(ClusterSkinGeometry.backingOuterLtrb(i, outer));
            assertTrue(outer[0] >= 0f && outer[1] >= 0f);
            assertTrue(outer[2] <= ClusterSkinGeometry.BASE_WIDTH);
            assertTrue(outer[3] <= ClusterSkinGeometry.BASE_HEIGHT);
            assertTrue(outer[0] < outer[2] && outer[1] < outer[3]);
            assertFalse("薄底板 " + i + " 不得压住中央底台车区", overlaps(outer, car));

            float[] inner = new float[4];
            assertTrue(ClusterSkinGeometry.backingInnerLtrb(i, inner));
            assertTrue(inner[0] > outer[0] || outer[0] == 0f);
            assertTrue(inner[2] < outer[2] || outer[2] == ClusterSkinGeometry.BASE_WIDTH);
        }
        float[] blOuter = new float[4];
        assertTrue(ClusterSkinGeometry.backingOuterLtrb(ClusterSkinGeometry.BACKING_BOTTOM_LEFT, blOuter));
        assertTrue("左下薄底右缘不得侵入中央波浪/能量分界", blOuter[2] <= 510f);
    }

    private static boolean overlaps(float[] a, float[] b) {
        return a[0] < b[2] && a[2] > b[0] && a[1] < b[3] && a[3] > b[1];
    }
}
