package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么这些能测</b>：刷不刷这件事被抽成纯逻辑（{@link PetSurface}），
 * 用假时钟喂 {@code needsFrame} 就能逐条断言；真的 {@code invalidate} 调用由
 * {@code PetView} 决定，而 {@code PetView} 只在 {@code needsFrame} 说「该刷」时才动。
 */
public class PetSurfaceTest {

    private static final long T0 = 5_000L;

    @Test
    public void twentyFpsCeilingMeansAtLeastFiftyMillisecondsBetweenFrames() {
        assertEquals("帧间隔必须是 50ms（= 20fps 上限）", 50, PetSurface.FRAME_INTERVAL_MS);
    }

    @Test
    public void theVeryFirstFrameIsDrawnImmediately() {
        PetSurface surface = new PetSurface();
        surface.applyState(PetState.IDLE);
        assertTrue("第一帧不该白等一个间隔", surface.needsFrame(T0));
    }

    @Test
    public void framesInsideTheIntervalAreSkipped() {
        PetSurface surface = new PetSurface();
        surface.applyState(PetState.IDLE);
        surface.onFrame(T0);
        assertFalse("同一毫秒不允许再画", surface.needsFrame(T0));
        assertFalse("49ms 之内不允许再画", surface.needsFrame(T0 + 49));
        assertFalse("差 1ms 也不许", surface.needsFrame(T0 + 49));
        assertTrue("满 50ms 才允许下一帧", surface.needsFrame(T0 + 50));
    }

    @Test
    public void sixtyFpsRequestCollapsesToTwentyFps() {
        // 假装外部每 16ms 就来敲一次（60fps）；实际只该放过 20fps
        PetSurface surface = new PetSurface();
        surface.applyState(PetState.ACTIVE);
        long now = T0;
        surface.onFrame(now);
        int drawn = 0;
        for (int i = 0; i < 60; i++) {          // 模拟 1 秒
            now += 16;
            if (surface.needsFrame(now)) {
                surface.onFrame(now);
                drawn++;
            }
        }
        assertTrue("1 秒内最多 20 帧，实测放出 " + drawn + " 帧", drawn <= 20);
        assertTrue("1 秒内也不该少得离谱，实测 " + drawn + " 帧", drawn >= 15);
    }

    @Test
    public void notAnimatingMeansNotOneSingleFrame() {
        PetSurface surface = new PetSurface();
        surface.setAnimating(false);
        assertFalse("静止态不许刷", surface.needsFrame(T0));
        assertFalse("过一整个间隔也不许刷", surface.needsFrame(T0 + 10_000));
        assertFalse("过一分钟也不许刷", surface.needsFrame(T0 + 60_000));
    }

    @Test
    public void sleepingStretchesTheIntervalToAWholeCycle() {
        PetSurface surface = new PetSurface();
        surface.applyState(PetState.SLEEPING);
        assertEquals("休眠档的间隔必须是一整个周期",
                PetState.SLEEPING.cycleMs(), surface.intervalMs());
        assertTrue("休眠周期的拉长必须显著大于 20fps 的间隔",
                surface.intervalMs() > PetSurface.FRAME_INTERVAL_MS * 10);
    }

    @Test
    public void sleepingDrawsOncePerCycleNotOncePerFrame() {
        PetSurface surface = new PetSurface();
        surface.applyState(PetState.SLEEPING);
        long now = T0;
        surface.onFrame(now);
        int drawn = 0;
        // 模拟 1 分钟：8 秒一次才该刷，最多 8 次
        for (int i = 0; i < 3600; i++) {
            now += 16;
            if (surface.needsFrame(now)) {
                surface.onFrame(now);
                drawn++;
            }
        }
        assertTrue("休眠 1 分钟最多刷 8 次，实测 " + drawn, drawn <= 8);
    }

    @Test
    public void activeStatesUseTheFrameIntervalNotTheCycle() {
        for (PetState state : new PetState[]{PetState.IDLE, PetState.ACTIVE, PetState.ALERT}) {
            assertEquals(state + " 必须走 20fps 帧间隔",
                    PetSurface.FRAME_INTERVAL_MS, PetSurface.intervalOf(state));
            assertTrue(state + " 是「要动」的态", PetSurface.animates(state));
        }
    }

    @Test
    public void stoppingAnimationForgetsTheClockSoTheNextStartIsImmediate() {
        PetSurface surface = new PetSurface();
        surface.applyState(PetState.IDLE);
        surface.onFrame(T0);
        surface.setAnimating(false);
        surface.applyState(PetState.IDLE);
        assertTrue("重新开始动画时第一帧必须立刻画", surface.needsFrame(T0));
    }

    @Test
    public void nullStateStopsTheSurface() {
        PetSurface surface = new PetSurface();
        surface.applyState(PetState.IDLE);
        surface.applyState(null);
        assertFalse("没有状态就不该有动画", surface.animating());
        assertFalse(surface.needsFrame(T0));
    }

    @Test
    public void intervalOfNullIsTheFrameInterval() {
        assertEquals(PetSurface.FRAME_INTERVAL_MS, PetSurface.intervalOf(null));
    }

    @Test
    public void animatesNullIsFalse() {
        assertFalse(PetSurface.animates(null));
    }
}
