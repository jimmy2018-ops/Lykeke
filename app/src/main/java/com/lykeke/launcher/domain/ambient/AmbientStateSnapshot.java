package com.lykeke.launcher.domain.ambient;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 氛围灯不可变快照：preferences / observed / inFlight / recentEnds。
 *
 * <p>每次变化返回新实例，旧快照不可变；不含任何可变字段。
 * 参见 ARCHITECTURE.md §2.24.3。
 */
public final class AmbientStateSnapshot {

    /** 持久化的用户偏好意图（本阶段为 null——本阶段不实现偏好存储）。 */
    public final UserPreferences preferences;

    /** 最近一次从车端读回的真实状态；无读回时为 {@link VehicleObserved#EMPTY}。 */
    public final VehicleObserved observed;

    /** 进行中的命令（按 ticket）；已结束（含 TIMEOUT / DISCONNECTED）不在集内。 */
    public final Map<CommandTicket, InFlightCommand> inFlight;

    /** 最近若干条已结束命令的终态回执（有界）。 */
    public final List<CommandEnd> recentEnds;

    public AmbientStateSnapshot(
            UserPreferences preferences,
            VehicleObserved observed,
            Map<CommandTicket, InFlightCommand> inFlight,
            List<CommandEnd> recentEnds) {
        this.preferences = preferences;
        this.observed = observed != null ? observed : VehicleObserved.EMPTY;
        this.inFlight = Collections.unmodifiableMap(
                new java.util.HashMap<>(inFlight != null ? inFlight
                        : Collections.<CommandTicket, InFlightCommand>emptyMap()));
        this.recentEnds = Collections.unmodifiableList(
                new java.util.ArrayList<>(recentEnds != null ? recentEnds
                        : Collections.<CommandEnd>emptyList()));
    }

    /** 空快照：无偏好、无观测、无在场命令、无终态。 */
    public static AmbientStateSnapshot empty() {
        return new AmbientStateSnapshot(
                null, VehicleObserved.EMPTY,
                Collections.<CommandTicket, InFlightCommand>emptyMap(),
                Collections.<CommandEnd>emptyList());
    }

    // ---- nested value types ----

    /**
     * 用户偏好意图（持久化意图，与车端真实状态无关）。
     *
     * <p>masterOn 为 Boolean（nullable）以区分「未设置」（null）与显式 false。
     *
     * <p>分区值采用以 {@link AmbientZoneId} 为键的不可变映射，不假设分区数量
     * （§2.24.5A：多分区键无碰撞、不另建并行偏好模型）。
     */
    public static final class UserPreferences {

        /** 总开关意图；null = 未设置，false = 显式关。 */
        public final Boolean masterOn;

        /** 分区颜色意图（仅含已设置项）。 */
        public final Map<AmbientZoneId, DomainIntValue> colors;

        /** 分区亮度意图（仅含已设置项）。 */
        public final Map<AmbientZoneId, DomainIntValue> brightnesses;

        /** 分区开关意图（仅含已设置项）。 */
        public final Map<AmbientZoneId, Boolean> zonePowers;

        /** 音乐同步意图（仅含已设置项）。 */
        public final DomainIntValue musicSync;

        public UserPreferences(
                Boolean masterOn,
                Map<AmbientZoneId, DomainIntValue> colors,
                Map<AmbientZoneId, DomainIntValue> brightnesses,
                Map<AmbientZoneId, Boolean> zonePowers,
                DomainIntValue musicSync) {
            this.masterOn = masterOn;
            this.colors = Collections.unmodifiableMap(
                    colors != null ? colors : Collections.<AmbientZoneId, DomainIntValue>emptyMap());
            this.brightnesses = Collections.unmodifiableMap(
                    brightnesses != null ? brightnesses
                            : Collections.<AmbientZoneId, DomainIntValue>emptyMap());
            this.zonePowers = Collections.unmodifiableMap(
                    zonePowers != null ? zonePowers
                            : Collections.<AmbientZoneId, Boolean>emptyMap());
            this.musicSync = musicSync != null ? musicSync : DomainIntValue.unknown();
        }

        /** 该分区已设置的意图颜色；未设置返回 unknown。 */
        public DomainIntValue colorOf(AmbientZoneId zone) {
            DomainIntValue v = zone == null ? null : colors.get(zone);
            return v != null ? v : DomainIntValue.unknown();
        }

        /** 该分区已设置的意图亮度；未设置返回 unknown。 */
        public DomainIntValue brightnessOf(AmbientZoneId zone) {
            DomainIntValue v = zone == null ? null : brightnesses.get(zone);
            return v != null ? v : DomainIntValue.unknown();
        }

        /** 该分区已设置的意图开关；未设置返回 null。 */
        public Boolean zonePowerOf(AmbientZoneId zone) {
            return zone == null ? null : zonePowers.get(zone);
        }
    }

    /**
     * 车端观测状态（读回唯一来源；迟到 UNATTRIBUTED 读回不得改动本类对应的当前值）。
     */
    public static final class VehicleObserved {
        public static final VehicleObserved EMPTY = new VehicleObserved(
                DomainIntValue.unknown(), DomainIntValue.unknown());

        /** 总开关观测值；未读回为 unknown。 */
        public final DomainIntValue masterPower;
        /** 颜色观测值（分区维度的完整观测表后续阶段按需扩展）；未读回为 unknown。 */
        public final DomainIntValue color;

        public VehicleObserved(DomainIntValue masterPower, DomainIntValue color) {
            this.masterPower = masterPower;
            this.color = color;
        }
    }

    /**
     * 进行中的命令：发出且尚未终局（未 TIMEOUT / DISCONNECTED）。
     */
    public static final class InFlightCommand {
        public final CommandTicket ticket;
        public final AmbientFeature feature;
        public final AmbientZoneId zoneOrNull;

        public InFlightCommand(
                CommandTicket ticket, AmbientFeature feature, AmbientZoneId zoneOrNull) {
            this.ticket = ticket;
            this.feature = feature;
            this.zoneOrNull = zoneOrNull;
        }
    }

    /**
     * 已结束命令的终态回执（有界，供 UI 展示末次失败原因，不覆盖偏好）。
     */
    public static final class CommandEnd {
        public final CommandTicket ticket;
        public final AmbientFeature feature;
        public final CommandOutcome outcome;
        public final ReadbackMatch matchOrNull;

        /**
         * adapter 是否已同步返回 {@code ACCEPTED}（即使随后偏好保存失败）。
         *
         * <p>§2.24.5A：存储失败要返回明确 {@code FAILED}，同时**保留「adapter 已接受」
         * 这一事实**，不声称车端已回滚。本字段就是那条事实的记录位。
         */
        public final boolean adapterAccepted;

        public CommandEnd(
                CommandTicket ticket, AmbientFeature feature,
                CommandOutcome outcome, ReadbackMatch matchOrNull) {
            this(ticket, feature, outcome, matchOrNull, false);
        }

        public CommandEnd(
                CommandTicket ticket, AmbientFeature feature,
                CommandOutcome outcome, ReadbackMatch matchOrNull,
                boolean adapterAccepted) {
            this.ticket = ticket;
            this.feature = feature;
            this.outcome = outcome;
            this.matchOrNull = matchOrNull;
            this.adapterAccepted = adapterAccepted;
        }
    }
}
