package com.lykeke.launcher.mileage;

/**
 * 一次仪表里程摘要（不可变值对象）。
 *
 * <p>展示口径见架构文档 §2.4：总里程 + 小计里程 + 手刹 + 油量 + 点火档位。
 * 车速不展示（仪表盘本身有），续航归能量块，油耗本批次不做。
 *
 * <p>所有数值型字段用 -1 表示不可用，由文案层显示占位符，不编造 0。
 */
public final class MileageSnapshot {

    /** 未知/不可用取值：五个字段统一用 -1。 */
    public static final long UNKNOWN = -1L;

    /** 总里程，单位 km；{@link #UNKNOWN} 表示不可用。 */
    public final long totalMileage;

    /** 小计里程，单位 km；{@link #UNKNOWN} 表示不可用。 */
    public final long tripMileage;

    /** 手刹状态码（厂商 SDK 常量族）；{@link #UNKNOWN} 表示不可用。 */
    public final int handBrakeStatus;

    /** 油量百分比（0~100）；{@link #UNKNOWN} 表示不可用。 */
    public final int fuelLevel;

    /** 点火档位码（厂商 SDK 常量族）；{@link #UNKNOWN} 表示不可用。 */
    public final int accStatus;

    /**
     * @param totalMileage    总里程 km，-1 表示不可用
     * @param tripMileage     小计里程 km，-1 表示不可用
     * @param handBrakeStatus 手刹状态码，-1 表示不可用
     * @param fuelLevel       油量百分比，-1 表示不可用
     * @param accStatus       点火档位码，-1 表示不可用
     */
    public MileageSnapshot(long totalMileage, long tripMileage, int handBrakeStatus,
                           int fuelLevel, int accStatus) {
        this.totalMileage = totalMileage;
        this.tripMileage = tripMileage;
        this.handBrakeStatus = handBrakeStatus;
        this.fuelLevel = fuelLevel;
        this.accStatus = accStatus;
    }
}
