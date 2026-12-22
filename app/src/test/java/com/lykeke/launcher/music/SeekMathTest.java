package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>为什么这一类值单独测：进度条换算错一格，车主看到的是「拖到 50% 却跳到 3 秒」，
 * 而不是崩溃——没有断言就永远发现不了。这里把 0 / 满 / 负值 / duration=0 / ±5s 越界
 * 五类边界逐条钉死。
 */
public class SeekMathTest {

    // ---------------- msFromFraction ----------------

    @Test
    public void fractionZeroMapsToZero() {
        assertEquals(0, SeekMath.msFromFraction(0f, 210000));
    }

    @Test
    public void fractionOneMapsToFullDuration() {
        assertEquals(210000, SeekMath.msFromFraction(1f, 210000));
    }

    @Test
    public void halfFractionMapsToHalfDuration() {
        assertEquals(105000, SeekMath.msFromFraction(0.5f, 210000));
    }

    @Test
    public void fractionAboveOneIsClampedToDuration() {
        assertEquals(210000, SeekMath.msFromFraction(1.8f, 210000));
    }

    @Test
    public void negativeFractionIsClampedToZero() {
        assertEquals(0, SeekMath.msFromFraction(-0.4f, 210000));
    }

    @Test
    public void zeroDurationNeverProducesAPosition() {
        // 没有真实时长就不该算出位置：任何比例都返回 0，交给上层隐藏进度条
        assertEquals(0, SeekMath.msFromFraction(0.5f, 0));
        assertEquals(0, SeekMath.msFromFraction(1f, -1));
    }

    @Test
    public void nanFractionIsTreatedAsZero() {
        assertEquals(0, SeekMath.msFromFraction(Float.NaN, 210000));
    }

    // ---------------- fractionFromMs ----------------

    @Test
    public void zeroPositionIsZeroFraction() {
        assertEquals(0f, SeekMath.fractionFromMs(0, 210000), 0.0001f);
    }

    @Test
    public void fullPositionIsOneFraction() {
        assertEquals(1f, SeekMath.fractionFromMs(210000, 210000), 0.0001f);
    }

    @Test
    public void positionBeyondDurationIsClampedToOne() {
        assertEquals(1f, SeekMath.fractionFromMs(999999, 210000), 0.0001f);
    }

    @Test
    public void negativePositionIsClampedToZero() {
        assertEquals(0f, SeekMath.fractionFromMs(-500, 210000), 0.0001f);
    }

    @Test
    public void zeroDurationGivesZeroFraction() {
        assertEquals(0f, SeekMath.fractionFromMs(1000, 0), 0.0001f);
    }

    @Test
    public void fractionRoundTripsThroughMs() {
        int ms = SeekMath.msFromFraction(0.37f, 213000);
        assertEquals(0.37f, SeekMath.fractionFromMs(ms, 213000), 0.0001f);
    }

    // ---------------- stepMs ----------------

    @Test
    public void stepForwardAddsFiveSeconds() {
        assertEquals(35000, SeekMath.stepMs(30000, SeekMath.DIRECTION_FORWARD, 210000));
    }

    @Test
    public void stepBackSubtractsFiveSeconds() {
        assertEquals(25000, SeekMath.stepMs(30000, SeekMath.DIRECTION_BACK, 210000));
    }

    @Test
    public void stepForwardAtTheEndClampsToDuration() {
        assertEquals(210000, SeekMath.stepMs(209000, SeekMath.DIRECTION_FORWARD, 210000));
    }

    @Test
    public void stepBackAtZeroClampsToZero() {
        assertEquals(0, SeekMath.stepMs(2000, SeekMath.DIRECTION_BACK, 210000));
    }

    @Test
    public void stepWithUnknownDirectionKeepsClampedPosition() {
        assertEquals(30000, SeekMath.stepMs(30000, 0, 210000));
        assertEquals(0, SeekMath.stepMs(-10, 0, 210000));
    }

    @Test
    public void stepOnZeroDurationIsZero() {
        assertEquals(0, SeekMath.stepMs(30000, SeekMath.DIRECTION_FORWARD, 0));
    }

    @Test
    public void stepNeverOverflowsOnHugeDurations() {
        int huge = Integer.MAX_VALUE;
        assertEquals(huge, SeekMath.stepMs(huge - 10, SeekMath.DIRECTION_FORWARD, huge));
    }

    // ---------------- canSeek ----------------

    @Test
    public void canSeekRequiresPositiveDuration() {
        assertTrue(SeekMath.canSeek(1));
        assertTrue(SeekMath.canSeek(210000));
        assertFalse("duration=0 表示播放器没报时长，不可拖", SeekMath.canSeek(0));
        assertFalse("负时长不可拖", SeekMath.canSeek(-1));
    }

    @Test
    public void stepIsFiveSeconds() {
        assertEquals(5000, SeekMath.STEP_MS);
    }
}
