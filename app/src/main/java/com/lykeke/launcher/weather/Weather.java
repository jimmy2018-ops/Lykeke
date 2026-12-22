package com.lykeke.launcher.weather;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lykeke.launcher.music.QqMusic;
import com.lykeke.launcher.net.Http;
import com.lykeke.launcher.net.Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 天气、空气质量与城市名。
 *
 * <p>定位优先级：车机 GPS → 系统定位 → IP 定位。城市名用 Nominatim 主源，
 * 失败回退 BigDataCloud。天气与 AQI 走 open-meteo，无需 API key。
 *
 * {@code catch (IOException ignored) {}} 静默吞掉，界面永远停在「天气加载中…」。
 * 现在结果带上 {@link Source}，界面能说清「这是从哪来的」：
 * <pre>
 *   ① 车机自带接口（{@link OemWeatherSource}，820A 平台有，4 秒超时）
 *   ② 公网（open-meteo）
 *   ③ 上次落盘的缓存（{@link WeatherCacheStore}，显式标注是旧数据）
 *   ④ 什么都没有（界面落空态，<b>不编造</b>）
 * </pre>
 * 三条都失败时返回的对象<b>不是 null</b>，而是 {@link Source#NONE} 的空读数对象：
 * 界面据此显示空态，同时拿到「已经试过了」这个事实，不必再猜。
 */
public class Weather {

    /**
     *
     * <p>界面与缓存都只看这一个字段决定文案：有读数但来源是
     * {@link #CACHE} 时必须标注「上次的天气」，不能当实时读数摆着。
     */
    public enum Source {
        /** 车机自带接口给的（不在公网上绕一圈，通常是当前所在地的实况）。 */
        CAR,
        /** 公网接口给的新数据。 */
        NETWORK,
        /** 上次落盘的那份，已经旧了。 */
        CACHE,
        /** 三条路都没拿到：不携带任何读数。 */
        NONE
    }


    /**
     *
     * <p>为什么不能用 0：美国 AQI 的真实读数可以就是 0（空气极干净），而请求失败时
     * 旧代码也把 {@link #aqi} 写成 0——两种情形在界面上分不开，卡片于是把「没取到」
     * 显示成「AQI: 0 优」，是编出来的数据。改成负数哨兵后，{@link #hasAqi()}
     * 就是唯一的「有没有读数」判据，界面上不再出现凭空的 0。
     */
    public static final int AQI_UNAVAILABLE = -1;

    public String city = "";
    public String sky = "";
    /** 温度，摄氏度；无数据时为 null。 */
    public Double tempC;
    /** 美国 AQI 指数；无数据时为 {@link #AQI_UNAVAILABLE}，真读数可以是 0。 */
    public int aqi = AQI_UNAVAILABLE;
    public double latitude;
    public double longitude;

    /**
     *
     * <p>从网络刚拉回来时为 0（表示「就是现在」，不必落盘时刻）；从缓存读回时是当初写下去的那个值。
     * 卡片据此算「3 小时前」这类标注，判断数据新旧只认这一个字段——
     * 不拿文件时间、不拿进程启动时间，那些都与数据本身无关。
     */
    public long fetchedAtMs;

    /**
     *
     * <p>默认 {@link Source#NETWORK}：历史上所有构造点都是「公网刚拉回来的」，
     * 保持旧行为不变。缓存读回时由 {@link WeatherCacheStore} 改成 {@link Source#CACHE}，
     * 车机接口给的由 {@code EcarxWeatherSource} 标成 {@link Source#CAR}；
     * 完全没拿到时是 {@link Source#NONE}。
     */
    public Source source = Source.NETWORK;

    /**
     *
     * <p><b>为什么不能只用 {@code tempC == null} 判断</b>：「网络根本连不上」与
     * 「连上了但服务端没返回这个字段」是两件事——前者说明这台车此刻离线，
     * 后者说明接口改了。界面文案与日志要分得开，所以单独留一个标记。
     *
     * <p>不落盘：它是「这一次请求」的状态，不是数据的一部分；缓存读回来的对象上它永远是 false。
     */
    public boolean networkError;

    /**
     *
     * <p>构造时即初始化为空列表、<b>永不为 null</b>，界面因此不必判空；
     * 取不到就保持空表，由详情页显示「暂无预报」，不编造温度。
     */
    public List<Forecast> daily = Collections.emptyList();

    /** WMO weather code → 中文描述。未覆盖的代码统一显示「多云」。 */
    private static final Map<Integer, String> WMO_SKY = buildSkyTable();

    /** 查表映射；表里没有的 WMO code 一律按「多云」显示。 */
    public static String wmoSky(int code) {
        String sky = WMO_SKY.get(Integer.valueOf(code));
        return sky != null ? sky : "多云";
    }

    private static Map<Integer, String> buildSkyTable() {
        Map<Integer, String> table = new HashMap<Integer, String>();
        putSky(table, "晴", 0);
        putSky(table, "基本晴朗", 1);
        putSky(table, "局部多云", 2);
        putSky(table, "阴", 3);
        putSky(table, "毛毛雨", 51, 53, 55, 56, 57);
        putSky(table, "雨", 61, 63, 65, 66, 67);
        putSky(table, "雪", 71, 73, 75, 77);
        putSky(table, "阵雨", 80, 81, 82);
        putSky(table, "雷阵雨", 95, 96, 99);
        putSky(table, "阵雪", 85, 86);
        return table;
    }

    private static void putSky(Map<Integer, String> table, String sky, int... codes) {
        for (int code : codes) {
            table.put(Integer.valueOf(code), sky);
        }
    }

    /**
     * 本对象是否拿到了空气质量读数。
     *
     * <p><b>全工程唯一的「AQI 有没有」判据</b>：界面与详情页一律问这一句，
     * 不再各自写 {@code aqi > 0}——那种写法会把真实读数 0 一起吞掉。
     *
     * @return 有读数返回 true；请求失败 / 字段缺失返回 false
     */
    public boolean hasAqi() {
        return aqi != AQI_UNAVAILABLE;
    }

    /**
     *
     * <p><b>为什么要有这一句</b>：离线缓存读回来的对象可能是「只有时间戳、字段全空」的半条记录
     * （熄火断电最容易写出这种）。卡片要据此决定「显示天气」还是「显示空态」，
     * 缓存要据此决定「这条值不值得落盘」。三处判定必须同源，否则会出现
     * 「卡片认为有数据、缓存认为没有」这种半截状态。
     *
     * <p>判据只有三项，且与界面口径一致：温度非 null（{@link Double} 可为 null）、
     * 天空非空白串、AQI 有读数（{@link #hasAqi()}）。城市名<b>不算读数</b>——
     * 只有地名的天气没法看。
     *
     * @return 至少有一项可显示读数返回 true
     */
    public boolean hasReading() {
        if (tempC != null || hasAqi()) {
            return true;
        }
        return sky != null && !sky.trim().isEmpty();
    }

    /** AQI → 中文分级；调用方须先用 {@link #hasAqi()} 挡掉无效值。 */
    public static String aqiText(int aqi) {
        if (aqi <= 50) {
            return "优";
        }
        if (aqi <= 100) {
            return "良";
        }
        if (aqi <= 150) {
            return "轻度污染";
        }
        if (aqi <= 200) {
            return "中度污染";
        }
        if (aqi <= 300) {
            return "重度污染";
        }
        return "严重污染";
    }

    /** 给定经纬度取天气 + AQI + 城市名。 */
    public static Weather fetch(double lat, double lon) throws IOException {
        return fetch(lat, lon, null);
    }

    /**
     *
     * <p><b>为什么顺序是这样</b>：车机接口不花公网流量、通常就是当前所在地的实况，先问它；
     * 拿不到再走公网；两条都没有时才读上次落盘的旧数据，并如实带上
     * {@link Source#CACHE}，界面据此标注「上次的天气」。</p>
     *
     * <p><b>不再静默失败</b>：旧代码在 {@code catch (IOException ignored) {}} 里把网络失败
     * 吞掉，界面永远停在「天气加载中…」。现在无论成败都返回一个带 {@link #source} 的对象，
     * 调用方永远能说清「拿到没有、从哪来的」。</p>
     *
     * @param lat  纬度
     * @param lon  经度
     * @param oem  车机自带接口（可为 null，表示本平台没有）
     * @return 永不返回 null：什么都没拿到时是 {@link Source#NONE} 的空读数对象，
     *         且公网那一步是网络异常失败时 {@link #networkError} 为 true
     * @throws IOException 仅为保持旧签名兼容；本实现不再向外抛——
     *                     定位失败由调用方在调用 {@link #fetch} 之前自行处理
     */
    public static Weather fetch(double lat, double lon, OemWeatherSource oem)
            throws IOException {
        Weather fromCar = fromCar(oem, lat, lon);
        if (fromCar != null) {
            return fromCar;
        }
        Weather fromNetwork = WeatherFetch.network(lat, lon);
        if (fromNetwork.hasReading()) {
            return fromNetwork;
        }
        // 公网一条读数都没取到：把这份「空读数」对象交出去。调用方据 networkError 与
        // hasReading() 决定读缓存还是落空态——不再让失败无声无息地消失。
        fromNetwork.source = Source.NONE;
        return fromNetwork;
    }

    /**
     * 先问车机接口；不可用 / 超时 / 没读数一律当作「这条路没有」。
     *
     * <p>车机接口的异常绝不能冒到调用方：老车机上这个库根本不存在，
     * 真崩了会让整块天气功能一起失效。
     */
    private static Weather fromCar(OemWeatherSource oem, double lat, double lon) {
        if (oem == null) {
            return null;
        }
        try {
            Weather weather = oem.query(lat, lon);
            if (weather == null || !weather.hasReading()) {
                return null;
            }
            weather.latitude = lat;
            weather.longitude = lon;
            weather.source = Source.CAR;
            return weather;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     *
     * <p>界面拿它落空态：{@link #hasReading()} 为 false、{@link #source} 为
     * {@link Source#NONE}，卡片会显示「联网后自动获取天气」而不是一片空白或假数据。
     *
     * @return 空读数对象，永不为 null
     */
    public static Weather empty() {
        Weather w = new Weather();
        w.source = Source.NONE;
        return w;
    }

    /**
     *
     * <p>四个数组必须同时存在且非空：任一缺失就整块放弃、{@link #daily} 保持空表——
     * 缺一项时若还给出行、温度就得凭空补，等于编造预报。
     * 条数取四者最小值（{@code forecast_days=7} 期望 7 条）。
     * 单条坏数据（日期串非法 / 数字不是数字）只跳过那一条，不牵连其余。
     *
     * @param w    目标天气对象，结果写入 {@link #daily}
     * @param root 响应根对象，可为 null
     */
    static void parseDaily(Weather w, JsonObject root) {
        JsonObject daily = Json.obj(root, "daily");
        if (daily == null) {
            return;
        }
        JsonArray times = arrayOf(daily, "time");
        JsonArray codes = arrayOf(daily, "weather_code");
        JsonArray maxes = arrayOf(daily, "temperature_2m_max");
        JsonArray mins = arrayOf(daily, "temperature_2m_min");
        int count = Math.min(Math.min(times.size(), codes.size()),
                Math.min(maxes.size(), mins.size()));
        List<Forecast> result = new ArrayList<Forecast>(count);
        for (int i = 0; i < count; i++) {
            Forecast one = parseOneDay(times, codes, maxes, mins, i);
            if (one != null) {
                result.add(one);
            }
        }
        w.daily = result;
    }

    /**
     * 解析第 {@code i} 天；任何一项不可用都返回 null，由调用方跳过该天。
     *
     * <p>时间串非法 → 跳过（连日期都没有的项没法显示，也不该占位）。
     * 天气码 / 温度为空 → 该字段记未知（{@link Forecast#SKY_UNKNOWN} / NaN），其余照收：
     * 预报里少一个码不代表这一天的气温也作废。
     */
    private static Forecast parseOneDay(JsonArray times, JsonArray codes,
                                        JsonArray maxes, JsonArray mins, int i) {
        long day = Forecast.parseEpochDay(textAt(times, i));
        if (day == Forecast.INVALID_DAY) {
            return null;
        }
        return Forecast.of(day, codeAt(codes, i), doubleAt(maxes, i), doubleAt(mins, i));
    }

    /** 取嵌套数组；键不存在或不是数组时返回空数组（长度为 0 由调用方挡住）。 */
    private static JsonArray arrayOf(JsonObject root, String key) {
        JsonElement e = root.get(key);
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    /** 取数组中第 {@code i} 项为字符串；缺失 / null / 越界返回空串。 */
    private static String textAt(JsonArray array, int i) {
        if (i >= array.size()) {
            return "";
        }
        JsonElement e = array.get(i);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return "";
        }
        try {
            return e.getAsString();
        } catch (RuntimeException ex) {
            return "";
        }
    }

    /** 取数组中第 {@code i} 项为 WMO 天气码；缺失 / null / 非数字返回 {@link Forecast#SKY_UNKNOWN}。 */
    private static int codeAt(JsonArray array, int i) {
        if (i >= array.size()) {
            return Forecast.SKY_UNKNOWN;
        }
        JsonElement e = array.get(i);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return Forecast.SKY_UNKNOWN;
        }
        try {
            return e.getAsInt();
        } catch (RuntimeException ex) {
            return Forecast.SKY_UNKNOWN;
        }
    }

    /** 取数组中第 {@code i} 项为温度；缺失 / null / 非数字返回 {@link Double#NaN}，不编造 0。 */
    private static double doubleAt(JsonArray array, int i) {
        if (i >= array.size()) {
            return Double.NaN;
        }
        JsonElement e = array.get(i);
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return Double.NaN;
        }
        try {
            return e.getAsDouble();
        } catch (RuntimeException ex) {
            return Double.NaN;
        }
    }

    /**
     * 从 {@code current} 块里取 {@code us_aqi}。
     *
     * {@link #AQI_UNAVAILABLE}，请求抛异常 / 响应没这个数 / 字段不是数字三种情况
     * 都直接返回，字段保持哨兵值。只有真读到数字才写进去——包括真实读数恰好是 0。
     *
     * 「取哪个字段」这一个纯解析判据（包级可见，单测直接喂 JSON 不联网）。
     *
     * <p>判定口径：{@code current.us_aqi} 必须是 number 型 primitive 才算「有读数」。
     * 缺键、null、字符串（Open-Meteo 出错时会回 {@code {"error":true,"reason":...}}）
     * 一律按没取到处理，不把 0 当默认值塞进去。
     *
     * @param cur 响应里的 {@code current} 对象，可为 null
     * @return 真实读数（可能是 0）；没有可用读数时返回 null
     */
    static Integer usAqiOf(JsonObject cur) {
        if (cur == null) {
            return null;
        }
        JsonElement e = cur.get("us_aqi");
        if (e == null || e.isJsonNull() || !e.isJsonPrimitive()) {
            return null;
        }
        try {
            return Integer.valueOf(e.getAsInt());
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** 无 GPS 时的回退定位。 */
    public static double[] locationFromIp() throws IOException {
        JsonObject j = Json.obj(Http.get("https://ipwho.is/"));
        if (j == null) {
            throw new IOException("IP 定位返回非法 JSON");
        }
        double lat;
        double lon;
        try {
            lat = j.get("latitude").getAsDouble();
            lon = j.get("longitude").getAsDouble();
        } catch (RuntimeException e) {
            throw new IOException("IP 定位无坐标", e);
        }
        if (lat == 0.0 && lon == 0.0) {
            throw new IOException("IP 定位坐标为 0,0");
        }
        return new double[]{lat, lon};
    }

    /**
     * 清理城市名噪音。
     *
     * <p>逆地理服务返回的粒度不一："中国北京市"、"北京市"、"成都市武侯区" 等。
     * 车机屏幕窄，需要压到最短且仍可辨识的形式。
     */
    public static String cleanCity(String raw) {
        if (raw == null) {
            return "";
        }
        String c = raw.trim();
        if (c.startsWith("中国")) {
            c = c.substring(2).trim();
        }

        // 剥掉结尾的行政区划后缀。长后缀必须排在前面，
        // 否则 "自治州" 会被 "市" 之类的短后缀规则错切。
        String[] suffixes = {
                "省直辖县级行政区划", "自治州", "地区", "盟", "市", "省",
        };
        for (String suf : suffixes) {
            if (c.length() > suf.length() && c.endsWith(suf)) {
                c = c.substring(0, c.length() - suf.length());
                break;
            }
        }

        // 去掉冗余的地名前缀："成都市武侯区" -> "武侯区"
        c = c.replaceAll("^[\\u4e00-\\u9fa5]{2,4}市", "");
        return c.trim();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("城市: ").append(city).append('\n');
        sb.append("天气: ").append(sky);
        if (tempC != null) {
            sb.append(String.format(java.util.Locale.US, "  温度: %.1f°C", tempC));
        }
        if (hasAqi()) {
            sb.append('\n').append("AQI: ").append(aqi).append(" (").append(aqiText(aqi)).append(')');
        }
        return sb.toString();
    }
}
