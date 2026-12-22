package com.lykeke.launcher.composition.ambient;

import com.lykeke.launcher.data.ambient.AmbientLightPrefsImpl;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.ISettingsStoreProvider;
import com.lykeke.launcher.domain.ambient.AmbientPageListener;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;
import com.lykeke.launcher.domain.ambient.IAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.IAmbientLightController;
import com.lykeke.launcher.domain.ambient.IAmbientLightPrefs;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;
import com.lykeke.launcher.domain.ambient.IAmbientSessionProvider;

import java.util.concurrent.Executor;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 氛围灯页面会话提供者实现（composition 层，纯 Java）。
 *
 * <p>ARCHITECTURE.md §2.24.8 / §2.24.8.1 的所有权规则：
 * <ul>
 *   <li><b>有界懒</b>：控制器在第一次 open 时后台构造；会话关闭后经独立 cleanup 通道释放，
 *       不阻塞 open 或主线程。</li>
 *   <li><b>延迟读盘</b>：{@link ISettingsStoreProvider} 只在后台 construct 时调用 get()。</li>
 *   <li><b>单活跃会话</b>：{@link #activeSlot} 是唯一所有权记录，受 {@link #slotLock} 短锁保护。
 *       槽非空时新的 open 一律 BUSY，不排队、不等待。</li>
 *   <li><b>所有权只交给先完成 release 的一方</b>：{@code controller.release()} 成功返回后才清槽。
 *       release 抛异常时槽位保留原会话并进入失败态，之后 open 继续 BUSY —— 不重开新实例、
 *       不重试、不谎报已回收。</li>
 *   <li><b>准入撤销由 provider 独立完成</b>：刷新授权前复核准入门，拒绝时不依赖会话回调、
 *       不依赖 listener 关闭，自己原子标记会话 revoked 并停用刷新，安排唯一一次 release；
 *       槽位在 release 成功返回后才清，失败保留所有权与失败态。随后用终结 DENIED 投递到
 *       投递槽（槽内若有普通结果，普通结果让位），因此 <b>不能立刻 session.close 滤掉这次
 *       DENIED</b>。revoked 是会话永久状态：撤销后不得再开新刷新、不得运行排队刷新、
 *       不得投递任何普通结果；迟到构造的 controller 只安排一次 release 并把槽交还下一个会话。</li>
 *   <li><b>不提前清槽</b>：只有 release 成功返回后才清槽。构造在途（含出厂阻塞或尚未发布）
 *       时 close 只登记关闭，槽位保持占用，直到构造与释放落定；构造在途时撤销不清槽，
 *       由其后的发布路径把迟到 controller 交给 cleanup 通道。</li>
 *   <li><b>清理不进工作通道</b>：cleanup 通道独立于构造与刷新通道，阻塞中的 refresh
 *       不排在 release 前面；close 只投递，不等待 release 返回。</li>
 *   <li><b>Pending 约束</b>：不调用任何 request*；不持 Context / Activity / View。</li>
 * </ul>
 */
public final class AmbientSessionProviderImpl implements IAmbientSessionProvider {

    /** 构造池：单线程，队列 4（活跃会话唯一，实际入队深度不超 1）。 */
    private final ExecutorService constructionPool;

    /**
     * 控制器构造缝（§2.24.8.1「测试应有失败注入缝，不放生产 Fake」）。
     *
     * <p>默认实现就是真实路径（new AmbientLightController(adapter, prefs)）；
     * 只有包内测试用 {@link #createWithControllerFactory} 换成可控实现。
     */
    interface ControllerFactory {
        IAmbientLightController create(IAmbientLightAdapter adapter, IAmbientLightPrefs prefs);
    }

    /** 默认控制器构造器：真实路径。 */
    private static final ControllerFactory DEFAULT_CONTROLLER_FACTORY =
            new ControllerFactory() {
                @Override
                public IAmbientLightController create(IAmbientLightAdapter adapter,
                        IAmbientLightPrefs prefs) {
                    return new com.lykeke.launcher.domain.ambient.AmbientLightController(
                            adapter, prefs);
                }
            };

    /** 刷新通道：单线程，队列 4；与构造通道分开，构造在途不挡刷新。 */
    private final ExecutorService refreshPool;

    /** 独立 cleanup 通道：单线程，队列 16；release 不与阻塞调用同队。 */
    private final ExecutorService cleanupChannel;

    private final IAmbientLightAdapter adapter;
    private final ISettingsStoreProvider storeProvider;
    private final IAmbientAccessGate gate;
    private final ControllerFactory controllerFactory;

    /** 保护槽位与序号的短锁（只做内存读写，不做外部动作、不调用 listener）。 */
    private final Object slotLock = new Object();

    /** 槽位状态变化（清槽 / 进入 release 失败态）的短通知对象：测试确定性等待用。 */
    private final Object slotChanged = new Object();

    /** 下一个会话序号（从 1 开始）。 */
    private long nextGeneration = 1L;

    /** 单活跃会话槽：null 表示无所有者；非 null 时新 open 一律 BUSY。 */
    private AmbientPageSessionImpl activeSlot;

    /** activeSlot 已发布的控制器（构造成功后写入，release 成功后清槽时一起清空）。 */
    private IAmbientLightController slotController;

    /** 是否已为 activeSlot 安排过 release（保证每实例最多安排一次）。 */
    private boolean slotReleaseScheduled;

    /**
     * 当前槽会话已被准入撤销（受 slotLock 保护，只生效一次）。
     * 它只决定「谁来安排 release」：真正的永久撤销状态记在会话自身（markRevoked）。
     */
    private boolean slotRevoked;

    /** release 抛异常后保留的失败态（槽位仍被占用，open 继续 BUSY）。 */
    private boolean slotReleaseFailed;

    /**
     * 槽位被清空的信号：只在 release 成功返回并清槽（或无资源的构造失败清槽）时 countDown。
     * 仅供包内测试做确定性等待（不轮询、不 sleep）；每次重新占槽时换新 latch。
     */
    private CountDownLatch slotFreedSignal = new CountDownLatch(0);

    // =========================================================
    // 构造
    // =========================================================

    AmbientSessionProviderImpl(
            IAmbientLightAdapter adapter,
            ISettingsStoreProvider storeProvider,
            IAmbientAccessGate gate,
            ExecutorService constructionPool,
            ExecutorService refreshPool,
            ExecutorService cleanupChannel) {
        this(adapter, storeProvider, gate, constructionPool, refreshPool, cleanupChannel,
                DEFAULT_CONTROLLER_FACTORY);
    }

    AmbientSessionProviderImpl(
            IAmbientLightAdapter adapter,
            ISettingsStoreProvider storeProvider,
            IAmbientAccessGate gate,
            ExecutorService constructionPool,
            ExecutorService refreshPool,
            ExecutorService cleanupChannel,
            ControllerFactory controllerFactory) {
        this.adapter = adapter;
        this.storeProvider = storeProvider;
        this.gate = gate;
        this.controllerFactory = controllerFactory == null
                ? DEFAULT_CONTROLLER_FACTORY : controllerFactory;
        this.constructionPool = constructionPool;
        this.refreshPool = refreshPool;
        this.cleanupChannel = cleanupChannel;
    }

    /**
     * 用默认有界池构造（测试与生产共用）。
     *
     * @param adapter 适配器（Fake 或 Pending）
     * @param storeProvider 设置存储提供者（延迟获取）
     * @param gate 准入门
     */
    public static AmbientSessionProviderImpl create(
            IAmbientLightAdapter adapter,
            ISettingsStoreProvider storeProvider,
            IAmbientAccessGate gate) {
        return new AmbientSessionProviderImpl(
                adapter, storeProvider, gate,
                buildPool("ambient-construction", 4),
                buildPool("ambient-refresh", 4),
                buildPool("ambient-cleanup", 16));
    }

    /**
     * 包内测试用：换控制器构造器（失败注入缝）。
     *
     * <p>生产路径不使用本入口；池与真实路径一致。
     */
    static AmbientSessionProviderImpl createWithControllerFactory(
            IAmbientLightAdapter adapter,
            ISettingsStoreProvider storeProvider,
            IAmbientAccessGate gate,
            ControllerFactory controllerFactory) {
        return new AmbientSessionProviderImpl(
                adapter, storeProvider, gate,
                buildPool("ambient-construction", 4),
                buildPool("ambient-refresh", 4),
                buildPool("ambient-cleanup", 16),
                controllerFactory);
    }

    // =========================================================
    // IAmbientSessionProvider
    // =========================================================

    @Override
    public IAmbientPageSession open(Executor delivery, AmbientPageListener listener) {
        if (delivery == null) {
            throw new NullPointerException("delivery must not be null");
        }
        if (listener == null) {
            throw new NullPointerException("listener must not be null");
        }

        final AmbientPageSessionImpl session;
        final AmbientPageResult immediate;
        synchronized (slotLock) {
            final long gen = nextGeneration++;
            session = new AmbientPageSessionImpl(gen, delivery, listener, this);
            if (activeSlot != null) {
                // 已有所有者（构造在途、活跃中、或 release 失败保留）：不占槽，BUSY。
                immediate = AmbientPageResult.busy(gen);
            } else if (!gate.canOpen()) {
                // 准入拒绝：不占槽，DENIED。槽满与拒绝在锁下判定，不会同时成立。
                immediate = AmbientPageResult.denied(gen);
            } else {
                // 占用槽位：所有权归本会话，直到 release 成功后清槽。
                activeSlot = session;
                slotController = null;
                slotReleaseScheduled = false;
                slotReleaseFailed = false;
                slotRevoked = false;
                slotFreedSignal = new CountDownLatch(1);
                immediate = null;
            }
        }
        if (immediate != null) {
            session.deliver(immediate);
            return session;
        }

        if (!submitConstruction(session)) {
            // 池已关停（测试 teardown）：无 controller，直接清槽并投递 FAILED。
            clearOwnedSlot(session, null);
            session.deliver(AmbientPageResult.failed(session.generation()));
        }
        return session;
    }

    /** 投递构造任务；池已关停或队列满时返回 false，由调用方清无资源的槽。 */
    private boolean submitConstruction(final AmbientPageSessionImpl session) {
        return submit(constructionPool, new Runnable() {
            @Override
            public void run() {
                construct(session);
            }
        });
    }

    // =========================================================
    // 后台构造（constructionPool 上执行）
    // =========================================================

    /**
     * 在构造池上后台构造控制器。
     *
     * <p>controller 建成前失败：无资源需释放，直接清槽（条件：槽仍归本会话且未在释放中），
     * 投递 DENIED / FAILED 或静默；被撤销的会话普通结果被会话侧拒绝，不再补投。
     * <p>controller 建成后：由 {@link #adoptAndDecidePublish} 在同一把槽锁内原子地落位与
     * 复核迟到状态：迟到的 controller 由本调用方安排唯一一次 release（不投递 READY），
     * 否则投递 READY。
     */
    private void construct(AmbientPageSessionImpl session) {
        final long gen = session.generation();
        if (session.isClosed()) {
            // 构造前已关闭：无 controller，直接清槽。
            clearOwnedSlot(session, null);
            return;
        }
        // §2.24.8.1 准入复核：构造前再看一次准入门。
        if (!gate.canOpen()) {
            clearOwnedSlot(session, null);
            session.deliver(AmbientPageResult.denied(gen));
            return;
        }

        final IAmbientLightController controller = buildController();
        if (controller == null) {
            // 构造失败：控制器未建成、prefs 未被持有，构造器已自行回收 scheduler。
            clearOwnedSlot(session, null);
            session.deliver(AmbientPageResult.failed(gen));
            return;
        }
        // 发布判定：发布到槽与会话、迟到判定在同一把槽锁内完成（只读内存），
        // 构造期间发起的撤销/关闭都在同一把锁上排序，不会漏看。
        final int decision = adoptAndDecidePublish(session, controller);
        if (decision == PUBLISH_RELEASE_BY_CALLER) {
            // 迟到 controller：由本调用方安排唯一一次 release，不投 READY。
            scheduleRelease(session, controller);
            return;
        }
        if (decision == PUBLISH_ALREADY_SCHEDULED) {
            // 同时发生的撤销/关闭已看到并接管本次 controller 并安排 release：只退出。
            return;
        }
        if (session.isClosed() || session.isRevoked()) {
            // 发布判定与投递之间被关闭/撤销：不得投递 READY（那次撤销/关闭已安排 release）。
            return;
        }
        session.deliver(AmbientPageResult.ready(gen,
                controller.capabilities(), controller.snapshot()));
    }

    /** 发布判定结果：本会话不能持有 controller，须由调用方安排唯一 release。 */
    private static final int PUBLISH_RELEASE_BY_CALLER = 0;
    /** 发布判定结果：controller 归本会话、可以投递 READY。 */
    private static final int PUBLISH_READY = 1;
    /** 发布判定结果：同时发生的撤销/关闭已接管 controller 并安排 release，不重复不 READY。 */
    private static final int PUBLISH_ALREADY_SCHEDULED = 2;

    /**
     * 原子发布（短锁内只写内存）：controller 落到槽与会话后，在同一把槽锁内复核迟到状态。
     *
     * <p>构造期间发生的撤销/关闭都在同一把锁上排序：
     * <ul>
     *   <li>撤销/关闭先发生 → 本方法看到 {@code slotRevoked}/{@code isClosed} 并占下唯一
     *       release，返回 {@link #PUBLISH_RELEASE_BY_CALLER}；</li>
     *   <li>撤销/关闭先发生且已把本次构造当作迟到 controller 安排过 release（
     *       {@code slotReleaseScheduled}）→ 槽已接管这次 release，返回
     *       {@link #PUBLISH_ALREADY_SCHEDULED}；</li>
     *   <li>本方法先发生 → 撤销/关闭随后看到槽内 controller 并安排唯一 release，
     *       本方法返回 {@link #PUBLISH_READY}。</li>
     * </ul>
     *
     * <p>槽已不归本会话（被清或已易主）：不碰槽内标记、不写槽，返回
     * {@link #PUBLISH_RELEASE_BY_CALLER} 由调用方释放自己的资源。
     *
     * <p>准入复核在锁外调用：gate 是外部边界，可能慢或阻塞，不得进槽锁。
     */
    private int adoptAndDecidePublish(AmbientPageSessionImpl session,
            IAmbientLightController controller) {
        final boolean owned;
        final boolean late;
        final boolean alreadyScheduled;
        synchronized (slotLock) {
            owned = activeSlot == session;
            if (!owned) {
                return PUBLISH_RELEASE_BY_CALLER;
            }
            slotController = controller;
            session.setController(controller);
            alreadyScheduled = slotReleaseScheduled;
            late = !slotReleaseScheduled && (slotRevoked || session.isClosed());
            if (late) {
                slotReleaseScheduled = true;
            }
        }
        synchronized (slotChanged) {
            slotChanged.notifyAll();
        }
        if (late) {
            return PUBLISH_RELEASE_BY_CALLER;
        }
        if (alreadyScheduled) {
            return PUBLISH_ALREADY_SCHEDULED;
        }
        // 准入复核：锁外调用（gate 可能慢或阻塞，不得在槽锁内调外部代码）。
        if (gate.canOpen()) {
            return PUBLISH_READY;
        }
        // 准入拒绝：按撤销处理——标记会话 revoked、安排唯一 release、投终结 DENIED。
        revokeAccess(session);
        return PUBLISH_ALREADY_SCHEDULED;
    }

    /** 构造会话的 prefs 与 controller；任一步抛 RuntimeException 返回 null（失败路径）。 */
    private IAmbientLightController buildController() {
        try {
            ISettingsStore store = storeProvider.get();
            IAmbientLightPrefs prefs = new AmbientLightPrefsImpl(store);
            return controllerFactory.create(adapter, prefs);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // =========================================================
    // 所有权交接与释放
    // =========================================================

    /**
     * 会话关闭时由 session 调用：已发布的 controller 经 cleanup 通道安排一次 release；
     * 构造在途（尚未发布）时什么都不清，由 construct 完成后自行安排。
     */
    void onSessionClosed(final AmbientPageSessionImpl session) {
        final IAmbientLightController controller;
        final boolean schedule;
        synchronized (slotLock) {
            schedule = activeSlot == session
                    && slotController != null
                    && !slotReleaseScheduled;
            if (schedule) {
                // 只有所有权在本槽、controller 已发布且尚未安排过，才占这次唯一 release。
                slotReleaseScheduled = true;
                controller = slotController;
            } else {
                controller = null;
            }
        }
        if (schedule) {
            scheduleRelease(session, controller);
        }
    }

    /** delivery 拒绝投递：会话已自我关闭（幂等），走与 close 相同的清理路径。 */
    void onDeliveryRejected(final AmbientPageSessionImpl session) {
        onSessionClosed(session);
    }

    /**
     * 准入撤销（刷新授权或构造发布前复核准入门失败）：provider 自己原子标记会话 revoked
     * 并安排唯一一次 release，不经会话 close、不依赖 listener；随后投递终结 DENIED。
     *
     * <p>两件事在同一把槽锁内判定：会话永久标记 revoked（此后拒绝新刷新与一切普通结果）；
     * 槽内已有发布过的 controller 且尚未安排过 release 时，占下本次唯一 release。
     * 重复撤销（槽已撤过或会话已 revoked）直接返回，只生效一次。
     *
     * <p>撤销后<b>不清槽</b>：槽位与所有权留给 release 结果去清（成功返回才清）。
     * 构造在途（槽仍归本会话、controller 尚未发布）时由发布路径判定：迟到的 controller
     * 只安排唯一一次 release，不投递 READY；release 抛异常时槽位与所有权保留、进入失败态，
     * 不重试不重开。
     */
    void revokeAccess(final AmbientPageSessionImpl session) {
        final boolean schedule;
        final IAmbientLightController controller;
        final boolean closed;
        synchronized (slotLock) {
            if (slotRevoked || !session.markRevoked()) {
                return;
            }
            slotRevoked = true;
            schedule = activeSlot == session
                    && slotController != null
                    && !slotReleaseScheduled;
            if (schedule) {
                slotReleaseScheduled = true;
                controller = slotController;
            } else {
                controller = null;
            }
            closed = session.isClosed();
        }
        if (!closed) {
            session.discardQueuedNormalResult();
        }
        if (schedule) {
            scheduleRelease(session, controller);
        }
        if (!closed) {
            // 终结 DENIED 抢占投递槽（槽内普通结果让位），保证不被静默丢弃；
            // 用户已 close 的会话一切静默（撤销照常标记与 release，只是不投回调）。
            session.deliverTerminalDenied(session.generation());
        }
    }

    /** 安排一次 release（不重试）；cleanup 通道已关停时在本线程执行同样的交接。 */
    private void scheduleRelease(final AmbientPageSessionImpl session,
            final IAmbientLightController controller) {
        final Runnable task = new Runnable() {
            @Override
            public void run() {
                releaseThenClearSlot(session, controller);
            }
        };
        if (!submit(cleanupChannel, task)) {
            task.run();
        }
    }

    /**
     * 执行 release：<b>成功返回后</b>才清槽；抛异常时保留槽位与 controller（失败态），
     * 后续 open 继续 BUSY，不重试、不谎报已回收。
     */
    private void releaseThenClearSlot(AmbientPageSessionImpl session,
            IAmbientLightController controller) {
        boolean released;
        try {
            controller.release();
            released = true;
        } catch (RuntimeException e) {
            released = false;
        }
        if (released) {
            clearOwnedSlot(session, controller);
        } else {
            markReleaseFailed(session);
        }
    }

    /** 仅当槽仍归 session 时清槽（release 已成功，或无 controller 的构造失败路径）。 */
    private void clearOwnedSlot(AmbientPageSessionImpl session,
            IAmbientLightController controller) {
        synchronized (slotLock) {
            if (activeSlot != session) {
                return;
            }
            if (controller != null && slotController != controller) {
                return;
            }
            activeSlot = null;
            slotController = null;
            slotReleaseScheduled = false;
            slotReleaseFailed = false;
            slotRevoked = false;
            slotFreedSignal.countDown();
        }
        synchronized (slotChanged) {
            slotChanged.notifyAll();
        }
    }

    /** release 抛异常：保留所有权并置失败态（槽位与 controller 不动）。 */
    private void markReleaseFailed(AmbientPageSessionImpl session) {
        synchronized (slotLock) {
            if (activeSlot == session) {
                slotReleaseFailed = true;
            }
        }
        synchronized (slotChanged) {
            slotChanged.notifyAll();
        }
    }

    /** 会话状态变化（如投递拒绝自我关闭）的广播点：测试条件变量等待用。 */
    void signalSlotChanged() {
        synchronized (slotChanged) {
            slotChanged.notifyAll();
        }
    }

    /** 测试诊断：槽位是否处于 release 失败保留态。 */
    boolean isSlotReleaseFailed() {
        synchronized (slotLock) {
            return slotReleaseFailed;
        }
    }

    /** 测试辅助：确定性等「槽位进入 release 失败保留态」（条件变量，不轮询不 sleep）。 */
    void awaitSlotReleaseFailed(long timeoutMs) throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        synchronized (slotChanged) {
            while (!isSlotReleaseFailed()) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    throw new AssertionError("release 失败态未在超时内置位");
                }
                slotChanged.wait(Math.max(1L, remaining / 1_000_000L));
            }
        }
    }

    /** 测试辅助：确定性等「控制器已发布到给定会话」（条件变量，不轮询不 sleep）。 */
    void awaitControllerPublished(AmbientPageSessionImpl session, long timeoutMs)
            throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        synchronized (slotChanged) {
            while (session.getController() == null) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    throw new AssertionError("控制器未在超时内发布");
                }
                slotChanged.wait(Math.max(1L, remaining / 1_000_000L));
            }
        }
    }

    /** 测试辅助：确定性等「给定会话已关闭」（条件变量，不轮询不 sleep）。 */
    void awaitSessionClosed(IAmbientPageSession session, long timeoutMs)
            throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        synchronized (slotChanged) {
            while (!session.isClosed()) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    throw new AssertionError("会话未在超时内关闭");
                }
                slotChanged.wait(Math.max(1L, remaining / 1_000_000L));
            }
        }
    }

    /**
     * 测试辅助：确定性等「当前占用的槽位已被清空」（不轮询、不 sleep）。
     *
     * @return true 表示在超时内看到清槽
     */
    boolean awaitSlotFreed(final CountDownLatch signal, long timeoutMs)
            throws InterruptedException {
        return signal.await(timeoutMs, TimeUnit.MILLISECONDS);
    }

    /** 取当前槽位释放信号（测试用；重新占槽时会换新 latch）。 */
    CountDownLatch slotFreedSignal() {
        synchronized (slotLock) {
            return slotFreedSignal;
        }
    }

    // =========================================================
    // 刷新（refreshPool 上执行）
    // =========================================================

    void scheduleRefresh(final AmbientPageSessionImpl session) {
        if (!submit(refreshPool, new Runnable() {
            @Override
            public void run() {
                doRefresh(session);
            }
        })) {
            session.clearRefreshPending();
        }
    }

    /**
     * 执行一次刷新：撤过或已关闭的会话不再取 controller、不发 REFRESHED；
     * gate 拒绝时交 {@link #revokeAccess} 由 provider 原子标记撤销、安排唯一 release
     * 并投递终结 DENIED；成功则带页面 generation 投递 REFRESHED；刷新槽在 finally 释放。
     */
    private void doRefresh(AmbientPageSessionImpl session) {
        try {
            if (session.isClosed() || session.isRevoked()) {
                return;
            }
            if (!gate.canOpen()) {
                // 准入撤销：会话撤销 + 唯一 release + 终结 DENIED，都在 provider 内完成。
                revokeAccess(session);
                return;
            }
            IAmbientLightController c = session.getController();
            if (c == null) {
                return;
            }
            CommandOutcome outcome = c.refreshFromVehicle(3000L);
            session.deliver(AmbientPageResult.refreshed(session.generation(),
                    c.capabilities(), c.snapshot(), outcome));
        } finally {
            session.clearRefreshPending();
        }
    }

    // =========================================================
    // 生命周期
    // =========================================================

    /** 关停内部线程池（测试 teardown 用；生产进程退出时 daemon 线程自动结束）。 */
    public void close() {
        constructionPool.shutdownNow();
        refreshPool.shutdownNow();
        cleanupChannel.shutdownNow();
    }

    // =========================================================
    // 工具
    // =========================================================

    /** 向单线程有界池投递；池已关停或队列满时返回 false（不阻塞、不新建线程）。 */
    private static boolean submit(ExecutorService pool, Runnable task) {
        try {
            pool.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    private static ExecutorService buildPool(String name, int queueCapacity) {
        return new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<Runnable>(queueCapacity),
                daemonFactory(name),
                new ThreadPoolExecutor.AbortPolicy());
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
}
