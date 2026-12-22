package com.lykeke.launcher.composition.ambient;

import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.BlockingReleaseController;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.GATE_ALLOW;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.INLINE;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.ListenerCollector;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.MemoryAtomicStore;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.StubController;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.TIMEOUT_MS;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.awaitDeliveryIdle;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.storeProvider;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.waitUntilSlotFreedAndOpen;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.ambient.PendingAmbientLightAdapter;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.ISettingsStoreProvider;
import com.lykeke.launcher.domain.ambient.AmbientPageListener;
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
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 *
 * <ul>
 *   <li>1. 所有权时序：构造阻塞期间 close 后立刻第二次 open 必 BUSY；release 阻塞期间必 BUSY；
 *       release 抛异常仍 BUSY（保留所有权与失败态）。</li>
 *   <li>2. {@code deliver}：捕获 {@link RejectedExecutionException} 后清投递槽并关闭清理、
 *       不重试；close 返回后不进入消费点、回调在锁外执行。</li>
 * </ul>
 */
public class AmbientSessionOwnershipTest {

    private AmbientSessionProviderImpl provider;

    @After
    public void tearDown() {
        if (provider != null) {
            provider.close();
            provider = null;
        }
    }

    // =========================================================
    // 1A. 构造阻塞期间 close → 第二次 open 必 BUSY
    // =========================================================

    @Test
    public void closeDuringBlockedConstruction_secondOpenImmediateBusy() throws Exception {
        final CountDownLatch constructEntered = new CountDownLatch(1);
        final CountDownLatch constructRelease = new CountDownLatch(1);

        // 在 storeProvider.get() 处把构造任务停在「controller 尚未建成」的中途
        ISettingsStoreProvider blockingStoreProvider = new ISettingsStoreProvider() {
            @Override
            public ISettingsStore get() {
                constructEntered.countDown();
                awaitQuietly(constructRelease);
                return new MemoryAtomicStore();
            }
        };

        provider = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(), blockingStoreProvider, GATE_ALLOW);

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);

        assertTrue("构造任务应已进入 storeProvider.get()",
                constructEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // 构造在途：close 只登记关闭，不提前清槽
        s1.close();
        assertTrue("close 后 isClosed", s1.isClosed());

        // 立刻第二次 open：槽位仍归 s1（构造未落定、未 release），必 BUSY
        ListenerCollector l2 = new ListenerCollector();
        IAmbientPageSession s2 = provider.open(INLINE, l2);
        assertNotNull(s2);
        assertEquals("构造阻塞期间第二次 open 必 BUSY",
                AmbientPageResult.Kind.BUSY, l2.last().kind);
        assertTrue("BUSY 结果带 s2 的 generation",
                l2.last().generation == s2.generation());

        // 放行构造：controller 建成后发现会话已关闭 → 安排 release → 清槽
        constructRelease.countDown();

        IAmbientPageSession s3 = waitUntilSlotFreedAndOpen(provider, "构造阻塞放行后");
        assertTrue("第三次应正常占槽", s3 != null);
        s3.close();
        s2.close();
    }

    // =========================================================
    // 1B. release 阻塞期间 → 必 BUSY
    // =========================================================

    @Test
    public void releaseBlocked_secondOpenBusy() throws Exception {
        final CountDownLatch releaseEntered = new CountDownLatch(1);
        final CountDownLatch releaseGate = new CountDownLatch(1);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseFinished = new CountDownLatch(1);

        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW,
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new BlockingReleaseController(releaseEntered, releaseGate,
                                releaseCalls, false, releaseFinished);
                    }
                });

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        l1.awaitKind(AmbientPageResult.Kind.READY);
        assertEquals(AmbientPageResult.Kind.READY, l1.last().kind);

        s1.close();

        // release 已进入并阻塞
        assertTrue("release 应已进入",
                releaseEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // release 阻塞期间：第二次 open 必 BUSY
        ListenerCollector l2 = new ListenerCollector();
        IAmbientPageSession s2 = provider.open(INLINE, l2);
        assertEquals("release 阻塞期间必 BUSY",
                AmbientPageResult.Kind.BUSY, l2.last().kind);

        // 放行 release：成功后清槽
        releaseGate.countDown();
        assertTrue("release 应已跑完",
                releaseFinished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        IAmbientPageSession s3 = waitUntilSlotFreedAndOpen(provider, "release 放行后");
        assertNotNull("release 成功后应能再次 open", s3);

        // 每实例最多安排一次 release
        assertEquals("release 应只被调用一次", 1, releaseCalls.get());
        s2.close();
        s3.close();
    }

    // =========================================================
    // 1C. release 抛异常 → 仍 BUSY（保留所有权与失败态）
    // =========================================================

    @Test
    public void releaseThrows_slotRetained_busyForever_noRetry() throws Exception {
        final CountDownLatch releaseEntered = new CountDownLatch(1);
        final CountDownLatch releaseGate = new CountDownLatch(1);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseFinished = new CountDownLatch(1);

        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW,
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new BlockingReleaseController(releaseEntered, releaseGate,
                                releaseCalls, true, releaseFinished);
                    }
                });

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        l1.awaitKind(AmbientPageResult.Kind.READY);
        assertEquals(AmbientPageResult.Kind.READY, l1.last().kind);

        s1.close();

        assertTrue("release 应已进入",
                releaseEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        // 放行：这次 release 会抛异常
        releaseGate.countDown();
        // 等 release 真的跑完（不靠 sleep/隐约假定）
        assertTrue("release 应已跑完",
                releaseFinished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // 等「release 已调用且抛完后置位失败态」——用 provider 的条件变量等待（不 sleep）
        provider.awaitSlotReleaseFailed(TIMEOUT_MS);
        assertTrue("release 失败态应已置位", provider.isSlotReleaseFailed());

        // 仍 BUSY，不重开新实例
        ListenerCollector l2 = new ListenerCollector();
        IAmbientPageSession s2 = provider.open(INLINE, l2);
        assertEquals("release 失败后 open 仍 BUSY",
                AmbientPageResult.Kind.BUSY, l2.last().kind);

        // 不重试：release 只被调用过一次
        assertEquals("release 不重试（只调用一次）", 1, releaseCalls.get());

        // 再 open 一次确认稳定 BUSY
        ListenerCollector l3 = new ListenerCollector();
        provider.open(INLINE, l3);
        assertEquals("重复 open 仍 BUSY", AmbientPageResult.Kind.BUSY, l3.last().kind);
        assertEquals("仍不重试", 1, releaseCalls.get());
        s2.close();
    }

    // =========================================================
    // 2. deliver：RejectedExecutionException → 清投递槽 + 关闭清理，不重试
    // =========================================================

    @Test
    public void deliverRejectedExecution_closesSession_cleansUp_noRetry() throws Exception {
        final AtomicInteger releaseCalls = new AtomicInteger(0);

        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW,
                new AmbientSessionProviderImpl.ControllerFactory() {
                    @Override
                    public IAmbientLightController create(IAmbientLightAdapter adapter,
                            IAmbientLightPrefs prefs) {
                        return new StubController(releaseCalls);
                    }
                });

        // delivery 立刻拒绝投递
        final AtomicInteger deliveryCalls = new AtomicInteger(0);
        Executor rejectingDelivery = new Executor() {
            @Override
            public void execute(Runnable command) {
                deliveryCalls.incrementAndGet();
                throw new RejectedExecutionException("simulated rejection");
            }
        };

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(rejectingDelivery, l1);

        // 等会话因投递拒绝被关闭（条件变量，不 yield 轮询）
        awaitSessionClosed(provider, s1);
        assertTrue("投递被拒绝后会话应已关闭", s1.isClosed());

        // 等清理完成（release 被调用一次）——用清槽信号，不轮询
        assertTrue("投递拒绝后未走 release 清理",
                provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));

        // 不重试：delivery 只在最初那次被调用
        assertEquals("投递拒绝不重试", 1, deliveryCalls.get());
        assertEquals("release 只调用一次", 1, releaseCalls.get());
        assertEquals("拒绝后无回调", 0, l1.count());
    }

    // =========================================================
    // 3. close 返回后不进入消费点；回调在锁外执行
    // =========================================================

    @Test
    public void closeHeldOnGate_lateDeliveryCallbackSuppressed() throws Exception {
        provider = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);

        // delivery 把 runnable 放到另一个线程，等主线程 close 后再跑
        final CountDownLatch queued = new CountDownLatch(1);
        final CountDownLatch runNow = new CountDownLatch(1);
        Executor delayedDelivery = new Executor() {
            @Override
            public void execute(final Runnable command) {
                queued.countDown();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        awaitQuietly(runNow);
                        command.run();
                    }
                }, "test-delayed-delivery").start();
            }
        };

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(delayedDelivery, l1);
        // READY 已构造完，runnable 已交给 delayedDelivery 等在主线程放行
        assertTrue("投递 runnable 应已入队",
                queued.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        s1.close();

        // 现在放行迟到 runnable
        runNow.countDown();
        // 等那个 runnable 走完消费点（条件变量，不 sleep）
        awaitDeliveryIdle(s1);
        assertEquals("close 后迟到回调不应执行", 0, l1.count());
        s1.close();
    }

    @Test
    public void callbackExecutesOutsideSessionLock() throws Exception {
        provider = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);

        GatedDelivery gated = new GatedDelivery();
        BlockingCallback callback = new BlockingCallback();

        IAmbientPageSession s1 = provider.open(gated, callback);
        assertTrue("投递 runnable 应已入队",
                gated.queued.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // 独立线程跑 runnable：避免同线程重入假绿（监视器可重入，同线程调 isClosed 恒成功）。
        Thread callbackThread = startDaemonTask(new Runnable() {
            @Override
            public void run() {
                gated.task.get().run();
            }
        }, "test-lock-probe-callback");
        assertTrue("回调应已进入执行",
                callback.entered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // 探锁：另一线程调用同锁方法 isClosed()（走 synchronized(lock) 路径），
        // 必须在有界期限内完成。若回调错误地持锁执行，该线程将死等到超时 → 断言失败，
        // 由此检出「锁内 callback」回归，而非依赖同线程重入。
        LockProbe probe = new LockProbe(s1);
        Thread probeThread = startDaemonTask(probe, "test-lock-probe-probe");

        assertTrue("回调存续期间另一线程应能在有界期限内完成 isClosed()"
                        + "（失败即回调持锁，锁外执行契约破坏）",
                probe.done.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertFalse("回调执行期间会话应未关闭", probe.closedSeen.get().booleanValue());

        // 放行回调，并确定性等消费点走完（条件变量，不 sleep、不轮询）。
        callback.release.countDown();
        assertTrue("回调应已返回",
                callback.returned.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        awaitDeliveryIdle(s1);

        // 可靠清理：有界 join，线程不挂死（daemon 兜底）。
        joinQuietly(callbackThread);
        joinQuietly(probeThread);
        s1.close();
    }

    /**
     * 门控投递：捕获 runnable 但不执行，直到测试线程放行。
     *
     * <p>主线程拿到 s1 句柄后再执行回调，确保断言发生在「句柄已持有、回调已进入执行」的确定性窗口内。
     */
    private static final class GatedDelivery implements Executor {
        final CountDownLatch queued = new CountDownLatch(1);
        final AtomicReference<Runnable> task = new AtomicReference<>();

        @Override
        public void execute(Runnable command) {
            task.set(command);
            queued.countDown();
        }
    }

    /**
     * 阻塞型监听器：进入即通知，然后等放行；期间主线程用独立线程探锁。
     *
     * <p>有界阻塞但上限远大于探锁等待：若回调持锁，探锁超时先触发（确定性失败）；
     * 若回调不持锁，主线程放行后立即返回。
     */
    private static final class BlockingCallback implements AmbientPageListener {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final CountDownLatch returned = new CountDownLatch(1);

        @Override
        public void onResult(AmbientPageResult result) {
            entered.countDown();
            try {
                release.await(10L * TIMEOUT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            returned.countDown();
        }
    }

    /**
     * 锁探针：独立线程调用同锁方法 {@code isClosed()}（走 {@code synchronized(lock)} 路径），
     * 必须在有界期限内完成，否则说明回调整持锁执行。
     */
    private static final class LockProbe implements Runnable {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Boolean> closedSeen = new AtomicReference<>();
        private final IAmbientPageSession session;

        LockProbe(IAmbientPageSession session) {
            this.session = session;
        }

        @Override
        public void run() {
            closedSeen.set(Boolean.valueOf(session.isClosed()));
            done.countDown();
        }
    }

    /** 启动守护线程执行一个任务，返回线程句柄供有界 join。 */
    private static Thread startDaemonTask(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void awaitQuietly(CountDownLatch latch) {
        AmbientSessionTestSupport.awaitQuietly(latch);
    }

    /** 有界 join（测试线程不挂死；超时即抛 AssertionError 让用例失败）。 */
    private static void joinQuietly(Thread t) {
        try {
            t.join(TIMEOUT_MS);
            if (t.isAlive()) {
                throw new AssertionError("测试线程未在有界期限内结束：" + t.getName());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("join 被中断：" + t.getName());
        }
    }

    /** 确定性等会话关闭（条件变量，不 yield 轮询）。 */
    private static void awaitSessionClosed(AmbientSessionProviderImpl p, IAmbientPageSession s)
            throws Exception {
        p.awaitSessionClosed(s, TIMEOUT_MS);
    }
}
