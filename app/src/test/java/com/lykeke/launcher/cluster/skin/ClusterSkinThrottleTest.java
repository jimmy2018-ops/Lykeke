package com.lykeke.launcher.cluster.skin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ClusterSkinThrottle} 的节流口径：10Hz 上限、双通道互不挤占、末帧必到、reset 后首帧必放行。
 *
 * <p>时间由测试自己给，不 sleep——老车机上「等 100ms」在 CI 里就是白等。
 */
public class ClusterSkinThrottleTest {

    @Test
    public void defaultIntervalIsExactlyTenHertz() {
        assertEquals(100L, ClusterSkinThrottle.MIN_INTERVAL_MS);
        assertEquals(100L, new ClusterSkinThrottle().intervalMs());
    }

    @Test
    public void firstFrameAlwaysPassesRegardlessOfClockValue() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle();
        assertEquals(ClusterSkinThrottle.Verdict.EMIT,
                throttle.admit(ClusterSkinThrottle.Channel.SPEED, 0L));
        throttle.reset();
        assertEquals("reset 之后第一帧必须放行（不能被上一次的窗口挡住）",
                ClusterSkinThrottle.Verdict.EMIT,
                throttle.admit(ClusterSkinThrottle.Channel.SPEED, 500L));
    }

    @Test
    public void denseUpdatesInsideOneWindowAreDroppedPastTheLimit() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle();
        long t = 1000L;
        int emitted = 0;
        // 从 1000ms 起每 10ms 一帧，共 101 帧 = 1 秒
        for (int i = 0; i <= 100; i++) {
            if (throttle.admit(ClusterSkinThrottle.Channel.SPEED, t) ==
                    ClusterSkinThrottle.Verdict.EMIT) {
                emitted++;
            }
            t += 10L;
        }
        assertTrue("一秒内放行次数不得超过 11（首帧 + 每 100ms 一次）：" + emitted, emitted <= 11);
        assertTrue("一秒内至少要有 10 帧（否则等于把刷新压没了）：" + emitted, emitted >= 10);
    }

    @Test
    public void channelsKeepSeparateBudgetsSoSpeedNeverStarvesLyric() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle();
        assertEquals(ClusterSkinThrottle.Verdict.EMIT,
                throttle.admit(ClusterSkinThrottle.Channel.SPEED, 0L));
        // 车速刚放行，同一个时刻的歌词仍然能放行
        assertEquals("歌词不该被车速吃掉额度",
                ClusterSkinThrottle.Verdict.EMIT,
                throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 0L));
        // 50ms 后车速被挡，歌词同样被挡（各自按自己的 100ms 算）
        assertEquals(ClusterSkinThrottle.Verdict.DROP,
                throttle.admit(ClusterSkinThrottle.Channel.SPEED, 50L));
        assertEquals(ClusterSkinThrottle.Verdict.DROP,
                throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 50L));
    }

    @Test
    public void droppedFrameIsRememberedAndDueOnceTheWindowExpires() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle();
        assertEquals(ClusterSkinThrottle.Verdict.EMIT,
                throttle.admit(ClusterSkinThrottle.Channel.SPEED, 0L));
        assertEquals(ClusterSkinThrottle.Verdict.DROP,
                throttle.admit(ClusterSkinThrottle.Channel.SPEED, 40L));
        assertTrue(throttle.hasPending(ClusterSkinThrottle.Channel.SPEED));
        assertFalse("窗口没到期不许补发", throttle.dueNow(ClusterSkinThrottle.Channel.SPEED, 99L));
        assertTrue("窗口到期必须补发（末帧必到）",
                throttle.dueNow(ClusterSkinThrottle.Channel.SPEED, 100L));

        throttle.emitted(ClusterSkinThrottle.Channel.SPEED, 100L);
        assertFalse("补发过就不再欠帧", throttle.hasPending(ClusterSkinThrottle.Channel.SPEED));
        assertFalse(throttle.dueNow(ClusterSkinThrottle.Channel.SPEED, 1000L));
    }

    @Test
    public void emittedAfterEmitRefreshesTheWindow() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle();
        throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 0L);
        assertEquals(ClusterSkinThrottle.Verdict.DROP,
                throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 50L));
        throttle.emitted(ClusterSkinThrottle.Channel.LYRIC, 60L);
        assertEquals("上一个窗口从补发那一刻重新计",
                ClusterSkinThrottle.Verdict.DROP,
                throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 150L));
        assertEquals(ClusterSkinThrottle.Verdict.EMIT,
                throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 160L));
    }

    @Test
    public void zeroIntervalMeansNoThrottlingForDebugPaths() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle(0L);
        for (int i = 0; i < 20; i++) {
            assertEquals(ClusterSkinThrottle.Verdict.EMIT,
                    throttle.admit(ClusterSkinThrottle.Channel.SPEED, i));
        }
        assertFalse(throttle.dueNow(ClusterSkinThrottle.Channel.SPEED, 999L));
    }

    @Test
    public void nullChannelFallsBackToSpeedInsteadOfCrashing() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle();
        assertEquals(ClusterSkinThrottle.Verdict.EMIT, throttle.admit(null, 0L));
        assertEquals(ClusterSkinThrottle.Verdict.DROP, throttle.admit(null, 10L));
    }

    @Test
    public void resetClearsPendingFlagsToo() {
        ClusterSkinThrottle throttle = new ClusterSkinThrottle();
        throttle.admit(ClusterSkinThrottle.Channel.SPEED, 0L);
        throttle.admit(ClusterSkinThrottle.Channel.SPEED, 10L);
        throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 0L);
        throttle.admit(ClusterSkinThrottle.Channel.LYRIC, 10L);
        throttle.reset();
        for (ClusterSkinThrottle.Channel c : ClusterSkinThrottle.Channel.values()) {
            assertFalse(c + " reset 后不该还欠帧", throttle.hasPending(c));
            assertFalse(throttle.dueNow(c, 5000L));
        }
    }
}
