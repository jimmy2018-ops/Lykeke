package com.lykeke.launcher.energy;

import com.lykeke.launcher.desktop.CardRowMapper;
import com.lykeke.launcher.domain.AlertSource;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.domain.AlertTextSource;

/**
 * 电池状态码告警源：把厂商电池提醒状态码接进告警浮层（纯 Java，零 android import）。
 *
 * <p>判级口径来自 {@code docs/告警源盘点与仲裁契约.md} §1.5：
 * <ul>
 *   <li>{@code BATTERY_CHARGE_ERROR(5)} → {@link AlertState#WARN}（充电异常）；</li>
 *   <li>充电中 / 已充满 / 状态码不可用（-1）/ 未知码 → <b>不浮带</b>。</li>
 * </ul>
 *
 * <p><b>状态码常量只认 {@link CardRowMapper} 这一处</b>：它是全工程唯一的
 * 「厂商码 → 界面语义」翻译点，本类不另写一份数值，避免两处常量各说各话。
 *
 * <p><b>不编危险档</b>：厂商语义里只有「充电异常」这一条提醒，没有可对应
 * {@link AlertState#DANGER} 的状态码；本类不凭空造一个 danger 映射。
 *
 * <p><b>本类不判浮不浮</b>：只回答「电池此刻报什么等级的告警」。优先级、滞回、
 * 最短显示全部在 {@code domain/AlertAggregator}——单一所有者。
 *
 * <p>线程：{@link #sample(long)} 只读 {@link EnergySignalSource} 的快照（无状态、幂等），
 * 由接线方在主线程调用。
 */
public final class BatteryAlertSource implements AlertSource {

    /** 来源标识：优先级表的第三位。 */
    public static final String ID = "battery";

    /**
     * 「查看」动作标识。
     *
     * <p>非 null 即意味着带上那枚动作片可获焦（§4A.8：带默认不进主焦点链，
     * 唯一可选站是「查看」）。动作指向哪里由 UI 层按这个串决定，本层只给标识。
     */
    public static final String ACTION_OPEN = "open:battery";

    private final EnergySignalSource source;
    private final AlertTextSource texts;

    /**
     * @param source 能量信号源；null 时恒不报
     * @param texts  文案来源；null 时退回 {@link AlertTextSource#empty()}（只出判定不出文案）
     */
    public BatteryAlertSource(EnergySignalSource source, AlertTextSource texts) {
        this.source = source;
        this.texts = texts != null ? texts : AlertTextSource.empty();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public AlertState sample(long nowMs) {
        EnergySnapshot snapshot = readSnapshot();
        if (snapshot == null) {
            return AlertState.none();
        }
        int level = levelOf(snapshot.batteryStatus);
        if (level == AlertState.NONE) {
            return AlertState.none();
        }
        return AlertState.of(level, ID,
                texts.value(ID, snapshot.batteryStatus),
                texts.detail(ID, level, snapshot.batteryStatus),
                ACTION_OPEN, nowMs, AlertState.DEFAULT_TTL_MS);
    }

    /**
     * 电池提醒状态码 → 告警等级。
     *
     * @param batteryStatus 厂商提醒状态码，{@link EnergySnapshot#UNKNOWN} 表示不可用
     * @return {@link AlertState#WARN}（充电异常）或 {@link AlertState#NONE}
     */
    static int levelOf(int batteryStatus) {
        switch (batteryStatus) {
            case CardRowMapper.BATTERY_CHARGE_ERROR:
                return AlertState.WARN;
            default:
                return AlertState.NONE;
        }
    }

    /** 读一次快照；源为 null 或读抛异常按不可用处理，不把异常抛给聚合器。 */
    private EnergySnapshot readSnapshot() {
        if (source == null) {
            return null;
        }
        try {
            return source.readSnapshot();
        } catch (RuntimeException e) {
            // 来源坏了按「这一来源没有告警」处理：宁可少一条带，也不让异常杀掉调用方的采样链
            return null;
        }
    }
}
