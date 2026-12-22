package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 边缘滑切模式的方向判定与边缘触发区。
 *
 * <p>只测纯坐标逻辑：触摸适配层（{@code MotionEvent}）在 JVM 单测里没有真实事件，
 * 判定口径全部收敛在 {@link EdgeSwipeDetector#isFromLeftEdge} /
 * {@link EdgeSwipeDetector#isFromRightEdge} / {@link EdgeSwipeDetector#directionOf} 三个入口。
 *
 * {@link TouchGestureRules#PAGE_SWIPE_MIN_PX}（48px，裸像素口径）。本测试里的 {@link #THRESHOLD} 一直是那个常量的别名，因此
 * 「本类不另立阈值」这条约束在这一轮自动跟着变——这正是当初把它写成别名的目的。
 */
public class EdgeSwipeDetectorTest {

    private static final int EDGE_WIDTH = 48;
    /** 翻页阈值：来自车机规范，不在这里另设。 */
    private static final int THRESHOLD = TouchGestureRules.PAGE_SWIPE_MIN_PX;
    private static final int SCREEN_WIDTH = 1024;

    private static EdgeSwipeDetector detector() {
        return new EdgeSwipeDetector(EDGE_WIDTH);
    }

    // ---------------- 边缘触发区 ----------------

    @Test
    public void leftEdgeCoversOnlyFirstBand() {
        EdgeSwipeDetector detector = detector();
        assertTrue(detector.isFromLeftEdge(0));
        assertTrue(detector.isFromLeftEdge(EDGE_WIDTH - 1));
        assertFalse(detector.isFromLeftEdge(EDGE_WIDTH));
        assertFalse(detector.isFromLeftEdge(SCREEN_WIDTH / 2));
    }

    @Test
    public void rightEdgeCoversOnlyLastBand() {
        EdgeSwipeDetector detector = detector();
        assertTrue(detector.isFromRightEdge(SCREEN_WIDTH - 1, SCREEN_WIDTH));
        assertTrue(detector.isFromRightEdge(SCREEN_WIDTH - EDGE_WIDTH + 1, SCREEN_WIDTH));
        assertFalse(detector.isFromRightEdge(SCREEN_WIDTH - EDGE_WIDTH, SCREEN_WIDTH));
        assertFalse(detector.isFromRightEdge(SCREEN_WIDTH / 2, SCREEN_WIDTH));
    }

    @Test
    public void unmeasuredRightEdgeIsNeverMatched() {
        assertFalse(detector().isFromRightEdge(SCREEN_WIDTH - 1, 0));
        assertFalse(detector().isFromRightEdge(SCREEN_WIDTH - 1, -1));
    }

    @Test
    public void nonPositiveEdgeWidthFallsBackToOne() {
        // 退化入参不该让「边缘带」变成整屏
        EdgeSwipeDetector degenerate = new EdgeSwipeDetector(0);
        assertTrue(degenerate.isFromLeftEdge(0));
        assertFalse("宽度 0 按 1px 处理，第 1 个像素之外就不是边缘了",
                degenerate.isFromLeftEdge(1));
        assertNotNull(new EdgeSwipeDetector(-10));
    }

    // ---------------- 方向判定 ----------------

    @Test
    public void horizontalSwipePastThresholdReportsDirection() {
        EdgeSwipeDetector detector = detector();
        assertEquals(EdgeSwipeDetector.DIRECTION_LEFT, detector.directionOf(-THRESHOLD - 1, 0));
        assertEquals(EdgeSwipeDetector.DIRECTION_RIGHT, detector.directionOf(THRESHOLD + 1, 0));
    }

    @Test
    public void exactlyAtThresholdReportsDirection() {
        EdgeSwipeDetector detector = detector();
        assertEquals("恰好 48px 算翻页：阈值取「达到」",
                EdgeSwipeDetector.DIRECTION_LEFT, detector.directionOf(-THRESHOLD, 0));
        assertEquals(EdgeSwipeDetector.DIRECTION_RIGHT, detector.directionOf(THRESHOLD, 0));
    }

    @Test
    public void swipeWithinThresholdIsNone() {
        EdgeSwipeDetector detector = detector();
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE, detector.directionOf(0, 0));
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE, detector.directionOf(THRESHOLD / 2, 0));
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE, detector.directionOf(-THRESHOLD / 2, 0));
        assertEquals("差 1px 就是另一种行为，这里钉死",
                EdgeSwipeDetector.DIRECTION_NONE, detector.directionOf(-(THRESHOLD - 1), 0));
    }

    @Test
    public void diagonalSwipeIsNone() {
        EdgeSwipeDetector detector = detector();
        // 45° 斜滑：横纵位移相等，不当作横向切模式
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE,
                detector.directionOf(THRESHOLD * 3, THRESHOLD * 3));
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE,
                detector.directionOf(-THRESHOLD * 3, THRESHOLD * 3));
        // 纵向占优：横向也不小，但仍算没滑
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE,
                detector.directionOf(THRESHOLD + 10, THRESHOLD + 40));
    }

    @Test
    public void verticalSwipeIsNone() {
        EdgeSwipeDetector detector = detector();
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE, detector.directionOf(0, -THRESHOLD * 4));
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE, detector.directionOf(THRESHOLD / 3, THRESHOLD * 4));
    }

    @Test
    public void upwardAndDownwardHorizontalSwipeBothCount() {
        EdgeSwipeDetector detector = detector();
        // 横向占优时，纵向带一点偏移仍可识别
        assertEquals(EdgeSwipeDetector.DIRECTION_RIGHT,
                detector.directionOf(THRESHOLD * 2, -THRESHOLD));
        assertEquals(EdgeSwipeDetector.DIRECTION_LEFT,
                detector.directionOf(-THRESHOLD * 2, THRESHOLD));
    }

    @Test
    public void thresholdIsTheCarRuleConstant() {
        // 阈值只有一处真相：本类不持有自己的阈值
        assertEquals(48, TouchGestureRules.PAGE_SWIPE_MIN_PX);
        assertEquals(TouchGestureRules.PAGE_SWIPE_MIN_PX, THRESHOLD);
    }
}
