package com.lykeke.launcher.lighting;

/**
 * 一次灯光设备开闭摘要（不可变值对象）。
 *
 * <p>取用户最关心的 6 个设备（架构文档 §2.6）：近光 / 远光 / 前雾 / 后雾 / 日行 / 双闪。
 * 转向灯不在厂商 SDK 的设备枚举内，无法读取，故不在此摘要中。
 *
 * <p>六个字段都是布尔值，没有「未知」态：读不到就整块不可用（源返回 null），
 * 不用默认 false 冒充「全关」。
 */
public final class LightingSnapshot {

    /** 近光灯是否点亮。 */
    public final boolean dippedBeamOn;

    /** 远光灯是否点亮。 */
    public final boolean mainBeamOn;

    /** 前雾灯是否点亮。 */
    public final boolean frontFogOn;

    /** 后雾灯是否点亮。 */
    public final boolean rearFogOn;

    /** 日行灯是否点亮。 */
    public final boolean daytimeRunningOn;

    /** 双闪灯是否点亮。 */
    public final boolean hazardFlasherOn;

    /**
     * @param dippedBeamOn     近光灯
     * @param mainBeamOn       远光灯
     * @param frontFogOn       前雾灯
     * @param rearFogOn        后雾灯
     * @param daytimeRunningOn 日行灯
     * @param hazardFlasherOn  双闪灯
     */
    public LightingSnapshot(boolean dippedBeamOn, boolean mainBeamOn, boolean frontFogOn,
                            boolean rearFogOn, boolean daytimeRunningOn, boolean hazardFlasherOn) {
        this.dippedBeamOn = dippedBeamOn;
        this.mainBeamOn = mainBeamOn;
        this.frontFogOn = frontFogOn;
        this.rearFogOn = rearFogOn;
        this.daytimeRunningOn = daytimeRunningOn;
        this.hazardFlasherOn = hazardFlasherOn;
    }

    /** 六灯是否全灭（文案层判断「全关」用；null 不参与，避免与不可用混淆）。 */
    public boolean allOff() {
        return !dippedBeamOn && !mainBeamOn && !frontFogOn
                && !rearFogOn && !daytimeRunningOn && !hazardFlasherOn;
    }
}
