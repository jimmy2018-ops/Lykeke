package com.lykeke.launcher.weather;

import android.content.Context;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.net.Json;

/**
 *
 * <p><b>为什么要有它</b>：老车机熄火即断电，上车点火后车机往往还没联网，天气请求
 * 整个失败，卡片只能一片空白。把「上一次拿到的实况」连同一枚获取时刻一起落盘，
 * 下次启动先把这份数据摆出来、并如实标注「几小时前」——比空白诚实，也比空白好看。
 *
 * <p><b>只存实况，不存 7 天预报</b>：{@link Weather#daily} 故意不入缓存。理由不是难存，
 * 而是「五天前抓的预报」摆进详情页就是在宣称未来几天的天气，那张表早已过期：
 * 实况配一句「3 小时前」是诚实的历史读数，过期的预报表则是编造。取不到预报时
 * 详情页照既有口径显示「暂无预报」，比铺一份旧预报更接近事实。
 *
 * <p><b>存哪</b>：只经 {@link ISettingsStore}（实现仍是数据层
 * {@code storage/StorageRepository} 的 {@code commit()} 同步写闪存，熄火不丢），
 * 与 {@code camera360/Camera360SettingsStore} 同一范式——本类<b>不 import
 * {@code storage/}</b>，也不自己开 SharedPreferences。
 *
 * <p><b>整体一条记录、一次 commit</b>：时刻与数据写在同一个 JSON 里，不拆成两个键。
 * 拆开的话「数据写好了、时刻没写」会读回一条无龄记录，界面上就分不清新旧了。
 *
 * <p><b>容错是不崩而不是猜</b>：字段缺失 / 类型不对 / 版本不符 / 没有时刻 / 一条读数都没有，
 * 一律当作「没有缓存」返回 null，绝不拿 0 或空串补位——补位出来的就是假数据。
 * 两条容易踩的边界各有对策：{@code aqi} 缺失或非法读回
 * {@link Weather#AQI_UNAVAILABLE}（-1），<b>不会被解成 0</b>（0 是真实读数，两者必须分得开）；
 * {@code tempC} 缺失 / null / NaN 读回 null，不会被解成 0 度。
 */
public final class WeatherCacheStore {

    /** 落盘键：整条缓存的 JSON。 */
    public static final String KEY_WEATHER_CACHE = "weather_cache";

    /** 记录版本：字段含义一旦不兼容就加 1，旧记录自动当作没有缓存。 */
    private static final int VERSION = 1;

    private static final String FIELD_VERSION = "v";
    private static final String FIELD_FETCHED_AT = "at";
    private static final String FIELD_CITY = "city";
    private static final String FIELD_SKY = "sky";
    private static final String FIELD_TEMP = "temp";
    private static final String FIELD_AQI = "aqi";
    private static final String FIELD_LATITUDE = "lat";
    private static final String FIELD_LONGITUDE = "lon";

    private final ISettingsStore storage;

    /**
     * @param storage 配置存取口，不可为 null
     */
    public WeatherCacheStore(ISettingsStore storage) {
        if (storage == null) {
            throw new IllegalArgumentException("天气缓存需要存储口");
        }
        this.storage = storage;
    }

    /**
     * 生产装配：落盘走数据层，取应用上下文。
     *
     * @param context 任意 Context
     * @return 缓存存取口
     */
    public static WeatherCacheStore create(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("天气缓存需要 Context");
        }
        Context app = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        return new WeatherCacheStore(SettingsStores.get(app));
    }

    /**
     * 读回上次落盘的天气。
     *
     * <p><b>纯读，不写盘</b>：坏记录只当「没有缓存」返回 null，<b>不在读的时候顺手删掉</b>。
     * 实测踩过这条：设备上把一条垃圾记录塞进 prefs 后启动，`load()` 确实删掉了它，
     * 但同一时刻 keepalive 的写入把整张内存快照 commit 回闪存，那条垃圾**又被写了回来**
     * （`weather_cache` 在启动后仍在）。多写者共用一个 SharedPreferences 时，
     * 「读的时候顺手删」根本删不干净，反而多一次无谓的 commit。
     * 解析成本是启动后一次几十字节的 JSON，留着不删没有任何代价。
     *
     * @return 带 {@link Weather#fetchedAtMs} 的天气对象；没有缓存 / 缓存损坏 / 一条读数都没有时返回 null
     */
    public Weather load() {
        JsonObject root = Json.obj(storage.getString(KEY_WEATHER_CACHE, null));
        if (root == null) {
            return null;
        }
        long fetchedAt = longOf(root, FIELD_FETCHED_AT, 0L);
        // 没有时刻的记录无法标注新旧，按「没有缓存」处理：宁可空白，也不摆一份说不清年龄的读数
        if (fetchedAt <= 0 || intOf(root, FIELD_VERSION, 0) != VERSION) {
            return null;
        }
        Weather weather = new Weather();
        weather.city = Json.str(root, FIELD_CITY);
        weather.sky = Json.str(root, FIELD_SKY);
        weather.tempC = tempOf(root);
        weather.aqi = intOf(root, FIELD_AQI, Weather.AQI_UNAVAILABLE);
        weather.latitude = doubleOf(root, FIELD_LATITUDE);
        weather.longitude = doubleOf(root, FIELD_LONGITUDE);
        weather.fetchedAtMs = fetchedAt;
        // 不能把几天前的读数当成刚拿到的实时数据摆着。
        weather.source = Weather.Source.CACHE;
        return weather.hasReading() ? weather : null;
    }

    /**
     * 把一次成功拿到的天气连同获取时刻落盘（同步写闪存）。
     *
     * @param weather 刚拿到的天气；为 null 或一条读数都没有时返回 false 且<b>不覆盖</b>旧缓存
     * @return 是否成功写入
     */
    public boolean save(Weather weather) {
        if (weather == null || !weather.hasReading()) {
            return false;
        }
        long fetchedAt = weather.fetchedAtMs > 0
                ? weather.fetchedAtMs : System.currentTimeMillis();
        return storage.putString(KEY_WEATHER_CACHE, encode(weather, fetchedAt));
    }

    // ---------------- 编码 ----------------

    /** 组装落盘 JSON；tempC 为 null 或 NaN 写成 JSON null，不写成 0。 */
    private static String encode(Weather weather, long fetchedAt) {
        JsonObject root = new JsonObject();
        root.addProperty(FIELD_VERSION, Integer.valueOf(VERSION));
        root.addProperty(FIELD_FETCHED_AT, Long.valueOf(fetchedAt));
        root.addProperty(FIELD_CITY, safe(weather.city));
        root.addProperty(FIELD_SKY, safe(weather.sky));
        root.addProperty(FIELD_TEMP, tempValue(weather.tempC));
        root.addProperty(FIELD_AQI, Integer.valueOf(
                weather.hasAqi() ? weather.aqi : Weather.AQI_UNAVAILABLE));
        root.addProperty(FIELD_LATITUDE, Double.valueOf(weather.latitude));
        root.addProperty(FIELD_LONGITUDE, Double.valueOf(weather.longitude));
        return root.toString();
    }

    /** null 城市 / 天空写成空串（JSON 里没有「字符串 null」这种语义可用）。 */
    private static String safe(String text) {
        return text == null ? "" : text;
    }

    /** 温度写盘值：NaN 与 null 一律写 JSON null，绝不写 0。 */
    private static Number tempValue(Double tempC) {
        return tempC == null || Double.isNaN(tempC.doubleValue()) ? null : tempC;
    }

    // ---------------- 解码 ----------------

    /** 温度读回：缺失 / null / 非数字 / NaN 一律 null，不补 0。 */
    private static Double tempOf(JsonObject root) {
        JsonElement element = root.get(FIELD_TEMP);
        if (!isPrimitive(element)) {
            return null;
        }
        try {
            double value = element.getAsDouble();
            return Double.isNaN(value) ? null : Double.valueOf(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 整数读回：缺失 / null / 非数字一律返回 {@code def}（AQI 的 def 是 -1 而不是 0）。 */
    private static int intOf(JsonObject root, String key, int def) {
        JsonElement element = root.get(key);
        if (!isPrimitive(element)) {
            return def;
        }
        try {
            return element.getAsInt();
        } catch (RuntimeException e) {
            return def;
        }
    }

    /** 长整数读回：缺失 / null / 非数字一律返回 {@code def}。 */
    private static long longOf(JsonObject root, String key, long def) {
        JsonElement element = root.get(key);
        if (!isPrimitive(element)) {
            return def;
        }
        try {
            return element.getAsLong();
        } catch (RuntimeException e) {
            return def;
        }
    }

    /** 浮点读回：缺失 / null / 非数字 / NaN 一律返回 0（经纬度只用于详情页展示，不参与读数判定）。 */
    private static double doubleOf(JsonObject root, String key) {
        JsonElement element = root.get(key);
        if (!isPrimitive(element)) {
            return 0d;
        }
        try {
            double value = element.getAsDouble();
            return Double.isNaN(value) ? 0d : value;
        } catch (RuntimeException e) {
            return 0d;
        }
    }

    /** 是 JSON 原始值（数字 / 字符串 / 布尔）才继续转；对象与数组都不算。 */
    private static boolean isPrimitive(JsonElement element) {
        return element != null && !element.isJsonNull() && element.isJsonPrimitive();
    }
}
