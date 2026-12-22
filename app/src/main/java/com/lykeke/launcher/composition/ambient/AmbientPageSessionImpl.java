package com.lykeke.launcher.composition.ambient;

import com.lykeke.launcher.domain.ambient.AmbientPageListener;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.IAmbientLightController;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * 氛围灯页面会话实现（composition 层，纯 Java）。
 *
 * <p>ARCHITECTURE.md §2.24.8 / §2.24.8.1：
 * <ul>
 *   <li><b>短锁只做内存读写</b>：{@link #close()}、{@link #deliver} 的投递槽判定、
 *       {@link #consume} 的取 listener 共用同一把 {@link #lock}；锁内不执行 listener、
 *       不调用 controller、不做 IO，避免持锁执行外部慢动作造成死锁。</li>
 *   <li><b>关闭后不再进入消费点</b>：{@link #close()} 在锁内清空 listener 与 delivery 并置
 *       closed；close 返回之后才进入 {@link #consume} 的 runnable 取不到 listener，静默返回。
 *       本类只保证这一点：UI 的 open / close / 结果消费统一在主线程串行，
 *       <b>跨线程已在途的 listener 回调不承诺等待</b>（close 不阻塞、不 join）。</li>
 *   <li><b>consume 的锁外窗口</b>：{@link #consume} 在短锁内取到 listener 后在锁外回调它；
 *       此窗口内并发 {@link #close()} 不会阻塞也不会等这个回调（不持锁调外部 callback），
 *       已在途的一次回调仍可能跑到（回到窗口结束）。
 *       因此契约是「不承诺 close 后无迟到回调」，仅承诺「close 之后才进入 consume 的调用
 *       不再进入消费点（取不到 listener）」，不靠把 close 做成阻塞或持锁调外部来拥塞。</li>
 *   <li><b>失效由 closed 与投递槽 token 承担</b>：{@link #generation} 是 provider 分配的
 *       不可变会话序号（会话契约值，close 不改写）；「本次投递是否仍有效」不靠 generation
 *       自增，而由 closed 与槽内 token 共同判定：close 后无效；token 已换（被终结结果顶掉
 *       或已消费完）的旧 runnable 同样无效；generation 不符（旧会话结果串来）也丢弃。</li>
 *   <li><b>有界投递</b>：{@link #deliver} 先占投递槽（0→1）再投递一个 runnable；
 *       槽满、已关闭或 generation 不符都丢弃本次结果。</li>
 *   <li><b>投递被拒绝</b>：delivery 抛 {@link RejectedExecutionException} 时释放投递槽、
 *       关闭本会话并通知 owner 走清理，<b>不重试、不重投</b>。</li>
 *   <li><b>准入撤销</b>：provider 在刷新授权前复核准入门，拒绝时自己原子标记会话
 *       revoked 并安排唯一 release，<b>不依赖本类 close、不依赖 listener 关闭</b>；
 *       DENIED 照常经投递槽报告消费者。revoked 是会话上的永久状态，与 closed 分开：
 *       closed 只由用户主动 close（或 delivery 拒绝）置位，此后静默；
 *       revoked 后不接收新刷新、不运行排队刷新、不投递任何普通结果（READY / REFRESHED / FAILED），
 *       仅允许一条终结 DENIED。资源终结时投递槽可能已有普通结果：DENIED 作为终结信号
 *       抢占该槽，普通结果让位丢弃，保证终结结果不被静默吞掉且投递数仍有界。</li>
 *   <li><b>刷新合并</b>：{@link #markRefreshPending()} 只有从「无」到「有」成功置位才提交任务；
 *       任务结束或会话关闭时归还刷新槽，保证之后仍可再刷新。</li>
 * </ul>
 */
final class AmbientPageSessionImpl implements IAmbientPageSession {

    /** 会话唯一序号（provider 分配，不可变；close 不改写）。 */
    private final long generation;

    /** 受 {@link #lock} 保护：用户/页面是否已关闭（close 幂等）。 */
    private boolean closed;

    /**
     * 受 {@link #lock} 保护：准入撤销已在本会话生效（永久，不随 close 或清槽复位）。
     * 与 {@link #closed} 分离：revoked 后仍有终结 DENIED 可投递，closed 后一切静默。
     */
    private volatile boolean revoked;

    /** 受 {@link #lock} 保护：回调投递器（close 时清空）。 */
    private Executor delivery;

    /** 受 {@link #lock} 保护：结果回调（close 时清空）。 */
    private AmbientPageListener listener;

    /** 受 {@link #lock} 保护：投递槽当前 token（null = 槽空）；每次投递换新 token。 */
    private Object queuedToken;

    /** 受 {@link #lock} 保护：与 {@link #queuedToken} 配对的结果数据。 */
    private AmbientPageResult queuedResult;

    /** 受 {@link #lock} 保护：槽内结果是否为终结结果（资源终结的准入撤销）。 */
    private boolean queuedTerminal;

    /** 受 {@link #lock} 保护：已投递的终结 DENIED 条数（每会话至多一条，重复撤销不再投）。 */
    private int terminalDeniedDelivered;

    /** 受 {@link #lock} 保护：刷新槽是否已交给刷新通道（任务未结束前为 true）。 */
    private boolean refreshPending;

    /** 投放/消费的短锁：只做内存读写与引用搬迁，不执行外部动作。 */
    private final Object lock = new Object();

    /** 构造完成后由 provider 写入；release 责任只归槽位的所有者。 */
    private volatile IAmbientLightController controller;

    /** 当前这次消费是否已走完（条件变量，与 {@link #lock} 同一监视器）。 */
    private boolean consumeIdle = true;

    private final AmbientSessionProviderImpl owner;

    AmbientPageSessionImpl(long generation, Executor delivery, AmbientPageListener listener,
            AmbientSessionProviderImpl owner) {
        this.generation = generation;
        this.delivery = delivery;
        this.listener = listener;
        this.owner = owner;
    }

    // =========================================================
    // IAmbientPageSession
    // =========================================================

    @Override
    public long generation() {
        return generation;
    }

    @Override
    public boolean isClosed() {
        synchronized (lock) {
            return closed;
        }
    }

    @Override
    public void refresh() {
        // 先占刷新槽（锁内判定 closed/已占用），再锁外提交刷新任务。
        if (!markRefreshPending()) {
            return;
        }
        owner.scheduleRefresh(this);
    }

    @Override
    public void close() {
        final boolean firstClose;
        synchronized (lock) {
            firstClose = !closed;
            if (firstClose) {
                closed = true;
                listener = null;
                delivery = null;
            }
        }
        if (!firstClose) {
            return;
        }
        // 锁外通知 owner：只投递清理，不等待 release 返回，不做外部慢动作。
        owner.onSessionClosed(this);
    }

    // =========================================================
    // 供 provider 调用的包内接口
    // =========================================================

    /**
     * 向 delivery 投递一个普通结果（有界：槽满、已关闭或 generation 不符则丢弃）。
     *
     * <p>槽内若已有终结结果，本结果让位（终结结果不能被普通结果顶掉）。
     */
    void deliver(AmbientPageResult result) {
        if (result == null || result.generation != generation) {
            return;
        }
        deliverInternal(result, false);
    }

    /**
     * 投递资源终结的 DENIED（准入撤销）：抢占投递槽，允许顶掉尚未消费的普通结果。
     *
     * <p>终结结果只投一次：消费者不消费、listener 不关闭时它同样不会被重投；
     * 槽位随本次 runnable 走完释放，投递数仍以 1 为界。重复撤销不再投第二条。
     * 用户已 close（closed）时静默。
     */
    void deliverTerminalDenied(long resultGeneration) {
        if (resultGeneration != generation) {
            return;
        }
        deliverInternal(AmbientPageResult.denied(generation), true);
    }

    /**
     * 标记本会话已被准入撤销并唤醒等待者（由 provider 在槽锁内调用，永久状态）。
     *
     * @return true 表示本次是第一次撤销（重复撤销返回 false，不再安排 release 或 DENIED）
     */
    boolean markRevoked() {
        final boolean first;
        synchronized (lock) {
            first = !revoked;
            revoked = true;
            lock.notifyAll();
        }
        return first;
    }

    /** 本会话是否已被准入撤销（永久状态，close 不复位）。 */
    boolean isRevoked() {
        return revoked;
    }

    /** 撤销时锁外登记：终结 DENIED 已进入投递（与 deliverInternal 的登记同口径，只记一次）。 */
    void markTerminalDeniedQueued() {
        synchronized (lock) {
            terminalDeniedDelivered = 1;
        }
    }

    /** 丢弃槽内尚未消费的普通结果（撤销时调用，consumer 取不到即静默）。 */
    void discardQueuedNormalResult() {
        synchronized (lock) {
            if (queuedToken != null && !queuedTerminal) {
                queuedToken = null;
                queuedResult = null;
                queuedTerminal = false;
            }
        }
    }

    private void deliverInternal(AmbientPageResult result, boolean terminal) {
        final Object token = new Object();
        final Runnable task = new Runnable() {
            @Override
            public void run() {
                consume(result, token);
            }
        };
        final Executor target;
        synchronized (lock) {
            if (closed) {
                return;
            }
            if (terminal) {
                if (terminalDeniedDelivered >= 1) {
                    // 终结 DENIED 只投一次：已投过（含已消费或被顶掉）时不再投第二条。
                    return;
                }
            } else if (revoked) {
                // 撤销后普通结果一律拒绝（READY / REFRESHED / FAILED 均不得投递）。
                return;
            }
            if (queuedToken != null && (queuedTerminal || !terminal)) {
                // 槽满，且要么槽内是终结结果、要么本次不是终结结果 → 丢弃本次。
                return;
            }
            target = delivery;
            if (target == null) {
                return;
            }
            queuedToken = token;
            queuedResult = result;
            queuedTerminal = terminal;
            if (terminal) {
                terminalDeniedDelivered = 1;
            }
        }
        try {
            target.execute(task);
        } catch (RejectedExecutionException e) {
            // 投递被拒绝：释放投递槽（只清本次那个 token），关闭清理，不重试。
            releaseSlotOnRejection(token);
            onDeliveryRejected();
        } catch (RuntimeException e) {
            // 其他非法 delivery 实现同样不得把会话卡在「已占槽」：释放投递槽后向上报错。
            releaseSlotOnRejection(token);
            throw e;
        }
    }

    /** 投递失败时释放投递槽：只清属于本次 token 的占用，不碰别人换上的槽。 */
    private void releaseSlotOnRejection(Object token) {
        synchronized (lock) {
            if (queuedToken == token) {
                queuedToken = null;
                queuedResult = null;
                queuedTerminal = false;
            }
        }
    }

    /**
     * 投递 runnable 的真正消费点：与 close 共用短锁复核 closed 与投递槽 token 并取 listener，
     * 取到后在锁外调用监听器。
     *
     * <p>close 返回之后才进入本方法的调用取不到 listener；槽 token 已被换掉的旧 runnable
     * 同样取不到 listener（结果已失效）。注意：锁外 listener 回调是「已在途」的窗口，
     * 本方法不承诺 close 能等它跑完（close 不阻塞、不持锁调外部）。
     */
    private void consume(AmbientPageResult result, Object token) {
        final boolean stale;
        final AmbientPageListener target;
        synchronized (lock) {
            stale = queuedToken != token;
            if (!stale) {
                // 自己仍是槽主：走完本次消费就释放槽位。
                queuedToken = null;
                queuedResult = null;
                queuedTerminal = false;
            }
            if (closed || stale || result.generation != generation) {
                // 已关闭、已被后来的终结结果顶掉（stale）、generation 不符：不进入回调。
                target = null;
            } else {
                target = listener;
            }
            if (target != null) {
                consumeIdle = false;
            }
            lock.notifyAll();
        }
        try {
            if (target != null) {
                target.onResult(result);
            }
        } finally {
            synchronized (lock) {
                consumeIdle = true;
                lock.notifyAll();
            }
        }
    }

    /** delivery 拒绝投递：本会话自我关闭（幂等），再由 owner 走清理路径。 */
    private void onDeliveryRejected() {
        final boolean firstClose;
        synchronized (lock) {
            firstClose = !closed;
            if (firstClose) {
                closed = true;
                listener = null;
                delivery = null;
                queuedToken = null;
                queuedResult = null;
                queuedTerminal = false;
            }
        }
        if (firstClose) {
            owner.onDeliveryRejected(this);
        }
        // 会话状态变化广播（测试条件变量等待用）。
        owner.signalSlotChanged();
    }

    /**
     * 等「已投递的那次消费已经走完消费点」。只给测试做确定性断言用：
     * 产品路径不等待（close 立即返回，不等 release、不等 callback）。
     */
    void awaitDeliveryIdle(long timeoutMs) throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        synchronized (lock) {
            while (!consumeIdle) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    throw new AssertionError("消费点未在超时内走完");
                }
                lock.wait(Math.max(1L, remaining / 1_000_000L));
            }
        }
    }

    /** 将构造完成的控制器关联到本会话（provider 在构造完成后调用，只写引用）。 */
    void setController(IAmbientLightController c) {
        this.controller = c;
    }

    /** 读取控制器引用（owner 的串行通道用）。 */
    IAmbientLightController getController() {
        return controller;
    }

    // =========================================================
    // 刷新槽（只在 owner 的单线程刷新通道上读写）
    // =========================================================

    /** 调用方占刷新槽：返回 true 表示本次成为唯一待处理刷新。 */
    boolean markRefreshPending() {
        synchronized (lock) {
            if (closed || revoked || refreshPending) {
                return false;
            }
            refreshPending = true;
            return true;
        }
    }

    /** 刷新任务结束（含异常与关闭路径）：释放刷新槽，允许下次刷新再进来。 */
    void clearRefreshPending() {
        synchronized (lock) {
            refreshPending = false;
            lock.notifyAll();
        }
    }

    /**
     * 测试辅助：确定性等「刷新槽已归还」（锁上 wait/notifyAll，不轮询不 sleep）。
     */
    void awaitRefreshIdle(long timeoutMs) throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        synchronized (lock) {
            while (refreshPending) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0L) {
                    throw new AssertionError("刷新槽未在超时内归还");
                }
                lock.wait(Math.max(1L, remaining / 1_000_000L));
            }
        }
    }
}
