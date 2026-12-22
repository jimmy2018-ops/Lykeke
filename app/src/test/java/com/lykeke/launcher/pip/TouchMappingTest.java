package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么这组断言值得写</b>：这份换算是「触摸点能不能落到对方那个按钮上」的唯一依据。
 * 写错了在真机上表现为<b>点偏几十像素</b>——手点的时候只会觉得「这个应用有点迟钝」，
 * 很难定位到是坐标算错。所以四种边界（屏外 / 负值 / 零尺寸 / 非 1:1 缩放）全部在这里钉死。
 *
 * <p><b>坐标系口径</b>：入参是相对画面视图的像素，输出是相对虚拟屏的像素，
 * 落在 {@code [0, 边长-1]} 内（见 {@link TouchMapping} 的类注释）。
 */
public class TouchMappingTest {

    // ---------------- 1. 正常换算 ----------------

    /** 尺寸一致时是恒等映射（最常见的情形：虚拟屏按卡片尺寸建）。 */
    @Test
    public void sameSizeMapsIdentically() {
        TouchMapping.Point point = TouchMapping.toVirtual(120, 60, 500, 260, 500, 260);

        assertNotNull(point);
        assertEquals(120, point.x);
        assertEquals(60, point.y);
        assertFalse("尺寸一致不该标记为缩放", point.scaled);
    }

    /** 画面比虚拟屏小时按比例放大：一半宽的位置换过去还是一半宽。 */
    @Test
    public void smallerViewScalesUp() {
        TouchMapping.Point point = TouchMapping.toVirtual(125, 65, 250, 130, 500, 260);

        assertNotNull(point);
        assertEquals(250, point.x);
        assertEquals(130, point.y);
        assertTrue("尺寸不同必须标记为缩放", point.scaled);
    }

    /** 画面比虚拟屏大时按比例缩小。 */
    @Test
    public void largerViewScalesDown() {
        TouchMapping.Point point = TouchMapping.toVirtual(500, 260, 1000, 520, 250, 130);

        assertNotNull(point);
        assertEquals(125, point.x);
        assertEquals(65, point.y);
        assertTrue(point.scaled);
    }

    /** 左上角永远映射到 (0, 0)。 */
    @Test
    public void originMapsToOrigin() {
        TouchMapping.Point point = TouchMapping.toVirtual(0, 0, 300, 200, 900, 600);

        assertNotNull(point);
        assertEquals(0, point.x);
        assertEquals(0, point.y);
    }

    /** 右下角最后一个像素必须落在虚拟屏边界之内，绝不许越界。 */
    @Test
    public void lastPixelNeverOverflows() {
        TouchMapping.Point point = TouchMapping.toVirtual(299, 199, 300, 200, 900, 600);

        assertNotNull(point);
        assertEquals("299/300 的三倍宽 → 897（不是 899：比例映射不贴边）", 897, point.x);
        assertEquals(597, point.y);
        assertTrue("结果必须落在 [0, 边长-1] 内", point.x < 900 && point.y < 600);
    }

    // ---------------- 2. 边界：屏外 ----------------

    /** 右边界外一个像素：不映射（返回 null），调用方据此不注入。 */
    @Test
    public void onePixelBeyondRightEdgeIsRejected() {
        assertNull("画面右边只剩 1 像素时不许夹进边界——那会变成在对方界面右下角点一下",
                TouchMapping.toVirtual(500, 10, 500, 260, 500, 260));
    }

    /** 下边界外一个像素同样拒绝。 */
    @Test
    public void onePixelBeyondBottomEdgeIsRejected() {
        assertNull(TouchMapping.toVirtual(10, 260, 500, 260, 500, 260));
    }

    /** 远在画面外（比如 9999）：拒绝。 */
    @Test
    public void farOutsideIsRejected() {
        assertNull(TouchMapping.toVirtual(9999, 9999, 500, 260, 500, 260));
    }

    // ---------------- 3. 边界：负值 ----------------

    /** 负坐标一律拒绝（触摸从画面外划进来时第一帧会是负的）。 */
    @Test
    public void negativeCoordinatesAreRejected() {
        assertNull(TouchMapping.toVirtual(-1, 10, 500, 260, 500, 260));
        assertNull(TouchMapping.toVirtual(10, -1, 500, 260, 500, 260));
        assertNull(TouchMapping.toVirtual(-100, -100, 500, 260, 500, 260));
    }

    // ---------------- 4. 边界：零尺寸 ----------------

    /** 画面尺寸为 0（还没 layout）：拒绝，不除零。 */
    @Test
    public void zeroViewSizeIsRejected() {
        assertNull(TouchMapping.toVirtual(0, 0, 0, 260, 500, 260));
        assertNull(TouchMapping.toVirtual(0, 0, 500, 0, 500, 260));
    }

    /** 虚拟屏尺寸为 0（还没建屏）：拒绝。 */
    @Test
    public void zeroDisplaySizeIsRejected() {
        assertNull(TouchMapping.toVirtual(10, 10, 500, 260, 0, 260));
        assertNull(TouchMapping.toVirtual(10, 10, 500, 260, 500, 0));
    }

    /** 负尺寸（调用方传错）：一样拒绝，不抛。 */
    @Test
    public void negativeSizesAreRejected() {
        assertNull(TouchMapping.toVirtual(10, 10, -5, 260, 500, 260));
        assertNull(TouchMapping.toVirtual(10, 10, 500, 260, -5, 260));
    }

    // ---------------- 5. 一维缩放函数单独钉 ----------------

    /** 目标尺寸 0 时返回 0（不除零、不崩）。 */
    @Test
    public void scaleWithZeroTargetReturnsZero() {
        assertEquals(0, TouchMapping.scale(100, 0, 500));
    }

    /** 源尺寸 0 时返回 0。 */
    @Test
    public void scaleWithZeroSourceReturnsZero() {
        assertEquals(0, TouchMapping.scale(100, 500, 0));
    }

    /** 源尺寸被误传成 0 以外的小值也不会算出负数。 */
    @Test
    public void scaleNeverGoesNegative() {
        assertTrue(TouchMapping.scale(0, 500, 500) >= 0);
        assertTrue(TouchMapping.scale(-5, 500, 500) >= 0);
    }

    /** 结果上界是 {@code targetSize - 1}，即使 sourceSize 被误传成 0 以外的怪值。 */
    @Test
    public void scaleNeverExceedsTargetUpperBound() {
        assertEquals(499, TouchMapping.scale(500, 500, 500));
        assertEquals(499, TouchMapping.scale(1000, 500, 500));
        assertEquals(0, TouchMapping.scale(0, 500, 500));
    }

    /** 比例映射单调不减：手指往右移，目标坐标不许往左走。 */
    @Test
    public void scaleIsMonotonic() {
        int previous = -1;
        for (int value = 0; value < 100; value++) {
            int mapped = TouchMapping.scale(value, 37, 100);
            assertTrue("比例映射必须单调不减：value=" + value + " mapped=" + mapped,
                    mapped >= previous);
            previous = mapped;
        }
    }
}
