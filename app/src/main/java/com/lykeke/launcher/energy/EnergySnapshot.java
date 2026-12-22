package com.lykeke.launcher.energy;

/**
 * 一次能量状态摘要（不可变值对象）。
 *
 * <p>820A 厂商车控 SDK 没有「当前电量百分比」方法（见架构文档 §0.3 SOC 语义判定），
 * 因此本摘要记录的是电池提醒状态码与驱动模式，电量百分比不在其中。
 *
 * <p>续航三项只在插混车型上有值，纯电/燃油车型拿不到 PHEV 行驶信息，三项固定为 -1，
 * 由文案层显示占位符，不编造 0。
 */
public final class EnergySnapshot {

    /** 未知/不可用取值：电池状态、驱动模式、续航三项统一用 -1。 */
    public static final int UNKNOWN = -1;

    /** 电池提醒状态码（厂商 SDK 状态码，不是电量百分比）；{@link #UNKNOWN} 表示不可用。 */
    public final int batteryStatus;

    /** 电驱系统实际驱动模式码；{@link #UNKNOWN} 表示不可用。 */
    public final int driveMode;

    /** 纯电续航，单位 km；{@link #UNKNOWN} 表示非插混车型或不可用。 */
    public final int enduranceByEle;

    /** 纯油续航，单位 km；{@link #UNKNOWN} 表示非插混车型或不可用。 */
    public final int enduranceByFuel;

    /** 纯电续航占比（0.0~1.0）；{@link #UNKNOWN} 表示不可用。 */
    public final float enduranceElePct;

    /**
     * 非插混车型构造：续航三项统一置 {@link #UNKNOWN}。
     *
     * @param batteryStatus 电池提醒状态码，-1 表示不可用
     * @param driveMode     驱动模式码，-1 表示不可用
     */
    public EnergySnapshot(int batteryStatus, int driveMode) {
        this(batteryStatus, driveMode, UNKNOWN, UNKNOWN, UNKNOWN);
    }

    /**
     * 全字段构造（插混车型）。
     *
     * @param batteryStatus   电池提醒状态码，-1 表示不可用
     * @param driveMode       驱动模式码，-1 表示不可用
     * @param enduranceByEle  纯电续航 km，-1 表示不可用
     * @param enduranceByFuel 纯油续航 km，-1 表示不可用
     * @param enduranceElePct 纯电续航占比（0.0~1.0），-1 表示不可用
     */
    public EnergySnapshot(int batteryStatus, int driveMode, int enduranceByEle,
                          int enduranceByFuel, float enduranceElePct) {
        this.batteryStatus = batteryStatus;
        this.driveMode = driveMode;
        this.enduranceByEle = enduranceByEle;
        this.enduranceByFuel = enduranceByFuel;
        this.enduranceElePct = enduranceElePct;
    }
}
