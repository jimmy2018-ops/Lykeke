package com.lykeke.launcher.data.ambient;

import com.lykeke.launcher.domain.ambient.AdapterStatus;
import com.lykeke.launcher.domain.ambient.AmbientCapabilities;
import com.lykeke.launcher.domain.ambient.AmbientZoneId;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.CommandTicket;
import com.lykeke.launcher.domain.ambient.DomainIntValue;
import com.lykeke.launcher.domain.ambient.IAmbientLightAdapter;
import com.lykeke.launcher.domain.ambient.ReadReply;
import com.lykeke.launcher.domain.ambient.WriteReply;

/**
 * Pending 默认拒绝适配器：氛围灯数据层本阶段唯一实现。
 *
 * <p>规则（ARCHITECTURE.md §2.24.3 / §2.24.4）：
 * <ul>
 *   <li>status() 恒为 {@link AdapterStatus#PENDING}，与能力表正交。</li>
 *   <li>capabilities() 恒为 {@link AmbientCapabilities#EMPTY}：分区集为空，
 *       各 (feature × operation) 可用性均为 UNKNOWN，未知即默认拒绝。</li>
 *   <li>所有 write* 一律返回 {@link CommandOutcome#NOT_IMPLEMENTED}，不产生任何车端写入。</li>
 *   <li>所有 read* 一律返回显式不可用回执（UNATTRIBUTED + unknown 值）。</li>
 *   <li>本类不启动线程、不持有车端连接、不做任何外部 IO。</li>
 * </ul>
 *
 * <p>后续接入真实厂商实现时，本类保留为默认降级实现，不删除。
 */
public final class PendingAmbientLightAdapter implements IAmbientLightAdapter {

    /** 读回不可用的统一理由，供调用方展示与测试断言。 */
    public static final String READ_UNAVAILABLE_REASON =
            "氛围灯数据通路尚未接入，读取不可用";

    private static final String WRITE_DENIED_REASON =
            "氛围灯数据通路尚未接入，写入被默认拒绝";

    @Override
    public AdapterStatus status() {
        return AdapterStatus.PENDING;
    }

    @Override
    public AmbientCapabilities capabilities() {
        return AmbientCapabilities.EMPTY;
    }

    @Override
    public WriteReply writeMasterPower(CommandTicket ticket, boolean on) {
        return new WriteReply(CommandOutcome.NOT_IMPLEMENTED, ticket, WRITE_DENIED_REASON);
    }

    @Override
    public WriteReply writeColor(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value) {
        if (value == null || !value.isWritable()) {
            return new WriteReply(CommandOutcome.DOMAIN_UNKNOWN, ticket,
                    "写入值域未知，默认拒绝");
        }
        return new WriteReply(CommandOutcome.NOT_IMPLEMENTED, ticket, WRITE_DENIED_REASON);
    }

    @Override
    public WriteReply writeBrightness(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value) {
        if (value == null || !value.isWritable()) {
            return new WriteReply(CommandOutcome.DOMAIN_UNKNOWN, ticket,
                    "写入值域未知，默认拒绝");
        }
        return new WriteReply(CommandOutcome.NOT_IMPLEMENTED, ticket, WRITE_DENIED_REASON);
    }

    @Override
    public WriteReply writeZonePower(CommandTicket ticket, AmbientZoneId zone, boolean on) {
        return new WriteReply(CommandOutcome.NOT_IMPLEMENTED, ticket, WRITE_DENIED_REASON);
    }

    @Override
    public WriteReply writeMusicSync(CommandTicket ticket, DomainIntValue modeValue) {
        if (modeValue == null || !modeValue.isWritable()) {
            return new WriteReply(CommandOutcome.DOMAIN_UNKNOWN, ticket,
                    "写入值域未知，默认拒绝");
        }
        return new WriteReply(CommandOutcome.NOT_IMPLEMENTED, ticket, WRITE_DENIED_REASON);
    }

    @Override
    public ReadReply readMasterPower(CommandTicket ticket) {
        return ReadReply.unavailable(READ_UNAVAILABLE_REASON);
    }

    @Override
    public ReadReply readColor(CommandTicket ticket, AmbientZoneId zone) {
        return ReadReply.unavailable(READ_UNAVAILABLE_REASON);
    }

    @Override
    public ReadReply readBrightness(CommandTicket ticket, AmbientZoneId zone) {
        return ReadReply.unavailable(READ_UNAVAILABLE_REASON);
    }

    @Override
    public ReadReply readZonePower(CommandTicket ticket, AmbientZoneId zone) {
        return ReadReply.unavailable(READ_UNAVAILABLE_REASON);
    }
}
