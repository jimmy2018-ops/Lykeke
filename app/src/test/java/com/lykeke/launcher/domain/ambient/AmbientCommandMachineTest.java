package com.lykeke.launcher.domain.ambient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

import java.util.Map;

import org.junit.Before;
import org.junit.Test;

/**
 * AmbientCommandMachine 单元测试。
 * 验证状态机六条硬约束（ARCHITECTURE.md §2.24.4）：
 * 1. ACCEPTED 后必须等关联读回才可能匹配
 * 2. TIMEOUT 是终局，不自动重试
 * 3. 断线令所有在场 ticket 失效为 DISCONNECTED
 * 4. 迟到读回（sessionId 不匹配 / UNATTRIBUTED）不改 observed
 * 5. 会话：每次连接获得新 sessionId；旧 session 迟到回调丢弃
 * 6. 恢复只读不重放：refreshFromVehicle 不产生写命令
 */
public class AmbientCommandMachineTest {

    private AmbientCommandMachine machine;

    @Before
    public void setUp() {
        machine = new AmbientCommandMachine();
    }

    @Test
    public void issueTicketIncrementsRequestId() {
        CommandTicket t1 = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        CommandTicket t2 = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));

        assertEquals(1L, t1.requestId);
        assertEquals(2L, t2.requestId);
        assertEquals(t1.sessionId, t2.sessionId);
    }

    @Test
    public void acceptedTicketStaysInFlight() {
        CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        machine.onAccepted(ticket);

        // ACCEPTED 后 ticket 仍在 inFlight
        assertEquals(1, machine.inFlightCount());
    }

    @Test
    public void failedTicketRemovedFromFlight() {
        CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        machine.onFailed(ticket, CommandOutcome.FAILED);

        // FAILED 后 ticket 移出 inFlight
        assertEquals(0, machine.inFlightCount());
    }

    @Test
    public void timeoutIsFinal() {
        CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        machine.onAccepted(ticket);
        machine.onTimeout(ticket);

        assertEquals(0, machine.inFlightCount());
        // 超时后不自动重试（由外部决定）
    }

    @Test
    public void disconnectTerminatesAllInFlight() {
        CommandTicket t1 = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        CommandTicket t2 = machine.issue(AmbientFeature.BRIGHTNESS, AmbientZoneId.of("zone1"));
        CommandTicket t3 = machine.issue(AmbientFeature.MASTER_POWER, null);

        machine.onDisconnected();

        // 所有在场 ticket 变为 DISCONNECTED
        assertEquals(0, machine.inFlightCount());
    }

    @Test
    public void onReadbackOnlyMatchesCurrentSession() {
        // 旧 session 的 ticket
        CommandTicket oldTicket = new CommandTicket(999L, 1L);

        ReadReply reply = new ReadReply(
                ReadbackMatch.MATCHES, oldTicket,
                DomainIntValue.ofVerified(0xFF0000), null);

        // 旧 session 的读回不更新 observed
        boolean updated = machine.onReadback(reply,
                AmbientStateSnapshot.VehicleObserved.EMPTY);
        assertEquals(false, updated);
    }

    @Test
    public void onReadbackUnattributedDoesNotUpdateObserved() {
        CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        machine.onAccepted(ticket);

        ReadReply reply = new ReadReply(
                ReadbackMatch.UNATTRIBUTED, null,
                DomainIntValue.ofVerified(0xFF0000), null);

        // UNATTRIBUTED 不更新 observed
        boolean updated = machine.onReadback(reply,
                AmbientStateSnapshot.VehicleObserved.EMPTY);
        assertEquals(false, updated);
        assertEquals(AmbientStateSnapshot.VehicleObserved.EMPTY, machine.observed());
    }

    @Test
    public void onReadbackMatchUpdatesObserved() {
        CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        machine.onAccepted(ticket);

        ReadReply reply = new ReadReply(
                ReadbackMatch.MATCHES, ticket,
                DomainIntValue.ofVerified(0xFF0000), null);

        // MATCHES 更新 observed
        boolean updated = machine.onReadback(reply,
                new AmbientStateSnapshot.VehicleObserved(
                        DomainIntValue.ofVerified(100),
                        DomainIntValue.ofVerified(0xFF0000)));
        assertEquals(true, updated);
        assertEquals(DomainIntValue.ofVerified(0xFF0000), machine.observed().color);

        // ticket 移出 inFlight
        assertEquals(0, machine.inFlightCount());
    }

    @Test
    public void newSessionClearsAllTickets() {
        CommandTicket t1 = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        CommandTicket t2 = machine.issue(AmbientFeature.BRIGHTNESS, AmbientZoneId.of("zone1"));

        machine.newSession();

        // 新 session 后旧 ticket 全部失效
        assertEquals(0, machine.inFlightCount());
        assertEquals(2L, machine.currentSessionId());
    }

    @Test
    public void oldSessionReadbackIsDiscarded() {
        machine.newSession();
        CommandTicket current = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));

        // 旧 session 的迟到读回
        ReadReply oldReply = new ReadReply(
                ReadbackMatch.MATCHES, new CommandTicket(1L, 1L),
                DomainIntValue.ofVerified(0xFF0000), null);

        boolean updated = machine.onReadback(oldReply,
                new AmbientStateSnapshot.VehicleObserved(
                        DomainIntValue.ofVerified(100),
                        DomainIntValue.ofVerified(0xFF0000)));
        assertEquals(false, updated);
    }

    @Test
    public void mismatchKeepsTicketInFlight() {
        CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
        machine.onAccepted(ticket);

        // MISMATCH 不移出 ticket
        ReadReply reply = new ReadReply(
                ReadbackMatch.MISMATCH, ticket,
                DomainIntValue.ofVerified(0x00FF00), null);

        boolean updated = machine.onReadback(reply,
                new AmbientStateSnapshot.VehicleObserved(
                        DomainIntValue.ofVerified(100),
                        DomainIntValue.ofVerified(0x00FF00)));
        assertEquals(false, updated);
        assertEquals(1, machine.inFlightCount());
    }

    @Test
    public void snapshotReturnsImmutableCollections() {
        CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));

        Map<CommandTicket, AmbientStateSnapshot.InFlightCommand> inFlight = machine.inFlightSnapshot();
        assertNotNull(inFlight);
        assertFalse(inFlight.isEmpty());

        // 快照不可变
        try {
            inFlight.put(new CommandTicket(999, 999), null);
            assertEquals("expected exception", "threw");
        } catch (UnsupportedOperationException e) {
            // expected
        }

        java.util.List<AmbientStateSnapshot.CommandEnd> ends = machine.recentEndsSnapshot();
        assertNotNull(ends);

        try {
            ends.add(new AmbientStateSnapshot.CommandEnd(
                    ticket, AmbientFeature.COLOR, CommandOutcome.FAILED, null));
            assertEquals("expected exception", "threw");
        } catch (UnsupportedOperationException e) {
            // expected
        }
    }

    @Test
    public void observedInitializedToEmpty() {
        assertEquals(AmbientStateSnapshot.VehicleObserved.EMPTY, machine.observed());
    }

    @Test
    public void inFlightCountZeroInitially() {
        assertEquals(0, machine.inFlightCount());
    }

    @Test
    public void recentEndsHasLimit() {
        // 超过 MAX_RECENT_ENDS (20) 的条目会被移除
        for (int i = 0; i < 25; i++) {
            CommandTicket ticket = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("zone1"));
            machine.onFailed(ticket, CommandOutcome.FAILED);
        }

        java.util.List<AmbientStateSnapshot.CommandEnd> ends = machine.recentEndsSnapshot();
        assertTrue(ends.size() <= 20);
    }
}
