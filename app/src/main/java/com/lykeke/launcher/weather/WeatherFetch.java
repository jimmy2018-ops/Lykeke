package com.lykeke.launcher.weather;

import com.google.gson.JsonObject;
import com.lykeke.launcher.net.Http;
import com.lykeke.launcher.net.Json;

import java.io.IOException;

/**
 *
 * <p><b>为什么拆</b>：{@code Weather} 原本既当数据模型（字段 + 判据），又当抓取器
 * （HTTP、解析全在里面），文件涨到 595 行、越过 500 行红线。两类职责本来也不该混：
 * 模型要能被单测随手 new，抓取要能改地址、换顺序而不动模型。</p>
 *
 * <p><b>失败不再静默</b>：公网那一步抛 {@code IOException} 时只置
 * {@link Weather#networkError} 并返回，不再 {@code catch (IOException ignored) {}}——
 * 界面与日志都能据此说清「这次是没连上，不是没数据」。</p>
 */
final class WeatherFetch {

    /** open-meteo 实况 + 7 天预报：一次请求拿全，老车机上每次 HTTP 都是钱。 */
    private static final String FORECAST_URL =
            "https://api.open-meteo.com/v1/forecast?latitude=";

    /** 空气质量接口（美国 AQI，无需 key）。 */
    private static final String AIR_URL =
            "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=";

    /** 逆地理主源（只要城市文字，不落轨迹、不关联车辆身份）。 */
    private static final String NOMINATIM_URL =
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=10";

    /** 逆地理备用源。 */
    private static final String BIGDATA_URL =
            "https://api.bigdatacloud.net/data/reverse-geocode-client";

    private WeatherFetch() {
    }

    /**
     * 走公网取一次（含城市名与 AQI）。
     *
     * <p>AQI 与城市名取不到不影响「有一份读数」——温度与天空才是主体。
     * 三项都空时返回的对象 {@link Weather#hasReading()} 为 false，调用方据此转缓存。
     *
     * @param lat 纬度
     * @param lon 经度
     * @return 必然非 null 的天气对象（可能一条读数都没有）
     */
    static Weather network(double lat, double lon) {
        Weather w = new Weather();
        w.latitude = lat;
        w.longitude = lon;
        w.source = Weather.Source.NETWORK;
        cityName(w, lat, lon);
        temperatureAndSky(w, lat, lon);
        airQuality(w, lat, lon);
        return w;
    }

    /** 城市名：Nominatim 主源，失败回退 BigDataCloud；都失败就留空串。 */
    static void cityName(Weather w, double lat, double lon) {
        try {
            w.city = Weather.cleanCity(reverseCity(lat, lon));
        } catch (IOException e) {
            try {
                w.city = secondaryCity(lat, lon);
            } catch (IOException ignored) {
                // 城市名不是读数：取不到就留空，卡片用中性标签，不编地名
                w.city = "";
            }
        }
    }

    /**
     * 取实况与 7 天预报。
     *
     * 断网时这里什么都不说，界面就一直停在「天气加载中…」。现在网络异常只置
     * {@link Weather#networkError} 并返回，字段保持空；拿到响应但里面没有读数时同样留空。
     * 两种情形都由 {@link Weather#source} 与 {@link Weather#hasReading()} 表达。
     */
    static void temperatureAndSky(Weather w, double lat, double lon) {
        JsonObject root;
        try {
            // 同一请求拿实况 + 未来 7 天预报：不新增第二次网络调用
            String url = FORECAST_URL + lat + "&longitude=" + lon
                    + "&current=temperature_2m,weather_code"
                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min"
                    + "&forecast_days=7&timezone=auto";
            root = Json.obj(Http.get(url));
        } catch (IOException e) {
            // 不再吞成「无事发生」：界面与日志据此知道「这次是没连上」
            w.networkError = true;
            return;
        }
        applyCurrent(w, root);
        Weather.parseDaily(w, root);
    }

    /** 写入实况的温度与天空；字段缺失时温度留 null、天空按「多云」（与历史上一致）。 */
    private static void applyCurrent(Weather w, JsonObject root) {
        JsonObject cur = Json.obj(root, "current");
        if (cur == null) {
            return;
        }
        try {
            w.tempC = Double.valueOf(cur.get("temperature_2m").getAsDouble());
        } catch (RuntimeException ignored) {
            // 没给温度就是没给：留 null，不补 0
            w.tempC = null;
        }
        try {
            w.sky = Weather.wmoSky(cur.get("weather_code").getAsInt());
        } catch (RuntimeException e) {
            w.sky = "多云";
        }
    }

    /**
     * 取空气质量。
     *
     * {@link Weather#AQI_UNAVAILABLE}，请求抛异常 / 响应没这个数 / 字段不是数字三种情况
     * 都直接返回，字段保持哨兵值。只有真读到数字才写进去——包括真实读数恰好是 0。
     */
    static void airQuality(Weather w, double lat, double lon) {
        try {
            String url = AIR_URL + lat + "&longitude=" + lon + "&current=us_aqi";
            JsonObject root = Json.obj(Http.get(url));
            Integer reading = Weather.usAqiOf(Json.obj(root, "current"));
            if (reading != null) {
                w.aqi = reading.intValue();
            }
        } catch (IOException e) {
            // 网络失败：aqi 保持 AQI_UNAVAILABLE，界面据此留空，不显示编出来的 0
        }
    }

    private static String reverseCity(double lat, double lon) throws IOException {
        String url = NOMINATIM_URL + "&accept-language=zh-CN,zh&lat=" + lat + "&lon=" + lon;
        JsonObject root = Json.obj(Http.get(url));
        if (root == null) {
            throw new IOException("Nominatim 返回非法 JSON");
        }
        JsonObject addr = Json.obj(root, "address");
        if (addr == null) {
            return "未知";
        }
        // 不同地区粒度不同，逐级降级
        for (String key : new String[]{"city", "town", "village", "county"}) {
            String v = Json.str(addr, key);
            if (!v.isEmpty()) {
                return v;
            }
        }
        return "未知";
    }

    private static String secondaryCity(double lat, double lon) throws IOException {
        String url = BIGDATA_URL + "?latitude=" + lat + "&longitude=" + lon
                + "&localityLanguage=zh";
        JsonObject root = Json.obj(Http.get(url));
        if (root == null) {
            throw new IOException("BigDataCloud 返回非法 JSON");
        }
        String city = Json.str(root, "city");
        if (!city.isEmpty()) {
            return city;
        }
        String locality = Json.str(root, "locality");
        return locality.isEmpty() ? "未知" : locality;
    }
}
