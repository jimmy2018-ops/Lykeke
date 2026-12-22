package com.lykeke.launcher.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.weather.Weather;

import org.junit.Test;

/**
 *
 * <p>这几条是「真车上会犯、模拟器上看不出来」的那类错误：温度 getter 名字换了就整个
 * 拿不到、超时不生效把界面卡死、没有读数却补出 0 度。全部用假回调对象钉死。
 */
public class OemWeatherReplyTest {

    /** 形状 A：SDK 常见命名（getTemperature / getWeatherPhenomena / getCity）。 */
    public static class ReplyA {

        public double getTemperature() {
            return 23.4;
        }

        public String getWeatherPhenomena() {
            return "多云";
        }

        public String getCity() {
            return "上海市";
        }
    }

    /** 形状 B：只给 getTemp + getLocationName（换一批 SDK 就是这个样子）。 */
    public static class ReplyB {

        public int getTemp() {
            return 18;
        }

        public String getLocationName() {
            return "成都市武侯区";
        }
    }

    /** 形状 C：只有 getcTemperature 这种特殊命名。 */
    public static class ReplyC {

        public float getcTemperature() {
            return 9.5f;
        }
    }

    /** 形状 D：什么都没有（错误回调）。 */
    public static class ReplyEmpty {

        public int getErrorCode() {
            return -1;
        }
    }

    @Test
    public void readsPrimaryNaming() {
        Weather weather = OemWeatherReply.parse(new ReplyA());
        assertNotNull(weather);
        assertEquals(Double.valueOf(23.4), weather.tempC);
        assertEquals("多云", weather.sky);
        assertEquals("上海", weather.city);
        assertEquals(Weather.Source.CAR, weather.source);
    }

    @Test
    public void fallsBackToAlternateGetterNames() {
        Weather weather = OemWeatherReply.parse(new ReplyB());
        assertNotNull("getTemperature 不存在时要试 getTemp", weather);
        assertEquals(Double.valueOf(18), weather.tempC);
        // 城市名与公网走同一条清洗口径：「成都市武侯区」压成「武侯区」，
        // 车机窄屏放得下，也不出现「XX市XX区」这种半截地名
        assertEquals("武侯区", weather.city);
    }

    @Test
    public void understandsCodenameGetterForTemperature() {
        Weather weather = OemWeatherReply.parse(new ReplyC());
        assertNotNull("getcTemperature 这一批命名也要认", weather);
        assertEquals(9.5, weather.tempC.doubleValue(), 0.001);
    }

    @Test
    public void noReadingsMeansNoData() {
        assertNull("取不出温度也取不出天空就是没有数据，不能补 0 度多云",
                OemWeatherReply.parse(new ReplyEmpty()));
        assertNull(OemWeatherReply.parse(null));
    }

    @Test
    public void cityIsCleaned() {
        // 车机屏幕窄：城市名要走与公网同一条清洗口径
        assertEquals("武侯区", OemWeatherReply.parse(new ReplyB()).city);
    }

    @Test
    public void awaitReturnsNullWhenNeverCalledBack() {
        OemWeatherReply reply = new OemWeatherReply();
        long start = System.currentTimeMillis();
        Weather weather = reply.await(120L);
        long cost = System.currentTimeMillis() - start;
        assertNull("4 秒内没回调就是没拿到", weather);
        assertTrue("必须真的等过，不能立刻返回（否则车机上一定漏数据）", cost >= 100);
        assertTrue("不能等过头，界面会卡在加载中", cost < 2_000);
    }

    @Test
    public void awaitReturnsTheFirstReading() {
        OemWeatherReply reply = new OemWeatherReply();
        reply.offer(new ReplyA());
        reply.offer(new ReplyB());
        Weather weather = reply.await(500L);
        assertNotNull(weather);
        assertEquals("先到的那份胜出，后面的不覆盖", Double.valueOf(23.4), weather.tempC);
    }

    @Test
    public void awaitIgnoresEmptyPayloads() {
        OemWeatherReply reply = new OemWeatherReply();
        reply.offer(new ReplyEmpty());
        reply.offer(null);
        assertNull("没有读数的回调不该让 await 提前返回", reply.await(120L));
    }

    @Test
    public void zeroTimeoutNeverBlocks() {
        OemWeatherReply reply = new OemWeatherReply();
        assertNull(reply.await(0L));
        assertNull(reply.await(-5L));
    }

    @Test
    public void noCoordinateOrIdentifierLeaksInWeather() {
        Weather weather = OemWeatherReply.parse(new ReplyA());
        // 车机回调不该顺带写入经纬度：那是调用方按定位填的，不是厂商给的
        assertEquals(0.0, weather.latitude, 0.0);
        assertEquals(0.0, weather.longitude, 0.0);
        assertFalse("车机接口不提供 AQI，别当有读数", weather.hasAqi());
    }
}
