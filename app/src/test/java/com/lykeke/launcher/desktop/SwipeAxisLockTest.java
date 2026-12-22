package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * {@link SwipeAxisLock} 单测：一笔手势到底算横向还是竖直。
 *
 * <p>这是「左右滑切模式」与「下拉通知栏」不打架的关键：锁成竖直后，
 * 横向抖动再大也不能再翻成横向。
 */
public class SwipeAxisLockTest {

    private static final int SLOP = 24;

    @Test
    public void smallMovementStaysUndecided() {
        assertEquals(SwipeAxisLock.AXIS_UNDECIDED,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, 0, 0, SLOP));
        assertEquals(SwipeAxisLock.AXIS_UNDECIDED,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, SLOP - 1, SLOP - 1, SLOP));
    }

    @Test
    public void horizontalDominantLocksHorizontal() {
        assertEquals(SwipeAxisLock.AXIS_HORIZONTAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, SLOP + 1, 0, SLOP));
        assertEquals(SwipeAxisLock.AXIS_HORIZONTAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, -SLOP - 30, SLOP - 1, SLOP));
    }

    @Test
    public void verticalDominantLocksVertical() {
        assertEquals(SwipeAxisLock.AXIS_VERTICAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, 0, SLOP + 1, SLOP));
        assertEquals(SwipeAxisLock.AXIS_VERTICAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, SLOP - 1, -SLOP - 30, SLOP));
    }

    @Test
    public void perfectDiagonalIsTreatedAsVertical() {
        assertEquals("横纵相等时让位给竖直手势，宁可漏切一次也不误切",
                SwipeAxisLock.AXIS_VERTICAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, SLOP + 5, SLOP + 5, SLOP));
    }

    @Test
    public void lockIsStickyForTheRestOfTheGesture() {
        assertEquals(SwipeAxisLock.AXIS_VERTICAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_VERTICAL, SLOP * 10, 1, SLOP));
        assertEquals(SwipeAxisLock.AXIS_HORIZONTAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_HORIZONTAL, 1, SLOP * 10, SLOP));
    }

    @Test
    public void nonPositiveSlopIsClampedToOne() {
        assertEquals(SwipeAxisLock.AXIS_HORIZONTAL,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, 2, 1, 0));
        assertEquals(SwipeAxisLock.AXIS_UNDECIDED,
                SwipeAxisLock.resolve(SwipeAxisLock.AXIS_UNDECIDED, 0, 0, -5));
    }
}
