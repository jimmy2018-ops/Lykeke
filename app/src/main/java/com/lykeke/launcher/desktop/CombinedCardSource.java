package com.lykeke.launcher.desktop;

import com.lykeke.launcher.mileage.MileageSnapshot;
import com.lykeke.launcher.weather.Weather;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>为什么需要这一层</b>：{@link CombinedCardView} 只认
 * {@link CombinedCardSegments.Segment} 清单，而桌面拿在手上的是三份异构数据——
 * 已格式化的时间串（{@link WallpaperClock}）、{@link Weather}、{@link MileageSnapshot}。
 * 把「三份数据 → 分段清单」这段翻译塞进 {@link WallpaperModeView}，就会让模式视图
 * 同时持有「排版」「显隐」「文案拼装」三件事，与既有的分工相反
 * （文案拼装本来就在 {@link WeatherCardText} / {@link CardRowMapper} 里）。
 *
 * <p>因此本类只做一件事：<b>把三份数据各自翻成一段，没数据的段不放进来</b>。
 * 文案拼装一律调用既有工具，一个字符串都不在这里重写：
 * <ul>
 *   <li>天气：主读数 {@link WeatherCardText#temperature}，副读数 {@link WeatherCardText#skyLine}；</li>
 *   <li>里程：{@link CardRowMapper#mileageText}（总里程 + 小计里程，读不到的项不出现在文案里）。</li>
 * </ul>
 *
 * <p><b>「没数据」的判据</b>：时间串为空、天气温度为空串、里程为 {@code null} 或
 * {@code totalMileage} 为 {@link MileageSnapshot#UNKNOWN}。都按「这段没有」处理，
 * 而不是画一个 {@code --} 占位——一张卡上三个 {@code --} 比一个都没有更糟
 * （见 {@link CombinedCardSegments} 的类注释）。
 *
 * <p><b>层数不够由调用方决定</b>：本类只负责「有几段」，不到两段时整卡该不该隐藏
 * 由 {@link CombinedCardView#bind} 按 {@link CombinedCardSegments#isCombined} 判定。
 */
final class CombinedCardSource {

    private CombinedCardSource() {
    }

    /**
     * 把三份数据翻成分段清单（出厂顺序时间 → 天气 → 里程，由
     * {@link CombinedCardSegments#arrange} 统一排序，本类不自己排）。
     *
     * @param time    已格式化的时间（如 {@code 08:24}）；null / 空表示这段没有
     * @param weather 最近一次天气；null 表示没取到
     * @param mileage 最近一次里程摘要；null 表示没取到
     * @param texts   文案取值口；null 时里程段退回 ASCII 占位符（纯 JVM 单测路径）
     * @return 分段清单，永不为 null；可能少于两段
     */
    static List<CombinedCardSegments.Segment> of(String time, Weather weather,
                                                 MileageSnapshot mileage, CardTextSource texts) {
        List<CombinedCardSegments.Segment> out =
                new ArrayList<CombinedCardSegments.Segment>(3);
        addClock(out, time);
        addWeather(out, weather);
        addMileage(out, mileage, texts);
        return out;
    }

    /** 时间段：主读数是时间本身，没有副读数。 */
    private static void addClock(List<CombinedCardSegments.Segment> out, String time) {
        if (!hasText(time)) {
            return;
        }
        out.add(new CombinedCardSegments.Segment(
                CombinedCardSegments.SEGMENT_CLOCK, time.trim(), ""));
    }

    /** 天气段：主读数是温度，副读数是天空（含空气质量分级，由既有工具拼好）。 */
    private static void addWeather(List<CombinedCardSegments.Segment> out, Weather weather) {
        String temperature = WeatherCardText.temperature(weather);
        if (!hasText(temperature)) {
            return;
        }
        out.add(new CombinedCardSegments.Segment(
                CombinedCardSegments.SEGMENT_WEATHER, temperature,
                WeatherCardText.skyLine(weather)));
    }

    /**
     * 里程段：主读数是总里程与小计里程（读不到的项由 {@link CardRowMapper} 自行略过）。
     *
     * <p>手刹 / 油量 / 点火三样不进来：组合卡是「一眼扫过」的卡，塞五行会挤掉时间段的字号。
     */
    private static void addMileage(List<CombinedCardSegments.Segment> out,
                                   MileageSnapshot mileage, CardTextSource texts) {
        if (mileage == null || mileage.totalMileage < 0) {
            return;
        }
        out.add(new CombinedCardSegments.Segment(
                CombinedCardSegments.SEGMENT_MILEAGE,
                CardRowMapper.mileageText(texts, mileage.totalMileage, mileage.tripMileage,
                        -1, -1, -1),
                ""));
    }

    /** 有内容：非 null 且去掉首尾空白后还有字。 */
    private static boolean hasText(String value) {
        return value != null && value.trim().length() > 0;
    }
}
