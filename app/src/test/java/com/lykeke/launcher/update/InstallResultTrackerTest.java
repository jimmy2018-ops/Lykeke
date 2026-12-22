package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>{@link InstallResultTracker} 是「装前记一笔、之后比一次」那条推断的记账本。
 * 这里用可变的假探针与假时钟，把三条规则逐条钉住：
 * <ol>
 *   <li><b>基线在 {@code begin()} 那一刻取</b>，之后读到的都是「现在」；</li>
 *   <li><b>结果一旦定型就不再变</b>——一句「装成了」不许在下次刷新时退回「没装成」；</li>
 *   <li><b>重复 {@code begin()} 会重置基线</b>（用户点「再装一次」就是一轮新尝试）。</li>
 * </ol>
 *
 * <p>零 Android 依赖：{@code Probe} 与 {@code Clock} 都是本类的注入接口。
 */
public class InstallResultTrackerTest {

    private static final long WINDOW = 180_000L;
    private static final long BASE = 1_700_000_000_000L;

    /** 假探针：安装时间由测试直接改，模拟「装上了 / 没装上」。 */
    private static final class FakeProbe implements InstallResultTracker.Probe {
        long lastUpdateMs = BASE;
        int reads;

        @Override
        public long lastUpdateTimeMs() {
            reads++;
            return lastUpdateMs;
        }
    }

    /** 假时钟：单调读数，测试推进它。 */
    private static final class FakeClock implements InstallResultTracker.Clock {
        long now;

        @Override
        public long nowMs() {
            return now;
        }
    }

    private FakeProbe probe;
    private FakeClock clock;
    private InstallResultTracker tracker;

    @Before
    public void setUp() {
        probe = new FakeProbe();
        clock = new FakeClock();
        tracker = new InstallResultTracker(probe, clock, WINDOW);
    }

    // ---------------- 1. 初始与记账 ----------------

    /** 没发起过安装时是空态，也不该被判成「pending」。 */
    @Test
    public void freshTrackerHasNoOutcome() {
        assertEquals(InstallOutcome.NONE, tracker.outcome());
        assertFalse(tracker.isPending());
        assertEquals("没有尝试时 refresh 不该改结论", InstallOutcome.NONE, tracker.refresh());
    }

    /** begin() 之后进入等待态，且确实读了一次基线。 */
    @Test
    public void beginRecordsTheBaselineAndWaits() {
        tracker.begin();
        assertEquals(InstallOutcome.WAITING, tracker.outcome());
        assertTrue(tracker.isPending());
        assertEquals("begin 必须读一次基线", 1, probe.reads);
    }

    /** 等待窗口内包没变：仍是等待。 */
    @Test
    public void unchangedPackageInsideTheWindowKeepsWaiting() {
        tracker.begin();
        clock.now += WINDOW - 1L;
        assertEquals(InstallOutcome.WAITING, tracker.refresh());
        assertTrue(tracker.isPending());
    }

    /** 出了窗口包还没变：判没装成。 */
    @Test
    public void unchangedPackagePastTheWindowIsNotCompleted() {
        tracker.begin();
        clock.now += WINDOW + 1L;
        assertEquals(InstallOutcome.NOT_COMPLETED, tracker.refresh());
        assertFalse(tracker.isPending());
    }

    /** 包换了：成功。 */
    @Test
    public void replacedPackageIsSucceeded() {
        tracker.begin();
        probe.lastUpdateMs = BASE + 5000L;
        assertEquals(InstallOutcome.SUCCEEDED, tracker.refresh());
        assertFalse(tracker.isPending());
    }

    // ---------------- 2. 定型后不再变 ----------------

    /**
     * <b>成功不许退回去。</b>
     *
     * <p>界面每次刷新都会问一次；如果每次重算都照算，那这个结论在下次刷新时
     * 就还是成功（因为包确实变了）。真正要防的是反向：判成功之后不许因为
     * 探针一时读不到（返回 0）就退回「没装成」。所以定型即冻结。
     */
    @Test
    public void successIsFrozenEvenIfTheProbeFailsLater() {
        tracker.begin();
        probe.lastUpdateMs = BASE + 1L;
        assertEquals(InstallOutcome.SUCCEEDED, tracker.refresh());

        probe.lastUpdateMs = 0L;                 // 探针忽然读不到
        clock.now += WINDOW * 10L;
        assertEquals("已经判成功，不许因为一次读不到就退回失败",
                InstallOutcome.SUCCEEDED, tracker.refresh());
    }

    /** 判了没装成之后也不会自己变成成功（除非重新 begin）。 */
    @Test
    public void notCompletedIsFrozenUntilANewAttempt() {
        tracker.begin();
        clock.now += WINDOW + 1L;
        assertEquals(InstallOutcome.NOT_COMPLETED, tracker.refresh());

        probe.lastUpdateMs = BASE + 99999L;      // 之后包才真的换了（另一个流程装的）
        assertEquals(InstallOutcome.NOT_COMPLETED, tracker.refresh());
    }

    // ---------------- 3. 重新开始 ----------------

    /** 重新 begin() 会重置基线：用户点「再装一次」就是一轮新尝试。 */
    @Test
    public void beginAgainResetsTheBaseline() {
        tracker.begin();
        clock.now += 10_000L;
        tracker.refresh();

        probe.lastUpdateMs = BASE + 777L;        // 上一轮的安装其实成功了
        tracker.begin();                         // 但用户又点了一次
        assertEquals("新一轮必须从新的基线起算", InstallOutcome.WAITING, tracker.outcome());

        clock.now += WINDOW + 1L;
        assertEquals("基线已经变成新值，包没再变就是没装成",
                InstallOutcome.NOT_COMPLETED, tracker.refresh());
    }

    /** 交给安装器时就失败：直接定型，不再等窗口。 */
    @Test
    public void rejectedIsImmediateAndFinal() {
        tracker.markRejected();
        assertEquals(InstallOutcome.REJECTED, tracker.outcome());
        assertFalse(tracker.isPending());

        clock.now += WINDOW * 100L;
        assertEquals(InstallOutcome.REJECTED, tracker.refresh());
    }

    /** clear() 回到空态：换版本 / 重新检查更新时用。 */
    @Test
    public void clearReturnsToNone() {
        tracker.begin();
        probe.lastUpdateMs = BASE + 1L;
        tracker.refresh();

        tracker.clear();
        assertEquals(InstallOutcome.NONE, tracker.outcome());
        assertFalse(tracker.isPending());
        assertEquals(InstallOutcome.NONE, tracker.refresh());
    }

    // ---------------- 4. 退化：没有探针 ----------------

    /**
     * 探针缺席（null）时永远判不出成功，只会走窗口 → 没装成。
     *
     * <p>这是刻意的降级：宁可在拿不到证据时说「没装成、可以重试」，
     * 也不能在没有证据时宣布「装好了」。
     */
    @Test
    public void missingProbeNeverClaimsSuccess() {
        InstallResultTracker blind = new InstallResultTracker(null, clock, WINDOW);
        blind.begin();
        clock.now += WINDOW + 1L;
        assertEquals(InstallOutcome.NOT_COMPLETED, blind.refresh());
    }

    /** 时钟缺席时用系统单调时钟，不许抛；这里只验构造后能用。 */
    @Test
    public void nullClockFallsBackToTheSystemClock() {
        InstallResultTracker noClock = new InstallResultTracker(probe, null, WINDOW);
        noClock.begin();
        assertEquals(InstallOutcome.WAITING, noClock.outcome());
        assertTrue(InstallOutcome.isFinal(noClock.refresh())
                || noClock.outcome() == InstallOutcome.WAITING);
    }

    /** 窗口传 0 或负数时用默认值（3 分钟），不会退化成「立刻判失败」。 */
    @Test
    public void illegalWindowFallsBackToTheDefault() {
        InstallResultTracker wide = new InstallResultTracker(probe, clock, 0L);
        wide.begin();
        clock.now += InstallResultTracker.DEFAULT_WINDOW_MS - 1L;
        assertEquals("窗口 0 应当走默认值，而不是立刻出窗",
                InstallOutcome.WAITING, wide.refresh());
    }
}
