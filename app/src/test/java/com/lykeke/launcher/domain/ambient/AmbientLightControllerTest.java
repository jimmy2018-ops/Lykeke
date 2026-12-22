package com.lykeke.launcher.domain.ambient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.KeyPrefixedStore;
import com.lykeke.launcher.domain.StorageSettingsAdapter;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * AmbientLightController 单元测试（ARCHITECTURE.md §2.24.5A）。
 *
 * <p>覆盖：排队/在场上限 17、队列满、deadline（含排队期到期）、写授权点先后顺序
 * （reservation vs disconnect / release / deadline）、只读刷新、生命周期终结、
 * release 幂等与资源清理。并发场景一律用锁存器（无 sleep 断言）。
 */
public class AmbientLightControllerTest {

    private static final AmbientZoneId ZONE = AmbientZoneId.of("zone1");

    private FakeAmbientLightAdapter adapter;
    private InMemorySharedPreferences prefs;
    private StorageRepository repository;
    private com.lykeke.launcher.data.ambient.AmbientLightPrefsImpl prefsImpl;
    private AmbientLightController controller;

    @Before
    public void setUp() {
        adapter = new FakeAmbientLightAdapter();
        prefs = new InMemorySharedPreferences();
        repository = new StorageRepository(prefs);

        seedRegistry();

        prefsImpl = new com.lykeke.launcher.data.ambient.AmbientLightPrefsImpl(
                new KeyPrefixedStore(new StorageSettingsAdapter(repository), "ambient_"));
        controller = new AmbientLightController(adapter, prefsImpl);

        adapter.setCapabilities(AmbientCapabilities.builder()
                .addZone(ZONE)
                .setAvailability(AmbientFeature.COLOR, AmbientOperation.WRITE,
                        AmbientCapabilities.Availability.AVAILABLE)
                .setAvailability(AmbientFeature.BRIGHTNESS, AmbientOperation.WRITE,
                        AmbientCapabilities.Availability.AVAILABLE)
                .setDomainStatus(AmbientFeature.COLOR, ZONE, AmbientDomainStatus.VERIFIED)
                .build());
        adapter.setNextWriteReply(WriteReply.of(CommandOutcome.ACCEPTED, null));
    }

    @After
    public void tearDown() {
        controller.release();
    }

    private void seedRegistry() {
        prefs.edit().putString("ambient_ambient_registry", "ambient_light").commit();
        prefs.edit().putString("ambient_ambient_schema", "").commit();
        prefs.edit().putLong("ambient_ambient_version", 0L).commit();
    }

    private CommandOutcome requestColor() {
        return controller.requestColor(ZONE, DomainIntValue.ofVerified(0xFF0000), 5000L);
    }

    // ---- 在场上限与队列满 ----

    @Test
    public void inFlightCapIs17And18thFailsFast() {
        // adapter 立刻 ACCEPTED：每个请求的 ticket 留在场等待读回，累计到 17 个
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        List<Thread> callers = new ArrayList<>();
        AtomicInteger accepted = new AtomicInteger(0);
        AtomicInteger failed = new AtomicInteger(0);

        // 第 1 个请求先占住 worker（阻塞在门闩上）
        Thread first = new Thread(() -> {
            CommandOutcome o = requestColor();
            if (o == CommandOutcome.ACCEPTED) {
                accepted.incrementAndGet();
            } else {
                failed.incrementAndGet();
            }
        }, "ambient-caller-0");
        first.start();
        callers.add(first);
        awaitLatch(entered);

        // 再提交 16 个：全部进入队列（在场 17 个）
        for (int i = 1; i < 17; i++) {
            Thread t = new Thread(() -> {
                CommandOutcome o = requestColor();
                if (o == CommandOutcome.ACCEPTED) {
                    accepted.incrementAndGet();
                } else {
                    failed.incrementAndGet();
                }
            }, "ambient-caller-" + i);
            t.start();
            callers.add(t);
        }
        // 等它们全部进入队列：队列容量 16 满
        waitUntilInFlight(17);

        // 第 18 个：超上限 → 立即 FAILED（不能排进队列）
        CommandOutcome eighteenth = requestColor();
        assertEquals(CommandOutcome.FAILED, eighteenth);

        gate.countDown();
        joinAll(callers);

        // 前 17 个全部 ACCEPTED（1 个执行 + 16 个排队），1 个 FAILED
        assertEquals(17, accepted.get());
        assertEquals(0, failed.get());
    }

    @Test
    public void queuedRequestsBeyondCapAreRejectedNotDropped() {
        // 1 个占住 worker + 16 个入队 = 17；再有请求只能立即 FAILED（不得静默丢弃）
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        List<Thread> callers = new ArrayList<>();
        Thread first = new Thread(() -> requestColor(), "ambient-first");
        first.start();
        callers.add(first);
        awaitLatch(entered);

        for (int i = 0; i < 16; i++) {
            Thread t = new Thread(() -> requestColor(), "ambient-queued-" + i);
            t.start();
            callers.add(t);
        }
        waitUntilInFlight(17);

        assertEquals(CommandOutcome.FAILED, requestColor());

        gate.countDown();
        joinAll(callers);
    }

    private void waitUntilInFlight(int expected) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (controllerInFlight() == expected) {
                return;
            }
            synchronized (this) {
                try {
                    wait(10);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    org.junit.Assert.fail("wait interrupted");
                }
            }
        }
        org.junit.Assert.fail("在场数未到达 " + expected + "，实际 " + controllerInFlight());
    }

    private int controllerInFlight() {
        return controller.snapshot().inFlight.size();
    }

    // ---- deadline ----

    @Test
    public void nonPositiveDeadlineReturnsTimeout() {
        assertEquals(CommandOutcome.TIMEOUT, controller.requestColor(
                ZONE, DomainIntValue.ofVerified(0xFF0000), 0L));
        assertEquals(CommandOutcome.TIMEOUT, controller.requestColor(
                ZONE, DomainIntValue.ofVerified(0xFF0000), -5L));
        assertEquals("过期的请求不得调用 adapter", 0, adapter.getWriteTotalCount());
    }

    @Test
    public void deadlineExpiresWhileQueuedAndNeverCallsAdapter() {
        // 让 worker 被第一条命令卡住，后面的命令排队等待
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        Thread first = new Thread(() -> requestColor(), "ambient-first");
        first.start();
        awaitLatch(entered);

        // 第二条命令：deadline 极短，且排在第一条之后
        CommandOutcome second = controller.requestColor(
                ZONE, DomainIntValue.ofVerified(0x00FF00), 120L);
        assertEquals(CommandOutcome.TIMEOUT, second);

        gate.countDown();
        join(first);
        adapter.setWriteGate(null, null);

        // 过期请求没有被授权调用 adapter（只有第一条真正写入过）
        assertEquals(1, adapter.getWriteTotalCount());
    }

    // ---- 写授权点先后顺序 ----

    @Test
    public void disconnectBeforeReservationDiscardsReceiptAndSkipsSave() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        final CommandOutcome[] holder = new CommandOutcome[1];
        Thread caller = new Thread(() -> holder[0] = requestColor(), "ambient-caller");
        caller.start();
        awaitLatch(entered);

        // adapter 已开始调用但回执未返回 → disconnect
        controller.onDisconnected();
        gate.countDown();
        join(caller);

        // 生命周期先于 reservation：不保存偏好、不报 ACCEPTED
        assertEquals(0, prefCount("ambient_color_0x0061"));
        assertEquals(CommandOutcome.DISCONNECTED, holder[0]);
    }

    @Test
    public void releaseDuringAdapterCallDiscardsReceipt() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        final CommandOutcome[] holder = new CommandOutcome[1];
        Thread caller = new Thread(() -> holder[0] = requestColor(), "ambient-caller");
        caller.start();
        awaitLatch(entered);

        controller.release();
        gate.countDown();
        join(caller);

        assertEquals(0, prefCount("ambient_color_0x0061"));
        assertEquals(CommandOutcome.DISCONNECTED, holder[0]);
    }


    // ---- 生命周期 ----

    @Test
    public void onDisconnectedTerminatesInFlightImmediately() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        Thread caller = new Thread(() -> requestColor(), "ambient-caller");
        caller.start();
        awaitLatch(entered);

        controller.onDisconnected();

        // 立即终结（不排在写队列后等待）：取消门闩也不影响结果
        gate.countDown();
        join(caller);

        AmbientStateSnapshot snapshot = controller.snapshot();
        assertTrue("inFlight 应已清空", snapshot.inFlight.isEmpty());
        int disconnected = 0;
        for (AmbientStateSnapshot.CommandEnd end : snapshot.recentEnds) {
            if (end.outcome == CommandOutcome.DISCONNECTED) {
                disconnected++;
            }
        }
        assertTrue("Expected at least one DISCONNECTED outcome, got " + disconnected,
                disconnected > 0);
    }

    @Test
    public void releaseIsIdempotent() {
        controller.release();
        controller.release();
        controller.release();
        assertTrue(controller.isReleased());
    }

    @Test
    public void releaseRejectsSubsequentRequests() {
        controller.release();
        assertEquals(CommandOutcome.DISCONNECTED, requestColor());
        assertEquals(CommandOutcome.DISCONNECTED, controller.refreshFromVehicle(5000L));
    }

    @Test
    public void releaseReleasesWorkerAndSchedulerResources() {
        // 先发一个请求，确保有在场 ticket，这样 release 时会有 DISCONNECTED 记录
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        Thread caller = new Thread(() -> requestColor(), "ambient-caller");
        caller.start();
        awaitLatch(entered);

        // 此时有 1 个在场请求
        assertEquals("release 前应有 1 个在场请求", 1, controllerInFlight());

        controller.release();

        gate.countDown();
        join(caller);

        // release 后的可观察契约：released 标记 + inFlight 清空 + recentEnds 有 DISCONNECTED 记录
        assertTrue("release 后 isReleased 应为 true", controller.isReleased());
        assertEquals("release 后 inFlight 应清空", 0, controllerInFlight());
        int disconnectedCount = 0;
        for (AmbientStateSnapshot.CommandEnd end : controller.snapshot().recentEnds) {
            if (end.outcome == CommandOutcome.DISCONNECTED) {
                disconnectedCount++;
            }
        }
        assertTrue("release 应留下至少 1 条 DISCONNECTED 终结记录", disconnectedCount >= 1);
    }

    @Test
    public void onConnectedStartsNewSessionAndDoesNotReplayWrites() {
        int writesBefore = adapter.getWriteTotalCount();
        controller.onConnected();
        assertEquals("连接不得自动重放写入", writesBefore, adapter.getWriteTotalCount());
        assertTrue(controller.snapshot().inFlight.isEmpty());
    }

    // ---- refresh ----

    @Test
    public void refreshFromVehicleDoesNotUpdateObserved() {
        CommandOutcome outcome = controller.refreshFromVehicle(5000L);
        assertEquals(CommandOutcome.NOT_IMPLEMENTED, outcome);
        assertEquals(AmbientStateSnapshot.VehicleObserved.EMPTY,
                controller.snapshot().observed);
        assertEquals(0, adapter.getWriteTotalCount());
    }

    @Test
    public void capabilityUnknownRejectsWithoutCallingAdapter() {
        adapter.setCapabilities(AmbientCapabilities
                .builder().setDomainStatus(AmbientFeature.MASTER_POWER, null,
                        AmbientDomainStatus.VERIFIED).build());
        assertEquals(CommandOutcome.NO_INTERFACE_EVIDENCE, requestColor());
        assertEquals(0, adapter.getWriteTotalCount());
    }

    @Test
    public void unverifiedDomainRejects() {
        adapter.setCapabilities(AmbientCapabilities.builder()
                .addZone(ZONE)
                .setAvailability(AmbientFeature.COLOR, AmbientOperation.WRITE,
                        AmbientCapabilities.Availability.AVAILABLE)
                .setDomainStatus(AmbientFeature.COLOR, ZONE,
                        AmbientDomainStatus.UNKNOWN)
                .build());
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, requestColor());
        assertEquals(0, adapter.getWriteTotalCount());
    }

    @Test
    public void unknownZoneRejects() {
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, controller.requestColor(
                AmbientZoneId.of("zone-unknown"),
                DomainIntValue.ofVerified(0xFF0000), 5000L));
        assertEquals(0, adapter.getWriteTotalCount());
    }

    @Test
    public void unavailableWriteRejects() {
        adapter.setCapabilities(AmbientCapabilities.builder()
                .addZone(ZONE)
                .setAvailability(AmbientFeature.COLOR, AmbientOperation.WRITE,
                        AmbientCapabilities.Availability.UNAVAILABLE)
                .setDomainStatus(AmbientFeature.COLOR, ZONE, AmbientDomainStatus.VERIFIED)
                .build());
        assertEquals(CommandOutcome.NO_INTERFACE_EVIDENCE, requestColor());
        assertEquals(0, adapter.getWriteTotalCount());
    }

    // ---- 能力与快照 ----

    @Test
    public void capabilitiesReturnsFromAdapter() {
        assertNotNull(controller.capabilities());
    }

    @Test
    public void snapshotIsImmutable() {
        AmbientStateSnapshot snapshot = controller.snapshot();
        assertNotNull(snapshot.preferences);
        assertNotNull(snapshot.observed);
        assertNotNull(snapshot.inFlight);
        assertNotNull(snapshot.recentEnds);
        try {
            snapshot.inFlight.put(new CommandTicket(999, 999), null);
            org.junit.Assert.fail("Expected UnsupportedOperationException");
        } catch (UnsupportedOperationException e) {
            // expected
        }
    }

    @Test
    public void acceptedOutcomeRequiresAdapterAcceptedAndSuccessfulSave() {
        // adapter 拒绝 → 不保存
        adapter.setNextWriteReply(WriteReply.of(CommandOutcome.NOT_IMPLEMENTED, null));
        assertEquals(CommandOutcome.NOT_IMPLEMENTED, requestColor());
        assertEquals(0, prefCount("ambient_color_0x0061"));
    }

    @Test
    public void storageFailureIsExplicitFailed() {
        adapter.setNextWriteReply(WriteReply.of(CommandOutcome.ACCEPTED, null));
        // registry 损坏 → 保存必然失败
        prefs.edit().putString("ambient_ambient_registry", "broken").commit();
        prefsImpl.onConnected();

        assertEquals(CommandOutcome.FAILED, requestColor());
        // 失败时不得把新值发布进快照
        assertEquals(DomainIntValue.unknown(),
                controller.snapshot().preferences == null
                        ? DomainIntValue.unknown()
                        : controller.snapshot().preferences.colorOf(ZONE));
        assertEquals("ticket 已终局", 0, controller.snapshot().inFlight.size());
        // 「adapter 已接受」的事实仍记录在 recentEnds
        boolean sawAcceptedFact = false;
        for (AmbientStateSnapshot.CommandEnd end : controller.snapshot().recentEnds) {
            if (end.outcome == CommandOutcome.FAILED && end.adapterAccepted) {
                sawAcceptedFact = true;
            }
        }
        assertTrue("存储失败必须保留 adapter 已接受的事实", sawAcceptedFact);
    }

    // ---- helpers ----

    private int prefCount(String key) {
        return prefs.contains("ambient_" + key) ? 1 : 0;
    }


    private void awaitLatch(CountDownLatch latch) {
        try {
            assertTrue("门闩未在 5s 内到达", latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            org.junit.Assert.fail("wait interrupted");
        }
    }

    private void join(Thread t) {
        try {
            t.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            org.junit.Assert.fail("join interrupted");
        }
    }

    private void joinAll(List<Thread> threads) {
        for (Thread t : threads) {
            try {
                t.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                org.junit.Assert.fail("join interrupted");
            }
        }
    }



    // ---- ACCEPTED 后仍须按 deadline 释放槽位 ----

    @Test
    public void acceptedCommandsReleaseSlotsAtDeadline() {
        // adapter 同步 ACCEPTED 且保存成功：ticket 留在场等读回（本阶段无读回）
        for (int i = 0; i < 17; i++) {
            assertEquals("第 " + (i + 1) + " 个请求必须 ACCEPTED",
                    CommandOutcome.ACCEPTED, controller.requestColor(
                            ZONE, DomainIntValue.ofVerified(0xFF0000), 700L));
        }
        assertEquals("17 个已 ACCEPTED 仍在场", 17, controllerInFlight());

        // 第 18 个：槽位占满 → 立即 FAILED
        assertEquals(CommandOutcome.FAILED, controller.requestColor(
                ZONE, DomainIntValue.ofVerified(0x00FF00), 700L));

        waitUntilInFlight(0);

        // 槽位释放后新请求可再次被接受
        assertEquals(CommandOutcome.ACCEPTED, controller.requestColor(
                ZONE, DomainIntValue.ofVerified(0x00FF00), 700L));
        assertEquals(1, controllerInFlight());
    }

    // ---- 生命周期事件不排在写队列后 ----

    @Test
    public void onDisconnectedReturnsImmediatelyWhileAWriteIsInProgress() {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        adapter.setWriteGate(entered, gate);

        final CommandOutcome[] holder = new CommandOutcome[1];
        Thread caller = new Thread(() -> holder[0] = requestColor(), "ambient-caller");
        caller.start();
        awaitLatch(entered);

        long t0 = System.nanoTime();
        controller.onDisconnected();
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);

        assertTrue("onDisconnected 不得排在写队列后等待（实测 " + elapsedMs + " ms）",
                elapsedMs < 300L);

        gate.countDown();
        join(caller);
        assertEquals("生命周期事件先于 reservation：不报 ACCEPTED",
                CommandOutcome.DISCONNECTED, holder[0]);
        assertEquals("不保存偏好", 0, prefCount("ambient_color_0x0061"));
    }
}
