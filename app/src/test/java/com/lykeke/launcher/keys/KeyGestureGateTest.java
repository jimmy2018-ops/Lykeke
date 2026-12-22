package com.lykeke.launcher.keys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>覆盖的十条边界就是这件事全部可能出错的地方：
 * 只配单击零延迟、双击窗口内两下、窗口超时仍未二按、长按到点、按住松手不算长按、
 * 单击与双击同配时单击必须等窗口、连续狂按不误判、单击立即响应开关把双击废掉、
 * 一位都不配时恒无事、复位语义。
 *
 * <p>时间全部由用例喂进去，不睡线程，所以这些断言在任何机器上都是确定性的。
 */
public class KeyGestureGateTest {

    private static final int S = KeyGestureGate.MODE_SINGLE;
    private static final int D = KeyGestureGate.MODE_DOUBLE;
    private static final int L = KeyGestureGate.MODE_LONG;

    // ---------------- 1. 只配单击：零延迟 ----------------

    @Test
    public void singleOnlyFiresImmediatelyOnDown() {
        KeyGestureGate gate = new KeyGestureGate(S, false);
        assertEquals(KeyGestureGate.Event.SINGLE, gate.onDown(1000L));
        assertFalse("只配单击不该挂任何定时器", gate.isPending());
        assertEquals(-1L, gate.nextDeadline(1000L));
    }

    @Test
    public void singleOnlyIgnoresRelease() {
        KeyGestureGate gate = new KeyGestureGate(S, false);
        gate.onDown(1000L);
        assertEquals(KeyGestureGate.Event.NONE, gate.onUp(1050L));
    }

    // ---------------- 2. 双击 ----------------

    @Test
    public void doubleTapWithinWindowFiresDouble() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1000L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onUp(1080L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1200L));
        assertEquals(KeyGestureGate.Event.DOUBLE, gate.onUp(1280L));
        assertFalse(gate.isPending());
    }

    @Test
    public void doubleTapExactlyAtWindowEdgeStillCounts() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        gate.onDown(1000L);
        gate.onUp(1050L);
        gate.onDown(1000L + KeyGestureGate.DOUBLE_TAP_MS);
        assertEquals(KeyGestureGate.Event.DOUBLE, gate.onUp(1500L));
    }

    @Test
    public void lateSecondTapBeyondWindowDeliversFirstAsSingle() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        gate.onDown(1000L);
        gate.onUp(1050L);
        long late = 1000L + KeyGestureGate.DOUBLE_TAP_MS + 1L;
        assertEquals("超窗的第二下：第一下先兑现成单击，不能丢",
                KeyGestureGate.Event.SINGLE, gate.onDown(late));
        assertTrue("这一下成为新一轮的第一下", gate.isPending());
    }

    // ---------------- 3. 超时未二次按下：兑现单击 ----------------

    @Test
    public void noSecondTapWithinWindowDeliversSingleOnTimeout() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        gate.onDown(1000L);
        gate.onUp(1080L);
        assertTrue("窗口没关之前必须挂着", gate.isPending());
        assertEquals(1000L + KeyGestureGate.DOUBLE_TAP_MS, gate.nextDeadline(1080L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onTimer(1299L));
        assertEquals(KeyGestureGate.Event.SINGLE, gate.onTimer(1300L));
        assertFalse(gate.isPending());
    }

    // ---------------- 4. 长按 ----------------

    @Test
    public void longPressFiresAtThresholdWithoutRelease() {
        KeyGestureGate gate = new KeyGestureGate(S | L, false);
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1000L));
        assertEquals(1000L + KeyGestureGate.LONG_PRESS_MS, gate.nextDeadline(1000L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onTimer(1499L));
        assertEquals(KeyGestureGate.Event.LONG, gate.onTimer(1500L));
    }

    @Test
    public void quickPressWithLongConfiguredStillDeliversSingle() {
        KeyGestureGate gate = new KeyGestureGate(S | L, false);
        gate.onDown(1000L);
        assertEquals(KeyGestureGate.Event.SINGLE, gate.onUp(1130L));
        assertFalse("短按松手后不该再等长按", gate.isPending());
    }

    @Test
    public void longPressThenReleaseDoesNotAlsoFire() {
        KeyGestureGate gate = new KeyGestureGate(S | L, false);
        gate.onDown(1000L);
        assertEquals(KeyGestureGate.Event.LONG, gate.onTimer(1600L));
        assertEquals("松手不能再补一次", KeyGestureGate.Event.NONE, gate.onUp(1700L));
        assertFalse(gate.isPending());
    }

    @Test
    public void repeatedDownWhileHeldDoesNotRepeatAction() {
        KeyGestureGate gate = new KeyGestureGate(S | L, false);
        gate.onDown(1000L);
        gate.onTimer(1600L);                       // 长按兑现
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1700L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1800L));
    }

    // ---------------- 5. 单击 + 双击同配：单击必须等窗口 ----------------

    @Test
    public void singleWaitsForDoubleWindowWhenBothConfigured() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        gate.onDown(1000L);
        gate.onUp(1040L);                          // 松手了，但还不能判单击
        assertEquals("双击未关窗，单击必须等着", KeyGestureGate.Event.NONE, gate.onUp(1040L));
        assertEquals(KeyGestureGate.Event.SINGLE, gate.onTimer(1300L));
    }

    // ---------------- 6. 连按狂按不误判 ----------------

    @Test
    public void doubleTapFiresOnTheReleaseOfSecondTapOnly() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        gate.onDown(1000L);
        gate.onUp(1040L);
        assertEquals("第二下按下时还不能判双击（要等松手确认是短按）",
                KeyGestureGate.Event.NONE, gate.onDown(1100L));
        assertEquals(KeyGestureGate.Event.DOUBLE, gate.onUp(1140L));
    }

    @Test
    public void rapidTripleTapYieldsDoubleThenNothingSpurious() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        gate.onDown(1000L);
        gate.onUp(1040L);
        gate.onDown(1100L);
        assertEquals(KeyGestureGate.Event.DOUBLE, gate.onUp(1140L));
        // 双击已兑现后第三下重新开始，不会因为「还热着」多给一次单击
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1180L));
        assertEquals(KeyGestureGate.Event.SINGLE, gate.onTimer(1480L));
    }

    @Test
    public void fiveRapidTapsNeverProduceLong() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        int longs = 0;
        for (int i = 0; i < 5; i++) {
            long at = 1000L + i * 120L;
            if (gate.onDown(at) == KeyGestureGate.Event.LONG) {
                longs++;
            }
            if (gate.onUp(at + 60L) == KeyGestureGate.Event.LONG) {
                longs++;
            }
        }
        assertEquals("连按不该被认成长按", 0, longs);
    }

    @Test
    public void tripleTapConfiguredForAllThreeNeverReportsLong() {
        KeyGestureGate gate = new KeyGestureGate(S | D | L, false);
        KeyGestureGate.Event[] seen = new KeyGestureGate.Event[6];
        seen[0] = gate.onDown(1000L);
        seen[1] = gate.onUp(1100L);
        seen[2] = gate.onDown(1200L);
        seen[3] = gate.onUp(1300L);
        seen[4] = gate.onDown(1400L);
        seen[5] = gate.onUp(1500L);
        for (KeyGestureGate.Event event : seen) {
            assertFalse("每一下都在 300ms 内松开，不该有长按", event == KeyGestureGate.Event.LONG);
        }
    }

    // ---------------- 7. 单击立即响应：双击与长按一并失效 ----------------

    @Test
    public void immediateSingleFiresOnEveryDownAndDisablesDouble() {
        KeyGestureGate gate = new KeyGestureGate(S | D | L, true);
        assertEquals(KeyGestureGate.Event.SINGLE, gate.onDown(1000L));
        assertEquals(KeyGestureGate.Event.SINGLE, gate.onDown(1100L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onUp(1150L));
        assertEquals("开着立即响应时不该再挂窗口", -1L, gate.nextDeadline(1150L));
    }

    @Test
    public void immediateSingleStillSilentWhenSingleNotConfigured() {
        KeyGestureGate gate = new KeyGestureGate(D, true);
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1000L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1100L));
    }

    @Test
    public void configuredModeIsPreservedEvenWhenImmediateSingleIsOn() {
        KeyGestureGate gate = new KeyGestureGate(S | D, true);
        assertEquals(S | D, gate.configuredMode());
        assertEquals(S, gate.mode());
    }

    // ---------------- 8. 一位都不配 ----------------

    @Test
    public void noModeNeverFires() {
        KeyGestureGate gate = new KeyGestureGate(0, false);
        assertEquals(KeyGestureGate.Event.NONE, gate.onDown(1000L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onUp(1100L));
        assertEquals(KeyGestureGate.Event.NONE, gate.onTimer(9999L));
        assertFalse(gate.isPending());
    }

    @Test
    public void longOnlyDoesNotFabricateSingle() {
        KeyGestureGate gate = new KeyGestureGate(L, false);
        gate.onDown(1000L);
        assertEquals("只配长按，短按不该给单击", KeyGestureGate.Event.NONE, gate.onUp(1100L));
        assertFalse(gate.isPending());
    }

    // ---------------- 9. 复位与自愈 ----------------

    @Test
    public void resetClearsPendingGesture() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        gate.onDown(1000L);
        gate.onUp(1040L);
        assertTrue(gate.isPending());
        gate.reset();
        assertFalse(gate.isPending());
        assertEquals(KeyGestureGate.Event.NONE, gate.onTimer(5000L));
    }

    @Test
    public void releaseWithoutDownIsHarmless() {
        KeyGestureGate gate = new KeyGestureGate(S | D | L, false);
        assertEquals(KeyGestureGate.Event.NONE, gate.onUp(1000L));
        assertFalse(gate.isPending());
    }

    @Test
    public void phaseNameNeverNull() {
        KeyGestureGate gate = new KeyGestureGate(S | D, false);
        assertTrue(gate.phaseName().length() > 0);
        gate.onDown(1000L);
        assertTrue(gate.phaseName().length() > 0);
    }
}
