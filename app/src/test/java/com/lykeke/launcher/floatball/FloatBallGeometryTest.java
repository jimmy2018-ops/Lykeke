package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 悬浮球落点几何单测（纯 JVM）。
 *
 * <p>锁的是三件事：①边界必须把状态栏 / 导航栏算进去，球既不能钻到栏底下、也不能跑出屏；
 * ②「越过 slop 才算拖动」这条判定，差一个像素都必须是点击——它直接决定拖完会不会误弹菜单；
 * ③气泡尺寸大于屏（极端密度）时不产生负区间，否则 {@code clamp} 会把坐标夹成负数。</p>
 */
public class FloatBallGeometryTest {

    /** 1024×600、状态栏 25、导航栏 48、气泡 48×48 的常用车机形态。 */
    private static FloatBallGeometry standard() {
        return new FloatBallGeometry(1024, 600, 48, 48, 0, 25, 0, 48);
    }

    @Test
    public void clampsInsideStatusAndNavBar() {
        FloatBallGeometry bounds = standard();
        assertEquals(0, bounds.clampX(-500));
        assertEquals(1024 - 48, bounds.clampX(5000));
        assertEquals(25, bounds.clampY(-500));
        assertEquals(600 - 48 - 48, bounds.clampY(5000));
    }

    @Test
    public void defaultAnchorIsTopRight() {
        FloatBallGeometry bounds = standard();
        assertEquals(1024 - 48, bounds.maxX());
        assertEquals(25, bounds.minY());
    }

    @Test
    public void ballWiderThanScreenCollapsesToZeroSpan() {
        // 夹取区间退化时不产生负值：1200 宽的气泡放在 1024 宽的屏上，上限就是左边界
        FloatBallGeometry bounds = new FloatBallGeometry(1024, 600, 1200, 1200, 0, 25, 0, 48);
        assertEquals(0, bounds.maxX());
        assertEquals(25, bounds.maxY());
        assertEquals(0, bounds.clampX(400));
        assertEquals(25, bounds.clampY(400));
    }

    @Test
    public void negativeInsetsAreTreatedAsZero() {
        FloatBallGeometry bounds = new FloatBallGeometry(1024, 600, 48, 48, -20, -20, -20, -20);
        assertEquals(0, bounds.minX());
        assertEquals(0, bounds.minY());
        assertEquals(1024 - 48, bounds.maxX());
        assertEquals(600 - 48, bounds.maxY());
    }

    @Test
    public void slopBoundaryIsExact() {
        int slop = 8;
        // 恰好等于阈值不算越过：手感上「刚好动了 slop」仍是点击，超过才升级为拖动
        assertFalse(FloatBallGeometry.passedSlop(slop, 0, slop));
        assertFalse(FloatBallGeometry.passedSlop(0, -slop, slop));
        assertTrue(FloatBallGeometry.passedSlop(slop + 1, 0, slop));
        assertTrue(FloatBallGeometry.passedSlop(0, -slop - 1, slop));
    }

    @Test
    public void slopIsDirectionAgnostic() {
        int slop = 8;
        assertTrue(FloatBallGeometry.passedSlop(-slop - 1, 0, slop));
        assertTrue(FloatBallGeometry.passedSlop(0, slop + 1, slop));
        assertFalse(FloatBallGeometry.passedSlop(4, 4, slop));
    }
}
