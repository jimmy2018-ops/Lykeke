package com.lykeke.launcher.navi;

/**
 * 巡航红绿灯的一份灯态快照（domain 层，纯 Java，零 android import）。
 *
 * <p>只承载三件事：<b>灯色</b>、<b>剩余秒数</b>、<b>这一轮的读秒总长</b>。
 * 方向、路口名、等待轮次那些字段来自广播但本类不存——界面上只画一盏大圆 + 一个数字，
 * 多存的字段既没人读，又会诱使别人「顺手」拿去做判断。
 *
 * <p><b>进度为什么要算成一个纯函数</b>：圆环的扫过角度是全类唯一会算错的地方
 * （除零、越界、倒计时归零后会变成负数）。把它抽成 {@link #progressPercent(int, int)}
 * 就能在桌面 JVM 上用几个数直接钉住，不必起模拟器看圆环。
 */
public final class TrafficLight {

    /**
     * 灯色。
     *
     * <p>{@link #UNKNOWN} 是「这一包判不出灯色」，视图不会画它。
     * {@link #YELLOW} 留在域里是因为灯色就这三种；<b>但高德广播实测到的码值只有红与绿</b>
     * （见 {@code navi/AmapTrafficLightSource}），没有实测码值的黄灯档不会被解析出来——
     * 宁可少画一档，也不拿猜出来的码值冒充。
     */
    public enum Lamp {
        RED, GREEN, YELLOW, UNKNOWN
    }

    /** 剩余秒数合法上限（1 分钟是常规最大配时，超过它的秒数只可能是脏数据）。 */
    public static final int MAX_SECONDS = 99;

    private final Lamp lamp;
    private final int remainingSeconds;
    private final int totalSeconds;

    /**
     * @param lamp             灯色；null 归一成 {@link Lamp#UNKNOWN}
     * @param remainingSeconds 剩余秒数，钳到 {@code [0, MAX_SECONDS]}
     * @param totalSeconds     这一轮读秒总长，钳到 {@code [0, MAX_SECONDS]}
     */
    public TrafficLight(Lamp lamp, int remainingSeconds, int totalSeconds) {
        this.lamp = lamp == null ? Lamp.UNKNOWN : lamp;
        this.remainingSeconds = clampSeconds(remainingSeconds);
        this.totalSeconds = clampSeconds(totalSeconds);
    }

    public Lamp lamp() {
        return lamp;
    }

    public int remainingSeconds() {
        return remainingSeconds;
    }

    public int totalSeconds() {
        return totalSeconds;
    }

    /** 这条快照能不能拿去画：灯色判得出、且有一个大于 0 的读秒。 */
    public boolean isDrawable() {
        return lamp != Lamp.UNKNOWN && remainingSeconds > 0;
    }

    /**
     * 圆环进度（0~100 的整数百分比）：剩余秒数 / 本轮总长。
     *
     * <p><b>总长取不到时按「满环」返回 100</b>：真实广播里并不是每一包都带总时长，
     * 只带一个剩余秒数的情况很常见。此时画一圈满环 + 读秒数字仍然是有用的信息，
     * 画空环反而像「信号断了」。这条口径写在方法里，不留给调用方各判一次。
     *
     * @param remaining 剩余秒数
     * @param total     本轮总长
     * @return 0~100；{@code total <= 0} 时恒 100
     */
    public static int progressPercent(int remaining, int total) {
        if (total <= 0) {
            return 100;
        }
        if (remaining <= 0) {
            return 0;
        }
        int percent = Math.round(remaining * 100f / total);
        return Math.max(0, Math.min(100, percent));
    }

    /** 本条快照的圆环进度。 */
    public int progressPercent() {
        return progressPercent(remainingSeconds, totalSeconds);
    }

    private static int clampSeconds(int value) {
        if (value <= 0) {
            return 0;
        }
        return Math.min(value, MAX_SECONDS);
    }
}
