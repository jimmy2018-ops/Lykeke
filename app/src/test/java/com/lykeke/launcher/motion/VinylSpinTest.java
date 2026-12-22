package com.lykeke.launcher.motion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>覆盖派单要求的一条：<b>旋转角度推进逻辑</b>；另外把三条容易写错的分支钉死：
 * 暂停不推进、减少动画时静止、时钟回拨不出现负角度。
 *
 * <p>{@link VinylSpin} 一个 {@code android.*} 都不 import，因此可以在 JVM 上直接压边界，
 * 不必起一个 View 去看它转不转。视图那一半（{@code ui/VinylCoverView}）只负责
 * 「什么时候调 {@code advance}」，判定本身全在这里。
 */
public class VinylSpinTest {

    /** 误差容忍：相位是浮点乘法，1e-3 度对 200°/秒来说不到 5 微秒。 */
    private static final float EPS = 1e-3f;

    // ---------------- 转速口径 ----------------

    @Test
    public void oneTurnPerPointEightSeconds() {
        assertEquals("33⅓ 转/分 = 200°/秒，一圈 360° 用时 1.8 秒",
                1.8, VinylSpin.DEGREES_PER_TURN / VinylSpin.DEGREES_PER_SECOND, 0.001);
    }

    @Test
    public void angleAtOneSecondIsTwoHundredDegrees() {
        assertEquals(200f, VinylSpin.angleAt(1000L), EPS);
    }

    @Test
    public void angleAtHalfSecondIsOneHundredDegrees() {
        assertEquals(100f, VinylSpin.angleAt(500L), EPS);
    }

    @Test
    public void angleWrapsAfterOneFullTurn() {
        // 1800ms 正好一圈（200°/s），归一化后回到 0
        assertEquals(0f, VinylSpin.angleAt(1800L), EPS);
        // 1900ms = 一圈 + 20°
        assertEquals(20f, VinylSpin.angleAt(1900L), EPS);
        // 2700ms = 一圈半，回到 180°
        assertEquals(180f, VinylSpin.angleAt(2700L), EPS);
    }

    @Test
    public void angleIsAlwaysInRange() {
        long[] samples = {0L, 1L, 359L, 999L, 1800L, 3600L, 100000L, 86400000L};
        for (long ms : samples) {
            float angle = VinylSpin.angleAt(ms);
            assertTrue("角度必须落在 [0,360)，实际 " + angle,
                    angle >= 0f && angle < VinylSpin.DEGREES_PER_TURN);
        }
    }

    // ---------------- 暂停 / 减少动画 ----------------

    @Test
    public void shouldSpinNeedsBothPlayingAndAnimation() {
        assertTrue(VinylSpin.shouldSpin(true, true));
        assertFalse("暂停不转", VinylSpin.shouldSpin(false, true));
        assertFalse("减少动画不转", VinylSpin.shouldSpin(true, false));
        assertFalse(VinylSpin.shouldSpin(false, false));
    }

    @Test
    public void advanceHoldsStillWhenNotAnimatable() {
        float start = 45f;
        assertEquals("不允许动画时角度一点都不能动",
                start, VinylSpin.advance(start, 1000L, false), EPS);
    }

    @Test
    public void advanceHoldsStillWhenDeltaIsNotPositive() {
        assertEquals(45f, VinylSpin.advance(45f, 0L, true), EPS);
        assertEquals("时钟回拨不许倒着转", 45f, VinylSpin.advance(45f, -500L, true), EPS);
    }

    @Test
    public void advanceAddsDegreesWhileAnimatable() {
        assertEquals("200ms 推进 40°", 40f, VinylSpin.advance(0f, 200L, true), EPS);
        assertEquals("从 300° 再走 200ms = 340°",
                340f, VinylSpin.advance(300f, 200L, true), EPS);
    }

    @Test
    public void advanceWrapsAround() {
        assertEquals("从 350° 再走 100ms (=20°) 绕回 10°",
                10f, VinylSpin.advance(350f, 100L, true), EPS);
    }

    @Test
    public void advanceIsAdditiveAcrossFrames() {
        float angle = 0f;
        for (int i = 0; i < 50; i++) {          // 50 帧 × 50ms = 2.5s
            angle = VinylSpin.advance(angle, 50L, true);
        }
        // 2.5s × 200°/s = 500°，绕一圈 = 140°
        assertEquals(140f, angle, 0.01f);
    }

    @Test
    public void advanceMatchesAbsoluteTimeWhenFramesAreEven() {
        float incremental = 0f;
        for (int i = 0; i < 20; i++) {
            incremental = VinylSpin.advance(incremental, 50L, true);
        }
        assertEquals("增量推进与绝对时间算出来必须一致（同一段 1000ms）",
                VinylSpin.angleAt(1000L), incremental, 0.01f);
    }

    // ---------------- 归一化 ----------------

    @Test
    public void normalizeWrapsNegativeAnglesForward() {
        assertEquals(270f, VinylSpin.normalize(-90f), EPS);
        assertEquals(0f, VinylSpin.normalize(-360f), EPS);
        assertEquals(180f, VinylSpin.normalize(540f), EPS);
    }

    @Test
    public void normalizeHandlesNonFiniteInput() {
        assertEquals("NaN 不许漏进绘制（rotate 拿 NaN 不报错、只画错）",
                0f, VinylSpin.normalize(Float.NaN), EPS);
        assertEquals(0f, VinylSpin.normalize(Float.POSITIVE_INFINITY), EPS);
        assertEquals(0f, VinylSpin.normalize(Float.NEGATIVE_INFINITY), EPS);
    }

    @Test
    public void normalizeKeepsAnglesAlreadyInRange() {
        assertEquals(0f, VinylSpin.normalize(0f), EPS);
        assertEquals(359.5f, VinylSpin.normalize(359.5f), EPS);
    }

    // ---------------- 视图判定 ----------------

    @Test
    public void coverViewRequiresVisibleAndAttached() {
        assertTrue(com.lykeke.launcher.ui.VinylCoverView.shouldSpin(true, true, true, true));
        assertFalse("不可见就不转（省电）",
                com.lykeke.launcher.ui.VinylCoverView.shouldSpin(true, true, false, true));
        assertFalse("没挂窗口就不转",
                com.lykeke.launcher.ui.VinylCoverView.shouldSpin(true, true, true, false));
        assertFalse("减少动画时整条判定为假",
                com.lykeke.launcher.ui.VinylCoverView.shouldSpin(true, false, true, true));
    }
}
