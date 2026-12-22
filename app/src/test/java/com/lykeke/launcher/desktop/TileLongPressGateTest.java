package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么值得单测</b>：本轮把拖拽的入口从「一动就拖」改成「按住满一个长按时长」。
 * 这条改动最容易错在两处——①差 1ms 就起拖（用户只是点一下，卡片却飞了）；
 * ②松手之后计时没清（下一次轻点被当成「还在长按」，直接起拖）。
 * 两处都在真机上极难复现，在 JVM 里各是一行断言。
 *
 * <p>本测试只碰 {@link TileLongPressGate} 与 {@link TileDragLift#scaledBounds}：
 * 两者都是纯算术，不 new View、不碰控制器、不读存储。
 */
public class TileLongPressGateTest {

    private static final long TIMEOUT = 500L;

    /** 按下还没到时长：不算长按。 */
    @Test
    public void notDueBeforeTimeout() {
        TileLongPressGate gate = new TileLongPressGate();
        gate.press(1000L);
        assertFalse("差 1ms 不该算长按", gate.isDue(1000L + TIMEOUT - 1, TIMEOUT));
        assertTrue("前提：此刻仍然按着", gate.isPressed());
    }

    /** 按满一个时长（边界值）：算长按。 */
    @Test
    public void dueExactlyAtTimeout() {
        TileLongPressGate gate = new TileLongPressGate();
        gate.press(1000L);
        assertTrue("刚好满 500ms 就该算", gate.isDue(1000L + TIMEOUT, TIMEOUT));
    }

    /** 没按下时永远不算长按。 */
    @Test
    public void neverDueWithoutPress() {
        TileLongPressGate gate = new TileLongPressGate();
        assertFalse(gate.isPressed());
        assertFalse("没按下过：多少毫秒都不算", gate.isDue(99999L, TIMEOUT));
    }

    /** 松手之后计时清掉：再问就不算长按。 */
    @Test
    public void releaseClearsTimer() {
        TileLongPressGate gate = new TileLongPressGate();
        gate.press(1000L);
        gate.release();
        assertFalse("松手后不再按着", gate.isPressed());
        assertFalse("松手后不该被判成长按", gate.isDue(1000L + TIMEOUT * 10, TIMEOUT));
    }

    /** 重新按下重新计时：上一轮按了很久不影响这一轮。 */
    @Test
    public void pressRestartsTimer() {
        TileLongPressGate gate = new TileLongPressGate();
        gate.press(1000L);
        gate.release();
        gate.press(5000L);
        assertFalse("新一轮还没到时长", gate.isDue(5000L + TIMEOUT - 1, TIMEOUT));
        assertTrue("到点才算", gate.isDue(5000L + TIMEOUT, TIMEOUT));
    }

    /** 时长非法（0 / 负数）按兜底值处理，不是「立刻算长按」。 */
    @Test
    public void invalidTimeoutFallsBackInsteadOfFiringImmediately() {
        TileLongPressGate gate = new TileLongPressGate();
        gate.press(0L);
        assertFalse("0 不是「立刻」", gate.isDue(1L, 0L));
        assertTrue("兜底 500ms 到点才算",
                gate.isDue(TileLongPressGate.FALLBACK_TIMEOUT_MS, 0L));
    }

    /** 事件时间从 0 起算也正确（0 是合法时间戳，不是「没按下」）。 */
    @Test
    public void zeroEventTimeIsAValidPress() {
        TileLongPressGate gate = new TileLongPressGate();
        gate.press(0L);
        assertTrue("0ms 按下也是按下", gate.isPressed());
        assertTrue(gate.isDue(TIMEOUT, TIMEOUT));
    }

    // ---------------- 拿起态几何 ----------------

    /** 放大以卡片中心为轴：宽高各乘 1.1，中心不动。 */
    @Test
    public void scaledBoundsGrowAroundCenter() {
        int[] out = new int[4];
        // 200×200 的卡，中心 (200,300)
        TileDragLift.scaledEdges(100, 200, 300, 400, TileDragLift.SCALE, 0f, 0f, out);
        assertEquals("左边各缩 10px", 90, out[0]);
        assertEquals("上边各缩 10px", 190, out[1]);
        assertEquals("右边各涨 10px", 310, out[2]);
        assertEquals("下边各涨 10px", 410, out[3]);
        assertEquals("中心不动", 200, (out[0] + out[2]) / 2);
        assertEquals("中心不动", 300, (out[1] + out[3]) / 2);
    }

    /** 位移整体平移，不改变尺寸。 */
    @Test
    public void scaledBoundsFollowTranslation() {
        int[] still = new int[4];
        int[] moved = new int[4];
        TileDragLift.scaledEdges(100, 200, 300, 400, TileDragLift.SCALE, 0f, 0f, still);
        TileDragLift.scaledEdges(100, 200, 300, 400, TileDragLift.SCALE, 40f, -25f, moved);
        assertEquals("宽不变", still[2] - still[0], moved[2] - moved[0]);
        assertEquals("高不变", still[3] - still[1], moved[3] - moved[1]);
        assertEquals("左边平移 40", still[0] + 40, moved[0]);
        assertEquals("上边平移 -25", still[1] - 25, moved[1]);
    }

    /** 非法缩放比按 1 处理：拿到的就是原矩形（不会把卡片缩没）。 */
    @Test
    public void invalidScaleFallsBackToIdentity() {
        int[] out = new int[4];
        TileDragLift.scaledEdges(10, 20, 110, 70, 0f, 0f, 0f, out);
        assertEquals(10, out[0]);
        assertEquals(20, out[1]);
        assertEquals(110, out[2]);
        assertEquals(70, out[3]);
        TileDragLift.scaledEdges(10, 20, 110, 70, -2f, 0f, 0f, out);
        assertEquals("负数也不缩放", 110, out[2]);
    }

    /** 放大倍数就是派单给的 1.1，不是实现自己挑的另一档。 */
    @Test
    public void scaleIsTheValueTheTicketAskedFor() {
        assertEquals(1.1f, TileDragLift.SCALE, 0f);
    }
}
