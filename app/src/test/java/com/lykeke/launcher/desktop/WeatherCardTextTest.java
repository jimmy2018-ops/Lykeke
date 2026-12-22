package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.weather.Weather;

import org.junit.Test;

/**
 * 天气卡「有数据才显示」单测（纯逻辑，无 Robolectric）。
 *
 * <ol>
 *   <li>天空为空串时不能留下孤立的 {@code " · "} 分隔符；</li>
 *   <li>温度没取到（null）时不能显示 {@code "--°"} 这种像读数的占位；</li>
 *   <li>AQI 没取到（{@link Weather#AQI_UNAVAILABLE}）时不能显示 {@code "AQI: 0"}，
 *       而真实读数 0 必须照常显示——两者要分得开。</li>
 * </ol>
 *
 * <p>为什么测这个类：判定与拼接收在 {@link WeatherCardText} 一处，卡片视图只剩
 * 「把字符串写进控件 + 按空不空切显隐」。视图层没有可断言的分支，纯逻辑层有。
 */
public class WeatherCardTextTest {

    /** 造一个字段齐全的天气对象，各用例只覆盖自己关心的那一项。 */
    private static Weather weather(String sky, Double tempC, int aqi) {
        Weather w = new Weather();
        w.city = "上海市";
        w.sky = sky;
        w.tempC = tempC;
        w.aqi = aqi;
        return w;
    }

    // ---------------- 天空段：不许出现孤立分隔符 ----------------

    @Test
    public void emptySkyDoesNotProduceDanglingSeparator() {
        String line = WeatherCardText.skyLine(weather("", 18.0, 42));
        assertFalse("天空为空时不能拼出「 · 优」这种半截话，实际: " + line, line.contains("·"));
        assertEquals("只剩 AQI 分级", "优", line);
    }

    @Test
    public void nullSkyIsTreatedAsMissing() {
        assertEquals("优", WeatherCardText.skyLine(weather(null, 18.0, 42)));
    }

    @Test
    public void blankSkyIsTreatedAsMissing() {
        assertEquals("纯空白也算没写", "优", WeatherCardText.skyLine(weather("   ", 18.0, 42)));
    }

    @Test
    public void skyAndGradeAreJoinedWithSeparatorWhenBothPresent() {
        assertEquals("多云 · 优", WeatherCardText.skyLine(weather("多云", 18.0, 30)));
    }

    @Test
    public void skyAloneWhenAqiMissing() {
        assertEquals("没有 AQI 分级时只显示天空", "多云",
                WeatherCardText.skyLine(weather("多云", 18.0, Weather.AQI_UNAVAILABLE)));
    }

    @Test
    public void wholeLineEmptyWhenBothMissing() {
        assertEquals("天空与 AQI 都没有：整段留空，不返回占位符",
                "", WeatherCardText.skyLine(weather("", null, Weather.AQI_UNAVAILABLE)));
    }

    @Test
    public void nullWeatherYieldsEmptyText() {
        assertEquals("", WeatherCardText.skyLine(null));
        assertEquals("", WeatherCardText.temperature(null));
        assertEquals("", WeatherCardText.aqiLine(null));
        assertFalse(WeatherCardText.hasSky(null));
    }

    // ---------------- 温度段：不许用「--°」冒充读数 ----------------

    @Test
    public void nullTempRendersEmptyInsteadOfPlaceholder() {
        String text = WeatherCardText.temperature(weather("多云", null, 42));
        assertEquals("温度没取到就留空，不留 --°", "", text);
        assertFalse("不许出现占位横线", text.contains("--"));
    }

    @Test
    public void tempIsRoundedWithDegreeSign() {
        assertEquals("23°", WeatherCardText.temperature(weather("多云", 23.4, 42)));
        assertEquals("24°", WeatherCardText.temperature(weather("多云", 23.6, 42)));
    }

    @Test
    public void zeroDegreeIsARealReading() {
        assertEquals("0 度是真读数，照常显示", "0°",
                WeatherCardText.temperature(weather("多云", 0.0, 42)));
    }

    // ---------------- AQI 段：无效值不许显示成 0 ----------------

    @Test
    public void unavailableAqiIsNotShownAsZero() {
        String line = WeatherCardText.aqiLine(weather("多云", 18.0, Weather.AQI_UNAVAILABLE));
        assertEquals("没取到 AQI 就留空", "", line);
        assertFalse("不许显示编出来的 0", line.contains("0"));
    }

    @Test
    public void realZeroAqiIsShown() {
        assertEquals("真实读数 0 必须照常显示（与「没取到」区分开）", "AQI: 0",
                WeatherCardText.aqiLine(weather("多云", 18.0, 0)));
    }

    @Test
    public void normalAqiIsShownWithPrefix() {
        assertEquals("AQI: 42", WeatherCardText.aqiLine(weather("多云", 18.0, 42)));
    }

    // ---------------- 图标显隐判据 ----------------

    @Test
    public void hasSkyOnlyWhenSkyKnown() {
        assertTrue(WeatherCardText.hasSky(weather("多云", 18.0, 42)));
        assertFalse("天空未知时图标不该露出来冒充晴天",
                WeatherCardText.hasSky(weather("", 18.0, 42)));
        assertFalse(WeatherCardText.hasSky(weather(null, 18.0, 42)));
        assertFalse(WeatherCardText.hasSky(weather("  ", 18.0, 42)));
    }
}
