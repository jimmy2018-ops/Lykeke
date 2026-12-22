package com.lykeke.launcher.composition.ambient;

import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.INLINE;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.ListenerCollector;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.MemoryAtomicStore;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.TIMEOUT_MS;
import static com.lykeke.launcher.composition.ambient.AmbientSessionTestSupport.storeProvider;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.data.ambient.PendingAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.IAmbientLightController;
import com.lykeke.launcher.domain.ambient.IAmbientLightPrefs;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;

import org.junit.After;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 *
 * <p>全部时序由 latch / 条件变量驱动，不用 sleep、yield、忙等；超时只用于断言失败。
 * 覆盖（每条都按「listener 不 close、不消费」跑）：
 * <ul>
 *   <li>构造在途撤销：迟到 controller 自动 release 一次、零 READY、release 成功才清槽，随后可重开；</li>
 *   <li>同上且 release 阻塞：期间 BUSY，放行后可重开，零 READY；</li>
 *   <li>同上且 release 抛异常：保留所有权与失败态，BUSY、不重试、不重开；</li>
 *   <li>撤销后旧会话：denyAll 后第 1 次刷新授权前复核被拒即撤销、零 controller refresh（回调 READY + 唯一终结 DENIED）；
 *       gate 恢复放行后旧会话刷新全被 revoked 守卫拦下、零 controller 调用、零新增回调；</li>
 *   <li>撤销前已放行的在途刷新：撤销前返回并照常送达合法 REFRESHED，随后显式刷新授权前复核被拒触发撤销、终结 DENIED 送达；</li>
 *   <li>用户主动 close：静默（零 DENIED）、不阻塞；</li>
 *   <li>撤销后重开：只构造新实例，旧实例保持惰性。</li>
 * </ul>
 *
 * <p><b>工厂闸门的时序铁律</b>：控制器工厂一进入就先 {@code entered.countDown()}
 * 再等 {@code factoryGate}。反过来写会让主线程等「工厂已进入」时无人唤醒、
 * 工厂又等主线程放行，两边互等到超时——那不是被测代码的问题，是闸门写反。
 */
public class AmbientSessionRevocationLatchTest {

    private AmbientSessionProviderImpl provider;

    @After
    public void tearDown() {
        if (provider != null) {
            provider.close();
            provider = null;
        }
    }

    // =========================================================
    // 1. 构造在途撤销（listener 不关不消费）→ 迟到 release 一次、无 READY、可重开
    // =========================================================

    @Test
    public void revokeDuringConstruction_lateRelease_noReady_reopen() throws Exception {
        final CountDownLatch factoryEntered = new CountDownLatch(1);
        final CountDownLatch factoryGate = new CountDownLatch(1);
        final AtomicInteger factoryCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final FractionGate gate = new FractionGate(2);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                gate, gateFreezeFactory(factoryEntered, factoryGate, factoryCalls, releaseCalls));

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        assertTrue("构造工厂应已进入", factoryEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // 撤销发生在构造在途：listener 既不 close 也不消费。
        // gate 已无余额，刷新授权前的复核被拒 → 撤销永久生效并安排唯一 release。
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        assertTrue("撤销应已作用于会话", ((AmbientPageSessionImpl) s1).isRevoked());
        ListenerCollector busyProbe = new ListenerCollector();
        provider.open(INLINE, busyProbe);
        assertEquals("构造在途撤销期间槽位保留（BUSY）",
                AmbientPageResult.Kind.BUSY, busyProbe.last().kind);

        // 放行构造：迟到 controller 不得投 READY，只安排一次 release。
        factoryGate.countDown();
        assertTrue("迟到 release 成功后应清槽",
                provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));
        assertEquals("迟到 controller 只 release 一次", 1, releaseCalls.get());
        assertFalse("provider 不得替用户关闭会话", s1.isClosed());
        assertOnlyTerminalDenied(l1);

        // 清槽后可重开：新会话独立构造，构造期复核放行一次即得 READY。
        gate.allowAll();
        ListenerCollector l2 = new ListenerCollector();
        IAmbientPageSession s2 = provider.open(INLINE, l2);
        l2.awaitKind(AmbientPageResult.Kind.READY);
        assertEquals("重开走全新构造", 2, factoryCalls.get());
        assertEquals("旧实例 release 仍只有一次", 1, releaseCalls.get());
        s2.close();
    }

    // =========================================================
    // 2. 构造在途撤销 + release 阻塞：期间 BUSY，放行后可重开
    // =========================================================

    @Test
    public void revokeDuringConstruction_releaseBlocked_busyThenReopen() throws Exception {
        final CountDownLatch factoryEntered = new CountDownLatch(1);
        final CountDownLatch factoryGate = new CountDownLatch(1);
        final CountDownLatch releaseEntered = new CountDownLatch(1);
        final CountDownLatch releaseGate = new CountDownLatch(1);
        final CountDownLatch releaseFinished = new CountDownLatch(1);
        final AtomicInteger factoryCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final FractionGate gate = new FractionGate(2);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                gate, blockingReleaseFactory(factoryEntered, factoryGate, factoryCalls,
                        releaseEntered, releaseGate, releaseCalls, releaseFinished));

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        assertTrue("构造工厂应已进入", factoryEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);

        factoryGate.countDown();
        assertTrue("迟到 controller 应进入 release",
                releaseEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        ListenerCollector l2 = new ListenerCollector();
        provider.open(INLINE, l2);
        assertEquals("release 阻塞期间新 open 必 BUSY",
                AmbientPageResult.Kind.BUSY, l2.last().kind);

        releaseGate.countDown();
        assertTrue("release 应已跑完",
                releaseFinished.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("release 成功后槽位应已释放",
                provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));
        assertOnlyTerminalDenied(l1);

        gate.allowAll();
        ListenerCollector l3 = new ListenerCollector();
        IAmbientPageSession s3 = provider.open(INLINE, l3);
        l3.awaitKind(AmbientPageResult.Kind.READY);
        assertEquals("重开走全新构造", 2, factoryCalls.get());
        assertEquals("阻塞路径不重试，release 仍只有一次", 1, releaseCalls.get());
        s3.close();
    }

    // =========================================================
    // 3. 构造在途撤销 + release 抛异常：保留所有权与失败态，不重试不重开
    // =========================================================

    @Test
    public void revokeDuringConstruction_releaseThrows_ownershipKeptBusy() throws Exception {
        final CountDownLatch factoryEntered = new CountDownLatch(1);
        final CountDownLatch factoryGate = new CountDownLatch(1);
        final AtomicInteger factoryCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final FractionGate gate = new FractionGate(2);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                gate, throwingReleaseFactory(factoryEntered, factoryGate, factoryCalls,
                        releaseCalls));

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        assertTrue("构造工厂应已进入", factoryEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);

        factoryGate.countDown();
        provider.awaitSlotReleaseFailed(TIMEOUT_MS);
        assertTrue("release 异常后应保留失败态", provider.isSlotReleaseFailed());
        assertNotNull("release 异常后槽内 controller 保留所有权引用",
                ((AmbientPageSessionImpl) s1).getController());

        ListenerCollector l2 = new ListenerCollector();
        provider.open(INLINE, l2);
        assertEquals("release 异常后槽位仍被占用（BUSY）",
                AmbientPageResult.Kind.BUSY, l2.last().kind);
        assertEquals("不重试：release 只调用一次", 1, releaseCalls.get());
        assertEquals("不重开：构造工厂只调用一次", 1, factoryCalls.get());
        assertOnlyTerminalDenied(l1);
        assertFalse("provider 不得替用户关闭会话", s1.isClosed());
    }

    // =========================================================
    // 4. denyAll 后刷新授权前复核被拒即撤销：零 controller refresh、零新增普通结果
    // =========================================================

    // 方法名 queuedRefreshNotRun 为历史失败对账保留，本轮不更名；
    // 当前实际场景是授权前复核被拒触发撤销、其后刷新被 revoked 守卫拦下，不覆盖排队刷新场景。
    @Test
    public void revokedSessionAfterGateRestored_queuedRefreshNotRun() throws Exception {
        final CountDownLatch refreshEntered = new CountDownLatch(1);
        final CountDownLatch refreshGate = new CountDownLatch(1);
        final AtomicInteger refreshCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final CountDownLatch releaseDone = new CountDownLatch(1);
        // 构造期需要 3 次放行：open 占槽、构造前复核、发布前复核各一次；READY 后 denyAll 收紧到 0。
        final FractionGate gate = new FractionGate(3);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                gate, gatedRefreshFactory(refreshEntered, refreshGate, refreshCalls,
                        releaseCalls, releaseDone));

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        l1.awaitKind(AmbientPageResult.Kind.READY);
        gate.denyAll();
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        FractionGate.State before = gate.state();

        // denyAll 后第 1 次 refresh（上一步）在刷新授权前复核被拒 → 撤销永久生效。
        // 这次第 2 次 refresh 由 revoked 守卫在 markRefreshPending 直接返回，不进刷新通道。
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        assertTrue("撤销应已作用于会话", ((AmbientPageSessionImpl) s1).isRevoked());
        assertTrue("撤销后 release 应跑完",
                releaseDone.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("release 成功后应清槽",
                provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));
        // 终结 DENIED 抢占投递槽（槽内若有未消费普通结果则让位）；本用例回调以「READY + 唯一 DENIED」收尾。
        assertOnlyTerminalDenied(l1);
        assertEquals("撤销后回调数为 READY + 终结 DENIED", 2, l1.count());
        assertEquals("撤销那次刷新被刷新授权前复核拦下，不进 controller", 0, refreshCalls.get());
        assertEquals("撤销只 release 一次", 1, releaseCalls.get());

        // gate 恢复全放行：旧会话再刷新，零 controller 调用、零新增回调（含零新增 REFRESHED）。
        gate.allowAll();
        s1.refresh();
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        assertEquals("撤销后旧会话零 controller refresh", 0, refreshCalls.get());
        assertEquals("撤销后旧会话拒绝一切新刷新，不占复核", before.allowed, gate.state().allowed);
        assertEquals("撤销后旧会话普通结果一律被拒，回调数不变", 2, l1.count());
    }

    // =========================================================
    // 5. 撤销前已放行的在途刷新：撤销前返回并送达合法 REFRESHED，随后显式刷新触发撤销、终结 DENIED 送达
    // =========================================================

    // 方法名 inFlightRefreshReturnsAfterRevocation_resultDiscarded 为历史失败对账保留，本轮不更名；
    // 当前实际场景是在途刷新在撤销前返回并照常送达，随后显式 refresh 的授权前复核被拒触发撤销。
    @Test
    public void inFlightRefreshReturnsAfterRevocation_resultDiscarded() throws Exception {
        final CountDownLatch refreshEntered = new CountDownLatch(1);
        final CountDownLatch refreshGate = new CountDownLatch(1);
        final CountDownLatch releaseDone = new CountDownLatch(1);
        final AtomicInteger refreshCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        // 4 次放行：open / 构造前复核 / 发布前复核 / 第 1 次刷新的授权前复核，之后一律拒绝。
        final FractionGate gate = new FractionGate(4);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                gate, gatedRefreshFactory(refreshEntered, refreshGate, refreshCalls,
                        releaseCalls, releaseDone));

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        l1.awaitKind(AmbientPageResult.Kind.READY);
        s1.refresh();
        assertTrue("刷新应进入 controller",
                refreshEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        // 刷新授权前复核已放行，controller 在途；放行后返回的这次刷新照常送达合法 REFRESHED，
        // 随后显式 refresh 的授权前复核被拒触发撤销（见下）。
        refreshGate.countDown();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        // 已授权同步刷新不可撤回：在途结果照常送达一条 REFRESHED。
        assertEquals("在途刷新返回一条 REFRESHED", 2, l1.count());
        assertEquals(AmbientPageResult.Kind.REFRESHED, l1.at(1).kind);
        assertNoKind(l1, AmbientPageResult.Kind.DENIED);
        assertFalse("此刻会话尚未撤销", ((AmbientPageSessionImpl) s1).isRevoked());

        // 显式刷新触发撤销：授权前复核被拒 → 唯一 release + 终结 DENIED。
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        assertTrue("撤销应已作用于会话", ((AmbientPageSessionImpl) s1).isRevoked());
        assertTrue("撤销后 release 应跑完",
                releaseDone.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        assertTrue("release 成功后应清槽",
                provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));
        assertOnlyTerminalDenied(l1);
        assertEquals("撤销后回调总数为 3", 3, l1.count());

        // 撤销后 gate 恢复放行：旧会话惰性，零新增 refresh、零新增回调。
        gate.allowAll();
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        assertEquals("只一次 controller refresh", 1, refreshCalls.get());
        assertEquals("只 release 一次", 1, releaseCalls.get());
        assertEquals("撤销后零新增回调", 3, l1.count());
    }

    // =========================================================
    // 6. 用户主动 close：静默（零 DENIED）、不阻塞
    // =========================================================

    @Test
    public void userCloseDuringConstructionIsSilent_noDenied_noBlocking() throws Exception {
        final CountDownLatch factoryEntered = new CountDownLatch(1);
        final CountDownLatch factoryGate = new CountDownLatch(1);
        final AtomicInteger factoryCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                new FractionGate(2),
                gateFreezeFactory(factoryEntered, factoryGate, factoryCalls, releaseCalls));

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        assertTrue("构造工厂应已进入", factoryEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));

        long before = System.nanoTime();
        s1.close();
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - before);
        assertTrue("close 不得等待构造或 release（<1000ms）", elapsedMs < 1000L);
        assertTrue(s1.isClosed());

        factoryGate.countDown();
        assertTrue("close 后迟到 controller 应被 release 并清槽",
                provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));
        assertEquals("close 后只 release 一次", 1, releaseCalls.get());
        assertNull("用户 close 后零回调（无 READY、无 DENIED）", l1.last());
    }

    // =========================================================
    // 7. 撤销后重开：只构造新实例，旧实例保持惰性
    // =========================================================

    @Test
    public void reopenAfterRevocation_constructsNewInstance_oldSessionInert() throws Exception {
        final CountDownLatch factoryEntered = new CountDownLatch(1);
        final CountDownLatch factoryGate = new CountDownLatch(1);
        final AtomicInteger factoryCalls = new AtomicInteger(0);
        final AtomicInteger releaseCalls = new AtomicInteger(0);
        final FractionGate gate = new FractionGate(2);
        provider = AmbientSessionProviderImpl.createWithControllerFactory(
                new PendingAmbientLightAdapter(), storeProvider(new MemoryAtomicStore()),
                gate, gateFreezeFactory(factoryEntered, factoryGate, factoryCalls, releaseCalls));

        ListenerCollector l1 = new ListenerCollector();
        IAmbientPageSession s1 = provider.open(INLINE, l1);
        assertTrue("构造工厂应已进入", factoryEntered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        assertTrue("撤销应已作用于会话", ((AmbientPageSessionImpl) s1).isRevoked());
        gate.allowAll();
        factoryGate.countDown();
        assertTrue(provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));
        assertEquals(1, factoryCalls.get());

        ListenerCollector l2 = new ListenerCollector();
        IAmbientPageSession s2 = provider.open(INLINE, l2);
        l2.awaitKind(AmbientPageResult.Kind.READY);
        assertEquals("重开走全新构造", 2, factoryCalls.get());
        assertEquals("旧实例 release 不被重试", 1, releaseCalls.get());

        int beforeCount = l1.count();
        s1.refresh();
        AmbientSessionTestSupport.awaitRefreshIdle(s1);
        assertEquals("旧会话撤销后零普通结果", beforeCount, l1.count());
        s2.close();
        assertTrue(provider.awaitSlotFreed(provider.slotFreedSignal(), TIMEOUT_MS));
    }

    // =========================================================
    // 辅助：闸门与断言
    // =========================================================

    /** 等闸门放行（有界超时，不 sleep、不空转）。 */
    private static void awaitLatch(CountDownLatch latch) throws InterruptedException {
        if (!latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new AssertionError("闸门未在超时内放行");
        }
    }

    /** 断言回调里不出现指定 kind。 */
    private static void assertNoKind(ListenerCollector collector, AmbientPageResult.Kind bad) {
        for (int i = 0, n = collector.count(); i < n; i++) {
            assertTrue("不得出现 " + bad + "；实际第 " + i + " 条=" + collector.at(i).kind,
                    collector.at(i).kind != bad);
        }
    }

    /** 撤销前已放行的 READY / REFRESHED 合法，撤销只追加一条终结 DENIED（末条、唯一）。 */
    private static void assertOnlyTerminalDenied(ListenerCollector collector) {
        int n = collector.count();
        assertTrue("撤销必须送达终结 DENIED", n >= 1);
        assertEquals("终结结果只能有一条", AmbientPageResult.Kind.DENIED,
                collector.at(n - 1).kind);
        int denied = 0;
        for (int i = 0; i < n; i++) {
            AmbientPageResult.Kind kind = collector.at(i).kind;
            assertFalse("撤销前不允许 BUSY / FAILED，实际第 " + i + " 条=" + kind,
                    kind == AmbientPageResult.Kind.BUSY || kind == AmbientPageResult.Kind.FAILED);
            denied += kind == AmbientPageResult.Kind.DENIED ? 1 : 0;
        }
        assertEquals("重复撤销不得投第二条 DENIED", 1, denied);
    }

    // =========================================================
    // 辅助：控制器工厂
    // =========================================================

    /** 构造工厂被闸门卡住、返回 StubController（release 计数）的工厂。 */
    private static AmbientSessionProviderImpl.ControllerFactory gateFreezeFactory(
            final CountDownLatch entered, final CountDownLatch gate,
            final AtomicInteger factoryCalls, final AtomicInteger releaseCalls) {
        return new AmbientSessionProviderImpl.ControllerFactory() {
            @Override
            public IAmbientLightController create(
                    com.lykeke.launcher.domain.ambient.IAmbientLightAdapter adapter,
                    IAmbientLightPrefs prefs) {
                factoryCalls.incrementAndGet();
                entered.countDown();
                try {
                    awaitLatch(gate);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("构造闸门被中断", e);
                }
                return new AmbientSessionTestSupport.StubController(releaseCalls);
            }
        };
    }

    /** 构造工厂被闸门卡住、返回 release 可阻塞的控制器。 */
    private static AmbientSessionProviderImpl.ControllerFactory blockingReleaseFactory(
            final CountDownLatch entered, final CountDownLatch gate,
            final AtomicInteger factoryCalls, final CountDownLatch releaseEntered,
            final CountDownLatch releaseGate, final AtomicInteger releaseCalls,
            final CountDownLatch releaseFinished) {
        return new AmbientSessionProviderImpl.ControllerFactory() {
            @Override
            public IAmbientLightController create(
                    com.lykeke.launcher.domain.ambient.IAmbientLightAdapter adapter,
                    IAmbientLightPrefs prefs) {
                factoryCalls.incrementAndGet();
                entered.countDown();
                try {
                    awaitLatch(gate);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("构造闸门被中断", e);
                }
                return new AmbientSessionTestSupport.BlockingReleaseController(
                        releaseEntered, releaseGate, releaseCalls, false, releaseFinished);
            }
        };
    }

    /** 构造工厂被闸门卡住、返回 release 抛异常的控制器。 */
    private static AmbientSessionProviderImpl.ControllerFactory throwingReleaseFactory(
            final CountDownLatch entered, final CountDownLatch gate,
            final AtomicInteger factoryCalls, final AtomicInteger releaseCalls) {
        return new AmbientSessionProviderImpl.ControllerFactory() {
            @Override
            public IAmbientLightController create(
                    com.lykeke.launcher.domain.ambient.IAmbientLightAdapter adapter,
                    IAmbientLightPrefs prefs) {
                factoryCalls.incrementAndGet();
                entered.countDown();
                try {
                    awaitLatch(gate);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("构造闸门被中断", e);
                }
                return new AmbientSessionTestSupport.BlockingReleaseController(
                        new CountDownLatch(1), new CountDownLatch(0), releaseCalls, true,
                        new CountDownLatch(1));
            }
        };
    }

    /** refresh 可卡住的控制器工厂（第 4、5 条）。 */
    private static AmbientSessionProviderImpl.ControllerFactory gatedRefreshFactory(
            final CountDownLatch entered, final CountDownLatch gate,
            final AtomicInteger refreshCalls, final AtomicInteger releaseCalls,
            final CountDownLatch releaseDone) {
        return new AmbientSessionProviderImpl.ControllerFactory() {
            @Override
            public IAmbientLightController create(
                    com.lykeke.launcher.domain.ambient.IAmbientLightAdapter adapter,
                    IAmbientLightPrefs prefs) {
                return new ProbeController(entered, gate, refreshCalls, releaseCalls,
                        releaseDone);
            }
        };
    }

    // =========================================================
    // 辅助：准入门与控制器替身
    // =========================================================

    /** 可控 gate：allowRemaining 是放行余额（0 即拒绝），allowAll 全放行，放行/拒绝次数可增量核。 */
    static final class FractionGate implements com.lykeke.launcher.domain.ambient.IAmbientAccessGate {

        /** 放行次数快照（增量核对用）。 */
        static final class State {
            final int allowed;

            State(int allowed) {
                this.allowed = allowed;
            }
        }

        private final Object lock = new Object();
        private int allowRemaining;
        private boolean allowAll;
        private int allowed;
        private int denied;

        FractionGate(int allowCount) {
            this.allowRemaining = allowCount;
        }

        @Override
        public boolean canOpen() {
            final boolean r;
            synchronized (lock) {
                if (allowAll) {
                    r = true;
                } else if (allowRemaining > 0) {
                    allowRemaining--;
                    r = true;
                } else {
                    r = false;
                }
                if (r) {
                    allowed++;
                } else {
                    denied++;
                }
            }
            return r;
        }

        State state() {
            synchronized (lock) {
                return new State(allowed);
            }
        }

        /** 全放行（重开、惰性核验阶段用）。 */
        void allowAll() {
            synchronized (lock) {
                allowAll = true;
            }
        }

        /** 撤销准入：余额清零且不再全放行，之后的复核一律拒绝。 */
        void denyAll() {
            synchronized (lock) {
                allowAll = false;
                allowRemaining = 0;
            }
        }
    }

    /** refresh 可被闸门卡住并计数的控制器。 */
    static final class ProbeController implements IAmbientLightController {
        private final CountDownLatch entered;
        private final CountDownLatch gate;
        private final AtomicInteger refreshCalls;
        private final AtomicInteger releaseCalls;
        private final CountDownLatch releaseDone;
        private volatile boolean released;

        ProbeController(CountDownLatch entered, CountDownLatch gate,
                AtomicInteger refreshCalls, AtomicInteger releaseCalls,
                CountDownLatch releaseDone) {
            this.entered = entered;
            this.gate = gate;
            this.refreshCalls = refreshCalls;
            this.releaseCalls = releaseCalls;
            this.releaseDone = releaseDone;
        }

        @Override public com.lykeke.launcher.domain.ambient.AmbientCapabilities capabilities() {
            return com.lykeke.launcher.domain.ambient.AmbientCapabilities.EMPTY;
        }

        @Override public com.lykeke.launcher.domain.ambient.AmbientStateSnapshot snapshot() {
            return com.lykeke.launcher.domain.ambient.AmbientStateSnapshot.empty();
        }

        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestColor(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return com.lykeke.launcher.domain.ambient.CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestBrightness(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone,
                com.lykeke.launcher.domain.ambient.DomainIntValue v, long d) {
            return com.lykeke.launcher.domain.ambient.CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestZonePower(
                com.lykeke.launcher.domain.ambient.AmbientZoneId zone, boolean on, long d) {
            return com.lykeke.launcher.domain.ambient.CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestMasterPower(
                Boolean on, long d) {
            return com.lykeke.launcher.domain.ambient.CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public com.lykeke.launcher.domain.ambient.CommandOutcome requestMusicSync(
                com.lykeke.launcher.domain.ambient.DomainIntValue mode, long d) {
            return com.lykeke.launcher.domain.ambient.CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override
        public com.lykeke.launcher.domain.ambient.CommandOutcome refreshFromVehicle(long d) {
            refreshCalls.incrementAndGet();
            entered.countDown();
            try {
                awaitLatch(gate);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return com.lykeke.launcher.domain.ambient.CommandOutcome.NOT_IMPLEMENTED;
            }
            return com.lykeke.launcher.domain.ambient.CommandOutcome.NOT_IMPLEMENTED;
        }

        @Override public void onConnected() { }

        @Override public void onDisconnected() { }

        @Override
        public void release() {
            releaseCalls.incrementAndGet();
            released = true;
            releaseDone.countDown();
        }

        @Override public boolean isReleased() { return released; }
    }
}
