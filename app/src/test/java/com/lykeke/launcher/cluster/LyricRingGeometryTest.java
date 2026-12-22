package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>{@code Canvas#drawArc} 在 JVM 上是空桩，环画得对不对只能上车看。但
 * 「弧从哪开始、扫多少度、环多大、描边多宽、中线矩形在哪」全是算术，
 * 这些能算错的地方都在这里钉住。
 */
public class LyricRingGeometryTest {

    // ---------------- 1. 角度 ----------------

    /** 起点固定在 12 点钟（{@code drawArc} 口径的 -90°）。 */
    @Test
    public void startAngleIsTwelveOClock() {
        assertEquals(-90f, LyricRingGeometry.START_ANGLE, 0.001f);
        assertEquals(360f, LyricRingGeometry.FULL_SWEEP, 0.001f);
    }

    /** 进度 → 角度：0 / 半 / 满。 */
    @Test
    public void sweepFollowsFraction() {
        assertEquals(0f, LyricRingGeometry.sweepAngle(0f), 0.001f);
        assertEquals(180f, LyricRingGeometry.sweepAngle(0.5f), 0.001f);
        assertEquals(360f, LyricRingGeometry.sweepAngle(1f), 0.001f);
    }

    /** 越界与 NaN 被钳制。 */
    @Test
    public void sweepClampsOutOfRange() {
        assertEquals(0f, LyricRingGeometry.sweepAngle(-1f), 0.001f);
        assertEquals(360f, LyricRingGeometry.sweepAngle(2f), 0.001f);
        assertEquals(0f, LyricRingGeometry.sweepAngle(Float.NaN), 0.001f);
    }

    /** {@code clamp01} 的边界。 */
    @Test
    public void clamp01Bounds() {
        assertEquals(0f, LyricRingGeometry.clamp01(-0.1f), 0.0001f);
        assertEquals(0.5f, LyricRingGeometry.clamp01(0.5f), 0.0001f);
        assertEquals(1f, LyricRingGeometry.clamp01(1.9f), 0.0001f);
        assertEquals(0f, LyricRingGeometry.clamp01(Float.NaN), 0.0001f);
    }

    // ---------------- 2. 环的尺寸 ----------------

    /** 直径取短边并扣掉两侧留白。 */
    @Test
    public void diameterUsesShortEdgeMinusInsets() {
        assertEquals(600 - 20, LyricRingGeometry.diameter(1080, 600, 10));
        assertEquals(400 - 20, LyricRingGeometry.diameter(400, 900, 10));
    }

    /** 留白吃掉全部空间时不画（返回 0）。 */
    @Test
    public void insetsCanConsumeEverything() {
        assertEquals(0, LyricRingGeometry.diameter(100, 100, 60));
    }

    /** 尺寸非正时返回 0。 */
    @Test
    public void zeroSizeYieldsZeroDiameter() {
        assertEquals(0, LyricRingGeometry.diameter(0, 100, 5));
        assertEquals(0, LyricRingGeometry.diameter(100, 0, 5));
    }

    /** 负留白按 0 处理。 */
    @Test
    public void negativeInsetIsTreatedAsZero() {
        assertEquals(100, LyricRingGeometry.diameter(100, 200, -30));
    }

    // ---------------- 3. 描边宽度 ----------------

    /** 描边按密度换算：3dp 在 320dpi 上是 9px。 */
    @Test
    public void strokeFollowsDensity() {
        assertEquals(9, LyricRingGeometry.strokeWidth(3f, 600));
    }

    /** 但不超过直径的六分之一（小尺寸下环不能糊成一块实心饼）。 */
    @Test
    public void strokeIsCappedOnSmallRings() {
        assertEquals(6, LyricRingGeometry.strokeWidth(3f, 36));
    }

    /** 非法密度按 1 处理，至少 1px。 */
    @Test
    public void strokeHasSaneFallback() {
        assertEquals(3, LyricRingGeometry.strokeWidth(0f, 600));
        assertTrue(LyricRingGeometry.strokeWidth(0f, 4) >= 1);
    }

    // ---------------- 4. 中线矩形 ----------------

    /** 中线矩形居中，边长 = 直径 - 描边（描边向两侧各溢出半宽）。 */
    @Test
    public void ringBoxIsCenteredAndAccountsForStroke() {
        int[] box = LyricRingGeometry.ringBox(600, 400, 10, 8);
        int edge = box[2];
        assertEquals(600 / 2, box[0] + edge / 2);
        assertEquals(400 / 2, box[1] + edge / 2);
        assertEquals(LyricRingGeometry.diameter(600, 400, 10) - 8, edge);
    }

    /** 无法绘制时返回全 0（不返回半个环）。 */
    @Test
    public void degenerateRingBoxIsZero() {
        assertEquals(0, LyricRingGeometry.ringBox(0, 400, 10, 8)[2]);
        assertEquals(0, LyricRingGeometry.ringBox(100, 100, 80, 8)[2]);
    }

    /** 描边为 0 时边长就等于直径。 */
    @Test
    public void zeroStrokeKeepsDiameter() {
        int[] box = LyricRingGeometry.ringBox(600, 600, 10, 0);
        assertEquals(600 - 20, box[2]);
    }

    // ---------------- 5. 文字基线 ----------------

    /** 基线在环心下方一点（半个字高减掉视觉下移补偿）。 */
    @Test
    public void textBaselineSitsBelowCenter() {
        float baseline = LyricRingGeometry.textBaseline(200, 30f);
        assertEquals(200 + 15f - 4.5f, baseline, 0.001f);
        assertTrue(baseline > 200f);
    }

    /** 非法字号不产生 NaN。 */
    @Test
    public void textBaselineHandlesBadSize() {
        assertEquals(200f, LyricRingGeometry.textBaseline(200, -5f), 0.001f);
        assertEquals(200f, LyricRingGeometry.textBaseline(200, Float.NaN), 0.001f);
    }
}
