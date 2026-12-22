package com.lykeke.launcher.altitude;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>核心验收是派单 §1.2 第 3 条：<b>一次 ±30 m 的跳变不许让显示值跳 30 m</b>。
 * 这里不只断言「结果是 100」，而是把「显示值前后差了多少」直接量出来再断言，
 * 因为「碰巧等于 100」与「真的没被推走」是两件事。
 */
public class AltitudeSmootherTest {

    private static final double JUMP_M = 30.0;

    private static AltitudeSmoother filled(double value, int count) {
        AltitudeSmoother smoother = new AltitudeSmoother();
        for (int i = 0; i < count; i++) {
            smoother.push(value);
        }
        return smoother;
    }

    // ---------------- 1. 派单点名的核心断言 ----------------

    @Test
    public void aSingleThirtyMeterSpikeNeverMovesTheDisplay() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        double before = smoother.current();

        double after = smoother.push(before + JUMP_M);

        assertEquals("一帧 +30 m 的尖峰必须被中位数丢掉", before, after, 0.001);
        assertEquals("显示值跳了 " + (after - before) + " 米，派单要求不许跟着跳 30 米",
                0.0, after - before, 0.001);
    }

    @Test
    public void aSingleMinusThirtyMeterSpikeNeverMovesTheDisplay() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        double before = smoother.current();

        double after = smoother.push(before - JUMP_M);

        assertEquals("一帧 −30 m 的尖峰同样必须被丢掉", before, after, 0.001);
    }

    @Test
    public void twoSpikesInARowStillDoNotMoveTheDisplay() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        smoother.push(130.0);
        double after = smoother.push(130.0);

        assertEquals("窗口 5 里只有 2 个异常样本时，中位数仍是那 3 个正常值之一",
                100.0, after, 0.001);
    }

    @Test
    public void threeSpikesInARowDoMoveItBecauseTheMajorityChanged() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        smoother.push(130.0);
        smoother.push(130.0);
        double display = smoother.push(130.0);

        assertEquals("真的持续抬升 30 m（三帧同向）就该跟上，否则滤波器就是坏的",
                130.0, display, 0.001);
    }

    // ---------------- 2. 窗口填充与中位数语义 ----------------

    @Test
    public void emptyWindowHasNoValue() {
        AltitudeSmoother smoother = new AltitudeSmoother();
        assertTrue("没样本时必须返回 NaN——不许拿 0 米冒充", Double.isNaN(smoother.current()));
        assertEquals(0, smoother.size());
        assertFalse(smoother.isFull());
    }

    @Test
    public void windowFillsUpOneSampleAtATime() {
        AltitudeSmoother smoother = new AltitudeSmoother();
        for (int i = 1; i <= AltitudeSmoother.DEFAULT_WINDOW; i++) {
            smoother.push(100.0 + i);
            assertEquals("每喂一帧就该多一个有效样本", i, smoother.size());
        }
        assertTrue("喂满窗口后 isFull 才为真", smoother.isFull());
        assertEquals("窗口长度就是派单要求的 5", 5, smoother.capacity());
    }

    @Test
    public void oddSamplesUseTheMiddleElementExactly() {
        AltitudeSmoother smoother = new AltitudeSmoother();
        smoother.push(100.0);
        smoother.push(300.0);
        assertEquals("3 个样本取正中间那个，不做平均：100/300/200 → 200",
                200.0, smoother.push(200.0), 0.001);
    }

    @Test
    public void aSingleSampleIsItsOwnMedian() {
        AltitudeSmoother smoother = new AltitudeSmoother();
        assertEquals("只有一个样本时中位数就是它自己", 100.0, smoother.push(100.0), 0.001);
    }

    @Test
    public void evenSamplesAverageTheTwoMiddleOnes() {
        AltitudeSmoother smoother = new AltitudeSmoother();
        smoother.push(100.0);
        assertEquals("两个样本取中间两个的平均：(100 + 200) / 2 = 150",
                150.0, smoother.push(200.0), 0.001);
    }

    @Test
    public void dirtySamplesAreIgnoredInsteadOfPoisoningTheMedian() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);

        assertEquals("NaN 不许进窗口", 100.0, smoother.push(Double.NaN), 0.001);
        assertEquals("正无穷不许进窗口", 100.0,
                smoother.push(Double.POSITIVE_INFINITY), 0.001);
        assertEquals("负无穷不许进窗口", 100.0,
                smoother.push(Double.NEGATIVE_INFINITY), 0.001);
        assertEquals("脏样本不该占用窗口位置", AltitudeSmoother.DEFAULT_WINDOW,
                smoother.size());
    }

    // ---------------- 3. 窗口滑动与复位 ----------------

    @Test
    public void oldSamplesFallOutOfTheWindow() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        for (int i = 0; i < AltitudeSmoother.DEFAULT_WINDOW; i++) {
            smoother.push(200.0);
        }

        assertEquals("窗口滑过去之后该全是新值", 200.0, smoother.current(), 0.001);
        assertEquals("窗口长度不因为滑动而变", AltitudeSmoother.DEFAULT_WINDOW,
                smoother.size());
    }

    @Test
    public void resetEmptiesTheWindow() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        smoother.reset();

        assertEquals(0, smoother.size());
        assertTrue("复位后必须回到「无数据」，不许留着旧值", Double.isNaN(smoother.current()));
        assertFalse(smoother.isFull());
    }

    @Test
    public void resetThenRefillBehavesLikeANewSmoother() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        smoother.reset();

        assertEquals(500.0, smoother.push(500.0), 0.001);
        assertEquals("复位后第一帧就该被采纳", 1, smoother.size());
    }

    @Test
    public void customWindowSizeIsHonoured() {
        AltitudeSmoother smoother = new AltitudeSmoother(3);
        assertEquals(3, smoother.capacity());
        smoother.push(100.0);
        smoother.push(100.0);
        smoother.push(100.0);
        assertEquals("窗口 3 填满后显示 100", 100.0, smoother.current(), 0.001);
        smoother.push(130.0);
        assertEquals("窗口 3 下两帧异常（100/100/130 里只有一个 130）还扳不动中位数",
                100.0, smoother.current(), 0.001);
        smoother.push(130.0);
        assertEquals("窗口 3 下 100/130/130 的中位数已经是 130，两帧同向即翻盘",
                130.0, smoother.current(), 0.001);
    }

    @Test
    public void windowSizeBelowOneIsRejected() {
        try {
            new AltitudeSmoother(0);
            org.junit.Assert.fail("窗口长度 0 是非法的，必须当场抛出");
        } catch (IllegalArgumentException expected) {
            assertTrue("异常消息要说清收到了什么", expected.getMessage().contains("0"));
        }
    }

    // ---------------- 4. 真实抖动序列 ----------------

    @Test
    public void realisticGpsJitterSequenceStaysWithinAFewMeters() {
        // 车停在一个 100 m 的点上，GPS 逐帧在 ±20 m 里乱跳
        double[] jitter = {100.0, 118.0, 84.0, 104.0, 95.0, 121.0, 79.0, 101.0, 99.0, 112.0};
        AltitudeSmoother smoother = new AltitudeSmoother();
        double rawMin = Double.MAX_VALUE;
        double rawMax = -Double.MAX_VALUE;
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (double sample : jitter) {
            rawMin = Math.min(rawMin, sample);
            rawMax = Math.max(rawMax, sample);
            double display = smoother.push(sample);
            min = Math.min(min, display);
            max = Math.max(max, display);
        }

        double rawRange = rawMax - rawMin;
        double filteredRange = max - min;
        assertEquals("原始抖动幅度应是 79~121，即 42 米", 42.0, rawRange, 0.001);
        assertTrue("滤波后的显示波动 " + filteredRange + " 米，必须不到原始 42 米的三分之一",
                filteredRange <= rawRange / 3.0);
        assertTrue("显示值必须落在真实高度附近，实际 " + min + "~" + max,
                min > 85.0 && max < 115.0);
    }

    @Test
    public void aGradualClimbIsStillFollowed() {
        AltitudeSmoother smoother = filled(100.0, AltitudeSmoother.DEFAULT_WINDOW);
        for (int step = 1; step <= 5; step++) {
            smoother.push(100.0 + step * 4.0);
        }
        assertEquals("缓慢爬升（每帧 4 m）必须跟得上，滤的是尖峰不是轨迹："
                        + "窗口 5 此时是 104/108/112/116/120，中位数 112",
                112.0, smoother.current(), 0.001);

        for (int i = 0; i < 5; i++) {
            smoother.push(120.0);
        }
        assertEquals("停在 120 m 之后显示值必须收敛到 120", 120.0, smoother.current(), 0.001);
    }
}
