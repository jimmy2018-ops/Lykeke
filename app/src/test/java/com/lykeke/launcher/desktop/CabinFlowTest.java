package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>派单要求「给定座位状态 + 风量 → 粒子位置序列」必须可单测</b>，
 * 所以这里不 new 任何 View，只对 {@link CabinFlow} / {@link CabinGeometry} 断言：
 * <ol>
 *   <li>没座位开空调时<b>一帧都不放行</b>（静止零重绘）；</li>
 *   <li>帧间隔 50ms ＝ 20fps 上限（60Hz 敲 1 秒最多出 20 帧）；</li>
 *   <li>风量决定粒子个数 / 速度 / 不透明度；</li>
 *   <li>粒子位置落在 0~1 且随相位前移、循环不越界、无累积漂移。</li>
 * </ol>
 */
public class CabinFlowTest {

    private static final long T0 = 7_000L;

    private static CabinFlow flowing(int fan) {
        CabinFlow flow = new CabinFlow();
        flow.setSeatActive(CabinGeometry.SEAT_DRIVER, true);
        flow.setSeatFan(CabinGeometry.SEAT_DRIVER, fan);
        return flow;
    }

    // ---------------- 1. 静止零重绘 ----------------

    @Test
    public void noActiveSeatMeansNotOneSingleFrame() {
        CabinFlow flow = new CabinFlow();
        assertFalse(flow.isFlowing());
        assertFalse("静止态不许放行任何一帧", flow.advance(T0));
        assertFalse(flow.advance(T0 + 10_000));
        assertFalse(flow.advance(T0 + 60_000));
    }

    @Test
    public void anActiveSeatWithZeroFanDoesNotFlow() {
        CabinFlow flow = new CabinFlow();
        flow.setSeatActive(CabinGeometry.SEAT_DRIVER, true);
        flow.setSeatFan(CabinGeometry.SEAT_DRIVER, 0);
        assertFalse("风量 0 等于风机不转", flow.isFlowing());
        assertFalse(flow.advance(T0));
    }

    @Test
    public void aFanWithoutTheSeatSwitchedOnDoesNotFlow() {
        CabinFlow flow = new CabinFlow();
        flow.setSeatFan(CabinGeometry.SEAT_DRIVER, 5);
        assertFalse("座位没开空调就没有气流", flow.isFlowing());
    }

    @Test
    public void anyOneActiveSeatIsEnoughToStartFlowing() {
        CabinFlow flow = new CabinFlow();
        flow.setSeatActive(CabinGeometry.SEAT_REAR_RIGHT, true);
        flow.setSeatFan(CabinGeometry.SEAT_REAR_RIGHT, 1);
        assertTrue(flow.isFlowing());
        assertTrue("第一帧立刻画，不白等一个间隔", flow.advance(T0));
    }

    // ---------------- 2. 20fps 上限 ----------------

    @Test
    public void theFrameIntervalIsFiftyMilliseconds() {
        assertEquals("帧间隔必须是 50ms（= 20fps 上限）", 50, CabinFlow.FRAME_INTERVAL_MS);
    }

    @Test
    public void framesInsideTheIntervalAreSkipped() {
        CabinFlow flow = flowing(4);
        flow.advance(T0);
        assertFalse("同一毫秒不许再画", flow.advance(T0));
        assertFalse("49ms 之内不许再画", flow.advance(T0 + 49));
        assertTrue("满 50ms 才放行", flow.advance(T0 + 50));
    }

    @Test
    public void sixtyFpsRequestsCollapseToTwentyFps() {
        CabinFlow flow = flowing(6);
        long now = T0;
        flow.advance(now);
        int drawn = 0;
        for (int i = 0; i < 60; i++) {          // 模拟 60Hz 敲 1 秒
            now += 16;
            if (flow.advance(now)) {
                drawn++;
            }
        }
        assertTrue("1 秒内最多 20 帧，实测 " + drawn, drawn <= 20);
        assertTrue("1 秒内也不该少得离谱，实测 " + drawn, drawn >= 15);
    }

    // ---------------- 3. 风量决定强度 ----------------

    @Test
    public void fanLevelDecidesHowManyParticlesThereAre() {
        assertEquals(0, CabinFlow.particleCount(false, 7));
        assertEquals(0, CabinFlow.particleCount(true, 0));
        int previous = 0;
        for (int fan = 1; fan <= 7; fan++) {
            int count = CabinFlow.particleCount(true, fan);
            assertTrue("风量越大粒子越多（第 " + fan + " 档）", count > previous);
            previous = count;
        }
    }

    @Test
    public void fanLevelDecidesTheSpeedScale() {
        assertEquals(0f, CabinFlow.speedScale(0), 0.0001f);
        float previous = 0f;
        for (int fan = 1; fan <= 7; fan++) {
            float scale = CabinFlow.speedScale(fan);
            assertTrue("风量越大流得越快（第 " + fan + " 档）", scale > previous);
            previous = scale;
        }
    }

    @Test
    public void fanLevelDecidesTheOpacityScale() {
        assertEquals(0f, CabinFlow.alphaScale(0), 0.0001f);
        assertTrue("小风也更淡", CabinFlow.alphaScale(1) < CabinFlow.alphaScale(7));
        assertTrue("满档不透明度不超过 1", CabinFlow.alphaScale(7) <= 1f);
        assertTrue("满档要看得清", CabinFlow.alphaScale(7) >= 0.9f);
    }

    @Test
    public void outOfRangeFanIsClamped() {
        assertEquals(CabinFlow.speedScale(7), CabinFlow.speedScale(99), 0.0001f);
        assertEquals(CabinFlow.particleCount(true, 7), CabinFlow.particleCount(true, 99));
    }

    @Test
    public void anUnknownSeatReadsAsNotFlowing() {
        CabinFlow flow = new CabinFlow();
        assertEquals(0, flow.fanOf(-1));
        assertEquals(0, flow.fanOf(99));
        assertFalse(flow.isSeatActive(-1));
        assertFalse(flow.isSeatActive(99));
    }

    // ---------------- 4. 粒子位置序列 ----------------

    @Test
    public void positionsAreEvenlySpacedInsideZeroToOne() {
        CabinFlow flow = flowing(6);
        flow.advance(T0);
        float[] out = new float[16];
        int count = flow.positionsOf(CabinGeometry.SEAT_DRIVER, out);
        assertTrue("活跃座位必须有粒子", count > 0);
        for (int i = 0; i < count; i++) {
            assertTrue("第 " + i + " 颗粒子在流径内：" + out[i], out[i] >= 0f && out[i] < 1f);
        }
        // 等间距：相邻两颗粒子的间距应处处相同（循环处也一样）
        float spacing = out[1] - out[0];
        for (int i = 1; i < count; i++) {
            assertEquals("粒子必须等间距", spacing, out[i] - out[i - 1], 0.0001f);
        }
    }

    @Test
    public void anInactiveSeatHasNoParticlesAtAll() {
        CabinFlow flow = new CabinFlow();
        float[] out = new float[16];
        assertEquals(0, flow.positionsOf(CabinGeometry.SEAT_PASSENGER, out));
    }

    @Test
    public void particlesMoveForwardAsThePhaseAdvances() {
        CabinFlow flow = flowing(6);
        flow.advance(T0);
        float before = flow.progressOf(0, 6);
        flow.advance(T0 + CabinFlow.FRAME_INTERVAL_MS);
        float after = flow.progressOf(0, 6);
        assertTrue("相位必须单调前移：" + before + " → " + after, after > before);
    }

    @Test
    public void thePhaseWrapsInsteadOfRunningAway() {
        CabinFlow flow = flowing(7);
        long now = T0;
        flow.advance(now);
        for (int i = 0; i < 400; i++) {          // 跑 20 秒，相位要绕好几圈
            now += CabinFlow.FRAME_INTERVAL_MS;
            flow.advance(now);
            assertTrue("相位必须始终在 0~1：" + flow.phase(),
                    flow.phase() >= 0f && flow.phase() < 1f);
        }
    }

    @Test
    public void thePhaseDoesNotDriftWhenFramesAreSkipped() {
        // 同样的总时长，无论按 50ms 一帧还是按 100ms 一帧推进，相位都该落在同一处
        CabinFlow fast = flowing(6);
        fast.advance(T0);
        CabinFlow slow = flowing(6);
        slow.advance(T0);
        for (int i = 1; i <= 20; i++) {
            fast.advance(T0 + i * 50L);
        }
        for (int i = 1; i <= 10; i++) {
            slow.advance(T0 + i * 100L);
        }
        assertEquals("帧间隔抖动不该让相位漂移", fast.phase(), slow.phase(), 0.0001f);
    }

    @Test
    public void aShorterBufferOnlyGetsWhatFits() {
        CabinFlow flow = flowing(7);
        flow.advance(T0);
        float[] small = new float[2];
        assertEquals("缓冲区只有 2 格就只写 2 颗", 2, flow.positionsOf(
                CabinGeometry.SEAT_DRIVER, small));
        assertEquals(0, flow.positionsOf(CabinGeometry.SEAT_DRIVER, new float[0]));
    }

    @Test
    public void unknownSeatIndexIsRejectedNotClamped() {
        CabinFlow flow = flowing(3);
        float[] out = new float[8];
        flow.setSeatActive(-5, true);
        flow.setSeatFan(99, 4);
        assertEquals("越界座位不该被静默当作主驾", 0, flow.positionsOf(-5, out));
        assertEquals(0, flow.positionsOf(99, out));
        assertTrue("主驾本身仍然有粒子", flow.positionsOf(CabinGeometry.SEAT_DRIVER, out) > 0);
    }

    // ---------------- 5. 剖面几何 ----------------

    @Test
    public void fourSeatsAreOrderedFromFrontToRear() {
        assertEquals(4, CabinGeometry.SEAT_COUNT);
        assertTrue("主驾在最前",
                CabinGeometry.seatX(CabinGeometry.SEAT_DRIVER)
                        < CabinGeometry.seatX(CabinGeometry.SEAT_PASSENGER));
        assertTrue("前排在后排之前",
                CabinGeometry.seatX(CabinGeometry.SEAT_PASSENGER)
                        < CabinGeometry.seatX(CabinGeometry.SEAT_REAR_LEFT));
        assertTrue("左后在中右后之前",
                CabinGeometry.seatX(CabinGeometry.SEAT_REAR_LEFT)
                        < CabinGeometry.seatX(CabinGeometry.SEAT_REAR_RIGHT));
    }

    @Test
    public void everySeatHasItsOwnVent() {
        for (int a = 0; a < CabinGeometry.SEAT_COUNT; a++) {
            assertTrue("出风口必须在车身之内：座位 " + a,
                    CabinGeometry.ventX(a) > 0f && CabinGeometry.ventX(a) < 1f);
            for (int b = a + 1; b < CabinGeometry.SEAT_COUNT; b++) {
                assertTrue("两个座位不该共用同一个出风口：" + a + " / " + b,
                        CabinGeometry.ventX(a) != CabinGeometry.ventX(b));
            }
        }
    }

    @Test
    public void theVentIsAboveTheSeatSoTheFlowReadsAsFalling() {
        for (int seat = 0; seat < CabinGeometry.SEAT_COUNT; seat++) {
            assertTrue("出风口要在座位上方（y 更小）：座位 " + seat,
                    CabinGeometry.ventY(seat) < CabinGeometry.seatY(seat));
        }
    }

    @Test
    public void normalizedCoordinatesScaleWithTheCanvas() {
        assertEquals(100f, CabinGeometry.xAt(0.5f, 200), 0.0001f);
        assertEquals(300f, CabinGeometry.yAt(0.5f, 600), 0.0001f);
    }

    @Test
    public void seatIndexIsClamped() {
        assertEquals(0, CabinGeometry.clampSeat(-3));
        assertEquals(CabinGeometry.SEAT_COUNT - 1, CabinGeometry.clampSeat(99));
        assertEquals(2, CabinGeometry.clampSeat(2));
    }
}
