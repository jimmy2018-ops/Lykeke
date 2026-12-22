package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * {@link ThreeFingerTracker} 单测：三指手势的「接管」与「认领」是两件事（复审 P1）。
 *
 * <p><b>为什么测的是重载而不是 {@code MotionEvent}</b>：本工程只有 JUnit 4，没有 Robolectric /
 * Mockito，{@code MotionEvent} 在 JVM 上造不出真实事件（同 {@code OpenServiceReceiverTest}
 * 的范式）。所以 {@code track(MotionEvent, ...)} 只做「取指头数 + 量位移」两件事，
 * 判定本体落在同名的 {@code track(int pointerCount, int dx, ...)} 上，单测直调本体。
 *
 * <p><b>钉住的行为</b>：出口 {@link ModeSwipeContainer.OnThreeFingerSwipeListener#onThreeFingerSwipe(int)}
 * 返回 false 时<b>不许认领</b>——事件必须放行给子视图，整笔也不再滑成单指翻页。
 * 与接口语义正好相反。
 */
public class ThreeFingerTrackerTest {

    private static final int DOWN_X = 500;
    /** 够三指，且刚好滑过 48px 判据。 */
    private static final int SLID = 60;
    /** 够三指，但还没滑够。 */
    private static final int NOT_ENOUGH = 10;

    private ThreeFingerTracker tracker;

    @Before
    public void setUp() {
        tracker = new ThreeFingerTracker();
        tracker.reset(DOWN_X);
    }

    // ---------------- 出口说 false：不认领、放行 ----------------

    @Test
    public void declineMeansNotClaimedAndEventPassesThrough() {
        assertFalse("出口返 false（本机无投屏通道）：不许认领，事件必须放行",
                tracker.track(3, SLID, dx -> false));
        assertFalse("认领标记必须一并清掉，容器才不会再把它当三指笔画吞", tracker.isClaimed());
        assertTrue("容器据此整笔放行，不再滑成单指翻页", tracker.isDeclined());
    }

    @Test
    public void declinedStrokeIsNotRetriedOnLaterMoves() {
        tracker.track(3, SLID, dx -> false);
        final int[] calls = {0};
        boolean claimed = tracker.track(3, SLID * 2, dx -> {
            calls[0]++;
            return true;
        });
        assertFalse("本笔已被拒绝过：后续 MOVE 不再回调，否则 toast 会刷成一片", claimed);
        org.junit.Assert.assertEquals("同一笔只问出口一次", 0, calls[0]);
    }

    // ---------------- 出口说 true：认领、吞事件 ----------------

    @Test
    public void acceptMeansClaimedAndEventIsSwallowed() {
        assertTrue("出口返 true：认领本笔手势",
                tracker.track(3, SLID, dx -> true));
        assertTrue(tracker.isClaimed());
        assertFalse("认领成功不是「被拒绝」", tracker.isDeclined());
    }

    @Test
    public void acceptedStrokeKeepsSwallowingLaterMoves() {
        tracker.track(3, SLID, dx -> true);
        final int[] calls = {0};
        boolean claimed = tracker.track(3, SLID * 3, dx -> {
            calls[0]++;
            return true;
        });
        assertTrue("认领后后续 MOVE 继续吞", claimed);
        org.junit.Assert.assertEquals("一笔手势只触发一次动作", 0, calls[0]);
    }

    // ---------------- 边界：还没滑够 / 指头不够 ----------------

    @Test
    public void belowThresholdClaimsButDoesNotFire() {
        final int[] calls = {0};
        assertTrue("三指落手但还没滑够：先接管（停止单指跟手），不回调动作",
                tracker.track(3, NOT_ENOUGH, dx -> {
                    calls[0]++;
                    return true;
                }));
        org.junit.Assert.assertEquals("没滑够不许触发动作", 0, calls[0]);
        assertTrue(tracker.track(3, SLID, dx -> true));
    }

    @Test
    public void twoFingersAreNeverThreeFinger() {
        final int[] calls = {0};
        assertFalse(tracker.track(2, SLID, dx -> {
            calls[0]++;
            return true;
        }));
        assertFalse(tracker.isClaimed());
        org.junit.Assert.assertEquals("两指不归三指出口", 0, calls[0]);
    }

    @Test
    public void resetClearsDeclineSoNextStrokeCanClaim() {
        tracker.track(3, SLID, dx -> false);
        tracker.reset(DOWN_X);
        assertFalse("新一笔不继承上一笔的拒绝", tracker.isDeclined());
        assertTrue("上一笔没通道、这一笔有通道：照常认领", tracker.track(3, SLID, dx -> true));
    }
}
