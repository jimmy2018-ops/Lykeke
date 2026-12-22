package com.lykeke.launcher.desktop;

import com.lykeke.launcher.weather.Weather;

/**
 *
 * <p><b>为什么需要它</b>：用户原话问的是「明明能联网，但是天气始终拿不到数据是吗」。
 * 旧界面对失败只有一个「天气加载中…」，看不出「到底走了哪条路、是没网还是接口坏了」。
 * 现在四种结果各有各的一句话，用户一眼就能判断该去做什么。</p>
 *
 * <p><b>文案规矩</b>（项目红线）：一句话人话、≤20 字、<b>不出现英文类名 / 方法名 / 包名 /
 * action</b>。所以这里不写「open-meteo」「ecarx」「SDK」，只说「车机」「网络」。
 * 每个状态只给一句，不叠词、不解释原理。</p>
 *
 * <p><b>没数据就明说</b>：{@link Status#EMPTY} 不给任何安慰性文案（不写「稍后再试」），
 * 直接说「暂时没有天气数据」——说清事实比给建议更有用。</p>
 */
public final class WeatherSourceText {

    /** 这次结果属于哪种情形。 */
    public enum Status {
        /** 车机接口给的实况。 */
        CAR,
        /** 公网刚拉回来的。 */
        NETWORK,
        /** 上次落盘的旧数据。 */
        CACHE,
        /** 一条读数都没有。 */
        EMPTY
    }

    /** 车机接口给的：明确说清来源，用户知道没花流量。 */
    static final String CAR_TEXT = "车机提供";

    /** 公网刚拉回来的：这类最常见，一句话就够。 */
    static final String NETWORK_TEXT = "网络已更新";

    /** 缓存：必须让人一眼看出「这不是现在的天气」。 */
    static final String CACHE_TEXT = "上次的天气";

    /** 什么都没有：不给建议，只说事实。 */
    static final String EMPTY_TEXT = "暂时没有天气数据";

    private WeatherSourceText() {
    }

    /**
     * 判定这次结果属于哪种情形。
     *
     * <p>判据只有两条：<b>有没有读数</b>、<b>来源标签是什么</b>。
     * 「有读数但来源不明」按 {@link Status#NETWORK} 处理——这是历史上唯一的来源，
     * 保持旧显示不变，不因为新加了枚举就把老数据标成旧数据。
     *
     * @param weather 天气对象，可为 null
     * @return 情形，永不为 null
     */
    public static Status statusOf(Weather weather) {
        if (weather == null || !weather.hasReading()) {
            return Status.EMPTY;
        }
        Weather.Source source = weather.source;
        if (source == Weather.Source.CAR) {
            return Status.CAR;
        }
        if (source == Weather.Source.CACHE) {
            return Status.CACHE;
        }
        return Status.NETWORK;
    }

    /**
     * 这种情形的一句话说明。
     *
     * @param status 情形，null 按 {@link Status#EMPTY}
     * @return 一句话；调用方直接写进控件
     */
    public static String of(Status status) {
        if (status == Status.CAR) {
            return CAR_TEXT;
        }
        if (status == Status.CACHE) {
            return CACHE_TEXT;
        }
        if (status == Status.NETWORK) {
            return NETWORK_TEXT;
        }
        return EMPTY_TEXT;
    }

    /**
     * 直接按天气对象出一句话（宿主最常用的那一句）。
     *
     * @param weather 天气对象，可为 null
     * @return 一句话说明
     */
    public static String of(Weather weather) {
        return of(statusOf(weather));
    }

    /**
     * 这份数据是不是「旧的」：缓存读回来的就算旧，其余都不算。
     *
     * <p>与 {@link #statusOf} 共用同一套判据，界面不能一边标「上次的天气」
     * 一边又把它当实时读数压暗或不压暗。
     *
     * @param weather 天气对象，可为 null
     * @return 缓存来源返回 true
     */
    public static boolean isStale(Weather weather) {
        return statusOf(weather) == Status.CACHE;
    }

    /**
     * 数据已经旧到该压暗并且不再当实时读数：缓存来源 <b>且</b> 超过过期线。
     *
     * @param weather 天气对象，可为 null
     * @param nowMs   当前时刻
     * @return 真过期返回 true
     */
    public static boolean isExpired(Weather weather, long nowMs) {
        if (!isStale(weather)) {
            return false;
        }
        return WeatherAgeText.isExpired(weather.fetchedAtMs, nowMs);
    }
}
