package com.lykeke.launcher.composition.ambient;

import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.INLINE;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.ListenerCollector;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.MemoryAtomicStore;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.StubController;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.TIMEOUT_MS;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.storeProvider;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.ambient.PendingAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;
import com.lykeke.launcher.domain.ambient.IAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.IAmbientLightController;
import com.lykeke.launcher.domain.ambient.IAmbientLightPrefs;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;

import org.junit.After;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * DENIED 不得被 close 滤掉、也不得被槽内普通结果顶掉。
 *
 * <p>覆盖：
 * <ul>
 *   <li>撤销后 release 成功 → 清槽、可重开（不依赖 listener 关闭，也不依赖消费者消费）；</li>
 *   <li>listener 不 close、delivery 不消费不排队时，仍自动 release；</li>
 *   <li>release 阻塞 → BUSY，释放后可重开；</li>
 *   <li>用户 close 仍抑制 DENIED；</li>
 *   <li>投递槽已有普通结果时，终结 DENIED 抢占该槽并只多占一次投递（有界）；</li>
 *   <li>重复撤销只安排一次 release、只投一次 DENIED。</li>
 * </ul>
 */
public class AmbientSessionRevocationTest {

    private AmbientSessionProviderImpl provider;

    @After
    public void tearDown() {
        if (provider != null) {
            provider.close();
            provider = null;
        }
    }

    /** 前 N 次 canOpen 返回 true，之后的每次拒绝（open + construct 复核共两次）。 */
    private static IAmbientAccessGate gateAllowThenDeny(final int allowCount) {
        final AtomicInteger calls = new AtomicInteger(0);
        return new IAmbientAccessGate() {
            @Override
            public boolean canOpen() {
                return calls.incrementAndGet() <= allowCount;
            }
        };
    }

    // =========================================================
    // 1. listener 不 close、不消费：撤销后仍自动 release 并清槽
    // =========================================================

    @Test
    public void revocationReleasesWithoutListenerConsumingOrClosing() throws Exception {
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseDone = new CountDownLatch(1);
        // 前 3 次放行（open 一次 + construct 复核一次 + 撤销后 reopen 一次），之后拒绝：
        // reopen 会话进 READY，其后的 refresh 再次被拒 → 再次撤销。
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                gateAllowThenDeny(2),
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new CountingReleaseController(releaseCalls, releaseDone);
                    }
                });

        // delivery 只排队、永不执行：消费者既不消费结果，也不 close 会话。
        ParkingExecutor parkingDelivery = new ParkingExecutor();

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(parkingDelivery, l1);
        CountDownLatch slotSignal = provider.slotFreedSignal();
        awaitControllerPublished((AmbientPageSessionImpl) s1);

        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);

        // 撤销路径自己安排 release 并清槽，不依赖 listener 关闭、不依赖结果被消费。
        assertTrue("撤销后 release 未在超时内跑完",
                releaseDone.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("撤销后槽位未在超时内释放",
                provider.awaitSlotFreed(slotSignal, TIMEOUT_MS));
        assertEquals("撤销只安排一次 release", 1, releaseCalls.get());
        assertFalse("provider 不得替用户关闭会话", s1.isClosed());

        // 释放后可重开：新会话拿到 DENIED（gate 已拒绝），证明槽位真的归还了（不是 BUSY）。
        ListenerCollector l2 = new ListenerCollector();
        IAmbientPageSession s2 = provider.open(INLINE, l2);
        assertNotNull(s2);
        l2.awaitKind(AmbientPageResult.Kind.DENIED);
        assertEquals("撤销后新 open 应拿到 DENIED（槽位已归还）",
                AmbientPageResult.Kind.DENIED, l2.last().kind);
    }

    // =========================================================
    // 2. release 阻塞 → BUSY；释放后可重开
    // =========================================================

    @Test
    public void revocationWhileReleaseBlocked_busy_untilReleased() throws Exception {
        final CountDownLatch releaseEntered = new CountDownLatch(1);
        final CountDownLatch releaseGate = new CountDownLatch(1);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseFinished = new CountDownLatch(1);

        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                gateAllowThenDeny(2),
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new AmbientSessionTestSupport.BlockingReleaseController(
                                releaseEntered, releaseGate, releaseCalls, false,
                                releaseFinished);
                    }
                });

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(new ParkingExecutor(), l1);
        CountDownLatch slotSignal = provider.slotFreedSignal();
        awaitControllerPublished((AmbientPageSessionImpl) s1);

        s1.refresh();
        assertTrue("撤销应安排 release 进入",
                releaseEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // release 阻塞期间：新 open 必 BUSY（槽位仍归撤销中的会话）。
        ListenerCollector l2 = new ListenerCollector();
        IAmbientPageSession s2 = provider.open(INLINE, l2);
        assertEquals("release 阻塞期间新 open 必 BUSY",
                AmbientPageResult.Kind.BUSY, l2.last().kind);

        // 放行 release：成功后清槽（清槽信号），可重开（新会话拿到 DENIED）。
        releaseGate.countDown();
        assertTrue("release 应已跑完",
                releaseFinished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("release 成功后槽位应已释放",
                provider.awaitSlotFreed(slotSignal, TIMEOUT_MS));
        assertNotNull(reopenAfterFreed("撤销 release 放行后"));
        assertEquals("release 只安排一次", 1, releaseCalls.get());
    }

    // =========================================================
    // 3. 用户 close 仍抑制 DENIED
    // =========================================================

    @Test
    public void userCloseSuppressesDenied() throws Exception {
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseDone = new CountDownLatch(1);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                gateAllowThenDeny(4),
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new CountingReleaseController(releaseCalls, releaseDone);
                    }
                });

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        CountDownLatch slotSignal = provider.slotFreedSignal();
        l1.awaitKind(AmbientPageResult.Kind.READY);
        // 用户主动关页：DENIED 不得再投递，release 只走 close 这一条。
        s1.close();
        int before = l1.count();

        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);

        assertEquals("用户 close 后 DENIED 应被抑制", before, l1.count());
        assertTrue("close 后 release 未在超时内跑完",
                releaseDone.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("close 后槽位应已释放",
                provider.awaitSlotFreed(slotSignal, TIMEOUT_MS));
        assertEquals("release 由 close 安排一次", 1, releaseCalls.get());
    }

    // =========================================================
    // 4. 投递槽已有普通结果：终结 DENIED 不得被静默丢弃，且仍有界
    // =========================================================

    @Test
    public void terminalDeniedPreemptsQueuedNormalResult_bounded() throws Exception {
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseDone = new CountDownLatch(1);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                gateAllowThenDeny(3),
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new CountingReleaseController(releaseCalls, releaseDone);
                    }
                });

        // 排队型 delivery：daemon 线程 + 闸门，实现「排队但不执行」。
        final StubDelivery delivery = new StubDelivery();
        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(delivery, l1);
        CountDownLatch slotSignal = provider.slotFreedSignal();

        // 等后台构造把 READY 投进槽（槽内已有普通结果）。
        delivery.awaitQueued(1);
        assertEquals("槽内应已有一个普通结果在排队", 1, delivery.queuedCount());
        awaitControllerPublished((AmbientPageSessionImpl) s1);

        // 撤销准入：DENIED 必须抢占该槽（普通结果让位），不能被丢弃。
        s1.refresh();
        assertTrue("终结 DENIED 应在超时内被投递",
                delivery.awaitQueued(2, TIMEOUT_MS));
        assertEquals("投递槽有界：只多出一次投递", 2, delivery.queuedCount());

        // 放行投递：READY 已被顶掉（不渲染），DENIED 进入回调。
        delivery.releaseAll();
        l1.awaitKind(AmbientPageResult.Kind.DENIED);
        assertEquals("被顶掉的普通结果不进入回调", 1, l1.count());
        assertEquals("回调得到的是终结 DENIED",
                AmbientPageResult.Kind.DENIED, l1.at(0).kind);
        assertTrue("撤销后 release 未在超时内跑完",
                releaseDone.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("撤销只安排一次 release",
                provider.awaitSlotFreed(slotSignal, TIMEOUT_MS));
        assertEquals(1, releaseCalls.get());
    }

    // =========================================================
    // 5. 重复撤销：只安排一次 release、只投一次 DENIED
    // =========================================================

    @Test
    public void repeatedRevocation_singleRelease_singleDenied() throws Exception {
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseDone = new CountDownLatch(1);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                gateAllowThenDeny(3),
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new CountingReleaseController(releaseCalls, releaseDone);
                    }
                });

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        CountDownLatch slotSignalBefore = provider.slotFreedSignal();
        l1.awaitKind(AmbientPageResult.Kind.READY);

        int before = l1.count();
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        // 第二次刷新：撤销已停用刷新授权，不得再投第二个 DENIED，也不再安排 release。
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);

        assertTrue("撤销后 release 未在超时内跑完",
                releaseDone.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("槽位应已释放",
                provider.awaitSlotFreed(slotSignalBefore, TIMEOUT_MS));
        assertEquals("重复撤销只安排一次 release", 1, releaseCalls.get());
        assertEquals("重复撤销只多投一次 DENIED", before + 1, l1.count());
        assertEquals("多投的那条是 DENIED",
                AmbientPageResult.Kind.DENIED, l1.at(before).kind);
    }

    // =========================================================
    // 辅助
    // =========================================================

    /** 确定性等后台构造把控制器发布进会话（条件变量，不轮询、不 sleep）。 */
    private void awaitControllerPublished(AmbientPageSessionImpl session) throws Exception {
        provider.awaitControllerPublished(session, TIMEOUT_MS);
    }

    /** 撤销后重开：新会话应拿到 DENIED（槽位真的归还，不是 BUSY）。 */
    private IAmbientPageSession reopenAfterFreed(String phase) throws Exception {
        ListenerCollector probe = new ListenerCollector();
        IAmbientPageSession s = provider.open(INLINE, probe);
        assertNotNull(phase + "：新 open 应返回句柄", s);
        probe.awaitKind(AmbientPageResult.Kind.DENIED);
        assertEquals(phase + "：gate 已拒绝，新 open 得 DENIED（槽位已归还）",
                AmbientPageResult.Kind.DENIED, probe.last().kind);
        return s;
    }

    /** 计数型 release 控制器：release 完成时 countDown，其余接口与 StubController 一致。 */
    static final class CountingReleaseController implements IAmbientLightController {
        private final StubController delegate;
        private final CountDownLatch releaseDone;

        CountingReleaseController(AtomicInteger releaseCalls, CountDownLatch releaseDone) {
            this.delegate = new StubController(releaseCalls);
            this.releaseDone = releaseDone;
        }

        @Override public com.lykeke.launcher.domain.ambient.AmbientCapabilities capabilities() {
            return delegate.capabilities();
        }
        @Override public com.lykeke.launcher.domain.ambient.AmbientStateSnapshot snapshot() {
            return delegate.snapshot();
        }
        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestColor(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return delegate.requestColor(zone, v, d);
        }
        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestBrightness(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return delegate.requestBrightness(zone, v, d);
        }
        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestZonePower(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone, boolean on, long d) {
            return delegate.requestZonePower(zone, on, d);
        }
        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestMasterPower(
                Boolean on, long d) {
            return delegate.requestMasterPower(on, d);
        }
        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestMusicSync(
                com.lykeke.launcher.domain.ambient.DomainIntValue mode, long d) {
            return delegate.requestMusicSync(mode, d);
        }
        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome refreshFromVehicle(
                long d) {
            return delegate.refreshFromVehicle(d);
        }
        @Override public void onConnected() {
            delegate.onConnected();
        }
        @Override public void onDisconnected() {
            delegate.onDisconnected();
        }
        @Override public void release() {
            delegate.release();
            releaseDone.countDown();
        }
        @Override public boolean isReleased() {
            return delegate.isReleased();
        }
    }

    /** 只排队不执行结果 runnable 的 delivery（可放行；等待用条件变量，不轮询不 sleep）。 */
    static final class StubDelivery implements Executor {
        private final java.util.ArrayDeque<Runnable> queue =
                new java.util.ArrayDeque<Runnable>();
        private final Object lock = new Object();
        private boolean released;

        @Override
        public void execute(Runnable command) {
            synchronized (lock) {
                queue.addLast(command);
                lock.notifyAll();
                if (!released) {
                    return;
                }
            }
            runQueued();
        }

        int queuedCount() {
            synchronized (lock) {
                return queue.size();
            }
        }

        void awaitQueued(int n) throws InterruptedException {
            if (!awaitQueued(n, TIMEOUT_MS)) {
                throw new AssertionError("队列未在超时内到达 " + n);
            }
        }

        boolean awaitQueued(int n, long timeoutMs) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            synchronized (lock) {
                while (queue.size() < n) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0L) {
                        return false;
                    }
                    lock.wait(Math.max(1L, remaining / 1_000_000L));
                }
                return true;
            }
        }

        void releaseAll() {
            synchronized (lock) {
                released = true;
            }
            runQueued();
        }

        void runQueued() {
            while (true) {
                Runnable next;
                synchronized (lock) {
                    if (queue.isEmpty()) {
                        return;
                    }
                    next = queue.removeFirst();
                }
                next.run();
            }
        }
    }

    /** 只占位不执行的 delivery（投递成功即视为「排队」）。 */
    static final class ParkingExecutor implements Executor {
        @Override
        public void execute(Runnable command) {
            // 故意丢弃：消费者既不消费也不关闭，用于验证释放不依赖消费。
        }
    }
}
