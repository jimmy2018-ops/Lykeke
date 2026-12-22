package com.lykeke.launcher.hud;

/**
 * HUD 的可调项（不可变值对象，纯 Java，可在 JVM 上直接单测）。
 *
 * <p>差距表 #85 补的三样：<b>亮度</b>、<b>限速校正</b>、<b>扩展项</b>。
 * 三样都只有一个真值，钳制与步进规则只写在这里；设置页、落盘、下发三方都调本类，
 * 谁都不许自己再写一遍范围判定。
 *
 * <p><b>范围与默认值</b>（每个值都写明为什么是这个数）：
 * <table border="1">
 *   <caption>三档取值</caption>
 *   <tr><th>项</th><th>范围</th><th>步进</th><th>默认</th><th>理由</th></tr>
 *   <tr><td>亮度</td><td>{@value #BRIGHTNESS_MIN}~{@value #BRIGHTNESS_MAX}</td>
 *       <td>{@value #BRIGHTNESS_STEP}</td><td>{@value #BRIGHTNESS_DEFAULT}</td>
 *       <td>下限不取 0：0 等于把 HUD 关掉，用户会以为设备坏了；上限 100 是绝大多数
 *           给一个中值等于「不亮不暗」，用户装上去第一眼不会觉得被改过。</td></tr>
 *   <tr><td>限速校正</td><td>{@value #SPEED_ADJ_MIN}~{@value #SPEED_ADJ_MAX} km/h</td>
 *       <td>1</td><td>{@value #SPEED_ADJ_DEFAULT}</td>
 *       <td>车速表本身有 ±5% 误差，40 km/h 上就是 ±2；给 ±10 已经够覆盖到 200 km/h，
 *           再大就不是校正而是改表了。默认 0 = 不校正，与没有这项功能时完全一致。</td></tr>
 *   <tr><td>扩展项</td><td>开 / 关</td><td>—</td><td>关</td>
 *       <td>扩展项要 HUD 固件支持才有意义，默认关掉 = 升级后行为不变；
 *           用户在自己的 HUD 上打开才下发。</td></tr>
 * </table>
 *
 * <p><b>越界值一律钳到边界</b>而不是抛异常：这值来自用户按键连点与落盘脏数据，
 * 因一个越界数字让设置页崩掉是不划算的。
 */
public final class HudPrefs {

    /** 亮度下限：0 等于关屏，不放进可选范围。 */
    public static final int BRIGHTNESS_MIN = 10;
    /** 亮度上限。 */
    public static final int BRIGHTNESS_MAX = 100;
    /** 亮度步进。 */
    public static final int BRIGHTNESS_STEP = 10;
    /** 亮度默认值：中值，不亮不暗。 */
    public static final int BRIGHTNESS_DEFAULT = 60;

    /** 限速校正下限（km/h）。 */
    public static final int SPEED_ADJ_MIN = -10;
    /** 限速校正上限（km/h）。 */
    public static final int SPEED_ADJ_MAX = 10;
    /** 限速校正默认值：0 = 不校正。 */
    public static final int SPEED_ADJ_DEFAULT = 0;
    /** 限速校正步进（km/h）。 */
    public static final int SPEED_ADJ_STEP = 1;

    private static final HudPrefs DEFAULTS =
            new HudPrefs(BRIGHTNESS_DEFAULT, SPEED_ADJ_DEFAULT, false);

    private final int brightness;
    private final int speedAdjust;
    private final boolean extended;

    private HudPrefs(int brightness, int speedAdjust, boolean extended) {
        this.brightness = brightness;
        this.speedAdjust = speedAdjust;
        this.extended = extended;
    }

    /** 出厂默认：亮度中值、不校正、扩展项关。 */
    public static HudPrefs defaults() {
        return DEFAULTS;
    }

    /**
     * 造一份可调项；越界值钳到边界。
     *
     * @param brightness  亮度，钳到 {@link #BRIGHTNESS_MIN}~{@link #BRIGHTNESS_MAX}
     * @param speedAdjust 限速校正（km/h），钳到 {@link #SPEED_ADJ_MIN}~{@link #SPEED_ADJ_MAX}
     * @param extended    是否下发扩展项
     */
    public static HudPrefs of(int brightness, int speedAdjust, boolean extended) {
        return new HudPrefs(clampBrightness(brightness), clampSpeedAdjust(speedAdjust), extended);
    }

    /** 亮度钳制（唯一口径）。 */
    public static int clampBrightness(int value) {
        return Math.max(BRIGHTNESS_MIN, Math.min(BRIGHTNESS_MAX, value));
    }

    /** 限速校正钳制（唯一口径）。 */
    public static int clampSpeedAdjust(int value) {
        return Math.max(SPEED_ADJ_MIN, Math.min(SPEED_ADJ_MAX, value));
    }

    /** 当前亮度（{@link #BRIGHTNESS_MIN}~{@link #BRIGHTNESS_MAX}）。 */
    public int brightness() {
        return brightness;
    }

    /** 当前限速校正（{@link #SPEED_ADJ_MIN}~{@link #SPEED_ADJ_MAX}）。 */
    public int speedAdjust() {
        return speedAdjust;
    }

    /** 是否下发扩展项。 */
    public boolean extended() {
        return extended;
    }

    /** 亮度加一档；到顶保持不动。 */
    public HudPrefs brightnessUp() {
        return of(brightness + BRIGHTNESS_STEP, speedAdjust, extended);
    }

    /** 亮度减一档；到底保持不动。 */
    public HudPrefs brightnessDown() {
        return of(brightness - BRIGHTNESS_STEP, speedAdjust, extended);
    }

    /** 限速校正加一；到顶保持不动。 */
    public HudPrefs speedAdjustUp() {
        return of(brightness, speedAdjust + SPEED_ADJ_STEP, extended);
    }

    /** 限速校正减一；到底保持不动。 */
    public HudPrefs speedAdjustDown() {
        return of(brightness, speedAdjust - SPEED_ADJ_STEP, extended);
    }

    /** 扩展项取反。 */
    public HudPrefs toggleExtended() {
        return new HudPrefs(brightness, speedAdjust, !extended);
    }

    /** 按落盘值原样重建（脏数据钳到边界，键缺失时由调用方给默认值）。 */
    public HudPrefs replace(int newBrightness, int newSpeedAdjust, boolean newExtended) {
        return of(newBrightness, newSpeedAdjust, newExtended);
    }

    /** 限速校正的展示文本：带符号，0 显示 {@code ±0}。 */
    public String speedAdjustText() {
        return (speedAdjust > 0 ? "+" : "") + speedAdjust;
    }

    @Override
    public String toString() {
        return "HudPrefs{brightness=" + brightness
                + ", speedAdjust=" + speedAdjust
                + ", extended=" + extended + '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof HudPrefs)) {
            return false;
        }
        HudPrefs other = (HudPrefs) o;
        return brightness == other.brightness
                && speedAdjust == other.speedAdjust
                && extended == other.extended;
    }

    @Override
    public int hashCode() {
        return (brightness * 31 + speedAdjust) * 31 + (extended ? 1 : 0);
    }
}
