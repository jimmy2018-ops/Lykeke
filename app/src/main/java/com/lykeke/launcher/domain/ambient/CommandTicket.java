package com.lykeke.launcher.domain.ambient;

/**
 * 每条命令的关联标识，业务层自己发号。
 *
 * <p>{@code sessionId}：一个连接/适配器生命周期内唯一。
 * {@code requestId}：session 内单调递增。
 *
 * <p>相等性按 sessionId + requestId 联合判定。
 * 参见 ARCHITECTURE.md §2.24.3 / §2.24.4。
 */
public final class CommandTicket {

    public final long sessionId;
    public final long requestId;

    public CommandTicket(long sessionId, long requestId) {
        this.sessionId = sessionId;
        this.requestId = requestId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CommandTicket)) return false;
        CommandTicket t = (CommandTicket) o;
        return sessionId == t.sessionId && requestId == t.requestId;
    }

    @Override
    public int hashCode() {
        return 31 * Long.valueOf(sessionId).hashCode() + Long.valueOf(requestId).hashCode();
    }

    @Override
    public String toString() {
        return "CommandTicket{session=" + sessionId + ",req=" + requestId + "}";
    }
}
