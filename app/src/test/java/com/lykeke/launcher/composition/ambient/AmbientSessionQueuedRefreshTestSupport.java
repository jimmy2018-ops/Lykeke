package com.lykeke.launcher.composition.ambient;

import com.lykeke.launcher.domain.ambient.AmbientCapabilities;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.DomainIntValue;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;
import com.lykeke.launcher.domain.ambient.IAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.IAmbientLightController;
import com.lykeke.launcher.domain.ambient.IAmbientLightPrefs;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.TIMEOUT_MS;

/**
 *
 * <p>从 {@code AmbientSessionQueuedRefreshTest} 拆出，只为让用例文件留在量化门槛内；
 * 本文件只放<b>本测试的辅助</b>，不含断言与用例，不碰生产代码。
 *
 * <p>等待一律用 latch / 条件变量，不用 sleep / yield / 忙等。
 */
final class AmbientSessionQueuedRefreshTestSupport {

    private AmbientSessionQueuedRefreshTestSupport() {
    }

    // =========================================================
    // 可卡位的单线程刷新通道（排队语义与真实单线程池一致）
    // =========================================================

    /**
     * 单线程、FIFO、可卡位的刷新通道：任务按提交顺序执行，但每次开工前要等当前卡位闸放行。
     *
     * <p>用「一个线程 + 有界任务队列 + 条件变量」而不是真实池，是为了把「已提交、未运行」
     * 变成确定性卡位点：{@link #hold()} 之后提交的任务一定停在开工前，直到
     * {@link #releaseHeld()}。语义与单线程池相同（顺序执行、异常不吞、关停后拒绝）。
     */
    static final class QueueingRefreshChannel implements ExecutorService, AutoCloseable {
        private final Object lock = new Object();
        private final Deque<Runnable> queue = new ArrayDeque<Runnable>();
        private final Thread worker;
        private final AtomicReference<Throwable> failure = new AtomicReference<Throwable>();
        private boolean shutdown;
        private boolean held;
        private CountDownLatch enqueued = new CountDownLatch(1);
        private CountDownLatch gate = new CountDownLatch(0);

        QueueingRefreshChannel() {
            worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    drain();
                }
            }, "ambient-queued-refresh-channel");
            worker.setDaemon(true);
            worker.start();
        }

        /** 卡住后续任务：返回「下一条任务已入队」信号（开工前不会运行）。 */
        CountDownLatch hold() {
            synchronized (lock) {
                held = true;
                enqueued = new CountDownLatch(1);
                gate = new CountDownLatch(1);
                return enqueued;
            }
        }

        /** 放行当前卡位闸（此后提交的任务照常开工）。 */
        void releaseHeld() {
            synchronized (lock) {
                held = false;
            }
            gate.countDown();
        }

        boolean hasPending() {
            synchronized (lock) {
                return !queue.isEmpty();
            }
        }

        @Override
        public void execute(Runnable command) {
            if (command == null) {
                throw new NullPointerException("command must not be null");
            }
            synchronized (lock) {
                if (shutdown) {
                    throw new RejectedExecutionException("channel closed");
                }
                queue.addLast(command);
                enqueued.countDown();
                lock.notifyAll();
            }
        }

        private void drain() {
            while (true) {
                final Runnable task;
                final CountDownLatch barrier;
                synchronized (lock) {
                    while (!shutdown && queue.isEmpty()) {
                        try {
                            lock.wait();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    if (shutdown && queue.isEmpty()) {
                        return;
                    }
                    task = queue.pollFirst();
                    barrier = held ? gate : null;
                }
                if (barrier != null) {
                    awaitBarrier(barrier);
                }
                try {
                    task.run();
                } catch (RuntimeException e) {
                    // 与真实线程池一致：任务异常不影响后续任务，但记录首个失败供测试复核。
                    failure.compareAndSet(null, e);
                }
            }
        }

        private static void awaitBarrier(CountDownLatch barrier) {
            try {
                if (!barrier.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    throw new AssertionError("刷新通道卡位闸未在超时内放行");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("刷新通道卡位被中断", e);
            }
        }

        /** 首个任务异常（若有），调用方据此让测试失败而不是静默通过。 */
        Throwable firstFailure() {
            return failure.get();
        }

        @Override
        public void shutdown() {
            synchronized (lock) {
                shutdown = true;
                lock.notifyAll();
            }
        }

        @Override
        public List<Runnable> shutdownNow() {
            shutdown();
            return new ArrayList<Runnable>();
        }

        @Override
        public boolean isShutdown() {
            synchronized (lock) {
                return shutdown;
            }
        }

        @Override
        public boolean isTerminated() {
            synchronized (lock) {
                return shutdown && queue.isEmpty() && !worker.isAlive();
            }
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            worker.join(unit.toMillis(timeout));
            return !worker.isAlive();
        }

        @Override
        public <T> Future<T> submit(Callable<T> task) {
            throw new UnsupportedOperationException("submit 不支持：通道只做 execute");
        }

        @Override
        public <T> Future<T> submit(Runnable task, T result) {
            throw new UnsupportedOperationException("submit 不支持：通道只做 execute");
        }

        @Override
        public Future<?> submit(Runnable task) {
            throw new UnsupportedOperationException("submit 不支持：通道只做 execute");
        }

        @Override
        public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) {
            throw new UnsupportedOperationException("invokeAll 不支持：通道只做 execute");
        }

        @Override
        public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks,
                long timeout, TimeUnit unit) {
            throw new UnsupportedOperationException("invokeAll 不支持：通道只做 execute");
        }

        @Override
        public <T> T invokeAny(Collection<? extends Callable<T>> tasks) {
            throw new UnsupportedOperationException("invokeAny 不支持：通道只做 execute");
        }

        @Override
        public <T> T invokeAny(Collection<? extends Callable<T>> tasks,
                long timeout, TimeUnit unit) {
            throw new UnsupportedOperationException("invokeAny 不支持：通道只做 execute");
        }

        @Override
        public void close() {
            releaseHeld();
            shutdownNow();
        }
    }

    // =========================================================
    // 注入的准入门（撤销 = 门关，恢复 = 门开；可指定第 N 次调用阻塞）
    // =========================================================

    /**
     * 注入 provider 的准入门：{@link #revoke()} 后拒绝并计数，{@link #resume()} 后放行。
     *
     * <p>{@link #blockOnCall(int)} 让<b>第 N 次</b> {@code canOpen()} 卡在闸上，用于把
     * 「构造发布前的准入复核」钉成确定性卡位点；卡住期间返回什么由 {@link #denyBlockedCall()}
     * 决定（默认按当时 {@link #allowed} 返回）。
     */
    static final class RecordingGate implements IAmbientAccessGate {
        private final Object lock = new Object();
        private final AtomicInteger calls = new AtomicInteger(0);
        private boolean allowed = true;
        private int denied;
        private int blockAtCall = -1;
        private boolean blockedCallDenies;
        private CountDownLatch blockedEntered = new CountDownLatch(0);
        private CountDownLatch blockRelease = new CountDownLatch(0);

        @Override
        public boolean canOpen() {
            final boolean blocking;
            final CountDownLatch barrier;
            synchronized (lock) {
                final int n = calls.incrementAndGet();
                blocking = n == blockAtCall;
                barrier = blocking ? blockRelease : null;
            }
            if (barrier != null) {
                blockedEntered.countDown();
                awaitBarrier(barrier);
                return denyAfterBlock();
            }
            return allowedNow();
        }

        /** 卡位调用返回后的判定：显式要求拒绝，或按当前门状态。 */
        private boolean denyAfterBlock() {
            final boolean deny;
            synchronized (lock) {
                deny = blockedCallDenies || !allowed;
            }
            if (deny) {
                synchronized (lock) {
                    denied++;
                }
                return false;
            }
            return true;
        }

        private boolean allowedNow() {
            synchronized (lock) {
                if (!allowed) {
                    denied++;
                }
                return allowed;
            }
        }

        /** 让第 {@code ordinal} 次 {@code canOpen()} 卡住；返回「已进入卡位」信号。 */
        CountDownLatch blockOnCall(int ordinal) {
            synchronized (lock) {
                blockAtCall = ordinal;
                blockedEntered = new CountDownLatch(1);
                blockRelease = new CountDownLatch(1);
                return blockedEntered;
            }
        }

        /** 卡位调用放行后返回 false（按撤销处理），并计入拒绝次数。 */
        void denyBlockedCall() {
            synchronized (lock) {
                blockedCallDenies = true;
            }
        }

        /** 放行卡位调用。 */
        void releaseBlockedCall() {
            blockRelease.countDown();
        }

        void revoke() {
            synchronized (lock) {
                allowed = false;
            }
        }

        void resume() {
            synchronized (lock) {
                allowed = true;
            }
        }

        int deniedCalls() {
            synchronized (lock) {
                return denied;
            }
        }

        int totalCalls() {
            return calls.get();
        }

        private static void awaitBarrier(CountDownLatch barrier) {
            try {
                if (!barrier.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    throw new AssertionError("准入门卡位闸未在超时内放行");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("准入门卡位被中断", e);
            }
        }
    }

    // =========================================================
    // 控制器替身与工厂（refresh / release 只计数）
    // =========================================================

    /** 构造期固定返回同一个控制器替身，便于直接核调用次数。 */
    static final class FixedControllerFactory
            implements AmbientSessionProviderImpl.ControllerFactory {
        private final IAmbientLightController controller;

        FixedControllerFactory(IAmbientLightController controller) {
            this.controller = controller;
        }

        @Override
        public IAmbientLightController create(IAmbientLightAdapter adapter,
                IAmbientLightPrefs prefs) {
            return controller;
        }
    }

    /** 计数型控制器替身：排队窗口里被调用一次就是被测守卫失守。 */
    static final class RefreshProbeController implements IAmbientLightController {
        final AtomicInteger refreshCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);

        @Override public AmbientCapabilities capabilities() { return AmbientCapabilities.EMPTY; }
        @Override public AmbientStateSnapshot snapshot() { return AmbientStateSnapshot.empty(); }

        @Override public CommandOutcome requestColor(AmbientZoneId zone, DomainIntValue v, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public CommandOutcome requestBrightness(AmbientZoneId zone, DomainIntValue v,
                long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public CommandOutcome requestZonePower(AmbientZoneId zone, boolean on, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public CommandOutcome requestMasterPower(Boolean on, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public CommandOutcome requestMusicSync(DomainIntValue mode, long d) {
            return CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override
        public CommandOutcome refreshFromVehicle(long deadlineMs) {
            refreshCalls.incrementAndGet();
            return CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public void onConnected() { }
        @Override public void onDisconnected() { }

        @Override
        public void release() {
            releaseCalls.incrementAndGet();
        }

        @Override
        public boolean isReleased() {
            return releaseCalls.get() > 0;
        }
    }
}
