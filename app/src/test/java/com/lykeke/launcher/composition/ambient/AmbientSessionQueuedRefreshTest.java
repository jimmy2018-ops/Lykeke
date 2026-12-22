package com.lykeke.launcher.composition.ambient;

import static com.lykeke.launcher.composition.ambient.AmbientSessionQueuedRefreshTestSupport.FixedControllerFactory;
import static com.lykeke.launcher.composition.ambient.AmbientSessionQueuedRefreshTestSupport.QueueingRefreshChannel;
import static com.lykeke.launcher.composition.ambient.AmbientSessionQueuedRefreshTestSupport.RecordingGate;
import static com.lykeke.launcher.composition.ambient.AmbientSessionQueuedRefreshTestSupport.RefreshProbeController;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.INLINE;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.ListenerCollector;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.MemoryAtomicStore;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.TIMEOUT_MS;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.storeProvider;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.ambient.PendingAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;

import org.junit.After;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 *
 * <p>窗口怎么来：{@code IAmbientPageSession.refresh()} 先在会话锁内置刷新位
 * （{@link AmbientPageSessionImpl#markRefreshPending()}，同会话并发刷新被合并），然后
 * {@code owner.scheduleRefresh(this)} 投递到刷新通道。所以「已提交、未运行」只能出现在
 * 投递与开工之间。本用例把刷新通道换成一个<b>单线程、排队语义、可卡位</b>的执行器
 * （{@link QueueingRefreshChannel}）：它像真实单线程池一样按提交顺序逐个执行，
 * 只是开工前先等 {@link QueueingRefreshChannel#hold()} 放行，从而把窗口固定成可断言的卡位点。
 * 刷新任务依旧是生产代码 {@code doRefresh}，没有替身。
 *
 * <p>三条真实路径被覆盖，<b>撤销如何被触发</b>分两类，摘要里不得混为一谈：
 * <ol>
 *   <li><b>授权前拒绝（撤销由排队中的刷新自己触发）</b>：排队窗口里关掉准入门 →
 *       排队刷新开工时入口 {@code isRevoked} 为假、{@code gate.canOpen()} 复核失败 →
 *       {@code revokeAccess} 生效。这里是<b>入口处才发现撤销</b>，不是「运行前已 revoked」；
 *   <li><b>关闭</b>：排队中的刷新开工前 close → 入口 {@code isClosed()} 直接返回
 *       （零 controller 刷新、零回调、不碰准入门）；
 *   <li><b>运行前已 revoked（已撤销会话上的排队刷新早退）</b>：撤销在刷新任务开工之前就由
 *       <b>构造发布前的准入复核</b>完成（gate#3 拒绝 → {@code revokeAccess}），排队中的刷新
 *       随后开工时 {@code session.isRevoked()} 已为真、{@code isClosed()} 为假，入口<b>第一行</b>
 *       就返回。此时门已被恢复为放行，所以「缺这条守卫就会去 gate 复核并真的刷新」——
 *       本条用例正是拿这一点把守卫钉死。
 * </ol>
 *
 * <p>卡位与等待只用 latch / 会话条件变量，不用 {@code sleep / yield} / 忙等；异常一律向
 * 测试框架传播（中断转 {@link AssertionError}）；{@link After} 关停通道，不残留线程。
 */
public class AmbientSessionQueuedRefreshTest {

    private AmbientSessionProviderImpl provider;
    private QueueingRefreshChannel refreshChannel;

    @After
    public void tearDown() {
        if (refreshChannel != null) {
            refreshChannel.releaseHeld();
            refreshChannel.shutdownNow();
            refreshChannel = null;
        }
        if (provider != null) {
            provider.close();
            provider = null;
        }
    }

    // =========================================================
    // 1. 排队中的刷新遇到「入口处才发现撤销」：守卫拦下，零 controller 刷新，撤销永久
    // =========================================================

    @Test
    public void queuedRefreshDeniedAtEntry_permanentlyRevoked_noControllerCall()
            throws Exception {
        final RecordingGate gate = new RecordingGate();
        final RefreshProbeController controller = new RefreshProbeController();
        newProvider(gate, controller);
        final ListenerCollector listener = new ListenerCollector();
        final AmbientPageSessionImpl session = openReady(listener);
        final int callbacksBeforeRefresh = listener.count();

        // 刷新提交后卡在「还没运行」：任务已在通道里，controller 一次都还没被调。
        final CountDownLatch refreshEnqueued = refreshChannel.hold();
        session.refresh();
        awaitLatch(refreshEnqueued, "刷新任务应已提交到刷新通道");
        assertEquals("提交但未运行的刷新不得调用 controller", 0, controller.refreshCalls.get());
        assertEquals("提交但未运行的刷新不得回调", callbacksBeforeRefresh, listener.count());
        assertFalse("撤销发生在入口复核，而不是运行前", session.isRevoked());

        // 排队窗口里撤销准入，然后放行：这条刷新开工时门已关，必须被入口守卫拦下。
        gate.revoke();
        refreshChannel.releaseHeld();
        AmbientSessionTestSupport.awaitRefreshIdle(session);
        awaitSlotFreed();
        assertNull("刷新通道任务不得抛异常", refreshChannel.firstFailure());

        assertEquals("撤销后一条 controller 刷新都不许进", 0, controller.refreshCalls.get());
        assertEquals("撤销只安排一次 release", 1, controller.releaseCalls.get());
        assertTrue("会话必须被永久标记 revoked", session.isRevoked());
        assertEquals("撤销路径必须访问准入门恰好一次", 1, gate.deniedCalls());
        assertEquals("回调应为 READY + 唯一 DENIED", callbacksBeforeRefresh + 1, listener.count());
        assertEquals("最后一条回调必须是 DENIED",
                AmbientPageResult.Kind.DENIED, listener.last().kind);
        assertNoNormalAfterDenied(listener);
        final int callbacksAfterRevoke = listener.count();

        // 撤销后门即使恢复放行，刷新也不再提交（markRefreshPending 直接拒绝），零 controller 调用。
        gate.resume();
        session.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(session);
        assertFalse("撤销后的刷新不得再进通道", refreshChannel.hasPending());
        assertEquals("撤销后零新增 controller 刷新", 0, controller.refreshCalls.get());
        assertEquals("撤销后零新增回调", callbacksAfterRevoke, listener.count());

        // close 释放槽位：revoked 不随 close 复位，close 后刷新依然零 controller 调用、零回调。
        session.close();
        assertTrue(session.isClosed());
        assertTrue("revoked 不随 close 复位", session.isRevoked());
        session.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(session);
        assertEquals("close 后零新增 controller 刷新", 0, controller.refreshCalls.get());
        assertEquals("close 后零新增回调", callbacksAfterRevoke, listener.count());
    }

    // =========================================================
    // 2. 排队中的刷新遇到 close：入口守卫静默返回，零 controller 刷新、零回调
    // =========================================================

    @Test
    public void queuedRefreshClosedBeforeRun_silent_noControllerCall() throws Exception {
        final RecordingGate gate = new RecordingGate();
        final RefreshProbeController controller = new RefreshProbeController();
        newProvider(gate, controller);
        final ListenerCollector listener = new ListenerCollector();
        final AmbientPageSessionImpl session = openReady(listener);
        final int callbacksBeforeRefresh = listener.count();

        final CountDownLatch refreshEnqueued = refreshChannel.hold();
        session.refresh();
        awaitLatch(refreshEnqueued, "刷新任务应已提交到刷新通道");
        assertEquals("提交但未运行的刷新不得调用 controller", 0, controller.refreshCalls.get());

        // 排队窗口里关闭，再放行：入口 isClosed 早退，不碰准入门、不回调。
        session.close();
        refreshChannel.releaseHeld();
        AmbientSessionTestSupport.awaitRefreshIdle(session);
        awaitSlotFreed();
        assertNull("刷新通道任务不得抛异常", refreshChannel.firstFailure());

        assertEquals("close 后零 controller 刷新", 0, controller.refreshCalls.get());
        assertEquals("close 后零回调", callbacksBeforeRefresh, listener.count());
        assertEquals("close 路径不访问准入门", 0, gate.deniedCalls());
        assertEquals("close 只安排一次 release", 1, controller.releaseCalls.get());
        assertTrue("close 后会话关闭", session.isClosed());
        assertFalse("close 不等同于撤销", session.isRevoked());

        // 关闭后刷新不再提交（markRefreshPending 拒绝关闭会话），零 controller 调用、零回调。
        session.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(session);
        assertFalse("close 后的刷新不得进通道", refreshChannel.hasPending());
        assertEquals("close 后零新增 controller 刷新", 0, controller.refreshCalls.get());
        assertEquals("close 后零新增回调", callbacksBeforeRefresh, listener.count());
    }

    // =========================================================
    // 3. 运行前已被撤销：排队刷新在 isRevoked 入口早退，即使门已恢复放行也不刷新
    // =========================================================

    /**
     * 撤销在刷新任务开工<b>之前</b>就完成，来自「构造发布前的准入复核」（gate 第 3 次调用）。
     *
     * <p>时序全部由 latch 钉死，没有「先等一会儿看它有没有动」这类负断言：
     * <ol>
     *   <li>open → gate#1 放行 → 占槽；构造 → gate#2 放行；
     *   <li>发布判定 → gate#3 <b>卡在闸上</b>（此时 controller 已写进槽与会话）；
     *   <li>卡位期间 <b>真的</b>提交刷新：{@code markRefreshPending} 成功、任务进通道、
     *       被通道卡位闸挡在开工前 —— 用「已入队」信号与 controller 零调用同时断言；
     *   <li>gate#3 返回 false → 构造发布期 {@code revokeAccess}：markRevoked、唯一 release、
     *       终结 DENIED；
     *   <li>等终结 DENIED / 唯一 release / 清槽全部落定（确定性信号，不是时间）；
     *   <li>把门恢复为放行，再放行排队中的刷新：{@code doRefresh} 第一行
     *       {@code isRevoked()} 早退——controller 零刷新、<b>一次都不再碰准入门</b>、
     *       零新增回调。
     * </ol>
     */
    @Test
    public void queuedRefreshAlreadyRevokedBeforeRun_returnsBeforeGate_noControllerCall()
            throws Exception {
        final RecordingGate gate = new RecordingGate();
        final RefreshProbeController controller = new RefreshProbeController();
        newProvider(gate, controller);
        final ListenerCollector listener = new ListenerCollector();

        // ① 构造发布前的准入复核（第 3 次 gate 调用）卡住，revoked 由它拒绝造成。
        final CountDownLatch thirdCallEntered = gate.blockOnCall(3);
        final CountDownLatch refreshEnqueued = refreshChannel.hold();
        final AmbientPageSessionImpl session = openConstructing(listener, thirdCallEntered);
        final int gateCallsBeforeRefresh = gate.totalCalls();

        // ② 卡位期间真的把刷新提交进通道，且它确实还没开工。
        session.refresh();
        awaitLatch(refreshEnqueued, "刷新任务应已提交到刷新通道");
        assertEquals("提交但未运行的刷新不得调用 controller", 0, controller.refreshCalls.get());
        final int callbacksBeforeRevoke = listener.count();
        assertFalse("此刻撤销尚未成立", session.isRevoked());

        // ③ 让 gate#3 拒绝 → 构造发布期撤销（不等刷新任务，刷新仍卡在通道里）。
        gate.denyBlockedCall();
        gate.releaseBlockedCall();
        listener.awaitKind(AmbientPageResult.Kind.DENIED);
        awaitSlotFreed();
        assertNull("刷新通道任务不得抛异常", refreshChannel.firstFailure());

        // ④ 撤销已终结且清槽完成：revoked 真、closed 假，唯一 release、唯一终结 DENIED。
        assertTrue("会话必须被永久标记 revoked", session.isRevoked());
        assertFalse("撤销不是关闭：closed 必须仍为假", session.isClosed());
        assertEquals("撤销只安排一次 release", 1, controller.releaseCalls.get());
        assertEquals("终结 DENIED 只投一条", callbacksBeforeRevoke + 1, listener.count());
        assertEquals("最后一条回调必须是 DENIED",
                AmbientPageResult.Kind.DENIED, listener.last().kind);
        assertNoNormalAfterDenied(listener);
        assertEquals("排队刷新开工前零 controller 刷新", 0, controller.refreshCalls.get());

        // ⑤ 门恢复放行后再放行排队刷新：缺 isRevoked 守卫就会去 gate 复核并真的刷新。
        gate.resume();
        final int callbacksAfterRevoke = listener.count();
        refreshChannel.releaseHeld();
        AmbientSessionTestSupport.awaitRefreshIdle(session);
        assertNull("刷新通道任务不得抛异常", refreshChannel.firstFailure());

        assertEquals("已撤销会话的排队刷新不得刷新 controller", 0, controller.refreshCalls.get());
        assertEquals("入口早退不得再访问准入门", gateCallsBeforeRefresh, gate.totalCalls());
        assertEquals("入口早退不得新增回调", callbacksAfterRevoke, listener.count());
        assertEquals("撤销后仍只安排一次 release", 1, controller.releaseCalls.get());
        assertEquals("终结 DENIED 仍只有一条", 1, countDenied(listener));
        assertTrue("revoked 永久：放行刷新不复活会话", session.isRevoked());
        assertFalse("撤销仍不是关闭", session.isClosed());

        // ⑥ 再刷新一次同样零 controller 刷新、零回调、零新增 gate 访问（撤销后不再进通道）。
        session.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(session);
        assertFalse("撤销后的刷新不得进通道", refreshChannel.hasPending());
        assertEquals("撤销后零新增 controller 刷新", 0, controller.refreshCalls.get());
        assertEquals("撤销后零新增回调", callbacksAfterRevoke, listener.count());
        assertEquals("撤销后零新增 gate 访问", gateCallsBeforeRefresh, gate.totalCalls());
    }

    // =========================================================
    // 辅助：装配、等待与断言
    // =========================================================

    /** 装配 provider：刷新通道用可卡位的单线程序列（构造 / 清理通道各自独立单线程）。 */
    private void newProvider(RecordingGate gate, RefreshProbeController controller) {
        refreshChannel = new QueueingRefreshChannel();
        provider = new AmbientSessionProviderImpl(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                gate, Executors.newSingleThreadExecutor(daemonFactory()), refreshChannel,
                Executors.newSingleThreadExecutor(daemonFactory()),
                new FixedControllerFactory(controller));
    }

    /** 打开会话并等到 READY（构造期准入放行）。 */
    private AmbientPageSessionImpl openReady(ListenerCollector listener) throws Exception {
        final IAmbientPageSession opened = provider.open(INLINE, listener);
        assertTrue("会话实现应为 AmbientPageSessionImpl", opened instanceof AmbientPageSessionImpl);
        listener.awaitKind(AmbientPageResult.Kind.READY);
        return (AmbientPageSessionImpl) opened;
    }

    /**
     * 打开会话并等到<b>构造发布判定已卡在准入门第 3 次调用上</b>（此时 controller 已发布）。
     *
     * <p>open 本身不阻塞（构造在后台通道上），所以 open 直接调用即可；等的是注入的
     * 「已进入卡位」latch，不是时间。
     */
    private AmbientPageSessionImpl openConstructing(ListenerCollector listener,
            CountDownLatch thirdCallEntered) throws Exception {
        final IAmbientPageSession opened = provider.open(INLINE, listener);
        assertTrue("会话实现应为 AmbientPageSessionImpl", opened instanceof AmbientPageSessionImpl);
        awaitLatch(thirdCallEntered, "构造发布前的准入门第 3 次调用应已进入卡位");
        final AmbientPageSessionImpl session = (AmbientPageSessionImpl) opened;
        final AtomicReference<Object> published = new AtomicReference<Object>(session.getController());
        assertNotEquals("卡位时 controller 必须已发布到会话", null, published.get());
        assertEquals("卡位时不得有回调（READY 尚未到）", 0, listener.count());
        return session;
    }

    /** 确定性等「release 已跑完、槽位已清」（provider 的清槽 latch 信号，不轮询不 sleep）。 */
    private void awaitSlotFreed() throws Exception {
        final CountDownLatch freed = provider.slotFreedSignal();
        assertTrue("release 后槽位应被清空",
                provider.awaitSlotFreed(freed, TIMEOUT_MS));
    }

    private static void awaitLatch(CountDownLatch latch, String message) throws Exception {
        assertTrue(message, latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
    }

    /**
     * DENIED 之后不得再有普通结果：终点前只允许 READY，DENIED 必须恰有一条且是最后一条。
     */
    private static void assertNoNormalAfterDenied(ListenerCollector listener) {
        int denied = 0;
        for (int i = 0, n = listener.count(); i < n; i++) {
            final AmbientPageResult.Kind kind = listener.at(i).kind;
            if (kind == AmbientPageResult.Kind.DENIED) {
                denied++;
                assertEquals("DENIED 必须是最后一条回调", n - 1, i);
                continue;
            }
            assertEquals("DENIED 之前只允许 READY", AmbientPageResult.Kind.READY, kind);
        }
        assertEquals("终结 DENIED 只能有一条", 1, denied);
        assertNotEquals("至少一条回调", 0, listener.count());
    }

    /** 数回调里的 DENIED 条数（终结结果只许一条）。 */
    private static int countDenied(ListenerCollector listener) {
        int denied = 0;
        for (int i = 0, n = listener.count(); i < n; i++) {
            if (listener.at(i).kind == AmbientPageResult.Kind.DENIED) {
                denied++;
            }
        }
        return denied;
    }

    private static ThreadFactory daemonFactory() {
        return new ThreadFactory() {
            private final AtomicInteger seq = new AtomicInteger(0);

            @Override
            public Thread newThread(Runnable r) {
                final Thread t = new Thread(r, "ambient-queued-refresh-" + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };
    }
}
