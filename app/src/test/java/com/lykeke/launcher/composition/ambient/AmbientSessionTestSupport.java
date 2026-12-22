package com.lykeke.launcher.composition.ambient;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.ISettingsStoreProvider;
import com.lykeke.launcher.domain.ambient.AmbientCapabilities;
import com.lykeke.launcher.domain.ambient.AmbientPageListener;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;
import com.lykeke.launcher.domain.ambient.IAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.IAmbientLightController;
import com.lykeke.launcher.domain.ambient.IAmbientLightPrefs;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 *
 * <p>全部等待用 latch / 条件变量，不用 sleep、不用 yield 轮询做时序断言。
 */
final class AmbientSessionTestSupport {

    /** 结果等待超时（毫秒）。 */
    static final long TIMEOUT_MS = 5_000L;

    private AmbientSessionTestSupport() {
    }

    /** 同步执行器：让投递在当前线程立即跑完（仅测试用）。 */
    static final Executor INLINE = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    /** 准入恒定放行。 */
    static final IAmbientAccessGate GATE_ALLOW = new IAmbientAccessGate() {
        @Override
        public boolean canOpen() {
            return true;
        }
    };

    static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static ISettingsStoreProvider storeProvider(final ISettingsStore store) {
        return new ISettingsStoreProvider() {
            @Override
            public ISettingsStore get() {
                return store;
            }
        };
    }

    /** 确定性等刷新槽归还（条件变量信号，不 sleep、不轮询）。 */
    static void awaitRefreshIdle(IAmbientPageSession s) throws Exception {
        if (s instanceof AmbientPageSessionImpl) {
            ((AmbientPageSessionImpl) s).awaitRefreshIdle(TIMEOUT_MS);
        }
    }

    /** 确定性等最近一次投递走完消费点。 */
    static void awaitDeliveryIdle(IAmbientPageSession s) throws Exception {
        if (s instanceof AmbientPageSessionImpl) {
            ((AmbientPageSessionImpl) s).awaitDeliveryIdle(TIMEOUT_MS);
        }
    }

    /**
     * 等槽位被清空后 open（确定性：用 provider 的「清槽」latch 信号，不轮询不 sleep）。
     */
    static IAmbientPageSession waitUntilSlotFreedAndOpen(
            AmbientSessionProviderImpl p, String phase) throws Exception {
        CountDownLatch signal = p.slotFreedSignal();
        if (!p.awaitSlotFreed(signal, TIMEOUT_MS)) {
            throw new AssertionError(phase + "：槽位未在超时内释放");
        }
        ListenerCollector probe = new ListenerCollector();
        IAmbientPageSession s = p.open(INLINE, probe);
        probe.awaitKind(AmbientPageResult.Kind.READY);
        if (probe.last().kind != AmbientPageResult.Kind.READY) {
            throw new AssertionError(phase + "：清槽后应能正常 READY，实际=" + probe.last().kind);
        }
        return s;
    }

    /** 记录回调结果（锁 + 条件通知，等待方不 sleep、不忙等）。 */
    static final class ListenerCollector implements AmbientPageListener {
        private final List<AmbientPageResult> results = new ArrayList<AmbientPageResult>();
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition changed = lock.newCondition();

        @Override
        public void onResult(AmbientPageResult result) {
            lock.lock();
            try {
                results.add(result);
                changed.signalAll();
            } finally {
                lock.unlock();
            }
        }

        AmbientPageResult last() {
            lock.lock();
            try {
                return results.isEmpty() ? null : results.get(results.size() - 1);
            } finally {
                lock.unlock();
            }
        }

        AmbientPageResult at(int i) {
            lock.lock();
            try {
                return results.get(i);
            } finally {
                lock.unlock();
            }
        }

        int count() {
            lock.lock();
            try {
                return results.size();
            } finally {
                lock.unlock();
            }
        }

        /** 等 kind 出现（条件变量，不用 sleep 做时序断言）。 */
        void awaitKind(AmbientPageResult.Kind want) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT_MS);
            lock.lock();
            try {
                while (true) {
                    AmbientPageResult r = results.isEmpty()
                            ? null : results.get(results.size() - 1);
                    if (r != null && r.kind == want) {
                        return;
                    }
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0L) {
                        throw new AssertionError("等待结果 " + want + " 超时；实际=" + r);
                    }
                    changed.awaitNanos(remaining);
                }
            } finally {
                lock.unlock();
            }
        }

        boolean awaitCount(int n, long timeoutMs) throws InterruptedException {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
            lock.lock();
            try {
                while (results.size() < n) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0L) {
                        return false;
                    }
                    changed.awaitNanos(remaining);
                }
                return true;
            } finally {
                lock.unlock();
            }
        }
    }

    /**
     * release 可阻塞/抛异常的控制器替身（测试替身仅在 test 包）。
     */
    static final class BlockingReleaseController implements IAmbientLightController {
        private final CountDownLatch releaseEntered;
        private final CountDownLatch releaseGate;
        private final AtomicInteger releaseCalls;
        private final boolean throwOnRelease;
        private final CountDownLatch releaseFinished;
        private volatile boolean released;

        BlockingReleaseController(CountDownLatch releaseEntered, CountDownLatch releaseGate,
                AtomicInteger releaseCalls, boolean throwOnRelease,
                CountDownLatch releaseFinished) {
            this.releaseEntered = releaseEntered;
            this.releaseGate = releaseGate;
            this.releaseCalls = releaseCalls;
            this.throwOnRelease = throwOnRelease;
            this.releaseFinished = releaseFinished;
        }

        @Override public AmbientCapabilities capabilities() { return AmbientCapabilities.EMPTY; }
        @Override public AmbientStateSnapshot snapshot() { return AmbientStateSnapshot.empty(); }
        @Override public CommandOutcome requestColor(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestBrightness(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestZonePower(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone, boolean on, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestMasterPower(Boolean on, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestMusicSync(
                com.lykeke.launcher.domain.ambient.DomainIntValue mode, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome refreshFromVehicle(long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public void onConnected() { }
        @Override public void onDisconnected() { }

        @Override
        public void release() {
            releaseCalls.incrementAndGet();
            released = true;
            releaseEntered.countDown();
            awaitQuietly(releaseGate);
            releaseFinished.countDown();
            if (throwOnRelease) {
                throw new RuntimeException("simulated release failure");
            }
        }

        @Override public boolean isReleased() { return released; }
    }

    /** 简单控制器替身（release 调用计数）。 */
    static final class StubController implements IAmbientLightController {
        private final AtomicInteger releaseCalls;
        private volatile boolean released;

        StubController(AtomicInteger releaseCalls) {
            this.releaseCalls = releaseCalls;
        }

        @Override public AmbientCapabilities capabilities() { return AmbientCapabilities.EMPTY; }
        @Override public AmbientStateSnapshot snapshot() { return AmbientStateSnapshot.empty(); }
        @Override public CommandOutcome requestColor(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestBrightness(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestZonePower(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone, boolean on, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestMasterPower(Boolean on, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome requestMusicSync(
                com.lykeke.launcher.domain.ambient.DomainIntValue mode, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public CommandOutcome refreshFromVehicle(long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }
        @Override public void onConnected() { }
        @Override public void onDisconnected() { }
        @Override public void release() {
            releaseCalls.incrementAndGet();
            released = true;
        }
        @Override public boolean isReleased() { return released; }
    }

    /** 内存原子存储（声明 AtomicPutAllStore）。 */
    static final class MemoryAtomicStore
            implements com.lykeke.launcher.data.ambient.AmbientLightPrefsImpl.AtomicPutAllStore {
        private final Map<String, Object> values = new LinkedHashMap<String, Object>();

        @Override public boolean putAll(Map<String, Object> batch) {
            if (batch == null || batch.isEmpty()) {
                return false;
            }
            for (Map.Entry<String, Object> e : batch.entrySet()) {
                if (e.getValue() == null) {
                    values.remove(e.getKey());
                } else {
                    values.put(e.getKey(), e.getValue());
                }
            }
            return true;
        }
        @Override public String getString(String key, String def) {
            Object v = values.get(key);
            return v instanceof String ? (String) v : def;
        }
        @Override public boolean putString(String key, String value) {
            values.put(key, value);
            return true;
        }
        @Override public int getInt(String key, int def) {
            Object v = values.get(key);
            return v instanceof Integer ? (Integer) v : def;
        }
        @Override public boolean putInt(String key, int value) {
            values.put(key, Integer.valueOf(value));
            return true;
        }
        @Override public boolean getBoolean(String key, boolean def) {
            Object v = values.get(key);
            return v instanceof Boolean ? (Boolean) v : def;
        }
        @Override public boolean putBoolean(String key, boolean value) {
            values.put(key, Boolean.valueOf(value));
            return true;
        }
        @Override public long getLong(String key, long def) {
            Object v = values.get(key);
            return v instanceof Long ? (Long) v : def;
        }
        @Override public boolean putLong(String key, long value) {
            values.put(key, Long.valueOf(value));
            return true;
        }
        @Override public boolean remove(String key) {
            values.remove(key);
            return true;
        }
        @Override public boolean clear() {
            values.clear();
            return true;
        }
    }
}
