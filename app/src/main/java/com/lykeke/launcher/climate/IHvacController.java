package com.lykeke.launcher.climate;

/**
 * 空调同步框架契约（domain 层）。
 *
 * <p>把空调面板的全部操作收敛成一份与界面无关的整数契约：界面只调这里的方法、
 * 只读 {@link #getState()} 快照，不碰存储、不判系统版本、不碰任何车控 API。
 *
 * <p>温度一律用「0.1 ℃ 整数」表达：22.0 ℃ → 220，22.5 ℃ → 225。
 * 面板是 0.5 ℃ 步进，用整数表达既无损，也不用跨层传浮点。
 *
 * <p>分档降级：{@link #getTier()} 用能力门判定基础能力
 * （{@link com.lykeke.launcher.domain.ICapabilityGate#FEATURE_BASE}）。
 * 能力缺失时面板整体置灰并显示 {@link #unavailableReason()}，不做静默失灵。
 *
 * <p>本批次<b>不做真车控</b>：{@code android.car} 需要平台签名，本工程不引入，
 * 只维护本地状态 + 演示态；后续接入真实信号源时 {@link #getTier()} 自动升到
 * {@link #TIER_LIVE}，本契约与界面都不用改。
 */
public interface IHvacController {

    // ---- 循环模式取值 ----

    /** 外循环。 */
    int CIRCULATION_OUTER = 0;
    /** 内循环。 */
    int CIRCULATION_INNER = 1;

    // ---- 吹风模式取值（按实车面板的常见档位排列） ----
    //
    // 吹风模式搬进了状态快照（与其余 14 个字段同一份真相、同一套落盘），
    // 若这里再写一遍字面量，就会出现「界面按 0~4 画、快照按另一套存」的第二份真相。
    // 常量名保留是为了不动既有调用方与那组单测。

    /** 吹面。 */
    int BLOWING_FACE = ClimateState.BLOW_FACE;
    /** 吹面 + 吹脚。 */
    int BLOWING_FACE_FEET = ClimateState.BLOW_FACE_FEET;
    /** 吹脚。 */
    int BLOWING_FEET = ClimateState.BLOW_FEET;
    /** 吹脚 + 除霜。 */
    int BLOWING_FEET_DEFROST = ClimateState.BLOW_FEET_DEFROST;
    /** 除霜。 */
    int BLOWING_DEFROST = ClimateState.BLOW_DEFROST;
    /** 吹风模式下限。 */
    int BLOWING_MIN = ClimateState.BLOW_MIN;
    /** 吹风模式上限。 */
    int BLOWING_MAX = ClimateState.BLOW_MAX;


    /** 节能（ECO）档位，用于 {@link #partAvailable(int)}。 */
    int PART_ECO = 1;
    /** 最大制冷档位，用于 {@link #partAvailable(int)}。 */
    int PART_MAX_AC = 2;
    /** 吹风模式档位，用于 {@link #partAvailable(int)}。 */
    int PART_BLOW = 3;

    // ---- 温度换算口径（0.1 ℃ 整数） ----

    /** 温度下限 16.0 ℃。 */
    int TEMP_TENTHS_MIN = 160;
    /** 温度上限 30.0 ℃。 */
    int TEMP_TENTHS_MAX = 300;
    /** 温度步进 0.5 ℃。 */
    int TEMP_TENTHS_STEP = 5;

    // ---- 能力分档 ----

    /** 能力门判定不可用：面板保留但整体置灰，给出 {@link #unavailableReason()}。 */
    int TIER_UNSUPPORTED = 0;
    /** 基础能力可用，但没有真实车辆信号源：本地状态 + 演示态。 */
    int TIER_DEMO = 1;
    /** 基础能力可用，且已注入真实车辆信号源。 */
    int TIER_LIVE = 2;

    // ---- 派单指定的契约面（签名不得改动） ----

    /** 主驾温度，单位 0.1 ℃（220 表示 22.0 ℃）。 */
    int getTempDriver();

    /** 副驾温度，单位 0.1 ℃。 */
    int getTempPassenger();

    /** 风量档位 0 ~ 7。 */
    int getFanSpeed();

    /** 吹风模式，取值 {@link #BLOWING_FACE} ~ {@link #BLOWING_DEFROST}。 */
    int getBlowingMode();

    /** 循环模式，取值 {@link #CIRCULATION_OUTER} / {@link #CIRCULATION_INNER}。 */
    int getCirculation();

    /** 前除霜是否开启。 */
    boolean isDefrostFront();

    /** 后除霜是否开启。 */
    boolean isDefrostRear();

    /** 设置主驾温度，单位 0.1 ℃，越界钳制、吸附到 0.5 ℃ 刻度。 */
    void setTempDriver(int temp);

    /** 设置副驾温度，单位 0.1 ℃，越界钳制、吸附到 0.5 ℃ 刻度。 */
    void setTempPassenger(int temp);

    /** 设置风量档位 0 ~ 7，越界钳制。 */
    void setFanSpeed(int speed);

    /** 翻转 AC 开关。 */
    void toggleAc();

    /** 翻转内外循环。 */
    void toggleCirculation();

    /** 翻转前除霜。 */
    void toggleDefrostFront();

    /** 翻转后除霜。 */
    void toggleDefrostRear();

    // ---- 面板扩展面 ----
    // 契约只给了动作，界面还要把「当前是什么状态」画出来，以下成员为渲染与
    // 座椅 / 吹风模式 / 能力分档所必需；派单指定的 14 个方法签名保持原样。

    /** 当前完整快照（温度 / 风量 / AC / AUTO / 同步 / 循环 / 除霜 / 四座椅档位）。 */
    ClimateState getState();

    /** 当前能力分档：{@link #TIER_UNSUPPORTED} / {@link #TIER_DEMO} / {@link #TIER_LIVE}。 */
    int getTier();

    /** 不可用原因（人话文案）；可用时返回空串。 */
    String unavailableReason();

    /** 空调总开关状态。 */
    void setPower(boolean on);

    /** 直接设置 AC 开关（{@link #toggleAc()} 的幂等版本）。 */
    void setAc(boolean on);

    /** 直接设置 AUTO 开关。 */
    void setAuto(boolean on);

    /** 直接设置双区同步：开启后副驾温度跟随主驾。 */
    void setSync(boolean on);

    /** 设置吹风模式，越界钳制。 */
    void setBlowingMode(int mode);


    /** 节能（ECO）当前是否开启。 */
    boolean isEco();

    /**
     * 节能（ECO）开关，与最大制冷<b>互斥</b>：开节能自动关最大制冷。
     *
     * <p>互斥规则本身写在 {@link ClimateState} 的构造期（一处），本方法只下发用户意图。
     */
    void setEco(boolean on);

    /** 最大制冷当前是否开启。 */
    boolean isMaxAc();

    /** 最大制冷开关；开启期间吹风模式固定为吹面，见 {@link ClimateState}。 */
    void setMaxAc(boolean on);

    /**
     *
     * <p>判据：基础能力门可用 <b>且</b> 该字段的厂商写方法确实存在。
     * 写方法是否存在由 data 层探测（{@code climate/} 不写一行反射），
     * 因此本方法本身不含任何 {@code Class.forName}。
     *
     * <p>不可用时界面<b>置灰但不隐藏</b>：这一档是「这台车有没有」，不是「这一刻能不能点」，
     * 藏起来会让用户以为本工程忘了做。
     *
     * @param part {@link #PART_ECO} / {@link #PART_MAX_AC} / {@link #PART_BLOW}
     * @return true 表示这一档可以真下发
     */
    boolean partAvailable(int part);

    /** 某一档位不可用的人话原因；可用时返回空串。 */
    String partReason(int part);

    /** 座椅加热档位 0 ~ 3；zone: {@link ClimateState#ZONE_DRIVER} / {@link ClimateState#ZONE_PASSENGER}。 */
    void setSeatHeat(int zone, int level);

    /** 座椅通风档位 0 ~ 3；zone: {@link ClimateState#ZONE_DRIVER} / {@link ClimateState#ZONE_PASSENGER}。 */
    void setSeatVent(int zone, int level);

    /** 注册监听；新注册者立刻收到一次 {@link HvacListener#onHvacChanged()}。 */
    void addListener(HvacListener l);

    /** 页面销毁时必须能摘掉自己，否则回调会指向已释放的视图。 */
    void removeListener(HvacListener l);

    /**
     * 空调状态变化回调。
     *
     * <p>不传快照：状态字段多且都要按需渲染，界面回调里直接调 getter / getState()
     * 拉一次即可，避免同一份状态出现两份表示。
     */
    interface HvacListener {
        /** 状态已变更，调用方应重新读取快照并刷新界面。 */
        void onHvacChanged();
    }
}
