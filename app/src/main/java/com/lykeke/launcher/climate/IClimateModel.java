package com.lykeke.launcher.climate;

/**
 * 空调界面状态机契约（见 docs/ARCHITECTURE.md 2.3 节）。
 *
 * <p>界面（UI 层）只通过本接口读状态与下发操作，不允许直接持有可变字段。
 * 实现类位于 domain 层：无真实数据源时进入演示态，接口不变。
 */
public interface IClimateModel {

    /** 界面只读这一份快照；返回的是不可变对象，可安全缓存。 */
    ClimateState getState();

    void setPower(boolean on);

    /** 主驾温度，单位摄氏度，范围 16.0 ~ 30.0，步进 0.5，超范围钳制。 */
    void setDriverTemp(float c);

    /** 副驾温度，单位摄氏度，范围 16.0 ~ 30.0，步进 0.5，超范围钳制。 */
    void setPassengerTemp(float c);

    /** 风扇档位 0 ~ 7，超范围钳制。 */
    void setFanLevel(int level);

    void setAc(boolean on);

    void setAuto(boolean on);

    /** 双区同步：开启后副驾温度跟随主驾。 */
    void setSync(boolean on);

    /** 循环模式：true 内循环，false 外循环。 */
    void setCirculation(boolean inner);

    void setDefrostFront(boolean on);

    void setDefrostRear(boolean on);

    /** 座椅加热档位；zone: {@link ClimateState#ZONE_DRIVER} / {@link ClimateState#ZONE_PASSENGER}。 */
    void setSeatHeat(int zone, int level);

    /** 座椅通风档位；zone: {@link ClimateState#ZONE_DRIVER} / {@link ClimateState#ZONE_PASSENGER}。 */
    void setSeatVent(int zone, int level);

    /**
     *
     * <p>与 {@link #setMaxAc(boolean)} <b>互斥</b>：开节能自动关最大制冷，反之亦然。
     * 规则实现在 {@link ClimateState} 的构造期，不散落在各 setter 里。
     */
    void setEco(boolean on);

    /** 最大制冷开关；开启期间吹风模式固定为吹面（见 {@link #setEco(boolean)}）。 */
    void setMaxAc(boolean on);

    /** 吹风模式，取值 {@link ClimateState#BLOW_MIN} ~ {@link ClimateState#BLOW_MAX}，越界钳制。 */
    void setBlowMode(int mode);

    /** 注册监听；新注册者立刻拿到当前状态快照。 */
    void addListener(ClimateListener l);

    /** 页面销毁时必须能摘掉自己，否则回调会指向已释放的视图。 */
    void removeListener(ClimateListener l);

    /**
     * 当前是否演示态：没有接入任何真实车辆信号源，界面数值为本地演示值。
     *
     * <p>UI 层据此打「演示数据」角标，不自己判断数据源对象。
     */
    boolean isDemoMode();

    /** 空调面板状态变化回调。 */
    interface ClimateListener {
        /** @param state 变更后的全新不可变快照 */
        void onClimateChanged(ClimateState state);
    }
}
