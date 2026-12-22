package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>被测对象是纯函数（老车机 API 19 上没有 Robolectric），每条规矩在这里钉死，
 * 视图层只负责把像素翻译成入参。
 *
 * <p>重点覆盖三类边界：
 * <ol>
 *   <li><b>48px 阈值两侧</b>——47 不算、48 算。数值取全屏触控入口上的
 *       {@code 48.0f}（裸像素口径），量测记录见差距表 §2；</li>
 *   <li><b>三指口径</b>——三指指头数与三指阈值都要与单指同源，
 *   <li><b>斜滑与竖直滑</b>——横纵相等、纵向更大，一律不算翻页。</li>
 * </ol>
 */
public class TouchGestureRulesTest {

    /** 阈值本身。 */
    private static final int MIN = TouchGestureRules.PAGE_SWIPE_MIN_PX;

    // ---------------- 第 1 条：翻页要滑够 48px ----------------

    @Test
    public void thresholdIsTheBenchmarkValue() {
        assertEquals("阈值取全屏触控入口量到的 48.0f", 48, MIN);
    }

    @Test
    public void oneLessThanThresholdIsNotAPageSwipe() {
        assertFalse("47px 不翻页：这是防误触的整条线", TouchGestureRules.isPageSwipeDistance(MIN - 1));
        assertFalse(TouchGestureRules.isPageSwipeDistance(-(MIN - 1)));
    }

    @Test
    public void exactlyAtThresholdIsAPageSwipe() {
        assertTrue("恰好 48px 算翻页（阈值取「达到」而不是「超过」）",
                TouchGestureRules.isPageSwipeDistance(MIN));
        assertTrue(TouchGestureRules.isPageSwipeDistance(-MIN));
        assertEquals("恰好 48px 时检测器给出方向",
                EdgeSwipeDetector.DIRECTION_LEFT,
                new EdgeSwipeDetector(48).directionOf(-MIN, 0));
        assertEquals(EdgeSwipeDetector.DIRECTION_RIGHT,
                new EdgeSwipeDetector(48).directionOf(MIN, 0));
    }

    @Test
    public void eightyPixelsNowCounts() {
        // 48px 证据下 80px 必须算一次翻页，这条钉住回改真的生效了
        assertEquals(EdgeSwipeDetector.DIRECTION_LEFT,
                new EdgeSwipeDetector(48).directionOf(-80, 0));
        assertEquals(EdgeSwipeDetector.DIRECTION_RIGHT,
                new EdgeSwipeDetector(48).directionOf(80, 0));
    }

    @Test
    public void diagonalSwipeIsNeverAPageSwipe() {
        EdgeSwipeDetector detector = new EdgeSwipeDetector(48);
        assertEquals("45° 斜滑：横纵相等，不算翻页",
                EdgeSwipeDetector.DIRECTION_NONE,
                detector.directionOf(MIN, MIN));
        assertEquals("纵向更大：不算翻页",
                EdgeSwipeDetector.DIRECTION_NONE,
                detector.directionOf(-MIN, MIN + 40));
    }

    @Test
    public void verticalSwipeIsNeverAPageSwipe() {
        assertEquals(EdgeSwipeDetector.DIRECTION_NONE,
                new EdgeSwipeDetector(48).directionOf(0, -MIN * 3));
    }

    // ---------------- 第 2 / 3 / 4 条：多指放开、下拉恢复、边缘返回仍禁 ----------------

    @Test
    public void multiTouchIsAllowed() {
        assertTrue("三指横滑是本工程的手势语义（三指指头数 = 3），不能一概禁掉",
                TouchGestureRules.allowsMultiTouch());
    }

    @Test
    public void pullDownIsAllowed() {
        assertTrue("下拉手势保留早期迭代之前语义（下拉切上一条视频）",
                TouchGestureRules.allowsPullDown());
    }

    /**
     *
     * <p>早期迭代这里是 {@code assertFalse}，理由是「边缘滑翻的是页、
     * 返回走返回键与返回钮」。车主实测推翻了这条前提：无障碍没开、又不是默认桌面时，
     * 悬浮球的返回 / 回桌面 / 最近任务三个出口一起断，人被困住出不来。
     * 因此这一档必须有不要授权的手势退路。
     */
    @Test
    public void edgeBackIsAllowed() {
        assertTrue("无障碍没开时必须有一条不要授权的手势退路（早期迭代改判）",
                TouchGestureRules.allowsEdgeBack());
    }

    // ---------------- 三指口径与单指同源 ----------------

    @Test
    public void threeFingerThresholdSharesTheSingleFingerRule() {
        assertEquals("三指与单指共用同一条 48px 判据，不许两处各立一个",
                TouchGestureRules.PAGE_SWIPE_MIN_PX,
                TouchGestureRules.THREE_FINGER_SWIPE_MIN_PX);
        assertTrue(TouchGestureRules.isPageSwipeDistance(
                TouchGestureRules.THREE_FINGER_SWIPE_MIN_PX));
    }

    @Test
    public void threeFingerPointerCountIsThree() {
        assertEquals("三指指头数是 3", 3,
                TouchGestureRules.THREE_FINGER_POINTERS);
    }

    // ---------------- 边缘带：翻页仍要求边缘起手 ----------------

    @Test
    public void pageSwipeStillRequiresEdgeStart() {
        EdgeSwipeDetector detector = new EdgeSwipeDetector(48);
        assertTrue("屏幕左边缘起手", detector.isFromLeftEdge(0));
        assertFalse("屏幕中间起手：留给磁贴拖拽", detector.isFromLeftEdge(400));
        assertTrue(detector.isFromRightEdge(1000, 1024));
        assertFalse(detector.isFromRightEdge(400, 1024));
    }
}
