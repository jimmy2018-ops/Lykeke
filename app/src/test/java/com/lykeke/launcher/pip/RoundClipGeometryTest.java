package com.lykeke.launcher.pip;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>测的是算术，不是长什么样</b>：{@code Canvas#drawArc} 在 JVM 上是空桩，
 * 画出来对不对只能上车看。但「四个角的弧矩形在哪」「半径会不会大到把画面吃掉一圈」
 * 全是加减法与一个上限，这些能算错的地方都在这里钉住。
 *
 * <p><b>为什么要专门测「半径上限是短边一半」</b>：这是几何硬上限，不是审美取舍。
 * 超过它，四块遮罩会互相压到画面中心，用户看到的是「画面中间被挖掉一块」——
 * 这种错在截图里非常显眼，但如果没人写这条断言，改一个数字就会踩到。
 */
public class RoundClipGeometryTest {

    // ---------------- 1. 半径取多大 ----------------

    /** 尺寸够时用调用方要的半径。 */
    @Test
    public void keepsWantedRadiusWhenItFits() {
        assertEquals(24, RoundClipGeometry.radiusFor(500, 260, 24));
    }

    /** 上限是短边的一半：短边 100 时最多 50。 */
    @Test
    public void capsAtHalfTheShorterEdge() {
        assertEquals(50, RoundClipGeometry.radiusFor(500, 100, 999));
        assertEquals(50, RoundClipGeometry.radiusFor(100, 500, 999));
    }

    /** 正方形画面同样按一半封顶。 */
    @Test
    public void capsOnSquareView() {
        assertEquals(60, RoundClipGeometry.radiusFor(120, 120, 500));
    }

    /** 尺寸未布局（0 或负）时半径归零：不画遮罩比画错好。 */
    @Test
    public void zeroSizeMeansNoCorner() {
        assertEquals(0, RoundClipGeometry.radiusFor(0, 260, 24));
        assertEquals(0, RoundClipGeometry.radiusFor(500, 0, 24));
        assertEquals(0, RoundClipGeometry.radiusFor(-10, 260, 24));
    }

    /** 调用方关掉圆角（传 0 / 负数）：半径归零。 */
    @Test
    public void nonPositiveWantedMeansNoCorner() {
        assertEquals(0, RoundClipGeometry.radiusFor(500, 260, 0));
        assertEquals(0, RoundClipGeometry.radiusFor(500, 260, -8));
    }

    /** 半径永远不是负数，也永远不超过短边一半。 */
    @Test
    public void radiusAlwaysWithinGeometricBound() {
        for (int width = 1; width <= 200; width += 7) {
            for (int height = 1; height <= 200; height += 11) {
                int radius = RoundClipGeometry.radiusFor(width, height, 50);
                assertTrue("半径不能为负", radius >= 0);
                assertTrue("半径不能超过短边一半：w=" + width + " h=" + height
                                + " r=" + radius,
                        radius <= Math.min(width, height) / 2);
            }
        }
    }

    // ---------------- 2. 要不要画 ----------------

    /** 半径归零时不画。 */
    @Test
    public void zeroRadiusNeedsNoCorner() {
        assertFalse(RoundClipGeometry.needsCorner(0));
        assertFalse(RoundClipGeometry.needsCorner(-1));
    }

    /** 正半径就要画。 */
    @Test
    public void positiveRadiusNeedsCorner() {
        assertTrue(RoundClipGeometry.needsCorner(1));
        assertTrue(RoundClipGeometry.needsCorner(24));
    }

    // ---------------- 3. 四个角的弧矩形 ----------------

    /** 左上角的圆心在画面左上角：矩形是 {@code (-r, -r) .. (r, r)}。 */
    @Test
    public void topLeftBoxIsCenteredOnTheCorner() {
        assertArrayEquals(new int[]{-10, -10, 10, 10},
                RoundClipGeometry.cornerRect(RoundClipGeometry.CORNER_TOP_LEFT, 500, 260, 10));
    }

    /** 右上角的圆心在画面右上角。 */
    @Test
    public void topRightBoxIsCenteredOnTheCorner() {
        assertArrayEquals(new int[]{490, -10, 510, 10},
                RoundClipGeometry.cornerRect(RoundClipGeometry.CORNER_TOP_RIGHT, 500, 260, 10));
    }

    /** 右下角的圆心在画面右下角。 */
    @Test
    public void bottomRightBoxIsCenteredOnTheCorner() {
        assertArrayEquals(new int[]{490, 250, 510, 270},
                RoundClipGeometry.cornerRect(RoundClipGeometry.CORNER_BOTTOM_RIGHT, 500, 260, 10));
    }

    /** 左下角的圆心在画面左下角。 */
    @Test
    public void bottomLeftBoxIsCenteredOnTheCorner() {
        assertArrayEquals(new int[]{-10, 250, 10, 270},
                RoundClipGeometry.cornerRect(RoundClipGeometry.CORNER_BOTTOM_LEFT, 500, 260, 10));
    }

    /** 四个矩形的边长都必须是 2r（{@code drawArc} 画内接弧，半径 r 要 2r 见方）。 */
    @Test
    public void everyBoxIsTwiceTheRadiusWide() {
        for (int corner = RoundClipGeometry.CORNER_TOP_LEFT;
             corner <= RoundClipGeometry.CORNER_BOTTOM_LEFT; corner++) {
            int[] box = RoundClipGeometry.cornerRect(corner, 500, 260, 12);
            assertEquals("角 " + corner + " 的宽度不是 2r", 24, box[2] - box[0]);
            assertEquals("角 " + corner + " 的高度不是 2r", 24, box[3] - box[1]);
        }
    }

    /** 半径非正或尺寸非正时给全 0 的矩形（调用方据此跳过一次绘制）。 */
    @Test
    public void degenerateInputGivesAnEmptyBox() {
        assertArrayEquals(new int[]{0, 0, 0, 0},
                RoundClipGeometry.cornerRect(RoundClipGeometry.CORNER_TOP_LEFT, 500, 260, 0));
        assertArrayEquals(new int[]{0, 0, 0, 0},
                RoundClipGeometry.cornerRect(RoundClipGeometry.CORNER_TOP_LEFT, 0, 260, 10));
        assertArrayEquals(new int[]{0, 0, 0, 0},
                RoundClipGeometry.cornerRect(RoundClipGeometry.CORNER_TOP_LEFT, 500, 0, 10));
    }

    /** 越界的角号按右下角处理（不抛、不返回 null）。 */
    @Test
    public void unknownCornerFallsBackToBottomRight() {
        assertArrayEquals(RoundClipGeometry.cornerRect(
                        RoundClipGeometry.CORNER_BOTTOM_RIGHT, 500, 260, 10),
                RoundClipGeometry.cornerRect(99, 500, 260, 10));
    }

    // ---------------- 4. 扇区角度 ----------------

    /**
     * 四个角的起始角度逐一对上「要盖住角外那块空白」。
     *
     * <p>{@code drawArc} 的角度口径：0° 在三点钟方向，顺时针为正。
     * 左上角要盖的是 9 点到 12 点那一块 → 180° 起；右上 270° 起；
     * 右下 0° 起；左下 90° 起。四个角各扫 90°。
     */
    @Test
    public void startAnglesCoverTheFourCorners() {
        assertEquals(180, RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_TOP_LEFT));
        assertEquals(270, RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_TOP_RIGHT));
        assertEquals(0, RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_BOTTOM_RIGHT));
        assertEquals(90, RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_BOTTOM_LEFT));
    }

    /** 四个角的起始角度互不相同（否则会有两块遮罩画在同一个角上）。 */
    @Test
    public void startAnglesAreDistinct() {
        int[] starts = {
                RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_TOP_LEFT),
                RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_TOP_RIGHT),
                RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_BOTTOM_RIGHT),
                RoundClipGeometry.startAngle(RoundClipGeometry.CORNER_BOTTOM_LEFT),
        };
        for (int i = 0; i < starts.length; i++) {
            for (int j = i + 1; j < starts.length; j++) {
                assertFalse("角 " + i + " 与角 " + j + " 的起始角度重复了",
                        starts[i] == starts[j]);
            }
        }
    }

    /** 扫角固定 90°（四分之一圆），四个角共用。 */
    @Test
    public void sweepIsAQuarterCircle() {
        assertEquals(90, RoundClipGeometry.CORNER_SWEEP);
    }

    // ---------------- 5. 遮挡面积 ----------------

    /** 半径 0 时遮挡面积为 0。 */
    @Test
    public void coveredAreaIsZeroWithoutRadius() {
        assertEquals(0d, RoundClipGeometry.coveredArea(0), 1e-9);
        assertEquals(0d, RoundClipGeometry.coveredArea(-5), 1e-9);
    }

    /**
     * 单块遮罩面积 = r² − πr²/4，四块合计是这个值的四倍。
     *
     * <p>r=10 时：单块 100 − 78.54 = 21.46，四块 85.84。
     */
    @Test
    public void coveredAreaMatchesTheGeometry() {
        assertEquals((100d - Math.PI * 100d / 4d) * 4d,
                RoundClipGeometry.coveredArea(10), 1e-9);
    }

    /** 遮挡面积单调增：半径越大盖得越多（不存在「半径变大反而盖得少」）。 */
    @Test
    public void coveredAreaGrowsWithRadius() {
        double previous = -1d;
        for (int radius = 0; radius <= 40; radius++) {
            double area = RoundClipGeometry.coveredArea(radius);
            assertTrue("半径 " + radius + " 的遮挡面积不该比上一档小", area >= previous);
            previous = area;
        }
    }

    /**
     * 半径取到短边一半时，遮挡面积仍远小于画面总面积。
     *
     * <p>这条守的是「圆角不许把画面吃掉一块」：短边 100、半径 50 时四块合计只遮 21.5%，
     * 画面主体完全看得见。如果哪天限被放宽到「整条短边」，这条会立刻红。
     */
    @Test
    public void maxRadiusNeverEatsHalfTheView() {
        int radius = RoundClipGeometry.radiusFor(100, 100, 999);
        double covered = RoundClipGeometry.coveredArea(radius);
        double total = 100d * 100d;
        assertTrue("半径封顶那一档的遮挡面积不该超过画面的一半：" + covered,
                covered < total / 2d);
    }

    // ---------------- 6. 与视图侧的接缝 ----------------

    /**
     * {@code VirtualDisplayView} 的半径类字段必须与这份纯几何同口径。
     *
     * <p>本工程没有 Robolectric，{@code View} 构造即抛 {@code Stub!}，所以这里不 new 视图，
     * 而是断言<b>视图用的是这份算术</b>：源码里必须出现
     * {@code RoundClipGeometry.radiusFor(} 与 {@code RoundClipGeometry.needsCorner(}。
     * 这条守的是「有人图省事在 {@code onDraw} 里自己写一个 {@code Math.min}」——
     * 那样一来本文件全部用例就与真实绘制脱钩了，绿着却没用。
     */
    @Test
    public void viewDelegatesItsRadiusMathToThisClass() throws Exception {
        String source = readSource("app/src/main/java/com/lykeke/launcher/pip/"
                + "VirtualDisplayView.java");
        assertTrue("视图必须调 RoundClipGeometry.radiusFor（不许自己写一份 min）",
                source.contains("RoundClipGeometry.radiusFor("));
        assertTrue("视图必须调 RoundClipGeometry.needsCorner",
                source.contains("RoundClipGeometry.needsCorner("));
        assertTrue("视图必须调 RoundClipGeometry.cornerRect",
                source.contains("RoundClipGeometry.cornerRect("));
        assertTrue("视图必须调 RoundClipGeometry.startAngle",
                source.contains("RoundClipGeometry.startAngle("));
    }

    /** 读仓库内文件：单测的工作目录是模块目录，兜一层父目录。 */
    private static String readSource(String relative) throws Exception {
        java.io.File file = new java.io.File(relative);
        if (!file.isFile()) {
            file = new java.io.File("..", relative);
        }
        assertTrue("找不到源文件：" + file.getAbsolutePath(), file.isFile());
        return new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
    }
}
