package com.lykeke.launcher.domain.ambient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 氛围灯命令状态机：纯 Java，零 android import，可 JVM 单测。
 *
 * <p>职责：维护在场 ticket 生命周期，按 ARCHITECTURE.md §2.24.4 六条硬约束执行：
 * <ol>
 *   <li>ACCEPTED 后必须等关联读回才可能匹配，不代表生效。</li>
 *   <li>TIMEOUT 是终局，不自动重试写入。</li>
 *   <li>断线令所有在场 ticket 立即失效为 DISCONNECTED。</li>
 *   <li>迟到读回（sessionId 不匹配 / UNATTRIBUTED）不改 observed。</li>
 *   <li>会话：每次连接获得新 sessionId；旧 session 迟到回调 sessionId 不匹配即丢弃。</li>
 *   <li>恢复只读不重放：refreshFromVehicle 不产生任何写命令。</li>
 * </ol>
 *
 * <p><b>线程</b>：本类不做任何线程同步；调用方必须串行保护所有调用，controller 使用私有状态锁。
 */
public final class AmbientCommandMachine {

    /** 终态回执保留条数上限（有界，防无限增长）。 */
    private static final int MAX_RECENT_ENDS = 20;

    private long currentSessionId;
    private long nextRequestId;

    /** 在场命令：发出且尚未终局。 */
    private final Map<CommandTicket, AmbientStateSnapshot.InFlightCommand> inFlight =
            new HashMap<>();

    /** 同步适配器已返回 ACCEPTED、仍等待关联读回的 ticket。 */
    private final Set<CommandTicket> acceptedTickets = new HashSet<>();

    /** 最近若干条终态回执（有界）。 */
    private final List<AmbientStateSnapshot.CommandEnd> recentEnds = new ArrayList<>();

    /** 最近一次从车端读回的观测状态。 */
    private AmbientStateSnapshot.VehicleObserved observed =
            AmbientStateSnapshot.VehicleObserved.EMPTY;

    /** 构造时初始 sessionId = 1（0 保留作「无效」哨兵）。 */
    public AmbientCommandMachine() {
        this.currentSessionId = 1L;
        this.nextRequestId = 1L;
    }

    // ---- 会话管理 ----

    /**
     * 开始新会话：生成新 sessionId，所有旧在场 ticket 失效为 DISCONNECTED（硬约束 §3）。
     */
    public void newSession() {
        disconnectAll();
        currentSessionId++;
        nextRequestId = 1L;
    }

    /** 读取当前 sessionId。 */
    public long currentSessionId() {
        return currentSessionId;
    }

    // ---- ticket 生命周期 ----

    /**
     * 发出一条命令，生成并注册 ticket，返回供适配器调用时携带。
     *
     * @param feature 本条命令的功能维度
     * @param zoneOrNull 分区（写分区类命令时非 null，总开关/音乐同步为 null）
     */
    public CommandTicket issue(AmbientFeature feature, AmbientZoneId zoneOrNull) {
        CommandTicket ticket = new CommandTicket(currentSessionId, nextRequestId++);
        inFlight.put(ticket, new AmbientStateSnapshot.InFlightCommand(ticket, feature, zoneOrNull));
        return ticket;
    }

    /**
     * 命令被接受（ACCEPTED）：ticket 仍留在 inFlight 等关联读回。
     * 不代表生效，仍需等 {@link #onReadback} 返回 MATCHES。
     */
    public void onAccepted(CommandTicket ticket) {
        if (ticket == null || ticket.sessionId != currentSessionId || !inFlight.containsKey(ticket)) {
            return;
        }
        acceptedTickets.add(ticket);
    }

    /**
     * 命令出现非 ACCEPTED 终态（FAILED / NO_PERMISSION / DOMAIN_UNKNOWN 等）：
     * 移出 inFlight，记入 recentEnds，不自动重试写入。
     */
    public void onFailed(CommandTicket ticket, CommandOutcome outcome) {
        if (!isMine(ticket)) return;
        AmbientStateSnapshot.InFlightCommand cmd = inFlight.remove(ticket);
        if (cmd != null) {
            acceptedTickets.remove(ticket);
            appendEnd(new AmbientStateSnapshot.CommandEnd(ticket, cmd.feature, outcome, null));
        }
    }

    /**
     * 读回到达：
     * <ul>
     *   <li>sessionId 不匹配 → 丢弃，不改 observed（硬约束 §4 / §5）。</li>
     *   <li>matchOrNull == UNATTRIBUTED → 不改 observed（硬约束 §4）。</li>
     *   <li>MATCHES 仅对仍在 inFlight 且已 ACCEPTED 的当前 session ticket 生效；关联 ticket 移出 inFlight。</li>
     *   <li>matchOrNull == MISMATCH → 关联 ticket 保持 inFlight 继续等（或超时）。</li>
     * </ul>
     *
     * @param reply    读取回执
     * @param newValue 读到的新值（MATCHES 时用于更新 observed，其他情况忽略）
     * @return 是否更新了 observed
     */
    public boolean onReadback(ReadReply reply, AmbientStateSnapshot.VehicleObserved newValue) {
        if (reply == null) return false;

        // 旧 session 迟到回调：丢弃
        if (reply.ticketOrNull != null
                && reply.ticketOrNull.sessionId != currentSessionId) {
            return false;
        }

        // UNATTRIBUTED：不改 observed
        if (reply.match == ReadbackMatch.UNATTRIBUTED) {
            return false;
        }

        if (reply.match == ReadbackMatch.MATCHES
                && reply.ticketOrNull != null
                && newValue != null
                && inFlight.containsKey(reply.ticketOrNull)
                && acceptedTickets.contains(reply.ticketOrNull)) {
            AmbientStateSnapshot.InFlightCommand cmd = inFlight.remove(reply.ticketOrNull);
            acceptedTickets.remove(reply.ticketOrNull);
            observed = newValue;
            appendEnd(new AmbientStateSnapshot.CommandEnd(
                    reply.ticketOrNull, cmd.feature,
                    CommandOutcome.ACCEPTED, ReadbackMatch.MATCHES));
            return true;
        }

        // MISMATCH：保持 inFlight 等超时
        return false;
    }

    /**
     * 超时处理：指定 ticket 移出 inFlight，记为 TIMEOUT 终局（硬约束 §2）。
     */
    public void onTimeout(CommandTicket ticket) {
        if (!isMine(ticket)) return;
        AmbientStateSnapshot.InFlightCommand cmd = inFlight.remove(ticket);
        if (cmd != null) {
            acceptedTickets.remove(ticket);
            appendEnd(new AmbientStateSnapshot.CommandEnd(
                    ticket, cmd.feature, CommandOutcome.TIMEOUT, null));
        }
    }

    /**
     * 断线：所有在场 ticket 立即失效为 DISCONNECTED（硬约束 §3）。
     * 迟到回调 sessionId 不匹配时 onReadback 自动丢弃（硬约束 §5）。
     */
    public void onDisconnected() {
        disconnectAll();
    }

    /**
     * 偏好保存失败：ticket 以 FAILED 终局，但**保留**「adapter 已同步接受」的事实
     * （{@link AmbientStateSnapshot.CommandEnd#adapterAccepted}），不声称车端已回滚。
     */
    public void onSaveFailed(CommandTicket ticket) {
        if (!isMine(ticket)) return;
        AmbientStateSnapshot.InFlightCommand cmd = inFlight.remove(ticket);
        if (cmd != null) {
            boolean accepted = acceptedTickets.remove(ticket);
            appendEnd(new AmbientStateSnapshot.CommandEnd(
                    ticket, cmd.feature, CommandOutcome.FAILED, null, accepted));
        }
    }

    /** 释放：清理所有 accepted 标记（ARCHITECTURE.md §2.24.5A）。 */
    public void clearAcceptedOnRelease() {
        acceptedTickets.clear();
    }

    // ---- 快照读取 ----

    /** 当前观测状态（只由关联读回 MATCHES 更新）。 */
    public AmbientStateSnapshot.VehicleObserved observed() {
        return observed;
    }

    /** 在场命令快照（不可变副本）。 */
    public Map<CommandTicket, AmbientStateSnapshot.InFlightCommand> inFlightSnapshot() {
        return Collections.unmodifiableMap(new HashMap<>(inFlight));
    }

    /** 终态回执快照（不可变副本）。 */
    public List<AmbientStateSnapshot.CommandEnd> recentEndsSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(recentEnds));
    }

    /** 在场 ticket 数量（供测试断言）。 */
    public int inFlightCount() {
        return inFlight.size();
    }

    // ---- 私有辅助 ----

    private boolean isMine(CommandTicket ticket) {
        return ticket != null && ticket.sessionId == currentSessionId;
    }

    private void disconnectAll() {
        Iterator<Map.Entry<CommandTicket, AmbientStateSnapshot.InFlightCommand>> it =
                inFlight.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<CommandTicket, AmbientStateSnapshot.InFlightCommand> entry = it.next();
            acceptedTickets.remove(entry.getKey());
            appendEnd(new AmbientStateSnapshot.CommandEnd(
                    entry.getKey(), entry.getValue().feature,
                    CommandOutcome.DISCONNECTED, null));
            it.remove();
        }
    }

    private void appendEnd(AmbientStateSnapshot.CommandEnd end) {
        recentEnds.add(end);
        if (recentEnds.size() > MAX_RECENT_ENDS) {
            recentEnds.remove(0);
        }
    }
}
