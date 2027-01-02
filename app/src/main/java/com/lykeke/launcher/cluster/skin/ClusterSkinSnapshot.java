package com.lykeke.launcher.cluster.skin;

import com.lykeke.launcher.desktop.CardStateMapper;

/**
 * 渲染协调器在非绘制阶段一次性填好的绘制快照（每帧复用同一个实例，字段原地更新）。
 *
 * <p>所有格式化文案、椭圆化道路名、动态单位/道路 x、功率条末端与百分比填充右端、胎压取色槽
 * 均已在 {@code syncSnapshot} 阶段算好；各绘制区读这里的现成值即可，draw 路径不再做
 * 字符串拼接、日期格式化、正则替换或文本截断。
 */
final class ClusterSkinSnapshot {

    boolean dayMode = true;
    boolean nightMode = false;
    boolean hasNav;
    boolean centerVisible;
    boolean tpmsVisible;

    String clockText = "";
    String speedText = "";

    String powerText = "-- kW";
    boolean drawPowerBar;
    float powerBarEndX = ClusterSkinFormat.POWER_ZERO_X;

    int navTurnKind = ClusterSkinFormat.TURN_RIGHT;
    String navNum = "";
    String navUnit = "";
    String navRoad = "";
    float navUnitX = ClusterSkinFormat.NAV_UNIT_ANCHOR_X;
    float navRoadX = ClusterSkinFormat.NAV_ROAD_ANCHOR_X;
    float navRoadMaxWidth = 480f;

    String battText = "--%";
    String fuelText = "--%";
    float battInnerRight = ClusterSkinGeometry.BATT_INNER_L;
    float battBarRight = ClusterSkinGeometry.BATT_BAR_L;
    float fuelBarRight = ClusterSkinGeometry.FUEL_BAR_L;

    int gearIndex = -1;

    final int[] tireLevels = new int[]{
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE,
            CardStateMapper.TIRE_OFFLINE
    };
    final int[] tireColorSlot = new int[4];
    final String[] tireText = new String[]{"--", "--", "--", "--"};
}
