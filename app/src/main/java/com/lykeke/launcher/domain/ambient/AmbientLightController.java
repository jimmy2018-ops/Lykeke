package com.lykeke.launcher.domain.ambient;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 氛围灯控制器（domain 层，纯 Java，零 android import）。
 *
 * <p>职责（ARCHITECTURE.md §2.24.5A）：
 * <ul>
 *   <li>自建并拥有一个单线程写 worker（队列容量 16）与一个 scheduler；
 *       最多 17 个在场请求（排队 + 执行 + 等待读回），超限新请求立即 {@code FAILED}。</li>
 *   <li>所有状态机调用由私有短时状态锁串行保护；<b>锁内不调用 adapter、不同步存储、不等待</b>。</li>
 *   <li>每个请求从提交时以<b>单调时钟</b>计算总 deadline，覆盖排队 + adapter + 偏好保存 + 读回等待。</li>
 *   <li>只有 adapter 同步回执 {@code ACCEPTED} 且偏好保存成功、ticket 仍有效，才对调用方报告
 *       {@code ACCEPTED}；排队不算接受。</li>
 *   <li>{@link #onDisconnected()} / {@link #release()} 直接取得状态锁终结在场 ticket，
 *       <b>不排在写队列后等待</b>。</li>
 *   <li>{@link #refreshFromVehicle(long)} 只读 adapter；本阶段一律记录刷新不可用，
 *       不伪造关联 ticket、不合成 observed。</li>
 * </ul>
 *
 * <p><b>线程模型</b>：状态锁是 {@link ReentrantLock}，但没有任何一条代码路径在持锁期间
 * 阻塞等待：请求完成由每条命令自带的 {@link java.util.concurrent.CountDownLatch} 通知，
 * worker 取队由 {@link #queueSignal} 通知。{@code stateLock} 只覆盖「读/改内存状态」的
 * 几行临界区，不覆盖 adapter 调用、同步存储，也不覆盖等待。
 */
public final class AmbientLightController implements IAmbientLightController {

    /** 队列容量（不含正在执行的那一个）。 */
    static final int QUEUE_CAPACITY = 16;

    /** 在场请求上限（含等待读回的 ticket）：队列 16 + 正在执行 1。 */
    static final int MAX_IN_FLIGHT = QUEUE_CAPACITY + 1;

    /** worker 取队的空闲等待上限（兜底，正常路径由 {@link #queueSignal} 唤醒）。 */
    private static final long WORKER_IDLE_WAIT_NANOS = TimeUnit.MILLISECONDS.toNanos(50L);

    /** 请求等待完成信号时的轮询上限（兜底，正常路径由完成信号立刻唤醒）。 */
    private static final long REQUEST_POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(50L);

    /** 保护全部控制器状态与状态机调用的短时锁。 */
    private final ReentrantLock stateLock = new ReentrantLock();

    /** worker 取队信号（独立于状态锁，不在锁内等待）。 */
    private final Condition queueSignal = stateLock.newCondition();

    private final IAmbientLightAdapter adapter;

    private final IAmbientLightPrefs prefs;

    private final AmbientCommandMachine machine = new AmbientCommandMachine();

    /** 待执行队列（受 stateLock 保护）。 */
    private final Deque<PendingCommand> queue = new ArrayDeque<>();

    /** 在场请求：ticket → 命令上下文（受 stateLock 保护）。 */
    private final Map<CommandTicket, PendingCommand> pending = new HashMap<>();

    /** 已释放（幂等标记，受 stateLock 保护）。 */
    private boolean released = false;

    /** 当前已发布的偏好快照（只在保存成功后更新；不直接读存储）。 */
    private AmbientStateSnapshot.UserPreferences publishedPrefs;

    private final ScheduledThreadPoolExecutor scheduler;

    private final CommandTimeoutScheduler timeoutScheduler;

    private final Thread workerThread;

    /** worker 是否应继续运行（受 stateLock 保护）。 */
    private boolean workerRunning = true;

    // =========================================================
    // 构造
    // =========================================================

    /**
     * @param adapter 车端适配器（不能为 null）
     * @param prefs   偏好实现（不能为 null）
     */
    public AmbientLightController(IAmbientLightAdapter adapter, IAmbientLightPrefs prefs) {
        this.adapter = Objects.requireNonNull(adapter, "adapter must not be null");
        this.prefs = Objects.requireNonNull(prefs, "prefs must not be null");
        try {
            this.publishedPrefs = prefs.snapshot();

            this.scheduler = new ScheduledThreadPoolExecutor(
                    1, daemonFactory("ambient-light-scheduler"));
            // setRemoveOnCancelPolicy 在 Java 7 标准库里存在，但 Android 到 API 21 才引入。
            // domain 层不引 android.os.Build，用反射探测：存在就调，不存在（API 19/20）就跳过。
            // 效果差异：19/20 上取消的任务在下次触发时才被清理，量不大，可接受。
            try {
                java.lang.reflect.Method setRoc = ScheduledThreadPoolExecutor.class
                        .getMethod("setRemoveOnCancelPolicy", boolean.class);
                setRoc.invoke(this.scheduler, Boolean.TRUE);
            } catch (Exception ignored) {
                // API 21 以下无此方法；不设置，不阻断构造
            }
            this.timeoutScheduler = new CommandTimeoutScheduler(this.scheduler);
        } catch (RuntimeException e) {
            // 构造失败：不留已建资源（本分支 scheduler 尚未建成或已 shutdown），统一向上抛。
            throw e;
        }
        try {
            this.workerThread = daemonFactory("ambient-light-worker").newThread(this::drainLoop);
            this.workerThread.start();
        } catch (RuntimeException e) {
            // §2.24.8.1：worker 启动失败 → 关停已建 scheduler 后再抛，交由调用方释放 prefs。
            this.scheduler.shutdownNow();
            throw e;
        }
    }

    private static ThreadFactory daemonFactory(final String name) {
        return new ThreadFactory() {
            private int n = 0;

            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + (n++));
                t.setDaemon(true);
                return t;
            }
        };
    }

    // =========================================================
    // 只读视图
    // =========================================================

    @Override
    public AmbientCapabilities capabilities() {
        return adapter.capabilities();
    }

    @Override
    public AmbientStateSnapshot snapshot() {
        return locked(() -> new AmbientStateSnapshot(
                publishedPrefs,
                machine.observed(),
                machine.inFlightSnapshot(),
                machine.recentEndsSnapshot()));
    }

    @Override
    public boolean isReleased() {
        return locked(() -> released);
    }

    /**
     * 在状态锁内求值的单方法接口（替代 API 24 才提供的 java.util.function.Supplier）。
     * §2.24.8.1：禁止使用 API24 才提供的 java.util.function 类型，改同职责自有单方法接口。
     */
    private interface ValueSupplier<T> {
        T get();
    }

    /** 在状态锁内求值（只覆盖内存状态读写；不调用 adapter / 存储，不等待）。 */
    private <T> T locked(ValueSupplier<T> body) {
        stateLock.lock();
        try {
            return body.get();
        } finally {
            stateLock.unlock();
        }
    }

    /** 在状态锁内执行一段无返回值的内存状态改动。 */
    private void lockedRun(Runnable body) {
        stateLock.lock();
        try {
            body.run();
        } finally {
            stateLock.unlock();
        }
    }

    // =========================================================
    // 请求入口
    // =========================================================

    @Override
    public CommandOutcome requestColor(
            AmbientZoneId zone, DomainIntValue value, long timeoutMsDeadline) {
        return submitRequest(AmbientFeature.COLOR, zone, value, timeoutMsDeadline);
    }

    @Override
    public CommandOutcome requestBrightness(
            AmbientZoneId zone, DomainIntValue value, long timeoutMsDeadline) {
        return submitRequest(AmbientFeature.BRIGHTNESS, zone, value, timeoutMsDeadline);
    }

    @Override
    public CommandOutcome requestZonePower(
            AmbientZoneId zone, boolean on, long timeoutMsDeadline) {
        return submitRequest(AmbientFeature.ZONE_POWER, zone, Boolean.valueOf(on),
                timeoutMsDeadline);
    }

    @Override
    public CommandOutcome requestMasterPower(Boolean on, long timeoutMsDeadline) {
        if (on == null) {
            return CommandOutcome.FAILED;
        }
        return submitRequest(AmbientFeature.MASTER_POWER, null, on, timeoutMsDeadline);
    }

    @Override
    public CommandOutcome requestMusicSync(DomainIntValue mode, long timeoutMsDeadline) {
        return submitRequest(AmbientFeature.MUSIC_SYNC, null, mode, timeoutMsDeadline);
    }

    @Override
    public CommandOutcome refreshFromVehicle(long timeoutMsDeadline) {
        if (isReleased()) {
            return CommandOutcome.DISCONNECTED;
        }
        if (timeoutMsDeadline <= 0L) {
            return CommandOutcome.TIMEOUT;
        }
        // §2.24.5A：本阶段对所有功能只记录刷新不可用（ReadReply 缺 feature / zone / 布尔域解码信息，
        // 不得伪造关联 ticket、合成 VehicleObserved 或更新 observed）。不读偏好，不写任何东西。
        return CommandOutcome.NOT_IMPLEMENTED;
    }

    // =========================================================
    // 会话与释放
    // =========================================================

    @Override
    public void onConnected() {
        boolean proceeded = locked(() -> {
            if (released) {
                return false;
            }
            // 新 session：旧 session 的在场/排队 ticket 一律终结，不重试、不重放
            machine.newSession();
            terminateAllLocked(CommandOutcome.DISCONNECTED);
            return true;
        });
        if (proceeded) {
            prefs.onConnected();
        }
    }

    @Override
    public void onDisconnected() {
        lockedRun(() -> {
            if (!released) {
                terminateAllLocked(CommandOutcome.DISCONNECTED);
            }
        });
    }

    @Override
    public void release() {
        boolean proceeded = locked(() -> {
            if (released) {
                return false;
            }
            released = true;
            terminateAllLocked(CommandOutcome.DISCONNECTED);
            machine.clearAcceptedOnRelease();
            workerRunning = false;
            queueSignal.signalAll();
            return true;
        });
        if (proceeded) {
            prefs.release();
            scheduler.shutdownNow();
        }
    }

    // =========================================================
    // 提交入口
    // =========================================================

    /**
     * 能力 × 值域校验（§2.24.2）：未知/未核实/无证据一律不写。
     * 纯内存判定，不调用 adapter、不持状态锁。
     *
     * @return null 表示可提交；否则为应直接返回的结果
     */
    private CommandOutcome capabilityRejection(
            AmbientCapabilities caps, AmbientFeature feature,
            AmbientZoneId zone, Object value) {
        if (caps == null
                || caps.availability(feature, AmbientOperation.WRITE)
                        != AmbientCapabilities.Availability.AVAILABLE) {
            return CommandOutcome.NO_INTERFACE_EVIDENCE;
        }
        if (zone != null && !caps.zones().contains(zone)) {
            return CommandOutcome.DOMAIN_UNKNOWN;
        }
        if (isIntDomain(feature)) {
            if (!(value instanceof DomainIntValue) || !((DomainIntValue) value).isWritable()) {
                return CommandOutcome.DOMAIN_UNKNOWN;
            }
            if (caps.domainStatus(feature, zone) != AmbientDomainStatus.VERIFIED) {
                return CommandOutcome.DOMAIN_UNKNOWN;
            }
        }
        return null;
    }

    private static boolean isIntDomain(AmbientFeature feature) {
        return feature == AmbientFeature.COLOR
                || feature == AmbientFeature.BRIGHTNESS
                || feature == AmbientFeature.MUSIC_SYNC;
    }

    /**
     * 提交一条请求：校验 → 登记 ticket → 入队 → 等待完成信号（bounded by deadline）。
     */
    private CommandOutcome submitRequest(
            final AmbientFeature feature, final AmbientZoneId zone,
            final Object value, final long timeoutMsDeadline) {
        if (!isSubmittable(feature, zone, value, timeoutMsDeadline)) {
            return invalidOutcome(feature, value, timeoutMsDeadline);
        }
        final AmbientCapabilities caps = adapter.capabilities();
        CommandOutcome rejected = capabilityRejection(caps, feature, zone, value);
        if (rejected != null) {
            return rejected;
        }
        final long deadlineNanos = monotonicNow() + TimeUnit.MILLISECONDS.toNanos(timeoutMsDeadline);

        final PendingCommand cmd;
        stateLock.lock();
        try {
            if (released) {
                return CommandOutcome.DISCONNECTED;
            }
            if (monotonicNow() >= deadlineNanos) {
                return CommandOutcome.TIMEOUT;
            }
            if (pending.size() >= MAX_IN_FLIGHT || queue.size() >= QUEUE_CAPACITY) {
                return CommandOutcome.FAILED;
            }
            CommandTicket ticket = machine.issue(feature, zone);
            cmd = new PendingCommand(ticket, feature, zone, value, deadlineNanos);
            pending.put(ticket, cmd);
            queue.addLast(cmd);
            scheduleTimeoutLocked(cmd);
            queueSignal.signal();
        } finally {
            stateLock.unlock();
        }
        return awaitCompletion(cmd);
    }

    /**
     * 过滤明显非法/未知的请求（不占用 ticket 与队列）。
     */
    private boolean isSubmittable(
            AmbientFeature feature, AmbientZoneId zone, Object value, long timeoutMsDeadline) {
        if (feature == null || value == null || timeoutMsDeadline <= 0L) {
            return false;
        }
        if (feature == AmbientFeature.COLOR || feature == AmbientFeature.BRIGHTNESS
                || feature == AmbientFeature.ZONE_POWER) {
            if (zone == null) {
                return false;
            }
        }
        if (isIntDomain(feature)) {
            return value instanceof DomainIntValue && ((DomainIntValue) value).isWritable();
        }
        return true;
    }

    /** 非法 / 域未知请求的结果（不占用执行资源）。 */
    private CommandOutcome invalidOutcome(
            AmbientFeature feature, Object value, long timeoutMsDeadline) {
        if (timeoutMsDeadline <= 0L) {
            return CommandOutcome.TIMEOUT;
        }
        if (isIntDomain(feature) && value instanceof DomainIntValue
                && !((DomainIntValue) value).isWritable()) {
            return CommandOutcome.DOMAIN_UNKNOWN;
        }
        return CommandOutcome.FAILED;
    }

    // =========================================================
    // 等待完成信号（不在状态锁内等待）
    // =========================================================

    /**
     * 调用方等待自己的结果：等的是命令自带的完成信号，不是在状态锁上等。
     *
     * <p>状态锁只用于「看一眼结果 / 到期终结」那几行；等待本身发生在锁外，
     * 因此持锁期间不存在阻塞等待，其它线程（adapter 回执、disconnect、release、deadline）
     * 不会被调用方的等待挡住。
     */
    private CommandOutcome awaitCompletion(PendingCommand cmd) {
        while (true) {
            CommandOutcome done = cmd.result;
            if (done != null) {
                return done;
            }
            long remainNanos = cmd.deadlineNanos - monotonicNow();
            if (remainNanos <= 0L) {
                return expireIfUnfinished(cmd);
            }
            try {
                if (cmd.completion.await(
                        Math.min(remainNanos, REQUEST_POLL_NANOS), TimeUnit.NANOSECONDS)) {
                    CommandOutcome signalled = cmd.result;
                    if (signalled != null) {
                        return signalled;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                expireIfUnfinished(cmd);
                CommandOutcome after = cmd.result;
                return after != null ? after : CommandOutcome.FAILED;
            }
        }
    }

    /** 到期终结一条未完成的命令（含已在执行、正在等读回的那种）。 */
    private CommandOutcome expireIfUnfinished(PendingCommand cmd) {
        return locked(() -> {
            expireLocked(cmd);
            return cmd.result != null ? cmd.result : CommandOutcome.TIMEOUT;
        });
    }

    // =========================================================
    // 到期终结（唯一入口：deadline 定时、调用方等待到期、worker 授权前检查）
    // =========================================================

    /**
     * 按 deadline 终结一条在场命令。
     *
     * <p>ACCEPTED 之后命令会一直留在场等待关联读回，{@code cmd.result} 里存的正是那个
     * {@code ACCEPTED}（调用方已经拿到它）。因此这里<b>不能</b>「result 非 null 就 return」：
     * 那会让已 ACCEPTED 的在场 ticket 永远不按 deadline 释放，槽位累积到 17 个后新请求
     * 一律 {@code FAILED}。已经终结过的命令（不在 {@link #pending} 里）才是无需再处理的那种。
     *
     * <p>锁内只改内存状态与取消任务句柄（{@code Future.cancel} 不等待任务跑完）。
     */
    private void expireLocked(PendingCommand cmd) {
        if (!pending.containsKey(cmd.ticket)) {
            return;
        }
        pending.remove(cmd.ticket);
        queue.remove(cmd);
        machine.onTimeout(cmd.ticket);
        if (cmd.result == null) {
            cmd.result = CommandOutcome.TIMEOUT;
        }
        cancelTimeout(cmd);
        queueSignal.signalAll();
        cmd.completion.countDown();
    }

    // =========================================================
    // worker
    // =========================================================

    private void drainLoop() {
        while (true) {
            final PendingCommand cmd;
            stateLock.lock();
            try {
                while (queue.isEmpty() && workerRunning) {
                    if (!awaitQueueSignalLocked()) {
                        return;
                    }
                }
                if (!workerRunning) {
                    return;
                }
                cmd = queue.pollFirst();
            } finally {
                stateLock.unlock();
            }
            if (cmd != null) {
                executeAuthorized(cmd);
            }
        }
    }

    /**
     * 等取队信号（当队列为空时在 {@link #queueSignal} 上等，属独立队列机制；
     * 状态锁临时释放后重新取得，不在锁上阻塞等他人让出）。
     */
    private boolean awaitQueueSignalLocked() {
        try {
            queueSignal.awaitNanos(WORKER_IDLE_WAIT_NANOS);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * 授权点（锁内只校验状态）→ 锁外执行。
     *
     * <p>授权点检查：命令仍在场、未过期、未 release。通过后记 {@code granted} 即写调用授权；
     * 过期请求不调用 adapter。
     */
    private void executeAuthorized(PendingCommand cmd) {
        boolean authorized = false;
        stateLock.lock();
        try {
            if (pending.containsKey(cmd.ticket) && !released) {
                if (monotonicNow() >= cmd.deadlineNanos) {
                    expireLocked(cmd);
                } else {
                    cmd.granted = true;
                    authorized = true;
                }
            }
        } finally {
            stateLock.unlock();
        }
        if (authorized) {
            executeCommand(cmd);
        }
    }

    /**
     * 执行一条已授权的请求：adapter 同步调用 → （ACCEPTED 时）登记保存 reservation →
     * 锁外原子保存 → 发布快照 / 返回结果。adapter 与存储都在状态锁外调用。
     */
    private void executeCommand(PendingCommand cmd) {
        final WriteReply reply;
        try {
            reply = callAdapter(cmd);
        } catch (RuntimeException e) {
            finishLocked(cmd, CommandOutcome.FAILED, true);
            return;
        }
        if (reply == null) {
            finishLocked(cmd, CommandOutcome.FAILED, true);
            return;
        }
        if (reply.outcome != CommandOutcome.ACCEPTED) {
            finishLocked(cmd, reply.outcome, true);
            return;
        }
        boolean reserved;
        stateLock.lock();
        try {
            if (!pending.containsKey(cmd.ticket) || released) {
                return; // 生命周期事件 / deadline 先于 reservation：丢弃回执，不保存偏好
            }
            machine.onAccepted(cmd.ticket);
            reserved = prefs.reservation();
        } finally {
            stateLock.unlock();
        }
        if (!reserved) {
            finishSaveFailed(cmd);
            return;
        }
        boolean saved;
        try {
            saved = prefs.save(cmd.feature, cmd.zone, cmd.value);
        } catch (RuntimeException e) {
            saved = false;
        }
        publishSaveResult(cmd, saved);
    }

    /**
     * 保存完成后的收尾：ticket 仍有效且保存成功 → 发布快照并返回 ACCEPTED；
     * 生命周期事件 / deadline 先终结 ticket → 不发布快照、不返回 ACCEPTED。
     *
     * <p>两种情况都不把 {@code cmd.result} 改回 ACCEPTED：已终结的命令以先到的终态为准。
     * ticket 保持在场等待关联读回，由 {@link #expireLocked} 按 deadline 释放槽位。
     */
    private void publishSaveResult(PendingCommand cmd, boolean saved) {
        lockedRun(() -> {
            if (!saved) {
                // 存储失败：明确 FAILED，但保留「adapter 已接受」的事实，不声称车端回滚
                machine.onSaveFailed(cmd.ticket);
                dropLocked(cmd, CommandOutcome.FAILED);
                return;
            }
            if (!pending.containsKey(cmd.ticket) || released) {
                // 保存期间生命周期事件 / deadline 先到：不发布快照、不返回 ACCEPTED
                return;
            }
            publishedPrefs = prefs.snapshot();
            cmd.result = CommandOutcome.ACCEPTED;
            cmd.completion.countDown();
        });
    }

    private WriteReply callAdapter(PendingCommand cmd) {
        switch (cmd.feature) {
            case COLOR:
                return adapter.writeColor(cmd.ticket, cmd.zone, (DomainIntValue) cmd.value);
            case BRIGHTNESS:
                return adapter.writeBrightness(cmd.ticket, cmd.zone, (DomainIntValue) cmd.value);
            case ZONE_POWER:
                return adapter.writeZonePower(cmd.ticket, cmd.zone, Boolean.TRUE.equals(cmd.value));
            case MASTER_POWER:
                return adapter.writeMasterPower(cmd.ticket, Boolean.TRUE.equals(cmd.value));
            case MUSIC_SYNC:
                return adapter.writeMusicSync(cmd.ticket, (DomainIntValue) cmd.value);
            default:
                return WriteReply.of(CommandOutcome.FAILED, cmd.ticket);
        }
    }

    /**
     * 偏好保存授权失败：ticket 以 FAILED 终局，同时保留
     * 「adapter 已同步接受」的事实（§2.24.5A）。保存本身失败走 {@link #publishSaveResult}。
     */
    private void finishSaveFailed(PendingCommand cmd) {
        lockedRun(() -> {
            machine.onSaveFailed(cmd.ticket);
            dropLocked(cmd, CommandOutcome.FAILED);
        });
    }

    /** 以给定 outcome 终结一条命令（失败 / 拒绝路径）。 */
    private void finishLocked(PendingCommand cmd, CommandOutcome outcome, boolean failMachine) {
        lockedRun(() -> {
            if (failMachine) {
                machine.onFailed(cmd.ticket, outcome);
            }
            dropLocked(cmd, outcome);
        });
    }

    /**
     * 把一条命令移出在场集合并通知调用方（受 stateLock 保护，锁内只改内存与取消任务句柄）。
     * 已先到的终态不被后来的 outcome 覆盖。
     */
    private void dropLocked(PendingCommand cmd, CommandOutcome outcome) {
        pending.remove(cmd.ticket);
        if (cmd.result == null) {
            cmd.result = outcome;
        }
        cancelTimeout(cmd);
        queueSignal.signalAll();
        cmd.completion.countDown();
    }

    // =========================================================
    // 超时调度
    // =========================================================

    private void scheduleTimeoutLocked(final PendingCommand cmd) {
        ScheduledFuture<?> future = timeoutScheduler.schedule(
                new Runnable() {
                    @Override
                    public void run() {
                        onDeadline(cmd);
                    }
                },
                cmd.deadlineNanos,
                monotonicNow());
        cmd.timeoutHandle = future;
    }

    private void onDeadline(PendingCommand cmd) {
        lockedRun(new Runnable() {
            @Override
            public void run() {
                expireLocked(cmd);
            }
        });
    }

    // =========================================================
    // 生命周期终结
    // =========================================================

    /** 以同一 outcome 终结全部在场 / 排队请求（disconnect / release 共用）。 */
    private void terminateAllLocked(CommandOutcome outcome) {
        machine.onDisconnected();
        for (PendingCommand cmd : new ArrayList<>(pending.values())) {
            queue.remove(cmd);
            if (cmd.result == null) {
                cmd.result = outcome;
            }
            cancelTimeout(cmd);
            cmd.completion.countDown();
        }
        pending.clear();
        queueSignal.signalAll();
    }

    private void cancelTimeout(PendingCommand cmd) {
        timeoutScheduler.cancel(cmd.timeoutHandle);
        cmd.timeoutHandle = null;
    }

    // =========================================================
    // 时钟
    // =========================================================

    private static long monotonicNow() {
        return System.nanoTime();
    }
}
