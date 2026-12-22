package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link TireLayout} 单测：四轮必须落在车身外侧，压力文字有地方放。
 *
 * <p>只验几何，不碰 Canvas：轮胎压卡的重叠问题是纯版式计算问题，
 * 放在 JVM 上验证比在模拟器上截图快得多，也不会回退。
 */
public class TireLayoutTest {

    /** 壁纸模式下排胎压卡的近似尺寸（px，按 1080×600 屏密度 1.5 估）。 */
    private static final int WIDTH = 420;
    private static final int HEIGHT = 200;

    private static final float MIN_W = 70f;
    private static final float MIN_H = 34f;

    @Test
    public void wheelsSitOutsideTheBodyOnAllFourCorners() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, MIN_W, MIN_H);
        TireLayout.Box body = new TireLayout.Box();
        TireLayout.body(WIDTH, HEIGHT, size[0], size[1], body);

        for (int i = 0; i < 4; i++) {
            TireLayout.Box wheel = new TireLayout.Box();
            TireLayout.wheel(WIDTH, HEIGHT, size[0], size[1], i, wheel);
            assertFalse("轮位 " + i + " 压到了车身", TireLayout.overlaps(wheel, body));
        }
    }

    @Test
    public void wheelsHugTheViewCorners() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, MIN_W, MIN_H);
        TireLayout.Box lf = new TireLayout.Box();
        TireLayout.wheel(WIDTH, HEIGHT, size[0], size[1], 0, lf);
        assertEquals(0f, lf.left, 0.001f);
        assertEquals(0f, lf.top, 0.001f);

        TireLayout.Box rr = new TireLayout.Box();
        TireLayout.wheel(WIDTH, HEIGHT, size[0], size[1], 3, rr);
        assertEquals(WIDTH, rr.right, 0.001f);
        assertEquals(HEIGHT, rr.bottom, 0.001f);
    }

    @Test
    public void bodyStaysCenteredAndLeavesRoomBetweenWheels() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, MIN_W, MIN_H);
        TireLayout.Box body = new TireLayout.Box();
        TireLayout.body(WIDTH, HEIGHT, size[0], size[1], body);

        assertEquals(WIDTH / 2f, body.centerX(), 0.001f);
        assertEquals("车身纵向占满整块（只留一条窄缝）", HEIGHT / 2f, body.centerY(), 0.001f);
        assertTrue("车身得有正面积", body.width() > 0f && body.height() > 0f);
        assertEquals("车身左沿 = 轮位框宽 + 缝", size[0] + TireLayout.BODY_GAP, body.left, 0.001f);
        assertEquals("车身右沿与左沿对称", body.left, WIDTH - body.right, 0.001f);
    }

    @Test
    public void bodyIsTallNotSquashed() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, MIN_W, MIN_H);
        TireLayout.Box body = new TireLayout.Box();
        TireLayout.body(WIDTH, HEIGHT, size[0], size[1], body);
        assertEquals("车身高度 = 视图高 - 上下两条窄缝", HEIGHT - TireLayout.BODY_GAP * 2f,
                body.height(), 0.001f);
    }

    @Test
    public void frontWheelsAreLeftAndRearWheelsAreRight() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, MIN_W, MIN_H);
        TireLayout.Box lf = new TireLayout.Box();
        TireLayout.Box rf = new TireLayout.Box();
        TireLayout.wheel(WIDTH, HEIGHT, size[0], size[1], 0, lf);
        TireLayout.wheel(WIDTH, HEIGHT, size[0], size[1], 1, rf);
        assertEquals("左前在左", 0f, lf.left, 0.001f);
        assertEquals("右前在右", WIDTH, rf.right, 0.001f);
        assertTrue("左右两端各占一边，中间留出车身", lf.right < rf.left);
    }

    @Test
    public void sameSideWheelsStackVertically() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, MIN_W, MIN_H);
        TireLayout.Box lf = new TireLayout.Box();
        TireLayout.Box lr = new TireLayout.Box();
        TireLayout.wheel(WIDTH, HEIGHT, size[0], size[1], 0, lf);
        TireLayout.wheel(WIDTH, HEIGHT, size[0], size[1], 2, lr);
        assertEquals("同一侧上下对齐", lf.centerX(), lr.centerX(), 0.001f);
        assertTrue("前轮在上、后轮在下", lf.bottom <= lr.top);
    }

    @Test
    public void wheelBoxGrowsToFitTextWhenCardIsNarrow() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, MIN_W, MIN_H);
        assertTrue("文字放不下时要抬到最小宽", size[0] >= MIN_W);
        assertTrue("文字放不下时要抬到最小高", size[1] >= MIN_H);
    }

    @Test
    public void wheelBoxNeverEatsTheWholeView() {
        float[] size = TireLayout.wheelSize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        assertTrue("轮位框最多占一半，否则中间没地方放车身", size[0] <= WIDTH * 0.5f);
        assertTrue(size[1] <= HEIGHT * 0.5f);
    }

    @Test
    public void tinyViewDegeneratesInsteadOfOverlapping() {
        float[] size = TireLayout.wheelSize(40, 20, MIN_W, MIN_H);
        TireLayout.Box body = new TireLayout.Box();
        TireLayout.body(40, 20, size[0], size[1], body);
        assertTrue("视图太小：车身退化为零面积，而不是压住轮子", body.width() <= 0f);
    }

    @Test
    public void realCardHeightStillLeavesAVisibleBody() {
        // 壁纸模式下排胎压卡实际高度：128dp 卡 - 10*2 内边距 - 标题行 - 提示行 - 两条上间距 ≈ 60dp；
        // 按 1080×600 屏（density 1.5）换算成像素约 90px
        int width = 420;
        int height = 90;
        float[] size = TireLayout.wheelSize(width, height, MIN_W, MIN_H);
        TireLayout.Box body = new TireLayout.Box();
        TireLayout.body(width, height, size[0], size[1], body);

        assertTrue("车身得有看得见的面积", body.width() > 100f && body.height() > 30f);
        for (int i = 0; i < 4; i++) {
            TireLayout.Box wheel = new TireLayout.Box();
            TireLayout.wheel(width, height, size[0], size[1], i, wheel);
            assertFalse("真实卡片尺寸下轮位 " + i + " 也不能压到车身",
                    TireLayout.overlaps(wheel, body));
        }
    }

    @Test
    public void overlapsIgnoresTouchingEdges() {
        TireLayout.Box a = new TireLayout.Box();
        a.set(0f, 0f, 10f, 10f);
        TireLayout.Box b = new TireLayout.Box();
        b.set(10f, 0f, 20f, 10f);
        assertFalse("边缘相接不算重叠", TireLayout.overlaps(a, b));

        b.set(9f, 0f, 20f, 10f);
        assertTrue(TireLayout.overlaps(a, b));
    }
}
