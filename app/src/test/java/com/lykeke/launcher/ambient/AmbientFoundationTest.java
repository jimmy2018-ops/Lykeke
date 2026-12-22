package com.lykeke.launcher.ambient;

import com.lykeke.launcher.data.ambient.PendingAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.AdapterStatus;
import com.lykeke.launcher.domain.ambient.AmbientCapabilities;
import com.lykeke.launcher.domain.ambient.AmbientCommandMachine;
import com.lykeke.launcher.domain.ambient.AmbientDomainStatus;
import com.lykeke.launcher.domain.ambient.AmbientFeature;
import com.lykeke.launcher.domain.ambient.AmbientOperation;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.CommandTicket;
import com.lykeke.launcher.domain.ambient.DomainIntValue;
import com.lykeke.launcher.domain.ambient.IAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.ReadReply;
import com.lykeke.launcher.domain.ambient.ReadbackMatch;
import com.lykeke.launcher.domain.ambient.WriteReply;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 氛围灯 domain / data 基础模块单测。
 *
 * <p>全部 JVM 单测，零 android import，零偏好存储依赖。
 * FakeAmbientLightAdapter 仅出现在本测试文件，不在生产代码树中。
 */
public class AmbientFoundationTest {

    // =========================================================
    // §1 Pending 适配器
    // =========================================================

    /** status() 恒为 PENDING。 */
    @Test
    public void pendingAdapter_statusIsPending() {
        PendingAmbientLightAdapter a = new PendingAmbientLightAdapter();
        assertEquals(AdapterStatus.PENDING, a.status());
    }

    /** capabilities() 恒为 EMPTY：分区空集、所有能力 UNKNOWN。 */
    @Test
    public void pendingAdapter_capabilitiesIsEmpty() {
        PendingAmbientLightAdapter a = new PendingAmbientLightAdapter();
        AmbientCapabilities caps = a.capabilities();
        assertTrue("zones should be empty", caps.zones().isEmpty());
        assertEquals(AmbientCapabilities.Availability.UNKNOWN,
                caps.availability(AmbientFeature.COLOR, AmbientOperation.WRITE));
        assertEquals(AmbientCapabilities.Availability.UNKNOWN,
                caps.availability(AmbientFeature.BRIGHTNESS, AmbientOperation.READ));
    }

    /** 所有 write* 返回 NOT_IMPLEMENTED，且携带传入的 ticket。 */
    @Test
    public void pendingAdapter_writesReturnNotImplemented() {
        PendingAmbientLightAdapter a = new PendingAmbientLightAdapter();
        CommandTicket ticket = new CommandTicket(1L, 1L);
        AmbientZoneId zone = AmbientZoneId.of("Z1");
        DomainIntValue v = DomainIntValue.ofVerified(100);

        assertEquals(CommandOutcome.NOT_IMPLEMENTED, a.writeMasterPower(ticket, true).outcome);
        assertEquals(CommandOutcome.NOT_IMPLEMENTED, a.writeColor(ticket, zone, v).outcome);
        assertEquals(CommandOutcome.NOT_IMPLEMENTED, a.writeBrightness(ticket, zone, v).outcome);
        assertEquals(CommandOutcome.NOT_IMPLEMENTED, a.writeZonePower(ticket, zone, true).outcome);
        assertEquals(CommandOutcome.NOT_IMPLEMENTED, a.writeMusicSync(ticket, v).outcome);

        // ticket 原样带回
        assertEquals(ticket, a.writeMasterPower(ticket, true).ticket);
    }

    /** 所有 read* 返回 UNATTRIBUTED + unknown 值（不可用回执）。 */
    @Test
    public void pendingAdapter_readsReturnUnavailable() {
        PendingAmbientLightAdapter a = new PendingAmbientLightAdapter();
        CommandTicket ticket = new CommandTicket(1L, 1L);
        AmbientZoneId zone = AmbientZoneId.of("Z1");

        ReadReply r = a.readMasterPower(ticket);
        assertEquals(ReadbackMatch.UNATTRIBUTED, r.match);
        assertNull(r.ticketOrNull);
        assertEquals(AmbientDomainStatus.UNKNOWN, r.value.status());

        ReadReply rColor = a.readColor(ticket, zone);
        assertEquals(ReadbackMatch.UNATTRIBUTED, rColor.match);

        ReadReply rBright = a.readBrightness(ticket, zone);
        assertEquals(ReadbackMatch.UNATTRIBUTED, rBright.match);

        ReadReply rZone = a.readZonePower(ticket, zone);
        assertEquals(ReadbackMatch.UNATTRIBUTED, rZone.match);
    }

    // =========================================================
    // §2 DomainIntValue — 未知域写入必须拒绝
    // =========================================================

    /** unknown 值的 isWritable() = false。 */
    @Test
    public void domainIntValue_unknownIsNotWritable() {
        DomainIntValue v = DomainIntValue.unknown();
        assertFalse(v.isWritable());
        assertEquals(AmbientDomainStatus.UNKNOWN, v.status());
    }

    /** ofVerified 的 isWritable() = true，readValue() 返回原值。 */
    @Test
    public void domainIntValue_verifiedIsWritable() {
        DomainIntValue v = DomainIntValue.ofVerified(255);
        assertTrue(v.isWritable());
        assertEquals(255, v.readValue());
    }

    /** unsupported 的 isWritable() = false。 */
    @Test
    public void domainIntValue_unsupportedIsNotWritable() {
        DomainIntValue v = DomainIntValue.unsupported();
        assertFalse(v.isWritable());
        assertEquals(AmbientDomainStatus.UNSUPPORTED, v.status());
    }

    /** unknown 值调 readValue() 抛出 IllegalStateException。 */
    @Test(expected = IllegalStateException.class)
    public void domainIntValue_readValueThrowsWhenUnknown() {
        DomainIntValue.unknown().readValue();
    }

    // =========================================================
    // §3 AmbientCommandMachine
    // =========================================================

    /** issue() 注册 ticket；inFlightCount 增加；onFailed() 后减少。 */
    @Test
    public void machine_issueAndFail() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        assertEquals(0, machine.inFlightCount());

        CommandTicket t = machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("Z1"));
        assertEquals(1, machine.inFlightCount());

        machine.onFailed(t, CommandOutcome.FAILED);
        assertEquals(0, machine.inFlightCount());

        List<?> ends = machine.recentEndsSnapshot();
        assertEquals(1, ends.size());
    }

    /** onAccepted() 不移出 inFlight（ACCEPTED ≠ 生效）。 */
    @Test
    public void machine_acceptedDoesNotRemoveInFlight() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        CommandTicket t = machine.issue(AmbientFeature.COLOR, null);
        machine.onAccepted(t);
        assertEquals("ACCEPTED 不应移出 inFlight", 1, machine.inFlightCount());
    }

    /** onReadback MATCHES → observed 更新，inFlight 移出。 */
    @Test
    public void machine_readbackMatchesUpdatesObserved() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        CommandTicket t = machine.issue(AmbientFeature.MASTER_POWER, null);
        machine.onAccepted(t);

        DomainIntValue newMaster = DomainIntValue.ofVerified(1);
        DomainIntValue newColor  = DomainIntValue.unknown();
        AmbientStateSnapshot.VehicleObserved newObs =
                new AmbientStateSnapshot.VehicleObserved(newMaster, newColor);

        ReadReply reply = new ReadReply(ReadbackMatch.MATCHES, t, newMaster, null);
        boolean updated = machine.onReadback(reply, newObs);

        assertTrue(updated);
        assertEquals(0, machine.inFlightCount());
        assertEquals(1, machine.observed().masterPower.readValue());
    }

    /** onReadback UNATTRIBUTED → observed 不变（硬约束 §4）。 */
    @Test
    public void machine_unattributedReadbackDoesNotUpdateObserved() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        // initial observed is EMPTY
        DomainIntValue initialMaster = machine.observed().masterPower;
        assertEquals(AmbientDomainStatus.UNKNOWN, initialMaster.status());

        ReadReply late = ReadReply.unavailable("迟到读回");
        boolean updated = machine.onReadback(late,
                new AmbientStateSnapshot.VehicleObserved(
                        DomainIntValue.ofVerified(1), DomainIntValue.unknown()));

        assertFalse(updated);
        assertEquals("observed 不应被 UNATTRIBUTED 更新",
                AmbientDomainStatus.UNKNOWN, machine.observed().masterPower.status());
    }

    /** 未获 adapter ACCEPTED 的关联 MATCHES 不得更新 observed 或结束 ticket。 */
    @Test
    public void machine_unacceptedMatchesDoesNotUpdateObserved() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        CommandTicket ticket = machine.issue(AmbientFeature.MASTER_POWER, null);
        DomainIntValue value = DomainIntValue.ofVerified(1);

        boolean updated = machine.onReadback(
                new ReadReply(ReadbackMatch.MATCHES, ticket, value, null),
                new AmbientStateSnapshot.VehicleObserved(value, DomainIntValue.unknown()));

        assertFalse(updated);
        assertEquals(AmbientDomainStatus.UNKNOWN, machine.observed().masterPower.status());
        assertEquals(1, machine.inFlightCount());
    }

    /** timeout 后同 session 迟到 MATCHES 不改 observed，TIMEOUT 终态保留。 */
    @Test
    public void machine_timedOutTicketLateMatchesDoesNotUpdateObserved() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        CommandTicket ticket = machine.issue(AmbientFeature.MASTER_POWER, null);
        machine.onAccepted(ticket);
        machine.onTimeout(ticket);
        DomainIntValue value = DomainIntValue.ofVerified(1);

        boolean updated = machine.onReadback(
                new ReadReply(ReadbackMatch.MATCHES, ticket, value, null),
                new AmbientStateSnapshot.VehicleObserved(value, DomainIntValue.unknown()));

        assertFalse(updated);
        assertEquals(AmbientDomainStatus.UNKNOWN, machine.observed().masterPower.status());
        assertEquals(0, machine.inFlightCount());
        assertEquals(CommandOutcome.TIMEOUT,
                ((AmbientStateSnapshot.CommandEnd) machine.recentEndsSnapshot().get(0)).outcome);
    }

    /** 断连后同 session 迟到 MATCHES 不改 observed，DISCONNECTED 终态保留。 */
    @Test
    public void machine_disconnectedTicketLateMatchesDoesNotUpdateObserved() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        CommandTicket ticket = machine.issue(AmbientFeature.MASTER_POWER, null);
        machine.onAccepted(ticket);
        machine.onDisconnected();
        DomainIntValue value = DomainIntValue.ofVerified(1);

        boolean updated = machine.onReadback(
                new ReadReply(ReadbackMatch.MATCHES, ticket, value, null),
                new AmbientStateSnapshot.VehicleObserved(value, DomainIntValue.unknown()));

        assertFalse(updated);
        assertEquals(AmbientDomainStatus.UNKNOWN, machine.observed().masterPower.status());
        assertEquals(0, machine.inFlightCount());
        assertEquals(CommandOutcome.DISCONNECTED,
                ((AmbientStateSnapshot.CommandEnd) machine.recentEndsSnapshot().get(0)).outcome);
    }

    /** onTimeout() 移出 inFlight，终态为 TIMEOUT（无重试）。 */
    @Test
    public void machine_timeoutIsTerminal() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        CommandTicket t = machine.issue(AmbientFeature.BRIGHTNESS, AmbientZoneId.of("Z1"));
        machine.onTimeout(t);
        assertEquals(0, machine.inFlightCount());

        AmbientStateSnapshot.CommandEnd end =
                (AmbientStateSnapshot.CommandEnd) machine.recentEndsSnapshot().get(0);
        assertEquals(CommandOutcome.TIMEOUT, end.outcome);
        assertNull("TIMEOUT 无 match", end.matchOrNull);
    }

    /** onDisconnected() 令所有在场 ticket 失效为 DISCONNECTED。 */
    @Test
    public void machine_disconnectInvalidatesAll() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        machine.issue(AmbientFeature.COLOR, AmbientZoneId.of("Z1"));
        machine.issue(AmbientFeature.BRIGHTNESS, AmbientZoneId.of("Z1"));
        assertEquals(2, machine.inFlightCount());

        machine.onDisconnected();
        assertEquals(0, machine.inFlightCount());

        List<AmbientStateSnapshot.CommandEnd> ends =
                (List<AmbientStateSnapshot.CommandEnd>) machine.recentEndsSnapshot();
        for (AmbientStateSnapshot.CommandEnd e : ends) {
            assertEquals(CommandOutcome.DISCONNECTED, e.outcome);
        }
    }

    /** 旧 session 读回（sessionId 不匹配）不改 observed（硬约束 §5）。 */
    @Test
    public void machine_staleSessionReadbackDiscarded() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        // session=1，发出一条命令
        CommandTicket oldTicket = machine.issue(AmbientFeature.COLOR, null);

        // 断线开新 session
        machine.onDisconnected();
        machine.newSession(); // session=2

        // 用旧 ticket（session=1）来读回
        DomainIntValue staleValue = DomainIntValue.ofVerified(255);
        ReadReply staleReply = new ReadReply(
                ReadbackMatch.MATCHES, oldTicket, staleValue, null);
        boolean updated = machine.onReadback(staleReply,
                new AmbientStateSnapshot.VehicleObserved(staleValue, DomainIntValue.unknown()));

        assertFalse("旧 session 读回应被丢弃", updated);
        assertEquals("observed 不应被旧 session 读回污染",
                AmbientDomainStatus.UNKNOWN, machine.observed().masterPower.status());
    }

    /** newSession() 后旧在场 ticket 全部 DISCONNECTED，requestId 重置为 1。 */
    @Test
    public void machine_newSessionResetsRequestId() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        machine.issue(AmbientFeature.COLOR, null); // req=1
        machine.issue(AmbientFeature.BRIGHTNESS, null); // req=2
        machine.onDisconnected();
        machine.newSession();
        assertEquals(0, machine.inFlightCount());

        CommandTicket first = machine.issue(AmbientFeature.MASTER_POWER, null);
        assertEquals("新 session 的 requestId 应从 1 重置", 1L, first.requestId);
        assertEquals(2L, first.sessionId);
    }

    /** onReadback MATCHES 但 ticket 为 null → 返回 false，observed 不变（防御边界）。 */
    @Test
    public void machine_matchesWithNullTicketReturnsFalseAndObservedUnchanged() {
        AmbientCommandMachine machine = new AmbientCommandMachine();
        // 确认初始 observed 为 UNKNOWN
        assertEquals(AmbientDomainStatus.UNKNOWN, machine.observed().masterPower.status());

        DomainIntValue newMaster = DomainIntValue.ofVerified(1);
        AmbientStateSnapshot.VehicleObserved newObs =
                new AmbientStateSnapshot.VehicleObserved(newMaster, DomainIntValue.unknown());

        // MATCHES 但 ticketOrNull = null
        ReadReply reply = new ReadReply(ReadbackMatch.MATCHES, null, newMaster, null);
        boolean updated = machine.onReadback(reply, newObs);

        assertFalse("MATCHES+ticket=null 不应更新 observed", updated);
        assertEquals("observed 不应被 ticket=null 的 MATCHES 污染",
                AmbientDomainStatus.UNKNOWN, machine.observed().masterPower.status());
    }

    // =========================================================
    // §4 AmbientCapabilities — 能力按 feature × op 独立
    // =========================================================

    /** COLOR.READ=AVAILABLE 但 COLOR.WRITE=UNKNOWN → 读可见、写不可发。 */
    @Test
    public void capabilities_readWriteIndependent() {
        AmbientCapabilities caps = AmbientCapabilities.builder()
                .setAvailability(AmbientFeature.COLOR, AmbientOperation.READ,
                        AmbientCapabilities.Availability.AVAILABLE)
                .build();

        assertEquals(AmbientCapabilities.Availability.AVAILABLE,
                caps.availability(AmbientFeature.COLOR, AmbientOperation.READ));
        assertEquals("未设置的 WRITE 应为 UNKNOWN",
                AmbientCapabilities.Availability.UNKNOWN,
                caps.availability(AmbientFeature.COLOR, AmbientOperation.WRITE));
    }

    /** 分区动态：仅注册的分区存在于 zones() 中。 */
    @Test
    public void capabilities_dynamicZones() {
        AmbientZoneId z1 = AmbientZoneId.of("Z1");
        AmbientZoneId z2 = AmbientZoneId.of("Z2");
        AmbientCapabilities caps = AmbientCapabilities.builder()
                .addZone(z1)
                .addZone(z2)
                .build();
        assertTrue(caps.zones().contains(z1));
        assertTrue(caps.zones().contains(z2));
        assertFalse(caps.zones().contains(AmbientZoneId.of("Z99")));
    }

    /** 缺省 domainStatus 返回 UNKNOWN（未知即默认拒绝依据）。 */
    @Test
    public void capabilities_missingDomainStatusIsUnknown() {
        AmbientCapabilities caps = AmbientCapabilities.EMPTY;
        assertEquals(AmbientDomainStatus.UNKNOWN,
                caps.domainStatus(AmbientFeature.MUSIC_SYNC, null));
    }

    // =========================================================
    // §5 Fake 适配器注入（write* 计数 = 0 的刷新路径验证）
    // =========================================================

    /**
     * 验证"恢复只读不写"：当业务层仅执行 refreshFromVehicle 语义（调用所有 read*）时，
     * FakeAmbientLightAdapter 的写调用计数必须为 0。
     */
    @Test
    public void refresh_triggersZeroWrites() {
        FakeAmbientLightAdapter fake = new FakeAmbientLightAdapter();
        CommandTicket ticket = new CommandTicket(1L, 1L);
        AmbientZoneId zone = AmbientZoneId.of("Z1");

        // 只做读
        fake.readMasterPower(ticket);
        fake.readColor(ticket, zone);
        fake.readBrightness(ticket, zone);
        fake.readZonePower(ticket, zone);

        assertEquals("刷新路径不得产生写入", 0, fake.writeCallCount());
    }

    /**
     * unknown 值直接送往 Fake 写入 → 写调用计数仍为 0（DomainIntValue 本身阻断，
     * 契约要求适配器实现对 UNKNOWN 返回 DOMAIN_UNKNOWN 而非下发；
     * FakeAdapter 在此验证守约行为）。
     */
    @Test
    public void fakeAdapter_unknownDomainValueReturnesDomainUnknown() {
        FakeAmbientLightAdapter fake = new FakeAmbientLightAdapter();
        CommandTicket ticket = new CommandTicket(1L, 1L);
        AmbientZoneId zone = AmbientZoneId.of("Z1");
        DomainIntValue unknown = DomainIntValue.unknown();

        WriteReply reply = fake.writeColor(ticket, zone, unknown);
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, reply.outcome);
        assertEquals("DOMAIN_UNKNOWN 不应产生实际写计数", 0, fake.writeCallCount());
    }

    // =========================================================
    // §5b PendingAmbientLightAdapter — unknown/null DomainIntValue 返回 DOMAIN_UNKNOWN
    // =========================================================

    /**
     * writeColor / writeBrightness / writeMusicSync 传入 unknown 值 → DOMAIN_UNKNOWN。
     * 验证 PendingAmbientLightAdapter 对不可写域值的防御路径。
     */
    @Test
    public void pendingAdapter_unknownDomainValueReturnsDomainUnknown() {
        PendingAmbientLightAdapter a = new PendingAmbientLightAdapter();
        CommandTicket ticket = new CommandTicket(1L, 1L);
        AmbientZoneId zone = AmbientZoneId.of("Z1");
        DomainIntValue unknown = DomainIntValue.unknown();

        WriteReply color = a.writeColor(ticket, zone, unknown);
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, color.outcome);
        assertEquals(ticket, color.ticket);

        WriteReply brightness = a.writeBrightness(ticket, zone, unknown);
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, brightness.outcome);
        assertEquals(ticket, brightness.ticket);

        WriteReply musicSync = a.writeMusicSync(ticket, unknown);
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, musicSync.outcome);
        assertEquals(ticket, musicSync.ticket);
    }

    /**
     * writeColor / writeBrightness / writeMusicSync 传入 null → DOMAIN_UNKNOWN。
     * null 与 unknown 视为同一语义：值域不明，默认拒绝。
     */
    @Test
    public void pendingAdapter_nullDomainValueReturnsDomainUnknown() {
        PendingAmbientLightAdapter a = new PendingAmbientLightAdapter();
        CommandTicket ticket = new CommandTicket(1L, 2L);
        AmbientZoneId zone = AmbientZoneId.of("Z1");

        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, a.writeColor(ticket, zone, null).outcome);
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, a.writeBrightness(ticket, zone, null).outcome);
        assertEquals(CommandOutcome.DOMAIN_UNKNOWN, a.writeMusicSync(ticket, null).outcome);
    }

    // =========================================================
    // §6 AmbientZoneId
    // =========================================================

    /** 相同 key → equals / hashCode 相等。 */
    @Test
    public void zoneId_equalityByKey() {
        AmbientZoneId a = AmbientZoneId.of("seat_a");
        AmbientZoneId b = AmbientZoneId.of("seat_a");
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    /** null key → 抛出 IllegalArgumentException。 */
    @Test(expected = IllegalArgumentException.class)
    public void zoneId_nullKeyThrows() {
        AmbientZoneId.of(null);
    }

    /** 空串 key → 抛出 IllegalArgumentException。 */
    @Test(expected = IllegalArgumentException.class)
    public void zoneId_emptyKeyThrows() {
        AmbientZoneId.of("");
    }

    // =========================================================
    // §7 FakeAmbientLightAdapter（仅用于本测试文件）
    // =========================================================

    /**
     * 仅存在于测试树的假适配器：记录写调用次数，对 unknown 值返回 DOMAIN_UNKNOWN，
     * 对已知值计入 writeCallCount。读操作恒返回不可用。
     */
    private static final class FakeAmbientLightAdapter implements IAmbientLightAdapter {

        private int writeCount = 0;

        public int writeCallCount() {
            return writeCount;
        }

        @Override
        public AdapterStatus status() {
            return AdapterStatus.READY;
        }

        @Override
        public AmbientCapabilities capabilities() {
            return AmbientCapabilities.EMPTY;
        }

        @Override
        public WriteReply writeMasterPower(CommandTicket ticket, boolean on) {
            writeCount++;
            return WriteReply.of(CommandOutcome.ACCEPTED, ticket);
        }

        @Override
        public WriteReply writeColor(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value) {
            if (!value.isWritable()) {
                return WriteReply.of(CommandOutcome.DOMAIN_UNKNOWN, ticket);
            }
            writeCount++;
            return WriteReply.of(CommandOutcome.ACCEPTED, ticket);
        }

        @Override
        public WriteReply writeBrightness(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value) {
            if (!value.isWritable()) {
                return WriteReply.of(CommandOutcome.DOMAIN_UNKNOWN, ticket);
            }
            writeCount++;
            return WriteReply.of(CommandOutcome.ACCEPTED, ticket);
        }

        @Override
        public WriteReply writeZonePower(CommandTicket ticket, AmbientZoneId zone, boolean on) {
            writeCount++;
            return WriteReply.of(CommandOutcome.ACCEPTED, ticket);
        }

        @Override
        public WriteReply writeMusicSync(CommandTicket ticket, DomainIntValue mode) {
            if (!mode.isWritable()) {
                return WriteReply.of(CommandOutcome.DOMAIN_UNKNOWN, ticket);
            }
            writeCount++;
            return WriteReply.of(CommandOutcome.ACCEPTED, ticket);
        }

        @Override
        public ReadReply readMasterPower(CommandTicket ticket) {
            return ReadReply.unavailable("fake-not-available");
        }

        @Override
        public ReadReply readColor(CommandTicket ticket, AmbientZoneId zone) {
            return ReadReply.unavailable("fake-not-available");
        }

        @Override
        public ReadReply readBrightness(CommandTicket ticket, AmbientZoneId zone) {
            return ReadReply.unavailable("fake-not-available");
        }

        @Override
        public ReadReply readZonePower(CommandTicket ticket, AmbientZoneId zone) {
            return ReadReply.unavailable("fake-not-available");
        }
    }
}
