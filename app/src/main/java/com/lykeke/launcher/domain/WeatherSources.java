package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.data.EcarxWeatherSource;
import com.lykeke.launcher.weather.OemWeatherSource;

/**
 *
 * <p><b>为什么要这一层</b>：{@code data/EcarxWeatherSource} 是数据层实现，按架构 §1.2
 * 「禁止 UI 直接 new data 类」，界面侧（桌面天气、工具箱天气格）只能经 domain 出口拿。
 * 这里顺带把「本平台没有这套库」这件事收成一次 {@code null}：构造里可能触发的
 * {@code Throwable}（类加载失败、厂商静态块崩）全在这里挡掉，调用方永远拿到
 * 一个「有或没有」的确定结果。</p>
 *
 * <p><b>永远不返回会崩的对象</b>：真机上没有厂商 SDK 是常态，返回 {@code null}
 * 表示「本机没有车机天气这条路」，由 {@link com.lykeke.launcher.weather.WeatherResolver}
 * 继续走公网与缓存。</p>
 */
public final class WeatherSources {

    private WeatherSources() {
    }

    /**
     * 取本机的车机天气接口。
     *
     * @param context 任意 Context（取应用上下文）
     * @return 车机 SDK 不可用时返回 null
     */
    public static OemWeatherSource car(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return new EcarxWeatherSource(context);
        } catch (Throwable t) {
            // 厂商 SDK 的静态初始化在个别批次上会抛（缺依赖 so 等）：
            // 兜底成「没有这条路」，绝不让天气整块挂掉
            return null;
        }
    }
}
