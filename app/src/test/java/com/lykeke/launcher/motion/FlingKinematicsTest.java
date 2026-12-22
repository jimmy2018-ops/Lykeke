package com.lykeke.launcher.motion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link FlingKinematics} 单测：速度 → 惯性落点。
 *
 * <p><b>为什么值得单测</b>：这段是「手指一松还动不动」的全部判据。四类错法在真机上都极难复现，
 * 在 JVM 里各是一行断言：
 * <ol>
 *   <li>0 速度也在甩 —— 每一次轻点都翻页；</li>
 *   <li>正负方向反了 —— 想往右变成往左；</li>
 *   <li>到边没停 —— 最后一页甩一下，屏幕上露出根本不存在的第四页；</li>
 *   <li>极快速度没封顶 —— 一帧跨过整屏，用户只看到闪一下。</li>
 * </ol>
 *
 * <p>本测试只碰 {@link FlingKinematics}：纯整数算术，不 new View、不碰 {@code OverScroller}、
 * 不读资源、不依赖密度。
 */
public class FlingKinematicsTest {

    /** 三模式页：壁纸 / 车辆 / 地图。 */
    private static final int PAGE_COUNT = 3;

    /** 中段那一页：两个方向都还有余量，用来验方向而不撞边界。 */
    private static final int MIDDLE_PAGE = 1;

    /** 一次快甩的量级（px/s）。 */
    private static final long FAST = 1200L;

    // ---------------- 门槛 ----------------

    /** 0 速度不是甩：松手停住，与补惯性之前逐像素一致。 */
    @Test
    public void zeroVelocityIsNotFling() {
        assertFalse(FlingKinematics.isFling(0L));
        assertEquals(FlingKinematics.STEP_NONE, FlingKinematics.stepOf(0L));
        assertEquals(MIDDLE_PAGE, FlingKinematics.landingPage(0L, MIDDLE_PAGE, PAGE_COUNT));
    }

    /** 门槛两侧：门槛（含）以上算甩，差 1px/s 不算。 */
    @Test
    public void thresholdIsInclusiveAndSymmetric() {
        int threshold = FlingKinematics.MIN_FLING_VELOCITY_PX_PER_S;
        assertTrue(FlingKinematics.isFling(threshold));
        assertTrue(FlingKinematics.isFling(-threshold));
        assertFalse(FlingKinematics.isFling(threshold - 1L));
        assertFalse(FlingKinematics.isFling(-(threshold - 1L)));
    }

    /** 门槛以下的慢速拖：落点不动，位移判据仍归 EdgeSwipeDetector。 */
    @Test
    public void slowDragStaysOnCurrentPage() {
        long slow = FlingKinematics.MIN_FLING_VELOCITY_PX_PER_S - 1L;
        assertEquals(MIDDLE_PAGE, FlingKinematics.landingPage(slow, MIDDLE_PAGE, PAGE_COUNT));
        assertEquals(MIDDLE_PAGE, FlingKinematics.landingPage(-slow, MIDDLE_PAGE, PAGE_COUNT));
    }

    // ---------------- 方向 ----------------

    /** 正向速度 = 进度前进 = 下一屏。 */
    @Test
    public void positiveVelocityLandsOnNextPage() {
        assertEquals(FlingKinematics.STEP_NEXT, FlingKinematics.stepOf(FAST));
        assertEquals(2, FlingKinematics.landingPage(FAST, MIDDLE_PAGE, PAGE_COUNT));
    }

    /** 负向速度 = 进度后退 = 上一屏。 */
    @Test
    public void negativeVelocityLandsOnPreviousPage() {
        assertEquals(FlingKinematics.STEP_PREV, FlingKinematics.stepOf(-FAST));
        assertEquals(0, FlingKinematics.landingPage(-FAST, MIDDLE_PAGE, PAGE_COUNT));
    }

    /** 甩得再快也只走一页：分页器不是列表，甩一次翻十屏只会看到闪一下。 */
    @Test
    public void fastFlingStillMovesExactlyOnePage() {
        assertEquals(2, FlingKinematics.landingPage(9000L, MIDDLE_PAGE, PAGE_COUNT));
        assertEquals(0, FlingKinematics.landingPage(-9000L, MIDDLE_PAGE, PAGE_COUNT));
    }

    // ---------------- 边界 ----------------

    /** 首页往后退：到边就停，不环绕、不回弹。 */
    @Test
    public void backFlingOnFirstPageStops() {
        assertEquals(0, FlingKinematics.landingPage(-FAST, 0, PAGE_COUNT));
    }

    /** 末页往前进：同样停住。 */
    @Test
    public void forwardFlingOnLastPageStops() {
        assertEquals(PAGE_COUNT - 1,
                FlingKinematics.landingPage(FAST, PAGE_COUNT - 1, PAGE_COUNT));
    }

    /** 首页往前进、末页往后退都照常走一页（边界只挡越界那一个方向）。 */
    @Test
    public void inRangeDirectionsStillWorkAtEdges() {
        assertEquals(1, FlingKinematics.landingPage(FAST, 0, PAGE_COUNT));
        assertEquals(PAGE_COUNT - 2,
                FlingKinematics.landingPage(-FAST, PAGE_COUNT - 1, PAGE_COUNT));
    }

    /** 单页容器：两个方向都无处可去。 */
    @Test
    public void singlePageContainerNeverMoves() {
        assertEquals(0, FlingKinematics.landingPage(FAST, 0, 1));
        assertEquals(0, FlingKinematics.landingPage(-FAST, 0, 1));
    }

    /** 页数非法：返回 0，不抛异常。 */
    @Test
    public void nonPositivePageCountFallsBackToFirstPage() {
        assertEquals(0, FlingKinematics.landingPage(FAST, MIDDLE_PAGE, 0));
        assertEquals(0, FlingKinematics.landingPage(FAST, MIDDLE_PAGE, -3));
    }

    /** 当前页越界：先钳到合法区间再判边界，不因为越界下标算出荒谬落点。 */
    @Test
    public void outOfRangePageIsClampedFirst() {
        assertEquals(PAGE_COUNT - 1,
                FlingKinematics.landingPage(FAST, 99, PAGE_COUNT));   // 当作末页 → 停住
        assertEquals(0, FlingKinematics.landingPage(-FAST, -7, PAGE_COUNT));  // 当作首页 → 停住
        assertEquals(PAGE_COUNT - 2,
                FlingKinematics.landingPage(-FAST, 99, PAGE_COUNT));   // 当作末页 → 后退一页
    }

    // ---------------- 速度封顶 ----------------

    /** 封顶后仍是同一个方向、同一个上限值。 */
    @Test
    public void velocityIsCappedNotClipped() {
        int cap = FlingKinematics.MAX_FLING_VELOCITY_PX_PER_S;
        assertEquals(cap, FlingKinematics.boundVelocity(cap * 7L));
        assertEquals(-cap, FlingKinematics.boundVelocity(-cap * 7L));
        assertEquals(1200, FlingKinematics.boundVelocity(1200L));
    }

    /** 门槛以下的速度传进 OverScroller 只会被它当 0，这里提前清干净。 */
    @Test
    public void subThresholdVelocityBoundsToZero() {
        assertEquals(0, FlingKinematics.boundVelocity(0L));
        assertEquals(0, FlingKinematics.boundVelocity(
                FlingKinematics.MIN_FLING_VELOCITY_PX_PER_S - 1L));
        assertEquals(0, FlingKinematics.boundVelocity(
                -(FlingKinematics.MIN_FLING_VELOCITY_PX_PER_S - 1L)));
    }
}
