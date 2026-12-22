package com.lykeke.launcher.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.lykeke.launcher.net.Json;

import org.junit.Test;

import java.util.List;

/**
 * {@link Weather#parseDaily(Weather, JsonObject)} 单测（纯逻辑，无 Robolectric）。
 *
 * <p>用 {@link Json#obj(String)} 喂真实形状的 Open-Meteo 响应片段，覆盖派单书 §5 列的六种情形：
 * 正常 7 条、{@code daily} 缺、四数组长度不一取最小、单天 {@code weather_code} 为 null 跳过该字段、
 * {@code time} 非法跳过该天、以及既有 {@code current} 语义不受影响。
 *
 * <p>为什么直接测包内静态方法而不是走 {@code fetch}：{@code fetch} 要发三次 HTTP，
 * 单测里不能联网，也不该为它引入假服务器；解析规则本身就是这段逻辑的全部风险点。
 */
public class WeatherDailyTest {

    /** 七天的诊断用日期串，固定写死，不依赖运行当天的日期。 */
    private static final String[] DAYS = {
            "2026-10-26", "2026-10-27", "2026-10-28", "2026-10-29",
            "2026-10-30", "2026-10-31", "2026-11-01",
    };

    @Test
    public void parsesSevenDays() {
        Weather w = new Weather();
        Weather.parseDaily(w, Json.obj(response(DAYS,
                "61,63,65,80,3,1,0",
                "22.5,21.0,19.5,20.0,23.0,24.5,25.0",
                "13.0,12.5,11.0,12.0,14.0,15.0,16.0")));
        assertEquals("forecast_days=7 期望 7 条", 7, w.daily.size());
        Forecast first = w.daily.get(0);
        assertEquals("第一天日期按真实日历换算", 20752L, first.epochDay);
        assertEquals(61, first.skyCode);
        assertEquals(22.5, first.tempMaxC, 0.0001);
        assertEquals(13.0, first.tempMinC, 0.0001);
        assertEquals("末条日期跨月也对", 20758L, w.daily.get(6).epochDay);
    }

    @Test
    public void missingDailyKeepsEmptyList() {
        Weather w = new Weather();
        Weather.parseDaily(w, Json.obj("{\"current\":{\"temperature_2m\":18.5,\"weather_code\":3}}"));
        assertNotNull("daily 永不为 null", w.daily);
        assertTrue("缺 daily 就是空表，不编造预报", w.daily.isEmpty());
    }

    @Test
    public void nullRootKeepsEmptyList() {
        Weather w = new Weather();
        Weather.parseDaily(w, null);
        assertNotNull(w.daily);
        assertTrue(w.daily.isEmpty());
    }

    @Test
    public void unevenArraysTakeShortestLength() {
        Weather w = new Weather();
        // time 有 7 个，weather_code 5 个，max 4 个，min 6 个 → 条数取 4
        Weather.parseDaily(w, Json.obj(response(DAYS, "1,2,3,4,5", "20,21,22,23",
                "10,11,12,13,14,15")));
        assertEquals("条数取四者最小值", 4, w.daily.size());
    }

    @Test
    public void emptyArrayMeansNoForecast() {
        Weather w = new Weather();
        Weather.parseDaily(w, Json.obj(response(new String[]{}, "", "", "")));
        assertTrue("长度为 0 时整块放弃", w.daily.isEmpty());
    }

    @Test
    public void nullWeatherCodeOnlyBlanksThatField() {
        Weather w = new Weather();
        Weather.parseDaily(w, Json.obj(response(new String[]{"2026-10-26", "2026-10-27"},
                "null,61", "22.5,21.0", "13.0,12.5")));
        assertEquals("null 的天气码不丢整天", 2, w.daily.size());
        assertEquals("null 码记未知，不当成 0（0 是「晴」）",
                Forecast.SKY_UNKNOWN, w.daily.get(0).skyCode);
        assertEquals("同一天的其余字段照收", 22.5, w.daily.get(0).tempMaxC, 0.0001);
        assertEquals("下一天照常解析", 61, w.daily.get(1).skyCode);
    }

    @Test
    public void nullTemperatureKeepsDayWithNaN() {
        Weather w = new Weather();
        Weather.parseDaily(w, Json.obj(response(new String[]{"2026-10-26"},
                "61", "null", "13.0")));
        assertEquals("温度缺一项仍保留这一天", 1, w.daily.size());
        assertTrue("缺温度记 NaN，不记 0", Double.isNaN(w.daily.get(0).tempMaxC));
        assertEquals(13.0, w.daily.get(0).tempMinC, 0.0001);
    }

    @Test
    public void invalidTimeSkipsThatDayOnly() {
        Weather w = new Weather();
        Weather.parseDaily(w, Json.obj(response(
                new String[]{"2026-10-26", "不是日期", "2026-10-28"},
                "61,63,65", "22.5,21.0,19.5", "13.0,12.5,11.0")));
        assertEquals("坏日期只跳过那一条", 2, w.daily.size());
        assertEquals(20752L, w.daily.get(0).epochDay);
        assertEquals("跳过中间那条后第三条照收", 20754L, w.daily.get(1).epochDay);
    }

    @Test
    public void currentFieldsAreUnaffected() {
        Weather w = new Weather();
        JsonObject root = Json.obj("{\"current\":{\"temperature_2m\":18.5,\"weather_code\":3},"
                + "\"daily\":{\"time\":[\"2026-10-26\"],\"weather_code\":[61],"
                + "\"temperature_2m_max\":[22.5],\"temperature_2m_min\":[13.0]}}");
        Weather.parseDaily(w, root);
        assertEquals("解析预报不写 tempC", null, w.tempC);
        assertEquals("解析预报不写 sky", "", w.sky);
        assertEquals("解析预报不写 aqi：保持「没取到」哨兵值，不是 0",
                Weather.AQI_UNAVAILABLE, w.aqi);
        assertEquals("预报照收", 1, w.daily.size());
    }

    @Test
    public void fullResponseKeepsCurrentAndDaily() {
        Weather w = new Weather();
        JsonObject root = Json.obj("{\"current\":{\"temperature_2m\":18.5,\"weather_code\":3},"
                + "\"daily\":{\"time\":[\"2026-10-26\",\"2026-10-27\"],"
                + "\"weather_code\":[61,0],"
                + "\"temperature_2m_max\":[22.5,25.0],"
                + "\"temperature_2m_min\":[13.0,16.0]}}");
        // 先按既有 current 语义取一遍（与 fetchTemperatureAndSky 同一段逻辑），再解析 daily
        JsonObject cur = Json.obj(root, "current");
        w.tempC = cur.get("temperature_2m").getAsDouble();
        w.sky = Weather.wmoSky(cur.get("weather_code").getAsInt());
        Weather.parseDaily(w, root);
        assertEquals("既有 current 语义不受影响：温度", 18.5, w.tempC, 0.0001);
        assertEquals("既有 current 语义不受影响：天空码 3 映射为「阴」", "阴", w.sky);
        assertEquals("预报独立成表", 2, w.daily.size());
    }

    @Test
    public void newWeatherStartsWithEmptyDailyNotNull() {
        Weather w = new Weather();
        assertNotNull("构造即空表，永不为 null", w.daily);
        assertTrue(w.daily.isEmpty());
    }

    @Test
    public void parsedListIsNotSharedBetweenInstances() {
        Weather a = new Weather();
        Weather b = new Weather();
        Weather.parseDaily(a, Json.obj(response(new String[]{"2026-10-26"}, "1", "20", "10")));
        assertEquals(1, a.daily.size());
        assertTrue("另一个实例不受影响（不是共享静态表）", b.daily.isEmpty());
    }

    /** 拼一份 Open-Meteo {@code daily} 结构；数组段按逗号切分，元素原样写进 JSON（支持 null 字面量）。 */
    private static String response(String[] times, String codeList, String maxList, String minList) {
        return "{\"daily\":{\"time\":" + jsonArray(times)
                + ",\"weather_code\":" + rawArray(codeList)
                + ",\"temperature_2m_max\":" + rawArray(maxList)
                + ",\"temperature_2m_min\":" + rawArray(minList) + "}}";
    }

    /** 日期数组：元素加引号。 */
    private static String jsonArray(String[] values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(values[i]).append('"');
        }
        return sb.append(']').toString();
    }

    /** 数值 / null 混写数组：元素原样写，空串表示空数组。 */
    private static String rawArray(String csv) {
        return "[" + csv + "]";
    }
}
