package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.weather.Fix;
import com.lykeke.launcher.weather.OemWeatherSource;
import com.lykeke.launcher.weather.Weather;
import com.lykeke.launcher.weather.WeatherCacheStore;
import com.lykeke.launcher.weather.WeatherResolver;

/**
 *
 * <p><b>为什么单独一个类</b>：桌面卡片与工具箱天气格都要「车机 → 公网 → 缓存」这条链，
 * 各自写一遍就会漂移成两套顺序、两套失败口径。这里把四个零件（定位、车机接口、公网、
 * 缓存）装一次，调用方只调 {@link #load()}。</p>
 *
 * <p><b>阻塞</b>：本方法会做网络与定位，<b>必须在后台线程调用</b>——桌面与工具箱都
 * 在自己的 IO 线程里跑它，首屏一行代码都不等。</p>
 *
 * <p><b>永不抛</b>：定位失败、网络失败、缓存损坏都只是「这一条不通」，一定要落到下一级。
 * 最终都会返回一个对象（可能是 {@link Weather.Source#NONE} 的空读数），
 *
 * <p><b>谁拿到了都落盘</b>：车机与公网的成功结果都写缓存，熄火断电也不丢。
 * 缓存自己不用回写。</p>
 */
public final class WeatherLoader {

    private static final String TAG = "WeatherLoader";

    private final Context context;
    private final WeatherCacheStore cache;
    /** 车机自带接口；null 表示本平台没有这条路。 */
    private final OemWeatherSource car;

    /**
     * @param context 任意 Context（内部取应用上下文）
     */
    public WeatherLoader(Context context) {
        Context app = context == null ? null
                : (context.getApplicationContext() != null
                        ? context.getApplicationContext() : context);
        this.context = app;
        this.cache = app == null ? null : WeatherCacheStore.create(app);
        this.car = WeatherSources.car(app);
    }

    /**
     * 走完三级兜底，返回一份一定有意义的天气对象（可能是空读数）。
     *
     * <p><b>三条路各记一行</b>：日志要能自证「车机试过了没有 → 公网试过了没有 → 缓存给了没有」，
     * 只记最后一句话分不清是「没试」还是「试了没成」。全部脱敏：只有环节名与成败，
     * <b>没有坐标、没有地名、没有 URL</b>。
     *
     * @return 永不返回 null
     */
    public Weather load() {
        final double[] latLon = locate();
        if (latLon == null) {
            // 没坐标 = 公网这条不通；车机接口也要坐标，一并跳过，直接读缓存
            final Weather cached = loadCache();
            AppLog.w(TAG, "天气结果: " + (cached == null
                    ? Weather.Source.NONE : Weather.Source.CACHE) + " (定位失败，跳过车机与公网)");
            return cached != null ? cached : Weather.empty();
        }
        Weather result = WeatherResolver.resolve(new WeatherResolver.Sources() {
            @Override
            public Weather car() {
                return queryCar(latLon[0], latLon[1]);
            }

            @Override
            public Weather network() {
                return queryNetwork(latLon[0], latLon[1]);
            }

            @Override
            public Weather cache() {
                return loadCache();
            }
        });
        AppLog.w(TAG, "天气结果: " + result.source);
        return result;
    }

    /** 定位；失败返回 null（不抛）。 */
    private double[] locate() {
        if (context == null) {
            return null;
        }
        try {
            return Fix.get(context);
        } catch (Exception e) {
            // 只记「失败」：日志不写坐标、不写渠道
            AppLog.w(TAG, "定位失败");
            return null;
        }
    }

    /** 问车机接口；没这条通路、超时、没读数都返回 null（继续走公网）。 */
    private Weather queryCar(double lat, double lon) {
        if (car == null) {
            AppLog.w(TAG, "车机天气接口: 本机没有这条路");
            return null;
        }
        try {
            Weather weather = car.query(lat, lon);
            if (weather != null && weather.hasReading()) {
                // 车机接口只给实况（温度 / 天空 / 城市），不给 AQI：AQI 保持哨兵值，
                // 界面据 hasAqi() 留空，不显示编出来的 0
                AppLog.w(TAG, "车机天气接口: 拿到读数");
                saveQuietly(weather);
                return weather;
            }
            AppLog.w(TAG, "车机天气接口: 4 秒内没有可用读数");
        } catch (RuntimeException e) {
            // 反射出来的车机接口再兜一层：任何不合格的实现在这里都只是「没拿到」
            AppLog.w(TAG, "车机天气接口: 失败");
        }
        return null;
    }

    /** 走公网；没有读数返回 null（继续走缓存）。 */
    private Weather queryNetwork(double lat, double lon) {
        try {
            Weather weather = Weather.fetch(lat, lon, null);
            if (!weather.hasReading()) {
                // networkError 区分「没连上」与「连上了但没数据」：前者是车机离线，
                // 后者是接口变了，排查方向完全不同
                AppLog.w(TAG, weather.networkError
                        ? "公网天气: 网络未连通" : "公网天气: 响应里没有读数");
                return null;
            }
            AppLog.w(TAG, "公网天气: 拿到读数");
            saveQuietly(weather);
            return weather;
        } catch (Exception e) {
            AppLog.w(TAG, "公网天气: 请求失败");
            return null;
        }
    }

    /** 读上次落盘的那份；没有 / 损坏都返回 null。 */
    private Weather loadCache() {
        if (cache == null) {
            return null;
        }
        try {
            Weather weather = cache.load();
            if (weather == null) {
                AppLog.w(TAG, "天气缓存: 没有可用记录");
            }
            return weather;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "天气缓存: 读取失败");
            return null;
        }
    }

    /**
     * 成功拿到就落盘，失败的写盘只记日志。
     *
     * <p>写盘在返回之前：回调一旦上屏，界面显示的就是这份数据，而它的「几小时前」
     * 要靠这枚时刻，先落盘再上屏能保证两者一致。写盘失败不影响上屏。
     */
    private void saveQuietly(Weather weather) {
        if (cache == null) {
            return;
        }
        try {
            cache.save(weather);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "天气缓存写入失败");
        }
    }
}
