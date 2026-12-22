package com.lykeke.launcher.climate;

/**
 *
 * <p>它是「快速模式」的<b>唯一表示</b>：7 个预设与 3 个自定义槽存的、
 * 回读的，都是这一个类型。字段只收「一键可下发的空调本体」，不包含座椅与循环，
 * 免得同一份档位出现两种形态。
 *
 * <p>温度、风量、吹风模式在构造期统一钳制到契约区间（与 {@link ClimateState}
 * 同一套钳制函数），因此任何来源造出来的组合都落在合法范围内。
 *
 * <p>{@code nameRes} 是展示名的字符串资源 id；业务层只持有 id，不落用户文案，
 * 由界面负责取本地化文字。预设的 {@code nameRes} 非 0，自定义槽的为 0
 * （自定义槽由界面按槽位号起名，不预先占一份文案）。
 */
public final class ClimatePreset {

    /** 自定义槽没有预设名；界面按槽位号显示。 */
    public static final int NO_NAME = 0;

    private final int nameRes;
    private final boolean power;
    private final float driverTemp;
    private final float passengerTemp;
    private final int fanLevel;
    private final boolean ac;
    private final int blowMode;

    /**
     * @param nameRes       展示名字符串资源 id；自定义槽传 {@link #NO_NAME}
     * @param power         空调总开关
     * @param driverTemp    主驾温度（摄氏度），构造期钳制到 16.0 ~ 30.0
     * @param passengerTemp 副驾温度（摄氏度），构造期钳制
     * @param fanLevel      风量档位 0 ~ 7，构造期钳制
     * @param ac           压缩机开关
     * @param blowMode      吹风模式，构造期钳制到 {@link ClimateState#BLOW_MIN} ~ {@link ClimateState#BLOW_MAX}
     */
    public ClimatePreset(int nameRes, boolean power, float driverTemp, float passengerTemp,
                         int fanLevel, boolean ac, int blowMode) {
        this.nameRes = nameRes;
        this.power = power;
        this.driverTemp = ClimateState.clampTemp(driverTemp);
        this.passengerTemp = ClimateState.clampTemp(passengerTemp);
        this.fanLevel = ClimateState.clampFan(fanLevel);
        this.ac = ac;
        this.blowMode = ClimateState.clampBlow(blowMode);
    }

    /** 展示名字符串资源 id；自定义槽为 {@link #NO_NAME}。 */
    public int nameRes() {
        return nameRes;
    }

    public boolean power() {
        return power;
    }

    public float driverTemp() {
        return driverTemp;
    }

    public float passengerTemp() {
        return passengerTemp;
    }

    public int fanLevel() {
        return fanLevel;
    }

    public boolean ac() {
        return ac;
    }

    public int blowMode() {
        return blowMode;
    }

    /** 自定义槽：只关心档位组合，不看名字。 */
    public boolean isCustom() {
        return nameRes == NO_NAME;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ClimatePreset)) {
            return false;
        }
        ClimatePreset p = (ClimatePreset) o;
        return power == p.power
                && Float.compare(driverTemp, p.driverTemp) == 0
                && Float.compare(passengerTemp, p.passengerTemp) == 0
                && fanLevel == p.fanLevel
                && ac == p.ac
                && blowMode == p.blowMode;
    }

    @Override
    public int hashCode() {
        int h = power ? 1 : 0;
        h = h * 31 + Float.floatToIntBits(driverTemp);
        h = h * 31 + Float.floatToIntBits(passengerTemp);
        h = h * 31 + fanLevel;
        h = h * 31 + (ac ? 1 : 0);
        h = h * 31 + blowMode;
        return h;
    }

    @Override
    public String toString() {
        return "ClimatePreset{power=" + power
                + ", driverTemp=" + driverTemp
                + ", passengerTemp=" + passengerTemp
                + ", fanLevel=" + fanLevel
                + ", ac=" + ac
                + ", blowMode=" + blowMode
                + '}';
    }
}
