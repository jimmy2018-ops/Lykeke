package com.lykeke.launcher.desktop;

import com.lykeke.launcher.weather.Weather;

/**
 * 天气卡三段文案的组装与「有/无」判定（纯 Java，零 Android 依赖）。
 *
 * <p><b>为什么单独一层</b>：卡片原先在 {@code WeatherCardView.updateWeather} 里
 * 直接拼 {@code sky + " · " + aqiDesc}、直接写 {@code "AQI: " + aqi}，三个字段各判各的，
 * 于是「天空空串」拼出 {@code " · 优"} 这种半截话、「AQI 没取到」写成 {@code AQI: 0}
 * 这种凭空的读数。判定收在 {@link #textOf(String)} 一处，卡片只负责把返回的字符串
 * 写进控件；也因为零 Android 依赖，纯 JVM 单测能直接把各种缺失组合钉死。
 *
 * <p><b>口径</b>：没数据就返回空串，<b>不返回占位符号</b>——{@code "--°"} / {@code "AQI: --"}
 * 这类东西看着仍像读数，车机上宁可空着。分隔符 {@code " · "} 只在两侧都有内容时出现。
 */
public final class WeatherCardText {

    /** 天空与 AQI 分级之间的分隔符：任一侧为空都不出现，不产生孤立的分隔符。 */
    private static final String SEPARATOR = " · ";

    /** AQI 数值行的前缀。 */
    private static final String AQI_PREFIX = "AQI: ";

    /** 温度单位符号。 */
    private static final String DEGREE = "°";

    private WeatherCardText() {
    }

    /**
     * 温度段（卡上的大号数字）。
     *
     * @param weather 天气对象，可为 null
     * @return 如 {@code "23°"}；{@code tempC} 为 null 时返回空串，不返回 {@code "--°"}
     */
    public static String temperature(Weather weather) {
        if (weather == null || weather.tempC == null) {
            return "";
        }
        return Math.round(weather.tempC.doubleValue()) + DEGREE;
    }

    /**
     * 天气胶囊左段：天空 + 分隔符 + AQI 分级。
     *
     * <p>四种组合各自成形：两者都有 {@code "多云 · 优"}、只有天空 {@code "多云"}、
     * 只有分级 {@code "优"}、都没有 {@code ""}。分隔符永远不孤立出现。
     *
     * @param weather 天气对象，可为 null
     * @return 该段文案；两侧都没有内容时返回空串
     */
    public static String skyLine(Weather weather) {
        if (weather == null) {
            return "";
        }
        return join(textOf(weather.sky), gradeOf(weather));
    }

    /**
     * 天气胶囊右段：AQI 数值。
     *
     * <p><b>没读数就不写</b>：{@link Weather#hasAqi()} 为 false 时返回空串，
     * 所以屏幕上不会再出现 {@code "AQI: 0"}——0 既可能是真读数，也可能是旧代码的失败兜底，
     * 两者在界面上必须分开，拿不准就不显示。
     *
     * @param weather 天气对象，可为 null
     * @return 如 {@code "AQI: 42"}；无读数时返回空串
     */
    public static String aqiLine(Weather weather) {
        if (weather == null || !weather.hasAqi()) {
            return "";
        }
        return AQI_PREFIX + weather.aqi;
    }

    /**
     * 是否知道当前天空状态（有非空的天空描述）。
     *
     * <p>给「天气图标要不要露出来」用：图标只有一个太阳，天空未知时露着就是在宣称晴天。
     * 判据仍然走 {@link #textOf(String)}，与上面三段共用同一套「有没有」。
     *
     * @param weather 天气对象，可为 null
     * @return 有天空描述返回 true
     */
    public static boolean hasSky(Weather weather) {
        return weather != null && !textOf(weather.sky).isEmpty();
    }

    /**
     * 「城市 · 天空」的标题行（工具箱天气磁贴用）。
     *
     * <p>缺哪项就不拼哪项：天空为空时旧写法会拼出「上海市 · 」这种半截话。
     * 与卡片三段同一口径，分隔符不孤立出现。
     *
     * @param weather 天气对象，可为 null
     * @return 如 {@code "上海市 · 多云"}；两项都空返回空串（调用方据此显示失败文案）
     */
    public static String citySkyLine(Weather weather) {
        if (weather == null) {
            return "";
        }
        return join(textOf(weather.city), textOf(weather.sky));
    }

    // ---------------- 内部 ----------------

    /**
     * 三个字段共用的「有没有」判据：<b>全工程唯一一处</b>。
     *
     * <p>温度是 {@code Double}（无用 null）、AQI 是 {@code int}（无用哨兵
     * {@link Weather#AQI_UNAVAILABLE}）、天空是字符串；三种表示先各自归一成字符串，
     * 再统一走这一句。空 / null / 纯空白一律归一成空串，其余原样返回——
     * 于是「有/无」只有一个实现，不会三处漂移，也不会在拼接时混进空白字段。
     *
     * @param value 归一前的字段文案，可为 null
     * @return 有内容时返回原值，没有时返回空串
     */
    private static String textOf(String value) {
        return value != null && !value.trim().isEmpty() ? value : "";
    }

    /** AQI 分级（优 / 良 …）；无读数时为空串。 */
    private static String gradeOf(Weather weather) {
        return textOf(weather.hasAqi() ? Weather.aqiText(weather.aqi) : "");
    }

    /** 把两段已有文案用分隔符连起来；任一侧空就只返回另一侧，两侧都空返回空串。 */
    private static String join(String head, String tail) {
        if (head.isEmpty()) {
            return tail;
        }
        return tail.isEmpty() ? head : head + SEPARATOR + tail;
    }
}
