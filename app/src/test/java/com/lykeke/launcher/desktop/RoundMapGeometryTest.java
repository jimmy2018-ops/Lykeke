package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>测的是算术，不是长什么样</b>：{@code Canvas#clipPath} 在 JVM 上是空桩，
 * 画出来是不是圆只能上车看。但「圆画在哪、多大」「圆角半径会不会互相压到」
 * 「切掉了多少像素」全是加减法与一个上限，这些能算错的地方都在这里钉住。
 *
 * <p><b>为什么要专门测「直径取短边」</b>：地图区域是横长矩形，取长边会让圆超出视图
 * 上下边界、两半被裁掉，画出来是两条弧而不是一个圆——几何写错了在截图里非常显眼，
 * 但没人写断言时改一个数字就会踩到。
 */
public class RoundMapGeometryTest {

    // ---------------- 1. 形态枚举与切换 ----------------

    /** 两个形态号都合法。 */
    @Test
    public void bothShapesAreValid() {
        assertTrue(RoundMapGeometry.isValidShape(RoundMapGeometry.SHAPE_ROUND_RECT));
        assertTrue(RoundMapGeometry.isValidShape(RoundMapGeometry.SHAPE_CIRCLE));
    }

    /** 越界值不合法，收敛后回到出厂档（不是抛异常）。 */
    @Test
    public void invalidShapesFallBackToRoundRect() {
        assertFalse(RoundMapGeometry.isValidShape(-1));
        assertFalse(RoundMapGeometry.isValidShape(2));
        assertFalse(RoundMapGeometry.isValidShape(99));
        assertEquals(RoundMapGeometry.SHAPE_ROUND_RECT, RoundMapGeometry.normalizeShape(-1));
        assertEquals(RoundMapGeometry.SHAPE_ROUND_RECT, RoundMapGeometry.normalizeShape(99));
    }

    /** 合法值原样返回，不该被收敛改掉。 */
    @Test
    public void normalizeKeepsValidShapes() {
        assertEquals(RoundMapGeometry.SHAPE_CIRCLE,
                RoundMapGeometry.normalizeShape(RoundMapGeometry.SHAPE_CIRCLE));
        assertEquals(RoundMapGeometry.SHAPE_ROUND_RECT,
                RoundMapGeometry.normalizeShape(RoundMapGeometry.SHAPE_ROUND_RECT));
    }

    /** 来回切换两次回到原点——菜单键连按不会卡在某一档。 */
    @Test
    public void toggleIsAnInvolution() {
        int start = RoundMapGeometry.SHAPE_ROUND_RECT;
        int once = RoundMapGeometry.toggleShape(start);
        assertEquals(RoundMapGeometry.SHAPE_CIRCLE, once);
        assertEquals(start, RoundMapGeometry.toggleShape(once));
    }

    /** 脏值进来也能切出去，且切出去的是合法值。 */
    @Test
    public void toggleFromDirtyValueGivesCircle() {
        assertEquals(RoundMapGeometry.SHAPE_CIRCLE, RoundMapGeometry.toggleShape(-7));
        assertTrue(RoundMapGeometry.isValidShape(RoundMapGeometry.toggleShape(42)));
    }

    // ---------------- 2. 正圆的位置与大小 ----------------

    /** 横长矩形：直径取短边（高），左右居中。 */
    @Test
    public void circleUsesShortEdgeOnWideView() {
        int[] bounds = RoundMapGeometry.circleBounds(1080, 600);
        assertEquals(600, bounds[2] - bounds[0]);       // 直径 = 短边
        assertEquals(600, bounds[3] - bounds[1]);
        assertEquals("左右居中，左边距 = (1080 - 600) / 2", 240, bounds[0]);
        assertEquals("上下正好铺满", 0, bounds[1]);
    }

    /** 竖长矩形：直径取短边（宽），上下居中。 */
    @Test
    public void circleUsesShortEdgeOnTallView() {
        int[] bounds = RoundMapGeometry.circleBounds(400, 900);
        assertEquals(400, bounds[2] - bounds[0]);
        assertEquals(400, bounds[3] - bounds[1]);
        assertEquals(0, bounds[0]);
        assertEquals(250, bounds[1]);                    // (900 - 400) / 2
    }

    /** 正方形：直径 = 边长，正好铺满。 */
    @Test
    public void circleFillsSquareView() {
        int[] bounds = RoundMapGeometry.circleBounds(600, 600);
        assertEquals(0, bounds[0]);
        assertEquals(0, bounds[1]);
        assertEquals(600, bounds[2]);
        assertEquals(600, bounds[3]);
    }

    /** 未测量（0 或负）时不画，返回全 0，不返回半个圆。 */
    @Test
    public void zeroSizeGivesEmptyBounds() {
        assertAllZero(RoundMapGeometry.circleBounds(0, 600));
        assertAllZero(RoundMapGeometry.circleBounds(600, 0));
        assertAllZero(RoundMapGeometry.circleBounds(-3, -9));
    }

    /** 半径 = 短边一半，与 {@link RoundMapGeometry#circleBounds} 自洽。 */
    @Test
    public void radiusIsHalfOfShortEdge() {
        assertEquals(300, RoundMapGeometry.circleRadius(1080, 600));
        assertEquals(200, RoundMapGeometry.circleRadius(400, 900));
        assertEquals(0, RoundMapGeometry.circleRadius(0, 600));
    }

    /** 圆的圆心必须落在视图中心：偏移会给「圆形地图」带来说不清的错位感。 */
    @Test
    public void circleIsCentered() {
        int[] bounds = RoundMapGeometry.circleBounds(1280, 720);
        assertEquals(1280 / 2, (bounds[0] + bounds[2]) / 2);
        assertEquals(720 / 2, (bounds[1] + bounds[3]) / 2);
    }

    // ---------------- 3. 圆角矩形的半径上限 ----------------

    /** 放得下时用调用方要的半径（来自 card_radius）。 */
    @Test
    public void roundRectKeepsWantedRadiusWhenItFits() {
        assertEquals(18, RoundMapGeometry.roundRectRadius(1080, 600, 18));
    }

    /** 上限是短边一半：短边 100 时最多 50，否则四角会互相压到中心。 */
    @Test
    public void roundRectCapsAtHalfTheShorterEdge() {
        assertEquals(50, RoundMapGeometry.roundRectRadius(500, 100, 999));
        assertEquals(50, RoundMapGeometry.roundRectRadius(100, 500, 999));
    }

    /** 半径非正 / 尺寸非正时不画圆角（返回 0，永不为负）。 */
    @Test
    public void roundRectReturnsZeroForDegenerateInput() {
        assertEquals(0, RoundMapGeometry.roundRectRadius(0, 600, 18));
        assertEquals(0, RoundMapGeometry.roundRectRadius(600, 0, 18));
        assertEquals(0, RoundMapGeometry.roundRectRadius(600, 600, 0));
        assertEquals(0, RoundMapGeometry.roundRectRadius(600, 600, -4));
    }

    /** 正方形上也按一半封顶，不会因为长宽相等就算出一个更大的半径。 */
    @Test
    public void roundRectCapsOnSquareView() {
        assertEquals(300, RoundMapGeometry.roundRectRadius(600, 600, 999));
    }

    // ---------------- 4. 裁剪面积（可断言的度量） ----------------

    /** 圆角矩形只切掉四个小角，占比远小于正圆。 */
    @Test
    public void roundRectCropsMuchLessThanCircle() {
        int rect = RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_ROUND_RECT,
                1080, 600, 18);
        int circle = RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_CIRCLE,
                1080, 600, 18);
        assertTrue("圆角矩形裁剪比例 " + rect + "% 必须小于正圆的 " + circle + "%", rect < circle);
    }

    /** 正圆在 16:9 横长区域上切掉的比例约 1 - π/4 ≈ 21.5%（按短边铺满时是 π/4）。 */
    @Test
    public void circleCropRatioMatchesGeometry() {
        int percent = RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_CIRCLE,
                1080, 600, 0);
        // 圆面积 / 视图面积 = π·300² / (1080·600) = 0.4363 → 裁掉 56%
        assertEquals(56, percent);
    }

    /** 正方形上的正圆裁掉 4 角，正好是 1 - π/4 ≈ 21%。 */
    @Test
    public void circleOnSquareCropsAboutTwentyOnePercent() {
        assertEquals(21, RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_CIRCLE,
                600, 600, 0));
    }

    /** 半径为 0 的圆角矩形等于不裁，比例 0。 */
    @Test
    public void zeroRadiusCropsNothing() {
        assertEquals(0, RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_ROUND_RECT,
                1080, 600, 0));
    }

    /** 未测量时不报裁剪比例（0），不返回负数也不除零。 */
    @Test
    public void zeroSizeCropsNothing() {
        assertEquals(0, RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_CIRCLE, 0, 600, 18));
        assertEquals(0, RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_ROUND_RECT, 0, 0, 18));
    }

    /** 非法形态按圆角矩形算（与 {@code normalizeShape} 同一兜底）。 */
    @Test
    public void dirtyShapeFallsBackToRoundRectPercent() {
        int dirty = RoundMapGeometry.croppedPercent(77, 1080, 600, 18);
        int rect = RoundMapGeometry.croppedPercent(RoundMapGeometry.SHAPE_ROUND_RECT, 1080, 600, 18);
        assertEquals(rect, dirty);
    }

    /** 比例永远落在 0~100，不会因为极端参数算出负数或超百。 */
    @Test
    public void percentAlwaysWithinRange() {
        int[][] sizes = {{1, 1}, {1, 5000}, {5000, 1}, {1080, 600}, {1280, 720}, {1024, 600}};
        for (int[] size : sizes) {
            for (int shape : new int[]{RoundMapGeometry.SHAPE_ROUND_RECT,
                    RoundMapGeometry.SHAPE_CIRCLE}) {
                int percent = RoundMapGeometry.croppedPercent(shape, size[0], size[1], 18);
                assertTrue("shape=" + shape + " size=" + size[0] + "x" + size[1]
                        + " 比例 " + percent, percent >= 0 && percent <= 100);
            }
        }
    }

    private static void assertAllZero(int[] values) {
        assertEquals(0, values[0]);
        assertEquals(0, values[1]);
        assertEquals(0, values[2]);
        assertEquals(0, values[3]);
    }
}
