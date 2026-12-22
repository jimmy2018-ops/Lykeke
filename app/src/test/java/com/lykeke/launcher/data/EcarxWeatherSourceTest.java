package com.lykeke.launcher.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.weather.Weather;

import org.junit.Test;

/**
 *
 * <p>模拟器与 CS11 上根本没有 {@code com.ecarx.sdk.weather.WeatherAPI}，这正是要覆盖的
 * 主场景：<b>没有厂商库时不崩、不卡</b>。真实车机上那条通路只能在真车验，
 * 所以这里钉的是「缺失时的行为」，与「探测与调用同一判据」。
 */
public class EcarxWeatherSourceTest {

    @Test
    public void missingSdkDoesNotCrash() {
        EcarxWeatherSource source = new EcarxWeatherSource(null);
        // 没有 Context 也不能崩：available() 为 false，query() 返回 null
        assertFalse(source.available());
        assertNull(source.query(31.2, 121.4));
    }

    @Test
    public void queryReturnsNullWithoutSdkClass() {
        // 本测试进程里没有厂商类：Class.forName 会抛，必须被吃掉
        EcarxWeatherSource source = new EcarxWeatherSource(null);
        assertNull("没有厂商库时只能是「没拿到」，不能补数据", source.query(0.0, 0.0));
    }

    @Test
    public void probeAndQueryShareTheSameVerdict() {
        EcarxWeatherSource source = new EcarxWeatherSource(null);
        // 探测说不可用，查询就该什么也不返回——不允许「探测说支持、调用却失败」
        boolean available = source.available();
        Weather result = source.query(30.0, 120.0);
        if (!available) {
            assertNull("探测不可用时查询必须也是空", result);
        }
    }

    @Test
    public void toStringDoesNotLeakCoordinates() {
        EcarxWeatherSource source = new EcarxWeatherSource(null);
        assertNotNull(source.toString());
        assertFalse("日志友好名里不许出现坐标", source.toString().contains("31.2"));
    }
}
