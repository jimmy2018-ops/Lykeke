package com.lykeke.launcher.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>三件事必须钉死，任何一条松了都会在断网的车机上变成假数据：
 * <ol>
 *   <li>往返一致：写进去什么读出来就是什么，字段一个都不许漂；</li>
 *   <li>{@code aqi = -1}（无效）与 {@code aqi = 0}（真实读数）往返之后仍然是两个不同的值——
 *   <li>损坏 / 缺字段 / 版本不符 / 没有时刻都当作「没有缓存」，不崩、不猜、不补 0。</li>
 * </ol>
 *
 * <p>走的是真实写入路径 {@link StorageRepository}（同步 {@code commit}），
 * 只把底层 {@code SharedPreferences} 换成内存桩——所以「熄火断电也落盘」这条语义
 * 在单测里走的是与生产同一行代码。
 */
public class WeatherCacheStoreTest {

    /** 固定的「获取时刻」，避免用例跟着真实时钟走。 */
    private static final long FETCHED_AT = 1_767_000_000_000L;

    private InMemorySharedPreferences prefs;
    private WeatherCacheStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        store = new WeatherCacheStore(SettingsStores.adapt(new StorageRepository(prefs)));
    }

    /** 造一个字段齐全的天气对象。 */
    private static Weather full() {
        Weather w = new Weather();
        w.city = "上海市";
        w.sky = "多云";
        w.tempC = Double.valueOf(23.5);
        w.aqi = 42;
        w.latitude = 31.2304;
        w.longitude = 121.4737;
        w.fetchedAtMs = FETCHED_AT;
        return w;
    }

    // ---------------- 1. 往返 ----------------

    @Test
    public void roundTripKeepsEveryDisplayableField() {
        assertTrue(store.save(full()));
        Weather back = store.load();
        assertNotNull("存进去就该读得回来", back);
        assertEquals("上海市", back.city);
        assertEquals("多云", back.sky);
        assertEquals(Double.valueOf(23.5), back.tempC);
        assertEquals(42, back.aqi);
        assertEquals(31.2304, back.latitude, 0.000001);
        assertEquals(121.4737, back.longitude, 0.000001);
        assertEquals("获取时刻是「几小时前」的唯一依据，必须一字不差", FETCHED_AT, back.fetchedAtMs);
    }

    @Test
    public void roundTripKeepsRealZeroAqiAsZero() {
        Weather w = full();
        w.aqi = 0;
        store.save(w);
        Weather back = store.load();
        assertNotNull(back);
        assertEquals("真实读数 0 往返之后仍是 0", 0, back.aqi);
        assertTrue("补了 hasReading 之后 0 仍算有读数", back.hasAqi());
    }

    @Test
    public void roundTripKeepsUnavailableAqiAsSentinelNotZero() {
        Weather w = full();
        w.aqi = Weather.AQI_UNAVAILABLE;
        store.save(w);
        Weather back = store.load();
        assertNotNull(back);
        assertEquals("无效 AQI 必须原样保住 -1，绝不能被解成 0",
                Weather.AQI_UNAVAILABLE, back.aqi);
        assertFalse("解成 0 的话这里会变成 true，屏幕上就会出现编出来的「AQI: 0」", back.hasAqi());
    }

    @Test
    public void roundTripKeepsNullTempAsNull() {
        Weather w = full();
        w.tempC = null;
        store.save(w);
        Weather back = store.load();
        assertNotNull("没有温度也还有天空 / AQI，整条不该被丢弃", back);
        assertNull("null 温度往返之后仍是 null，不许变成 0 度", back.tempC);
    }

    @Test
    public void saveStampsFetchTimeWhenMissing() {
        Weather w = full();
        w.fetchedAtMs = 0L;              // 刚从网络拿回来就是这个形状
        long before = System.currentTimeMillis();
        store.save(w);
        Weather back = store.load();
        assertNotNull(back);
        assertTrue("没带时刻时由落盘这一侧补上，且是当前附近的时间",
                back.fetchedAtMs >= before && back.fetchedAtMs <= System.currentTimeMillis());
    }

    @Test
    public void saveExplicitFetchTimeIsKept() {
        Weather w = full();
        w.fetchedAtMs = FETCHED_AT;
        store.save(w);
        assertEquals("已经带时刻的（例如从缓存改存）不许被改成当前时间",
                FETCHED_AT, store.load().fetchedAtMs);
    }

    // ---------------- 2. 不该写进去的 ----------------

    @Test
    public void saveRejectsWeatherWithoutAnyReading() {
        assertFalse("一条读数都没有的天气不值得落盘", store.save(new Weather()));
        assertNull("而且不许覆盖掉旧缓存", store.load());
    }

    @Test
    public void saveRejectsNullWithoutTouchingExistingCache() {
        store.save(full());
        assertFalse(store.save(null));
        assertEquals("null 不许把已有缓存洗掉", FETCHED_AT, store.load().fetchedAtMs);
    }

    @Test
    public void saveKeepsCityOnlyRecordAsNothing() {
        Weather w = new Weather();
        w.city = "上海市";                 // 只有地名，没有温度 / 天空 / AQI
        w.fetchedAtMs = FETCHED_AT;
        assertFalse("只有城市名不算读数：卡片上没有可显示的东西", store.save(w));
    }

    // ---------------- 3. 损坏与缺字段（一律当没有缓存，不崩） ----------------

    @Test
    public void noCacheAtAllReturnsNull() {
        assertNull(store.load());
    }

    @Test
    public void garbageStringIsTreatedAsNoCache() {
        writeRaw("这不是 JSON");
        assertNull("坏串当没有缓存，不许抛异常", store.load());
    }

    @Test
    public void emptyAndNullRawAreTreatedAsNoCache() {
        writeRaw("");
        assertNull(store.load());
        writeRaw(null);
        assertNull(store.load());
    }

    @Test
    public void arrayPayloadIsTreatedAsNoCache() {
        writeRaw("[1,2,3]");
        assertNull("顶层不是对象就当没有缓存", store.load());
    }

    @Test
    public void recordWithoutTimestampIsTreatedAsNoCache() {
        writeRaw("{\"v\":1,\"city\":\"上海市\",\"sky\":\"多云\",\"temp\":20,\"aqi\":30}");
        assertNull("没有获取时刻就无法标注新旧，宁可当没有缓存", store.load());
    }

    @Test
    public void recordWithNonNumericTimestampIsTreatedAsNoCache() {
        writeRaw("{\"v\":1,\"at\":\"昨天\",\"city\":\"上海市\",\"sky\":\"多云\",\"temp\":20}");
        assertNull(store.load());
    }

    @Test
    public void recordWithZeroTimestampIsTreatedAsNoCache() {
        writeRaw("{\"v\":1,\"at\":0,\"city\":\"上海市\",\"sky\":\"多云\",\"temp\":20}");
        assertNull(store.load());
    }

    @Test
    public void recordWithFutureTimestampStillLoads() {
        // 时钟回拨：时刻写到未来并不是「损坏」，读回照常，年龄由 WeatherAgeText 兜底成「刚刚」
        writeRaw("{\"v\":1,\"at\":" + (FETCHED_AT + 999_999_999L) + ",\"sky\":\"多云\",\"temp\":20}");
        Weather back = store.load();
        assertNotNull(back);
        assertEquals("多云", back.sky);
    }

    @Test
    public void recordWithUnknownVersionIsTreatedAsNoCache() {
        writeRaw("{\"v\":99,\"at\":" + FETCHED_AT + ",\"sky\":\"多云\",\"temp\":20}");
        assertNull("版本对不上说明字段含义变了，不许硬解", store.load());
    }

    @Test
    public void recordWithoutVersionIsTreatedAsNoCache() {
        writeRaw("{\"at\":" + FETCHED_AT + ",\"sky\":\"多云\",\"temp\":20}");
        assertNull(store.load());
    }

    @Test
    public void recordWithOnlyTimestampIsTreatedAsNoCache() {
        writeRaw("{\"v\":1,\"at\":" + FETCHED_AT + "}");
        assertNull("只有时刻没有读数 = 没有缓存", store.load());
    }

    @Test
    public void nonNumericTempIsTreatedAsNullNotZero() {
        writeRaw("{\"v\":1,\"at\":" + FETCHED_AT + ",\"sky\":\"多云\",\"temp\":\"热\"}");
        Weather back = store.load();
        assertNotNull(back);
        assertNull("字段不是数字就当没有温度，绝不补 0 度", back.tempC);
    }

    @Test
    public void objectTempIsTreatedAsNull() {
        writeRaw("{\"v\":1,\"at\":" + FETCHED_AT + ",\"sky\":\"多云\",\"temp\":{\"v\":1}}");
        Weather back = store.load();
        assertNotNull(back);
        assertNull(back.tempC);
    }

    @Test
    public void nonNumericAqiFallsBackToSentinelNotZero() {
        writeRaw("{\"v\":1,\"at\":" + FETCHED_AT + ",\"sky\":\"多云\",\"aqi\":\"好\"}");
        Weather back = store.load();
        assertNotNull(back);
        assertEquals("坏 AQI 回到哨兵 -1，不是 0", Weather.AQI_UNAVAILABLE, back.aqi);
    }

    @Test
    public void missingFieldsKeepTheirHonestDefaults() {
        writeRaw("{\"v\":1,\"at\":" + FETCHED_AT + ",\"temp\":18}");
        Weather back = store.load();
        assertNotNull(back);
        assertEquals("缺城市就是空串，不编地名", "", back.city);
        assertEquals("缺天空就是空串", "", back.sky);
        assertEquals("缺 AQI 是 -1", Weather.AQI_UNAVAILABLE, back.aqi);
        assertEquals("缺经纬度是 0", 0d, back.latitude, 0.000001);
        assertEquals("温度在", Double.valueOf(18), back.tempC);
    }

    @Test
    public void nullJsonFieldsAreTolerated() {
        writeRaw("{\"v\":1,\"at\":" + FETCHED_AT
                + ",\"city\":null,\"sky\":null,\"temp\":null,\"aqi\":null,\"lat\":null}");
        assertNull("全都是 null：一条读数都没有，当没有缓存", store.load());
    }

    // ---------------- 4. 读路径纯只读（不在读的时候写盘） ----------------

    @Test
    public void loadNeverWritesToStorage() {
        // 实测教训：load() 曾经在遇到垃圾记录时顺手 clear()，结果同一时刻别的写入方
        // 把整张内存快照 commit 回闪存，垃圾记录又被写了回来。读路径因此只读不写。
        writeRaw("这不是 JSON");
        prefs.edit().commit();                       // 计一次基线
        int baseline = prefs.getCommitCount();
        assertNull(store.load());
        assertEquals("load() 不许产生任何 commit", baseline, prefs.getCommitCount());
        assertTrue("也不许把记录删掉（删了也会被别的写入方写回来）",
                prefs.contains(WeatherCacheStore.KEY_WEATHER_CACHE));
    }

    @Test
    public void missingKeyCostsNoCommit() {
        assertNull(store.load());
        assertEquals("键不存在时更不该有任何写盘", 0, prefs.getCommitCount());
    }

    @Test
    public void garbageRecordStaysHarmlessAndRepeatedLoadsStayNull() {
        writeRaw("{\"v\":1,\"at\":\"昨天\"}");
        assertNull(store.load());
        assertNull("反复读也不崩、也不改变结论", store.load());
    }

    @Test
    public void saveSurvivesWritingThroughTheRealCommitPath() {
        ISettingsStore storage = SettingsStores.adapt(new StorageRepository(prefs));
        WeatherCacheStore viaAdapter = new WeatherCacheStore(storage);
        assertTrue(viaAdapter.save(full()));
        assertEquals("每落一次都走一次同步 commit（熄火断电不丢的保证就靠它）", 1, prefs.getCommitCount());
    }

    @Test(expected = IllegalArgumentException.class)
    public void nullStorageIsRejected() {
        new WeatherCacheStore(null);
    }

    // ---------------- 工具 ----------------

    /** 直接往存储里塞一段原始串，模拟「上一次写到一半断电」的脏记录。 */
    private void writeRaw(String raw) {
        ISettingsStore storage = SettingsStores.adapt(new StorageRepository(prefs));
        storage.putString(WeatherCacheStore.KEY_WEATHER_CACHE, raw);
    }
}
