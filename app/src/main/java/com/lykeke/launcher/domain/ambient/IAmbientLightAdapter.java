package com.lykeke.launcher.domain.ambient;

/**
 * 氛围灯适配器契约（domain 层接口，由 data 层实现并注入）。
 *
 * <p><b>硬约束</b>（ARCHITECTURE.md §2.24.4，与实现层无关，一并钉在这里）：
 * <ul>
 *   <li>{@link DomainIntValue} 带 {@code status == UNKNOWN} 时，适配器必须返回
 *       {@link CommandOutcome#DOMAIN_UNKNOWN}，绝不下发到车端。</li>
 *   <li>适配器不自己 Thread / Handler 池化；线程回收由业务层单一有界执行器负责。</li>
 *   <li>适配器的能力描述来自真车验证/证据，不由 PackageManager 查包单一推导。</li>
 * </ul>
 *
 * <p>本阶段唯一生产实现是 {@code data/ambient/PendingAmbientLightAdapter}（默认拒绝）。
 * 真实的厂商适配器 {@code EcArxAmbientLightAdapter} 需真车证据后才建文件，本阶段不存在。
 */
public interface IAmbientLightAdapter {

    /** 适配器自身状态，与能力可用性正交。 */
    AdapterStatus status();

    /**
     * 本机经证据验证的能力描述：有哪些分区、哪些功能 × 操作可用。
     * 返回不可变对象；PENDING 适配器返回 {@link AmbientCapabilities#EMPTY}。
     */
    AmbientCapabilities capabilities();

    // ---- 写入（仅在本适配器 capabilities() 声称对应 WRITE 时才有意义） ----

    WriteReply writeMasterPower(CommandTicket ticket, boolean on);

    WriteReply writeColor(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value);

    WriteReply writeBrightness(CommandTicket ticket, AmbientZoneId zone, DomainIntValue value);

    WriteReply writeZonePower(CommandTicket ticket, AmbientZoneId zone, boolean on);

    WriteReply writeMusicSync(CommandTicket ticket, DomainIntValue mode);

    // ---- 读回（非阻塞，读不到时给明确状态而不是 null） ----

    ReadReply readMasterPower(CommandTicket ticket);

    ReadReply readColor(CommandTicket ticket, AmbientZoneId zone);

    ReadReply readBrightness(CommandTicket ticket, AmbientZoneId zone);

    ReadReply readZonePower(CommandTicket ticket, AmbientZoneId zone);
}
