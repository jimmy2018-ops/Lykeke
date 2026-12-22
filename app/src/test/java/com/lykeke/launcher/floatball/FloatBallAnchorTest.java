package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/**
 * 落点落盘格式单测（纯 JVM，不碰 Android 存储）。
 *
 * <p>锁的是「坏值不能让球消失」：落盘内容被写坏、越界、只写了一半，都必须整条作废
 * 退回右上角，而不是部分采用——半截落点比默认位置更让人困惑。同时锁归一化换算在
 * 常见屏上的往返：1024×600 换到 1280×720 后，球仍应停在同一相对位置。</p>
 */
public class FloatBallAnchorTest {

    private static final int BALL = 48;

    @Test
    public void parserAcceptsWellFormedPair() {
        int[] ratio = FloatBallAnchor.parse("0,1000");
        assertNotNull(ratio);
        assertEquals(0, ratio[0]);
        assertEquals(1000, ratio[1]);
    }

    @Test
    public void parserRejectsBrokenValues() {
        assertNull(FloatBallAnchor.parse(null));
        assertNull(FloatBallAnchor.parse(""));
        assertNull(FloatBallAnchor.parse(","));        // 两段都空
        assertNull(FloatBallAnchor.parse("500"));      // 段数不足
        assertNull(FloatBallAnchor.parse("500,"));     // 第二段空
        assertNull(FloatBallAnchor.parse(",500"));     // 第一段空
        assertNull(FloatBallAnchor.parse("-1,500"));   // 越下界
        assertNull(FloatBallAnchor.parse("500,1001")); // 越上界
        assertNull(FloatBallAnchor.parse("a,500"));    // 非数字
        assertNull(FloatBallAnchor.parse("500;500"));  // 分隔符不对
    }

    @Test
    public void parserToleratesWhitespace() {
        int[] ratio = FloatBallAnchor.parse(" 250 , 750 ");
        assertNotNull(ratio);
        assertEquals(250, ratio[0]);
        assertEquals(750, ratio[1]);
    }

    @Test
    public void zeroRatioLandsOnTopLeftEdge() {
        FloatBallGeometry bounds = new FloatBallGeometry(1024, 600, BALL, BALL, 0, 25, 0, 48);
        assertEquals(bounds.minX(), FloatBallAnchor.toPixels(0, bounds.minX(), bounds.maxX()));
        assertEquals(bounds.minY(), FloatBallAnchor.toPixels(0, bounds.minY(), bounds.maxY()));
    }

    @Test
    public void fullRatioLandsOnBottomRightEdge() {
        FloatBallGeometry bounds = new FloatBallGeometry(1024, 600, BALL, BALL, 0, 25, 0, 48);
        assertEquals(bounds.maxX(), FloatBallAnchor.toPixels(1000, bounds.minX(), bounds.maxX()));
        assertEquals(bounds.maxY(), FloatBallAnchor.toPixels(1000, bounds.minY(), bounds.maxY()));
    }

    @Test
    public void sameRatioMapsToSameRelativeSpotOnLargerScreen() {
        // 同一千分比在 1280×720 上换算出的相对位置必须与 1024×600 一致（误差 < 2px）
        FloatBallGeometry small = new FloatBallGeometry(1024, 600, BALL, BALL, 0, 25, 0, 48);
        FloatBallGeometry large = new FloatBallGeometry(1280, 720, BALL, BALL, 0, 25, 0, 48);
        int smallX = FloatBallAnchor.toPixels(500, small.minX(), small.maxX());
        int largeX = FloatBallAnchor.toPixels(500, large.minX(), large.maxX());
        float smallRatio = (smallX - small.minX()) / (float) (small.maxX() - small.minX());
        float largeRatio = (largeX - large.minX()) / (float) (large.maxX() - large.minX());
        assertEquals(smallRatio, largeRatio, 0.002f);
    }

    @Test
    public void collapsedSpanReturnsLowerBoundInsteadOfDividing() {
        // 气泡比屏还宽时区间长度为 0：不能除零，退回下限
        assertEquals(50, FloatBallAnchor.toPixels(500, 50, 50));
    }
}
