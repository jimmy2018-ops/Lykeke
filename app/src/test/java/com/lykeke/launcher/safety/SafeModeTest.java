package com.lykeke.launcher.safety;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>判据全部用<b>可控时钟</b>逐条钉死：崩溃间隔、稳定阈值都是时间条件，
 * 拿真实 sleep 去验既慢又不稳。启动流程用注入的探针（{@link SafeModeGate.AutoStart}）
 * 记录「这一轮到底有没有拉起来」，不依赖任何真服务。
 */
public class SafeModeTest {

    private static final long T0 = 1700000000000L;

    private InMemorySharedPreferences prefs;
    private CrashLoopCounter counter;
    private SafeModeGate gate;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        counter = new CrashLoopCounter(new StorageRepository(prefs));
        gate = new SafeModeGate(counter);
    }

    // ---------------- 1. 单次崩溃不进安全模式 ----------------

    /** 启动后崩一次：计数 1，不置安全模式，下一轮照常自启。 */
    @Test
    public void singleCrashDoesNotEnterSafeMode() {
        counter.markBoot(T0);
        int streak = gate.onCrash(T0 + 3000L);

        assertEquals("第一次崩溃后计数应为 1", 1, streak);
        assertFalse("崩一次不能进安全模式", gate.shouldEnterSafeMode());
        assertFalse("安全模式标志必须是关的", gate.onProcessStart(T0 + 4000L));

        Probe probe = new Probe();
        assertTrue("非安全模式必须照常自启", gate.autoStartUnlessSafe(probe));
        assertEquals(1, probe.runs);
    }

    // ---------------- 2. 30 秒内连续 2 次 → 进安全模式 ----------------

    /** 两次都在启动窗口内：第二次之后进安全模式，自启被跳过。 */
    @Test
    public void twoCrashesInsideWindowEnterSafeMode() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 2000L);

        // 第一次崩溃后进程重启：新进程的启动时刻覆盖旧值
        counter = new CrashLoopCounter(new StorageRepository(prefs));
        gate = new SafeModeGate(counter);
        counter.markBoot(T0 + 5000L);
        int streak = gate.onCrash(T0 + 8000L);

        assertEquals("窗口内第二次崩溃后计数应为 2", 2, streak);
        assertTrue("计数到 2 应判该进安全模式", gate.shouldEnterSafeMode());

        boolean safe = gate.onProcessStart(T0 + 9000L);
        assertTrue("重启后应进安全模式", safe);
        assertTrue("安全模式标志要落盘", counter.isSafeMode());

        Probe probe = new Probe();
        assertFalse("安全模式下不许自启", gate.autoStartUnlessSafe(probe));
        assertEquals("探针一次都不该被调", 0, probe.runs);
    }

    // ---------------- 3. 相隔超过 30 秒不进 ----------------

    /** 第二次崩溃距本次启动已超过 30 秒：计数回落到 1，不进安全模式。 */
    @Test
    public void crashesFarApartDoNotEnterSafeMode() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 1000L);

        // 重启后跑了很久才崩（>30 秒），那是偶发而不是死循环
        counter = new CrashLoopCounter(new StorageRepository(prefs));
        gate = new SafeModeGate(counter);
        counter.markBoot(T0 + 60000L);
        int streak = gate.onCrash(T0 + 60000L + CrashLoopCounter.BOOT_WINDOW_MS + 1L);

        assertEquals("超出窗口应从 1 重新算", 1, streak);
        assertFalse("偶发崩溃不许锁进安全模式", gate.shouldEnterSafeMode());
        assertFalse(gate.onProcessStart(T0 + 200000L));

        Probe probe = new Probe();
        assertTrue(gate.autoStartUnlessSafe(probe));
        assertEquals(1, probe.runs);
        assertFalse(counter.isSafeMode());
    }

    /** 边界：正好落在窗口最后一毫秒仍算「一起崩」，多一毫秒就不算。 */
    @Test
    public void windowEdgeIsInclusive() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 1L);
        assertEquals(2, gate.onCrash(T0 + CrashLoopCounter.BOOT_WINDOW_MS));
    }

    /** 窗口边界之外：单条相加不算连续。 */
    @Test
    public void justOutsideWindowResetsStreak() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 1L);
        assertEquals(1, gate.onCrash(T0 + CrashLoopCounter.BOOT_WINDOW_MS + 1L));
    }

    // ---------------- 4. 稳定运行超过阈值 → 计数清零 ----------------

    /** 跑满 5 分钟就把计数与安全模式标志一起归零。 */
    @Test
    public void stableRunClearsTheStreak() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 1000L);
        counter = new CrashLoopCounter(new StorageRepository(prefs));
        gate = new SafeModeGate(counter);
        counter.markBoot(T0 + 2000L);
        gate.onCrash(T0 + 3000L);
        gate.onProcessStart(T0 + 4000L);
        assertTrue("前置条件：应已进安全模式", counter.isSafeMode());

        assertFalse("还没到阈值不许清", gate.settleIfStable(T0 + 4000L + 1000L));
        assertEquals("安全模式仍需保持", 2, counter.streak());
        assertTrue(counter.isSafeMode());

        assertTrue("过了 5 分钟应清零", gate.settleIfStable(
                T0 + 4000L + CrashLoopCounter.STABLE_MS));
        assertEquals("计数必须归零", 0, counter.streak());
        assertFalse("安全模式标志要一起解除", counter.isSafeMode());
    }

    /** 清零之后下一段稳定期从零重新算（启动时刻同时被重置）。 */
    @Test
    public void clearRestartsTheWindowFromNow() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 1000L);
        assertTrue(gate.settleIfStable(T0 + CrashLoopCounter.STABLE_MS));

        long later = T0 + CrashLoopCounter.STABLE_MS + 10000L;
        assertEquals("启动时刻要重置到清零那一刻",
                T0 + CrashLoopCounter.STABLE_MS, counter.bootAt());
        // 距新启动时刻 10 秒，这一崩应当是新的第 1 次，而不是接着上一段
        assertEquals(1, counter.recordCrash(later));
    }

    // ---------------- 5. 安全模式下自启被跳过（注入探针） ----------------

    /** 安全模式：探针零调用；解除后：探针恰好一次。 */
    @Test
    public void autoStartIsSkippedOnlyInSafeMode() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 1000L);
        counter = new CrashLoopCounter(new StorageRepository(prefs));
        gate = new SafeModeGate(counter);
        counter.markBoot(T0 + 2000L);
        gate.onCrash(T0 + 3000L);
        gate.onProcessStart(T0 + 4000L);

        List<String> timeline = new ArrayList<String>();
        Probe probe = new Probe(timeline);
        assertFalse(gate.autoStartUnlessSafe(probe));
        assertEquals("安全模式下探针一次都不许被调", 0, probe.runs);

        // 手动继续启动：探针才跑，且只跑一次
        assertTrue(gate.continueStart(T0 + 9000L, probe));
        assertEquals(1, probe.runs);
        assertEquals("继续启动后不许再被拦", 1, timeline.size());
    }

    /** 探针为 null 时不能抛，也不能谎报「跑过了」。 */
    @Test
    public void nullProbeIsHandled() {
        assertFalse(gate.autoStartUnlessSafe(null));
        assertFalse(gate.continueStart(T0, null));
    }

    // ---------------- 6. 手动继续启动 → 解除 + 清零 ----------------

    /** 「继续启动」把标志、计数、上次崩溃时刻一起清干净。 */
    @Test
    public void manualContinueClearsEverything() {
        counter.markBoot(T0);
        gate.onCrash(T0 + 1000L);
        counter = new CrashLoopCounter(new StorageRepository(prefs));
        gate = new SafeModeGate(counter);
        counter.markBoot(T0 + 2000L);
        gate.onCrash(T0 + 3000L);
        gate.onProcessStart(T0 + 4000L);
        assertTrue(counter.isSafeMode());

        Probe probe = new Probe();
        gate.continueStart(T0 + 8000L, probe);

        assertFalse("安全模式必须解除", counter.isSafeMode());
        assertEquals("计数必须清零", 0, counter.streak());
        assertEquals("上次崩溃时刻要清掉", 0L, counter.lastCrashAt());
        assertEquals("启动时刻重置到继续启动那一刻", T0 + 8000L, counter.bootAt());
        assertEquals("探针跑了一次", 1, probe.runs);

        // 解除后下一轮自启照常
        assertFalse(gate.onProcessStart(T0 + 9000L));
        Probe next = new Probe();
        assertTrue(gate.autoStartUnlessSafe(next));
        assertEquals(1, next.runs);
    }

    /** 每次落盘都走 commit（断电安全），计数不能被 apply 掉。 */
    @Test
    public void countersAreCommittedNotApplied() {
        int before = prefs.getCommitCount();
        counter.markBoot(T0);
        gate.onCrash(T0 + 100L);
        assertTrue("启动时刻与计数都必须真写盘", prefs.getCommitCount() >= before + 2);
        assertEquals("回读必须一致", 1, new CrashLoopCounter(
                new StorageRepository(prefs)).streak());
    }

    /** 极端降级：没有落盘通道时一律按「非安全模式」放行，不许把用户锁死。 */
    @Test
    public void missingStorageNeverLocksTheUserOut() {
        SafeModeGate bare = new SafeModeGate(new CrashLoopCounter(null));
        assertFalse(bare.isSafeMode());
        assertFalse(bare.shouldEnterSafeMode());
        Probe probe = new Probe();
        assertTrue(bare.autoStartUnlessSafe(probe));
        assertEquals(1, probe.runs);
    }

    // ---------------- 工具 ----------------

    /** 自启探针：只记次数与时间线，不依赖任何真服务。 */
    private static final class Probe implements SafeModeGate.AutoStart {

        private final List<String> timeline;
        int runs;

        Probe() {
            this(new ArrayList<String>());
        }

        Probe(List<String> timeline) {
            this.timeline = timeline;
        }

        @Override
        public boolean run() {
            runs++;
            timeline.add("run" + runs);
            return true;
        }
    }
}
