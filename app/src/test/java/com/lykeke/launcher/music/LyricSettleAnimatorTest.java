package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.animation.ValueAnimator;
import android.animation.TimeInterpolator;
import android.view.View;

import org.junit.Test;

/**
 * {@link LyricSettleAnimator} 单测。
 *
 * <p>本项目纯 JVM 单测（offReturnDefaultValues），没有 Robolectric / Mockito：
 * JVM 里 {@code ValueAnimator.ofFloat()} 走默认值返回 {@code null}，无法拿到真实
 * {@link View} 的 density。因此：
 * <ul>
 *   <li>装配逻辑经 {@link LyricSettleAnimator#play(View, LyricSettleAnimator.ValueAnimatorFactory)}
 *       注入假工厂 + 假 {@link ValueAnimator} 验证「play 启动一个非空 Animator」；</li>
 *   <li>纯逻辑（帧、amplitude、cubic-out）直接用 JUnit 锁死；</li>
 *   <li>{@code play(null)} 走 null-safe 路径返回 null，不崩。</li>
 * </ul>
 */
public class LyricSettleAnimatorTest {

    /** 假工厂：返回一个不驱动 listener、start 为空的假 ValueAnimator。 */
    private LyricSettleAnimator.ValueAnimatorFactory fakeFactory() {
        return new FakeFactory();
    }

    // ---------------- null 安全 ----------------

    @Test
    public void playNullViewReturnsNullAndDoesNotCrash() {
        assertNull(LyricSettleAnimator.play(null));
        assertNull(LyricSettleAnimator.play(null, fakeFactory()));
        // 默认工厂 + 空 view：不崩，返回 null
        ValueAnimator v = LyricSettleAnimator.play(new View(null));
        assertNull("JVM 下默认工厂 .ofFloat 返回 null，应安全返回 null", v);
    }

    @Test
    public void playWithNullFactoryReturnsNull() {
        assertNull(LyricSettleAnimator.play(new View(null), null));
    }

    // ---------------- play 启动一个非空 Animator（注入装配验证） ----------------

    @Test
    public void playStartsANonNullAnimator() {
        ValueAnimator anim = LyricSettleAnimator.play(new View(null), fakeFactory());
        assertNotNull(anim);
    }

    @Test
    public void playPicksDefaultDurationAndCubicOutInterpolator() {
        FakeValueAnimator fake = new FakeValueAnimator();
        LyricSettleAnimator.play(new View(null), new SingleFactory(fake));
        assertEquals(LyricSettleAnimator.DEFAULT_DURATION_MS, fake.durationMs);
        assertTrue("动画应使用插值器", fake.interpolator != null);
        float mid = fake.interpolator.getInterpolation(0.5f);
        // cubic-out（先快后慢）：t=0.5 时已走到 0.875，超过线性中值 0.5
        assertTrue("cubic-out 起步快", mid > 0.5f);
        assertEquals("0.875 = 1-(0.5)³", 0.875f, mid, 0.0001f);
    }

    // ---------------- 纯逻辑：关键帧 / amplitude / 缓动 ----------------

    @Test
    public void settleFramesIsTheBounceKeyframeSequence() {
        float[] frames = LyricSettleAnimator.settleFrames();
        assertEquals(4, frames.length);
        assertEquals(1f, frames[0], 0f);          // 抬平
        assertEquals(1f, frames[1], 0f);
        assertEquals(LyricSettleAnimator.MIN_SCALE, frames[2], 0f); // 扑通
        assertEquals(1f, frames[3], 0f);          // 归位
    }

    @Test
    public void minScaleIsARealSubUnityDip() {
        assertTrue(LyricSettleAnimator.MIN_SCALE < 1f);
        assertTrue(LyricSettleAnimator.MIN_SCALE > 0f);
    }

    @Test
    public void amplitudePxScalesWithDensity() {
        assertEquals(0f, LyricSettleAnimator.amplitudePx(0f), 0f);
        assertEquals(32f, LyricSettleAnimator.amplitudePx(1f), 0f);
        assertEquals(64f, LyricSettleAnimator.amplitudePx(2f), 0f);
    }

    @Test
    public void cubicOutIsEndPointAnchored() {
        assertEquals(0f, LyricSettleAnimator.cubicOut(0f), 0f);
        assertEquals(1f, LyricSettleAnimator.cubicOut(1f), 0f);
    }

    @Test
    public void cubicOutIsMonotonicIncreasing() {
        float prev = -1f;
        for (float t = 0f; t <= 1.0001f; t += 0.1f) {
            float v = LyricSettleAnimator.cubicOut(t);
            assertTrue("cubic-out 应单调不减 at t=" + t, v >= prev - 0.0001f);
            prev = v;
        }
    }

    // ---------------- 测试替身 ----------------

    private static final class FakeFactory implements LyricSettleAnimator.ValueAnimatorFactory {
        @Override
        public ValueAnimator ofFloat(float... values) {
            return new FakeValueAnimator();
        }
    }

    private static final class SingleFactory implements LyricSettleAnimator.ValueAnimatorFactory {
        private final ValueAnimator anim;

        SingleFactory(ValueAnimator anim) {
            this.anim = anim;
        }

        @Override
        public ValueAnimator ofFloat(float... values) {
            return anim;
        }
    }

    /** 假 ValueAnimator：记录装配值，start 为空，不驱动监听。 */
    private static final class FakeValueAnimator extends ValueAnimator {
        int durationMs;
        TimeInterpolator interpolator;
        boolean started;

        @Override
        public ValueAnimator setDuration(long duration) {
            this.durationMs = (int) duration;
            return this;
        }

        @Override
        public void setInterpolator(TimeInterpolator value) {
            this.interpolator = value;
        }

        @Override
        public void start() {
            this.started = true;
        }
    }
}