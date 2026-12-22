package com.lykeke.launcher.domain.ambient;

/**
 * 适配器读取回执：不可变值对象，携带读取结果、读回值与 ticket 关联。
 *
 * <p>读回关联：{@link ReadbackMatch#UNATTRIBUTED} 表示无法关联命令（迟到/无法判定），
 * 此时不得修改 {@link AmbientStateSnapshot.VehicleObserved} 中对应的当前值。
 */
public final class ReadReply {

    /** 是否可关联命令；无法关联时为 {@link ReadbackMatch#UNATTRIBUTED}。 */
    public final ReadbackMatch match;
    /** 读取回执关联的 ticket；UNATTRIBUTED 时为 null。 */
    public final CommandTicket ticketOrNull;
    /** 读到的值；读取不可用时为 {@link DomainIntValue#unknown()}。 */
    public final DomainIntValue value;
    /** 失败原因；无法读取时的人话说明；可为 null。 */
    public final String reason;

    public ReadReply(
            ReadbackMatch match, CommandTicket ticketOrNull,
            DomainIntValue value, String reason) {
        if (match == null) throw new IllegalArgumentException("match must not be null");
        this.match = match;
        this.ticketOrNull = ticketOrNull;
        this.value = value != null ? value : DomainIntValue.unknown();
        this.reason = reason;
    }

    /** 读取不可用回执（PENDING / NOT_IMPLEMENTED 状态下使用）。 */
    public static ReadReply unavailable(String reason) {
        return new ReadReply(ReadbackMatch.UNATTRIBUTED, null, DomainIntValue.unknown(), reason);
    }
}
