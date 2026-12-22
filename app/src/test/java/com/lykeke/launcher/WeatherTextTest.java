package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;

import com.lykeke.launcher.weather.Weather;

import org.junit.Test;

/** 天气文本映射测试（纯函数，无需网络）。 */
public class WeatherTextTest {

    @Test
    public void mapsWmoCodes() {
        assertEquals("晴", Weather.wmoSky(0));
        assertEquals("阴", Weather.wmoSky(3));
        assertEquals("雨", Weather.wmoSky(63));
        assertEquals("雪", Weather.wmoSky(75));
        assertEquals("雷阵雨", Weather.wmoSky(95));
        assertEquals("多云", Weather.wmoSky(999));
    }

    @Test
    public void mapsAqiGrades() {
        assertEquals("优", Weather.aqiText(30));
        assertEquals("良", Weather.aqiText(80));
        assertEquals("轻度污染", Weather.aqiText(120));
        assertEquals("中度污染", Weather.aqiText(153));
        assertEquals("重度污染", Weather.aqiText(250));
        assertEquals("严重污染", Weather.aqiText(400));
    }

    @Test
    public void cleansCityNames() {
        assertEquals("武侯区", Weather.cleanCity(" 成都市武侯区 "));
        assertEquals("北京", Weather.cleanCity("中国北京市"));
        assertEquals("浦东新区", Weather.cleanCity("浦东新区"));
        assertEquals("", Weather.cleanCity(null));
    }
}
