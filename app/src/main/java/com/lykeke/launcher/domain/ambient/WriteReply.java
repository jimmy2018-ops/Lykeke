package com.lykeke.launcher.domain.ambient;

/**
 * 适配器写入回执：不可变值对象，携带命令结果、ticket 关联与可读原因。
 */
public final class WriteReply {

    /** 命令结果；详见 {@link CommandOutcome}（ACCEPTED 只表示被接受）。 */
    public final CommandOutcome outcome;
    /** 本回执关联的 ticket；回执由调用方传入的 ticket 原样带回。 */
    public final CommandTicket ticket;
    /** 失败原因的人话说明；无原因时为 null（不算失败证据）。 */
    public final String reason;

    public WriteReply(CommandOutcome outcome, CommandTicket ticket, String reason) {
        if (outcome == null) throw new IllegalArgumentException("outcome must not be null");
        this.outcome = outcome;
        this.ticket = ticket;
        this.reason = reason;
    }

    /** 无额外原因的回执。 */
    public static WriteReply of(CommandOutcome outcome, CommandTicket ticket) {
        return new WriteReply(outcome, ticket, null);
    }
}
