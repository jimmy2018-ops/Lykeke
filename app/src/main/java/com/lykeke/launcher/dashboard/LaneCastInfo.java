package com.lykeke.launcher.dashboard;

/**
 * 一条车道信息（不可变值对象，domain 层）。
 *
 * <p><b>只透传不解释</b>：{@code laneType} / {@code laneStatus} 的枚举含义高德未公开定义，
 * 本工程不编造映射，原值透传给仪表，由仪表侧自己解释。
 */
public final class LaneCastInfo {

    /** 车道序号（1 起，从左到右）。 */
    public final int laneNumber;

    /** 车道类型（沿用高德广播原值，本工程不翻译）。 */
    public final int laneType;

    /** 车道状态（沿用高德广播原值：0 普通 / 非 0 推荐等）。 */
    public final int laneStatus;

    public LaneCastInfo(int laneNumber, int laneType, int laneStatus) {
        this.laneNumber = laneNumber;
        this.laneType = laneType;
        this.laneStatus = laneStatus;
    }
}
