package com.lykeke.launcher.cluster;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p><b>为什么全程不 sleep</b>：时间由 {@link FakeTimer} 记账，本类手动「拨表」推进。
 * 1.5 s → 60 s 这条曲线要真的等的话，一次用例就得跑两分钟，谁都不会去跑它；
 * 而它恰恰是最需要反复跑的那类逻辑（每一次失败都要算对下一次间隔）。
 *
 * <p><b>不依赖真副屏</b>：探测是注入的 {@link ClusterDisplayHealer.Probe}，
 * 想成功就让它返回 true；「本机没有副屏」用 {@code Available} 返回 false 表达。
 */
public class ClusterDisplayHealerTest {

    private FakeTimer timer;
    private FakeProbe probe;
    private FakeAvailable available;
    private ClusterDisplayHealer healer;

    @Before
    public void setUp() {
        timer = new FakeTimer();
        probe = new FakeProbe();
        available = new FakeAvailable(true);
        healer = new ClusterDisplayHealer(available, probe, timer,
                new DisplayRetryBackoff());
    }

    // ---------------- 第 1 条：1.5 / 3 / 6 / … 封顶 60 s ----------------

    @Test
    public void delaysGrowByDoublingUntilTheCap() {
        long[] expected = {1500L, 3000L, 6000L, 12000L, 24000L, 48000L, 60000L, 60000L};
        for (int i = 0; i < expected.length; i++) {
            assertEquals("第 " + (i + 1) + " 次失败后的间隔",
                    expected[i], DisplayRetryBackoff.delayAfter(i + 1));
        }
    }

    /** 连到 40 次也不许溢出成负数 / 归零；永远封顶。 */
    @Test
    public void veryManyFailuresStayAtTheCap() {
        assertEquals(DisplayRetryBackoff.CAP_MS, DisplayRetryBackoff.delayAfter(40));
        assertEquals(DisplayRetryBackoff.CAP_MS, DisplayRetryBackoff.delayAfter(1000));
        assertTrue(DisplayRetryBackoff.delayAfter(1000) > 0L);
    }

    /** 0 次与负数按初始值处理（防御：不该被调用，但也不许返回 0 造成忙等）。 */
    @Test
    public void zeroOrNegativeFailuresUseTheInitialDelay() {
        assertEquals(DisplayRetryBackoff.INITIAL_MS, DisplayRetryBackoff.delayAfter(0));
        assertEquals(DisplayRetryBackoff.INITIAL_MS, DisplayRetryBackoff.delayAfter(-5));
    }

    /** 真的跑一遍状态机：连续失败时排出来的间隔就是那条曲线。 */
    @Test
    public void healerSchedulesTheDoublingChain() {
        healer.start();                 // 第 1 次尝试失败 → 排 1.5 s
        assertEquals(1, timer.scheduledCount());
        assertEquals(1500L, timer.lastDelay());

        timer.fire();                   // 第 2 次失败 → 3 s
        assertEquals(3000L, timer.lastDelay());

        timer.fire();                   // 第 3 次 → 6 s
        assertEquals(6000L, timer.lastDelay());

        timer.fire();                   // 4 → 12 s
        timer.fire();                   // 5 → 24 s
        timer.fire();                   // 6 → 48 s
        assertEquals("第 6 次失败应该是 48 s", 48000L, timer.lastDelay());

        timer.fire();
        assertEquals("第 7 次封顶", DisplayRetryBackoff.CAP_MS, timer.lastDelay());
        timer.fire();
        assertEquals("继续封顶", DisplayRetryBackoff.CAP_MS, timer.lastDelay());
    }

    // ---------------- 第 2 条：成功一次 → 退避重置 ----------------

    @Test
    public void successResetsTheBackoffToInitial() {
        healer.start();
        timer.fire();
        timer.fire();                   // 已经退到 6 s
        assertEquals(6000L, timer.lastDelay());

        probe.result = true;
        timer.fire();                   // 这次成功

        assertFalse("成功之后不该还在自愈", healer.running());
        assertEquals("退避必须重置", 0, healer.backoff().failures());
        assertEquals(DisplayRetryBackoff.INITIAL_MS, healer.backoff().nextDelayMs());

        // 重新开始自愈：第一条间隔又是 1.5 s
        probe.result = false;
        healer.start();
        assertEquals(1500L, timer.lastDelay());
    }

    // ---------------- 第 3 条：插入事件 → 立刻重试 ----------------

    @Test
    public void displayAddedRetriesImmediatelyWithoutWaitingForTheDelay() {
        healer.start();
        timer.fire();
        timer.fire();
        timer.fire();                   // 退到 12 s
        assertEquals(12000L, timer.lastDelay());

        probe.result = true;            // 屏插上了，这次能探到
        healer.onDisplayAdded();

        assertTrue("插入必须就地重试（同步），不能等 12 s", probe.calls >= 4);
        assertFalse("立刻探到了，自愈该结束", healer.running());
        assertEquals("插入事件把退避也重置了", 0, healer.backoff().failures());
        assertEquals("排着的旧任务必须撤掉", 0, timer.pendingCount());
    }

    /** 插入但这次还探不到：仍然立刻试了一次，且从 1.5 s 重新起步（不是接着 12 s）。 */
    @Test
    public void displayAddedStillRestartsFromTheInitialDelayWhenItFails() {
        healer.start();
        timer.fire();
        timer.fire();
        timer.fire();
        int callsBefore = probe.calls;

        healer.onDisplayAdded();

        assertEquals("插入必须立刻多试一次", callsBefore + 1, probe.calls);
        assertEquals("插入后重新从 1.5 s 起", 1500L, timer.lastDelay());
        assertTrue("还没探到，自愈继续", healer.running());
    }

    // ---------------- 第 4 条：拔出 → 停止重试 ----------------

    @Test
    public void displayRemovedStopsRetrying() {
        healer.start();
        timer.fire();
        assertTrue(healer.running());

        healer.onDisplayRemoved();

        assertFalse("拔出之后必须停", healer.running());
        assertEquals("排着的任务必须撤掉", 0, timer.pendingCount());
        int callsAfterStop = probe.calls;
        timer.fire();                   // 就算有迟到的一跳，也不该再探
        assertEquals("停下之后不该再探测", callsAfterStop, probe.calls);
    }

    /** 已经停过再收到拔出：不许抛异常（拔出广播可能来两次）。 */
    @Test
    public void displayRemovedTwiceIsHarmless() {
        healer.onDisplayRemoved();
        healer.onDisplayRemoved();
        assertFalse(healer.running());
    }

    // ---------------- 第 5 条：无副屏能力 → 零重试、无异常 ----------------

    @Test
    public void noDisplayServiceMeansZeroRetriesAndNoException() {
        available.result = false;

        assertFalse("没有多屏服务就不该进入自愈", healer.start());
        assertFalse(healer.running());
        assertEquals("一次任务都不许排", 0, timer.scheduledCount());
        assertEquals("一次探测都不许做", 0, probe.calls);

        healer.onDisplayAdded();
        assertEquals("插入事件在没有副屏能力的机器上也不该探测", 0, probe.calls);

        healer.onDisplayRemoved();
        healer.stop();
        assertFalse(healer.running());
    }

    /** 能力判定自己抛异常：按不可用处理，绝不连累桌面。 */
    @Test
    public void availableThrowingIsTreatedAsUnavailable() {
        available.explode = true;
        assertFalse(healer.start());
        assertEquals(0, probe.calls);
    }

    /** 探测自己抛异常：不许把状态机打死（吞掉，按「还没找到」继续退避）。 */
    @Test
    public void probeThrowingDoesNotKillTheHealer() {
        probe.explode = true;
        healer.start();
        assertTrue("探测抛了异常也要继续试着恢复", healer.running());
        assertEquals(1500L, timer.lastDelay());
    }

    // ---------------- 第 6 条：时钟可注入，单测不 sleep ----------------

    /** 整条曲线在毫秒内跑完：本用例只做加法，不做等待。 */
    @Test
    public void theWholeCurveRunsWithoutSleeping() {
        long start = System.currentTimeMillis();
        healer.start();
        for (int i = 0; i < 30; i++) {
            timer.fire();
        }
        long elapsed = System.currentTimeMillis() - start;
        assertTrue("30 跳退避必须在 1 秒内跑完（实测 " + elapsed + " ms），否则说明真的在等",
                elapsed < 1000L);
        assertEquals("跳到 31 次失败", 31, healer.backoff().failures());
        assertEquals(DisplayRetryBackoff.CAP_MS, healer.backoff().nextDelayMs());
    }

    // ---------------- 辅助 ----------------

    /** 只记账的延迟执行器：同一时刻只保存一个任务，排新的覆盖旧的。 */
    private static final class FakeTimer implements ClusterDisplayHealer.Timer {

        private Runnable pending;
        private long lastDelay;
        private int scheduled;

        @Override
        public void schedule(long delayMs, Runnable task) {
            pending = task;
            lastDelay = delayMs;
            scheduled++;
        }

        @Override
        public void cancel() {
            pending = null;
        }

        /** 「时间到了」：跑一次排着的任务。 */
        void fire() {
            Runnable task = pending;
            pending = null;
            if (task != null) {
                task.run();
            }
        }

        long lastDelay() {
            return lastDelay;
        }

        int scheduledCount() {
            return scheduled;
        }

        int pendingCount() {
            return pending == null ? 0 : 1;
        }
    }

    /** 可拨的探测结果。 */
    private static final class FakeProbe implements ClusterDisplayHealer.Probe {

        boolean result;
        boolean explode;
        int calls;

        @Override
        public boolean probe() {
            calls++;
            if (explode) {
                throw new IllegalStateException("探测炸了");
            }
            return result;
        }
    }

    /** 可拨的能力判定。 */
    private static final class FakeAvailable implements ClusterDisplayHealer.Available {

        boolean result;
        boolean explode;

        FakeAvailable(boolean result) {
            this.result = result;
        }

        @Override
        public boolean isAvailable() {
            if (explode) {
                throw new IllegalStateException("能力判定炸了");
            }
            return result;
        }
    }
}
