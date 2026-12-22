package com.lykeke.launcher.amap;

/**
 * 高德地图车机版联动契约接口。
 * 遵循三层架构隔离，向上层 UI 提供高德导航信息与日夜模式监听能力。
 */
public interface IAmapBridge {

    void startListening();

    void stopListening();

    void registerGuideListener(GuideListener listener);

    void unregisterGuideListener(GuideListener listener);

    void registerTmcListener(TmcListener listener);

    void unregisterTmcListener(TmcListener listener);

    interface GuideListener {
        /**
         * 实时导航引导信息更新。
         *
         * @param curRoad    当前行驶路名
         * @param nextRoad   下一转向路名
         * @param iconType   下一转向图标代码
         * @param remainDist 剩余距离（米）
         * @param remainTime 剩余时间（秒）
         */
        void onGuideUpdate(String curRoad, String nextRoad, int iconType, int remainDist, int remainTime);

        /**
         * 车道线状态指示更新。
         *
         * @param laneCount  车道总数
         * @param laneTypes  各车道类型/动作图标代码数组
         * @param laneStatus 各车道推荐状态（1: 推荐, 0: 普通）
         */
        void onDriveWayUpdate(int laneCount, int[] laneTypes, int[] laneStatus);

        /**
         * 高德日夜模式广播同步。
         *
         * @param dayNightMode 0: 日间模式, 1: 夜间模式
         */
        void onDayNightModeChanged(int dayNightMode);
    }

    /**
     * 路况色带（TMC）段的监听者。
     *
     * <p>单独一个接口而不是塞进 {@link GuideListener}：引导监听者有三个，
     * 其中只有 HUD 关心路况色带，往既有接口加方法等于改三处与 HUD 无关的类。
     */
    interface TmcListener {
        /**
         * 高德 TMC 路况段更新。
         *
         * @param segCount 段数；与 levels 长度一致，用于 levels 为空时的日志
         * @param levels   路况段的**原始整数序列直译**，等级语义与钳制由消费方 hud/Tmc.normalize 负责
         */
        void onTmcUpdate(int segCount, int[] levels);
    }
}
