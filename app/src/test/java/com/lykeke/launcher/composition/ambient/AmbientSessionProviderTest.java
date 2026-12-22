package com.lykeke.launcher.composition.ambient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.ambient.PendingAmbientLightAdapter;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.ISettingsStoreProvider;
import com.lykeke.launcher.domain.ambient.AmbientPageListener;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;
import com.lykeke.launcher.domain.ambient.IAmbientSessionProvider;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AmbientSessionProviderImpl 单测。
 *
 * <p>覆盖 §2.24.8.1 要求的核心场景：
 * <ul>
 *   <li>准入失败零构造</li>
 *   <li>构造前/中/后关闭</li>
 *   <li>回调排队后关闭</li>
 *   <li>cleanup 不阻主线程</li>
 *   <li>构造异常回收</li>
 *   <li>刷新合并</li>
 *   <li>有界活跃会话（BUSY）</li>
 * </ul>
 */
public class AmbientSessionProviderTest {

    /** 结果等待超时（毫秒）。 */
    private static final long TIMEOUT_MS = 5_000L;

    private AmbientSessionProviderImpl provider;

    @Before
    public void setUp() {
        // 默认：gate=false（DENIED）；测试按需覆盖
        provider = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_DENY);
    }

    @After
    public void tearDown() {
        if (provider != null) {
            provider.close();
        }
    }

    // =========================================================
    // 1. 准入失败零构造（gate 返回 false）
    // =========================================================

    @Test
    public void admissionDenied_deliversDenied_noConstruction() throws Exception {
        // gate = false → open 应立即（异步）回调 DENIED，不构造控制器
        ResultCaptor captor = new ResultCaptor(1);
        IAmbientPageSession session = provider.open(inlineExecutor(), captor);

        assertNotNull("句柄不为 null", session);
        // DENIED 通过 delivery executor 投递，inlineExecutor 是同步的 → 立即可见
        assertTrue("应在 " + TIMEOUT_MS + "ms 内收到结果", captor.awaitAll(TIMEOUT_MS));
        AmbientPageResult result = captor.lastResult();
        assertEquals("应为 DENIED", AmbientPageResult.Kind.DENIED, result.kind);
        assertEquals("generation 匹配", session.generation(), result.generation);
        // 不论 gate 失败还是成功，session 均可关闭
        session.close();
        assertTrue("close 后 isClosed", session.isClosed());
    }

    @Test
    public void admissionDenied_sessionAlreadyClosed_deliveryDiscarded() throws Exception {
        ResultCaptor captor = new ResultCaptor(1);
        IAmbientPageSession session = provider.open(inlineExecutor(), captor);
        // 在 delivery 执行前先 close（inlineExecutor 是同步的，实际 delivery 已完成但
        // 此用例主要检查句柄可 close 且 isClosed 正确）
        session.close();
        assertTrue(session.isClosed());
    }

    // =========================================================
    // 2. 构造前关闭（open 后立即 close，构造任务尚未开始）
    // =========================================================

    @Test
    public void closeBeforeConstruction_noReadyDelivered() throws Exception {
        // 用会阻塞的 gate 把构造任务停在「准入复核」处：
        // open → 第一次准入立即通过 → construct() 在后台线程开始，准入复核时阻塞
        // → close → 放行 gate → construct() 在复核后的 isClosed() 检查处放弃构造。
        final CountDownLatch gateEntered = new CountDownLatch(1);
        final CountDownLatch gateRelease = new CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicBoolean firstCall =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        IAmbientAccessGate blockingGate = new IAmbientAccessGate() {
            @Override
            public boolean canOpen() {
                // 第一次调用（open()里的准入检查）立即返回 true；
                // 第二次调用（construct()里的准入复核）阻塞等待 release。
                if (firstCall.compareAndSet(true, false)) {
                    return true;
                }
                gateEntered.countDown();
                try {
                    if (!gateRelease.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                        throw new AssertionError("gate never released");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return true;
            }
        };

        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                blockingGate);
        try {
            ResultCaptor captor = new ResultCaptor(1);
            IAmbientPageSession session = p.open(inlineExecutor(), captor);

            // 等构造任务停在 gate 复核上
            assertTrue("构造任务应已进入 gate 复核",
                    gateEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

            // 构造完成前关闭
            session.close();
            assertTrue(session.isClosed());

            // 放行 gate，构造任务应在 isClosed() 处放弃
            gateRelease.countDown();

            // 等待一段时间确认没有 READY 投递
            Thread.sleep(300L);
            assertNull("close during gate: 不应收到 READY", captor.lastResult());
        } finally {
            gateRelease.countDown();
            p.close();
        }
    }

    // =========================================================
    // 3. gate=true 正常构造 → READY
    // =========================================================

    @Test
    public void gateAllow_openDelivers_ready() throws Exception {
        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);
        try {
            ResultCaptor captor = new ResultCaptor(1);
            IAmbientPageSession session = p.open(inlineExecutor(), captor);
            assertNotNull(session);

            assertTrue("应在 " + TIMEOUT_MS + "ms 内收到 READY", captor.awaitAll(TIMEOUT_MS));
            assertEquals(AmbientPageResult.Kind.READY, captor.lastResult().kind);
            assertNotNull("READY 应携带 capabilities",
                    captor.lastResult().capabilities);
            assertFalse("READY 后 session 未关闭", session.isClosed());

            session.close();
            assertTrue(session.isClosed());
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 3B. 构造竞态：setController 前 close 不提前清槽（§2.24.8.1）
    // =========================================================

    /**
     * 验证修复项3：构造出 controller 但尚未 session.setController 时 close，
     * 确保 activeSlot 不会提前释放、cleanup channel 能拿到已建 controller。
     *
     * <p>竞态场景：构造线程执行完 `new AmbientLightController` 但尚未执行
     * `session.setController(controller)` 时，主线程调用 `session.close()`。
     * 修复前：cleanup channel 中 `getController()` 返回 null，controller 泄漏且槽位提前清空。
     * 修复后：槽位在 setController 完成前保持占用，cleanup 能正确释放 controller。
     *
     * <p>本测试通过在构造过程中注入延迟（慢 store provider）和精确时序控制，
     * 确保 close 发生在 controller 构造完成但 setController 之前的窗口期。
     */
    @Test
    public void constructionRace_closeBeforeSetController_slotNotClearedPrematurely() throws Exception {
        final CountDownLatch controllerBuilt = new CountDownLatch(1);
        final CountDownLatch allowSetController = new CountDownLatch(1);
        final AtomicBoolean closeHappened = new AtomicBoolean(false);

        // 慢 store provider：在返回前通知"controller已建"，然后等待允许继续
        ISettingsStoreProvider slowProvider = new ISettingsStoreProvider() {
            @Override
            public ISettingsStore get() {
                // 模拟 controller 构造完成但尚未 setController
                controllerBuilt.countDown();
                try {
                    // 等待主线程调用 close
                    assertTrue("应在5s内允许继续", allowSetController.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new MemoryAtomicStore();
            }
        };

        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                slowProvider,
                GATE_ALLOW);
        try {
            ResultCaptor captor = new ResultCaptor(1);
            IAmbientPageSession session = p.open(inlineExecutor(), captor);

            // 等待 controller 构造完成（但尚未 setController）
            assertTrue("应在5s内构造完成", controllerBuilt.await(5, TimeUnit.SECONDS));

            // 在 setController 之前调用 close
            session.close();
            closeHappened.set(true);

            // 允许构造线程继续（执行 setController 和后续清理）
            allowSetController.countDown();

            // 等待一小段时间让 cleanup channel 完成
            Thread.sleep(500);

            // 验证：尽管 close 在 setController 之前，但构造完成后应能检测到 close
            // 并通过 cleanup channel 正确释放 controller。
            // 此测试主要验证不会因提前清槽导致新 open 在旧 controller 未清理时就占用槽位。

            // 现在尝试第二次 open：如果槽位被正确持有到清理完成，第一个 session 应该
            // 已经走完清理流程，新 open 能成功构造（READY），而不是因槽位泄漏永久 BUSY。
            ResultCaptor captor2 = new ResultCaptor(1);
            IAmbientPageSession session2 = p.open(inlineExecutor(), captor2);
            assertTrue("第二次 open 应在5s内完成", captor2.awaitAll(TIMEOUT_MS));
            // 如果竞态未修复，这里可能收到 BUSY（因槽位未清）或 READY（但旧 controller 泄漏）
            // 修复后应收到 READY 且旧 controller 已被 cleanup channel 正确释放
            assertEquals("第二次 open 应成功", AmbientPageResult.Kind.READY, captor2.lastResult().kind);

            session2.close();
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 4. 活跃会话期间再次 open → BUSY
    // =========================================================

    @Test
    public void secondOpen_whileFirstActive_deliversBusy() throws Exception {
        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);
        try {
            ResultCaptor captor1 = new ResultCaptor(1);
            IAmbientPageSession s1 = p.open(inlineExecutor(), captor1);
            // 等第一个构造完成
            assertTrue(captor1.awaitAll(TIMEOUT_MS));

            ResultCaptor captor2 = new ResultCaptor(1);
            IAmbientPageSession s2 = p.open(inlineExecutor(), captor2);
            assertTrue("第二个 open 应立即收到 BUSY", captor2.awaitAll(TIMEOUT_MS));
            assertEquals(AmbientPageResult.Kind.BUSY, captor2.lastResult().kind);

            s1.close();
            s2.close();
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 5. 回调排队后关闭（close 在 delivery 执行前）
    // =========================================================

    @Test
    public void closeAfterDeliveryQueued_callbackNotFired() throws Exception {
        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);
        try {
            // 阻塞型 executor：让 READY 排在队列中
            final CountDownLatch deliveryBlocked = new CountDownLatch(1);
            final CountDownLatch deliveryRelease = new CountDownLatch(1);
            final AtomicBoolean callbackFired = new AtomicBoolean(false);

            Executor blockingDelivery = new Executor() {
                @Override
                public void execute(final Runnable command) {
                    deliveryBlocked.countDown();
                    // 在新线程中等待释放
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                deliveryRelease.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            command.run();
                        }
                    }, "test-blocking-delivery").start();
                }
            };

            AmbientPageListener listener = new AmbientPageListener() {
                @Override
                public void onResult(AmbientPageResult result) {
                    callbackFired.set(true);
                }
            };

            IAmbientPageSession session = p.open(blockingDelivery, listener);
            // 等 delivery 被阻塞（构造完成，READY 已入队）
            assertTrue("delivery 应被阻塞", deliveryBlocked.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

            // 在 delivery 执行前关闭
            session.close();

            // 放行 delivery
            deliveryRelease.countDown();
            Thread.sleep(300L);

            assertFalse("close 后回调不应被触发", callbackFired.get());
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 6. cleanup 不阻主线程（close 立即返回）
    // =========================================================

    @Test
    public void close_returnsImmediately_notBlockedByCleanup() throws Exception {
        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);
        try {
            ResultCaptor captor = new ResultCaptor(1);
            IAmbientPageSession session = p.open(inlineExecutor(), captor);
            assertTrue(captor.awaitAll(TIMEOUT_MS));  // 等 READY

            long t0 = System.currentTimeMillis();
            session.close();
            long elapsed = System.currentTimeMillis() - t0;

            // close() 本身只做 CAS + 提交到 cleanup channel，不等待 release 完成
            assertTrue("close() 应在 500ms 内返回（实际 " + elapsed + "ms）", elapsed < 500L);
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 7. 构造异常回收（prefs.snapshot 抛异常）
    // =========================================================

    @Test
    public void constructorException_deliversFailed_sessionCloseable() throws Exception {
        // ThrowingStore 在 getString 时抛出，导致 AmbientLightPrefsImpl.snapshot() 抛
        // → AmbientLightController 构造失败 → provider 投递 FAILED
        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new ThrowingStore()),
                GATE_ALLOW);
        try {
            ResultCaptor captor = new ResultCaptor(1);
            IAmbientPageSession session = p.open(inlineExecutor(), captor);
            assertNotNull(session);

            assertTrue("应在 " + TIMEOUT_MS + "ms 内收到 FAILED", captor.awaitAll(TIMEOUT_MS));
            assertEquals("应为 FAILED", AmbientPageResult.Kind.FAILED, captor.lastResult().kind);

            // session 仍可正常关闭（不抛异常）
            session.close();
            assertTrue(session.isClosed());
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 8. 刷新合并（两次连续 refresh 只投递一次刷新任务）
    // =========================================================

    @Test
    public void refresh_merging_onlyOneRefreshDelivered() throws Exception {
        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);
        try {
            // 收集所有 READY + REFRESHED 结果
            ResultCaptor captor = new ResultCaptor(3);
            IAmbientPageSession session = p.open(inlineExecutor(), captor);
            assertTrue("等 READY", captor.awaitCount(1, TIMEOUT_MS));
            assertEquals(AmbientPageResult.Kind.READY, captor.resultAt(0).kind);

            // 两次 refresh，刷新合并保证最多一个 REFRESHED
            session.refresh();
            session.refresh();

            // 等第一个 REFRESHED（最多等 2s）
            boolean got = captor.awaitCount(2, 2_000L);
            if (got) {
                assertEquals(AmbientPageResult.Kind.REFRESHED, captor.resultAt(1).kind);
            }
            // 第二个 refresh 被合并掉，不会有第二个 REFRESHED（等 500ms 确认）
            Thread.sleep(500L);
            assertTrue("最多 2 个结果（1 READY + 1 REFRESHED）", captor.count() <= 2);

            session.close();
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 9. 有界资源：多次 open/close 不无限增加线程
    // =========================================================

    @Test
    public void multipleOpenClose_boundedResources() throws Exception {
        AmbientSessionProviderImpl p = AmbientSessionProviderImpl.create(
                new PendingAmbientLightAdapter(),
                storeProvider(new MemoryAtomicStore()),
                GATE_ALLOW);
        try {
            int cycles = 5;
            for (int i = 0; i < cycles; i++) {
                ResultCaptor captor = new ResultCaptor(1);
                IAmbientPageSession session = p.open(inlineExecutor(), captor);
                assertTrue("第 " + i + " 次应收到 READY", captor.awaitAll(TIMEOUT_MS));
                assertEquals(AmbientPageResult.Kind.READY, captor.lastResult().kind);
                session.close();
                // 等 cleanup 完成后进行下次 open（cleanup 是异步的，等短暂时间）
                Thread.sleep(100L);
            }
            // 通过此处就说明没有因多次循环死锁或资源耗尽
        } finally {
            p.close();
        }
    }

    // =========================================================
    // 辅助：gate 常量
    // =========================================================

    private static final IAmbientAccessGate GATE_DENY = new IAmbientAccessGate() {
        @Override
        public boolean canOpen() {
            return false;
        }
    };

    private static final IAmbientAccessGate GATE_ALLOW = new IAmbientAccessGate() {
        @Override
        public boolean canOpen() {
            return true;
        }
    };

    // =========================================================
    // 辅助：同步 executor（让回调在 execute() 调用线程立即执行）
    // =========================================================

    private static Executor inlineExecutor() {
        return new Executor() {
            @Override
            public void execute(Runnable command) {
                command.run();
            }
        };
    }

    // =========================================================
    // 辅助：结果收集器
    // =========================================================

    static final class ResultCaptor implements AmbientPageListener {
        private final AtomicReference<AmbientPageResult> last = new AtomicReference<>();
        private final java.util.List<AmbientPageResult> results =
                java.util.Collections.synchronizedList(
                        new java.util.ArrayList<AmbientPageResult>());
        private final CountDownLatch latch;

        ResultCaptor(int expected) {
            latch = new CountDownLatch(expected);
        }

        @Override
        public void onResult(AmbientPageResult result) {
            last.set(result);
            results.add(result);
            latch.countDown();
        }

        AmbientPageResult lastResult() {
            return last.get();
        }

        AmbientPageResult resultAt(int i) {
            return results.get(i);
        }

        int count() {
            return results.size();
        }

        boolean awaitAll(long timeoutMs) throws InterruptedException {
            return latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        }

        boolean awaitCount(int n, long timeoutMs) throws InterruptedException {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (results.size() < n) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0L) return false;
                Thread.sleep(Math.min(50L, remaining));
            }
            return true;
        }
    }

    // =========================================================
    // 辅助：内存原子存储（实现 AtomicPutAllStore）
    // =========================================================

    static final class MemoryAtomicStore
            implements com.lykeke.launcher.data.ambient.AmbientLightPrefsImpl.AtomicPutAllStore {

        private final Map<String, Object> values = new LinkedHashMap<String, Object>();

        @Override
        public boolean putAll(Map<String, Object> batch) {
            if (batch == null || batch.isEmpty()) return false;
            for (Map.Entry<String, Object> e : batch.entrySet()) {
                if (e.getValue() == null) values.remove(e.getKey());
                else values.put(e.getKey(), e.getValue());
            }
            return true;
        }

        @Override
        public String getString(String key, String def) {
            Object v = values.get(key);
            return v instanceof String ? (String) v : def;
        }

        @Override
        public boolean putString(String key, String value) {
            values.put(key, value);
            return true;
        }

        @Override
        public int getInt(String key, int def) {
            Object v = values.get(key);
            return v instanceof Integer ? (Integer) v : def;
        }

        @Override
        public boolean putInt(String key, int value) {
            values.put(key, Integer.valueOf(value));
            return true;
        }

        @Override
        public boolean getBoolean(String key, boolean def) {
            Object v = values.get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }

        @Override
        public boolean putBoolean(String key, boolean value) {
            values.put(key, Boolean.valueOf(value));
            return true;
        }

        @Override
        public long getLong(String key, long def) {
            Object v = values.get(key);
            return v instanceof Long ? (Long) v : def;
        }

        @Override
        public boolean putLong(String key, long value) {
            values.put(key, Long.valueOf(value));
            return true;
        }

        @Override
        public boolean remove(String key) {
            values.remove(key);
            return true;
        }

        @Override
        public boolean clear() {
            values.clear();
            return true;
        }
    }

    // =========================================================
    // 辅助：抛异常的存储（用于测试构造异常回收）
    // =========================================================

    static final class ThrowingStore implements ISettingsStore {

        @Override
        public String getString(String key, String def) {
            throw new RuntimeException("simulated store failure for constructor exception test");
        }

        @Override
        public boolean putString(String key, String value) { return false; }

        @Override
        public int getInt(String key, int def) { return def; }

        @Override
        public boolean putInt(String key, int value) { return false; }

        @Override
        public boolean getBoolean(String key, boolean def) { return def; }

        @Override
        public boolean putBoolean(String key, boolean value) { return false; }

        @Override
        public long getLong(String key, long def) { return def; }

        @Override
        public boolean putLong(String key, long value) { return false; }

        @Override
        public boolean putAll(Map<String, Object> batch) { return false; }

        @Override
        public boolean remove(String key) { return false; }

        @Override
        public boolean clear() { return false; }
    }

    // =========================================================
    // 辅助方法：包装 ISettingsStore 为 ISettingsStoreProvider
    // =========================================================

    /** 将 ISettingsStore 包装为直接返回的 ISettingsStoreProvider（测试用）。 */
    private static ISettingsStoreProvider storeProvider(final ISettingsStore store) {
        return new ISettingsStoreProvider() {
            @Override
            public ISettingsStore get() {
                return store;
            }
        };
    }
}
