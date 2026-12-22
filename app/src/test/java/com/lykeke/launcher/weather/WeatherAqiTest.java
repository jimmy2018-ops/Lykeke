package com.lykeke.launcher.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.lykeke.launcher.net.Json;

import org.junit.Test;

/**
 * AQI「有读数 / 没读数」的判定口径单测（纯逻辑，无网络）。
 *
 * 界面于是分不出「没取到」与「空气极干净」，两种情况都显示成 {@code AQI: 0 优}。
 * 现在没取到时字段保持 {@link Weather#AQI_UNAVAILABLE}（-1），
 * {@link Weather#hasAqi()} 是唯一判据。
 *
 * <p>为什么测 {@link Weather#usAqiOf(JsonObject)}：这是「读到的数字算不算读数」的
 * 唯一决策点。{@code fetchAirQuality} 只负责把它的结果写进字段，
 * 而它自己直接发 HTTP，单测里不能联网。
 */
public class WeatherAqiTest {

    /** 组一个响应并取出其中的 current 块（形状与 air-quality-api 一致）。 */
    private static JsonObject current(String body) {
        return Json.obj(Json.obj("{\"current\":" + body + "}"), "current");
    }

    // ---------------- 解析层：什么算「有读数」 ----------------

    @Test
    public void numericReadingIsParsed() {
        assertEquals(Integer.valueOf(42), Weather.usAqiOf(current("{\"us_aqi\":42}")));
    }

    @Test
    public void realZeroReadingIsKeptAsZero() {
        assertEquals("真实读数 0 必须原样保留，不能当成没取到", Integer.valueOf(0),
                Weather.usAqiOf(current("{\"us_aqi\":0}")));
    }

    @Test
    public void nullValueIsNotAReading() {
        assertNull("字段为 null 说明服务端没给数", Weather.usAqiOf(current("{\"us_aqi\":null}")));
    }

    @Test
    public void missingKeyIsNotAReading() {
        assertNull(Weather.usAqiOf(current("{\"other\":1}")));
    }

    @Test
    public void missingCurrentBlockIsNotAReading() {
        JsonObject root = Json.obj("{\"error\":true,\"reason\":\"bad request\"}");
        assertNull("响应里没有 current（出错时的常见形状）就没有读数",
                Weather.usAqiOf(Json.obj(root, "current")));
    }

    @Test
    public void nullCurrentIsNotAReading() {
        assertNull(Weather.usAqiOf(null));
    }

    @Test
    public void nonPrimitiveValueIsNotAReading() {
        assertNull("对象 / 数组不是读数", Weather.usAqiOf(current("{\"us_aqi\":{\"v\":1}}")));
        assertNull(Weather.usAqiOf(current("{\"us_aqi\":[1,2]}")));
    }

    // ---------------- 字段语义：默认值与判据 ----------------

    @Test
    public void freshWeatherHasNoAqi() {
        Weather w = new Weather();
        assertEquals("新建对象就是「没取到」，不是 0", Weather.AQI_UNAVAILABLE, w.aqi);
        assertFalse(w.hasAqi());
    }

    @Test
    public void sentinelIsNegativeSoItCannotCollideWithAReading() {
        assertTrue("哨兵值必须是负数：AQI 读数最小是 0", Weather.AQI_UNAVAILABLE < 0);
    }

    @Test
    public void hasAqiIsTrueForZeroAndPositive() {
        Weather zero = new Weather();
        zero.aqi = 0;
        assertTrue("真实读数 0 算有读数", zero.hasAqi());

        Weather high = new Weather();
        high.aqi = 180;
        assertTrue(high.hasAqi());
    }

    @Test
    public void hasAqiIsFalseForSentinel() {
        Weather w = new Weather();
        w.aqi = Weather.AQI_UNAVAILABLE;
        assertFalse("哨兵值不算读数", w.hasAqi());
    }

    @Test
    public void toStringOmitsAqiWhenMissing() {
        Weather w = new Weather();
        w.city = "上海市";
        w.sky = "多云";
        assertFalse("诊断串里也不许出现凭空的 AQI 0", w.toString().contains("AQI"));

        w.aqi = 0;
        assertTrue("真读数 0 要出现", w.toString().contains("AQI: 0"));
    }
}
