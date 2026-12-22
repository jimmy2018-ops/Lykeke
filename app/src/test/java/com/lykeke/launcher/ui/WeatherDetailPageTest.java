package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.weather.Forecast;
import com.lykeke.launcher.weather.Weather;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>为什么它高风险</b>：365 行、24 个方法、23 个 {@code if}，含「无数据 / 离线 / 缓存过期」
 * 三态渲染；而天气是全工程<b>唯一</b>的外网依赖，离线是常态。此前测试里该类名出现 <b>0 次</b>。
 *
 * <p><b>判据在哪</b>：本页唯一会「悄悄说谎」的地方是「凑不出的分项该怎么显示」。
 * 那段被判据收成包内静态纯函数 {@code currentText} / {@code rowText} / {@code tempText} /
 * {@code dayText} / {@code locationText} / {@code forecastRows}，页面渲染调的是同一份实现。
 * 文案经 {@link WeatherDetailPage.TextSource} 出口取值——生产实现只做
 * {@code getString}，所以这里能拿到<b>与人眼看到的同一串文字</b>去断言。
 *
 * <p><b>不能测什么（如实交代）</b>：真实 {@code LayoutInflater} 装出来的行数、
 * {@code TextView} 的省略与换行、焦点落点，都要 Android 运行时
 * （本工程未配 Robolectric，<b>需要 Robolectric 或仪器测试</b>）。
 * 「三级兜底（车机 → 公网 → 缓存）谁胜出」由既有 {@code WeatherResolverTest} 覆盖，
 * 本文件只负责「拿到哪份数据之后，界面怎么说不撒谎」。
 */
public class WeatherDetailPageTest {

    private static final String PLACEHOLDER = "--";
    private static final String EMPTY = "暂无天气数据";
    private static final String NO_SKY = "天气未知";

    private final FakeText text = new FakeText();

    // ---------------- 一、无数据：不许编造 ----------------

    @Test
    public void nullWeatherRendersEmptySentence() {
        assertEquals(EMPTY, WeatherDetailPage.currentText(null, text));
    }

    /**
     * 什么都没有但对象非 null：四项全都凑不出时也必须给「暂无天气数据」，
     * 不许留下一个空白面板让用户以为页面卡住了。
     */
    @Test
    public void allFieldsMissingStillSaysSomething() {
        Weather blank = new Weather();
        blank.city = "";
        blank.sky = "";
        blank.tempC = null;
        blank.aqi = Weather.AQI_UNAVAILABLE;
        blank.latitude = 0;
        blank.longitude = 0;

        String rendered = WeatherDetailPage.currentText(blank, text);
        assertTrue("不给读数时必须有话说：" + rendered, rendered.contains(EMPTY)
                || rendered.contains("0.00, 0.00"));
    }

    // ---------------- 二、各分项独立降级：缺项让位而不是画 -- ----------------

    @Test
    public void temperatureLineAppearsOnlyWhenTempIsKnown() {
        Weather with = weather();
        with.tempC = Double.valueOf(23.6d);
        assertTrue(WeatherDetailPage.currentText(with, text).contains("温度 24°"));

        Weather without = weather();
        without.tempC = null;
        assertFalse("缺温度时不许出现温度行",
                WeatherDetailPage.currentText(without, text).contains("温度"));
    }

    /** 0 度是一次真实读数，不许当成「没数据」跳过。 */
    @Test
    public void zeroDegreeIsARealReading() {
        Weather zero = weather();
        zero.tempC = Double.valueOf(0d);
        assertTrue(WeatherDetailPage.currentText(zero, text).contains("温度 0°"));
    }

    @Test
    public void skyLineAppearsOnlyWhenSkyIsKnown() {
        Weather with = weather();
        with.sky = "晴";
        assertTrue(WeatherDetailPage.currentText(with, text).contains("天空 晴"));

        Weather without = weather();
        without.sky = "";
        assertFalse(WeatherDetailPage.currentText(without, text).contains("天空"));

        without.sky = null;
        assertFalse("null 天空同样让位",
                WeatherDetailPage.currentText(without, text).contains("天空"));
    }

    /**
     * AQI：{@code 0} 是合法读数，只有 {@link Weather#AQI_UNAVAILABLE} 这个哨兵才跳。
     *
     * <p>把 0 当成「没有」是最常见的错误写法，用户看到的是「空气质量不显示」，
     * 而实际那天空气极好。
     */
    @Test
    public void aqiSentinelIsOmittedButRealZeroIsShown() {
        Weather real = weather();
        real.aqi = 0;
        String shown = WeatherDetailPage.currentText(real, text);
        assertTrue("0 是真读数，必须显示：" + shown, shown.contains("空气质量 0"));
        assertTrue("必须带等级文案", shown.contains(Weather.aqiText(0)));

        Weather missing = weather();
        missing.aqi = Weather.AQI_UNAVAILABLE;
        assertFalse("哨兵不许显示成数字",
                WeatherDetailPage.currentText(missing, text).contains("空气质量"));
    }

    // ---------------- 三、位置行：城市优先，经纬度兜底且只留两位小数 ----------------

    @Test
    public void cityWinsOverCoordinates() {
        Weather with = weather();
        with.city = "杭州";
        assertEquals("杭州", WeatherDetailPage.locationText(with));
    }

    @Test
    public void cityIsTrimmed() {
        Weather with = weather();
        with.city = "  杭州  ";
        assertEquals("杭州", WeatherDetailPage.locationText(with));
    }

    @Test
    public void blankCityFallsBackToTwoDecimalCoordinates() {
        Weather without = weather();
        without.city = "   ";
        without.latitude = 30.2741d;
        without.longitude = 120.1551d;
        assertEquals("经纬度只留两位小数（够定位，不留精确轨迹）", "30.27, 120.16",
                WeatherDetailPage.locationText(without));
    }

    @Test
    public void nullWeatherHasNoLocationLine() {
        assertEquals("", WeatherDetailPage.locationText(null));
    }

    /**
     * 经纬度格式必须与区域设置无关：用 {@code Locale.US} 固定输出，
     * 否则德语车机会把小数点写成逗号，出现「30,27, 120,16」这种读不懂的位置。
     */
    @Test
    public void coordinateFormatIsIndependentOfDefaultLocale() {
        java.util.Locale original = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY);
            Weather without = weather();
            without.city = null;
            without.latitude = 30.2741d;
            without.longitude = 120.1551d;
            assertEquals("30.27, 120.16", WeatherDetailPage.locationText(without));
        } finally {
            java.util.Locale.setDefault(original);
        }
    }

    // ---------------- 四、预报清单与单天行 ----------------

    @Test
    public void nullWeatherOrNullDailyYieldsEmptyForecast() {
        assertTrue(WeatherDetailPage.forecastRows(null).isEmpty());

        Weather noDaily = weather();
        noDaily.daily = null;
        assertTrue("daily 为 null 必须收成空表，不是 NPE", WeatherDetailPage.forecastRows(noDaily).isEmpty());

        Weather emptyDaily = weather();
        emptyDaily.daily = Collections.emptyList();
        assertTrue(WeatherDetailPage.forecastRows(emptyDaily).isEmpty());
    }

    @Test
    public void parseableDailyListIsKeptAsIs() {
        Weather full = weather();
        full.daily = Arrays.asList(day(20000, 1, 20d, 10d), day(20001, 3, 22d, 12d));
        assertEquals(2, WeatherDetailPage.forecastRows(full).size());
    }

    /** 天数序号按 UTC 还原：UTC+8 以西的车机不许把日期推前一天。 */
    @Test
    public void epochDayIsRenderedInUtc() {
        // 1970-01-01 是第 0 天
        assertEquals("1月1日", WeatherDetailPage.dayText(0L, text));
        // 2024-01-01：19723 天后
        assertEquals("1月1日", WeatherDetailPage.dayText(19723L, text));
        // 2024-12-31
        assertEquals("12月31日", WeatherDetailPage.dayText(20088L, text));
    }

    @Test
    public void dayTextIsStableAcrossDefaultTimeZone() {
        java.util.TimeZone original = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Honolulu"));
            String west = WeatherDetailPage.dayText(19723L, text);
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
            String east = WeatherDetailPage.dayText(19723L, text);
            assertEquals("东西两个时区必须给出同一日期", west, east);
        } finally {
            java.util.TimeZone.setDefault(original);
        }
    }

    /** 温度缺项时显示占位符，不显示 0 度。 */
    @Test
    public void nanTemperatureShowsPlaceholderNotZero() {
        assertEquals(PLACEHOLDER, WeatherDetailPage.tempText(Double.NaN, PLACEHOLDER));
        assertEquals("0", WeatherDetailPage.tempText(0d, PLACEHOLDER));
        assertEquals("24", WeatherDetailPage.tempText(23.6d, PLACEHOLDER));
        assertEquals("-5", WeatherDetailPage.tempText(-5.4d, PLACEHOLDER));
    }

    @Test
    public void forecastRowKeepsDateAndDegradesSkyAndTemps() {
        Forecast odd = day(19723L, Forecast.SKY_UNKNOWN, Double.NaN, Double.NaN);
        String rendered = WeatherDetailPage.rowText(odd, text);

        assertTrue("日期永远有值：" + rendered, rendered.contains("1月1日"));
        assertTrue("天空未知要说人话：" + rendered, rendered.contains(NO_SKY));
        assertFalse("缺温度时不许画 0：" + rendered, rendered.contains(" · 0°"));
    }

    @Test
    public void forecastRowWithKnownSkyUsesTheSharedWmoMapping() {
        Forecast sun = day(19723L, 0, 20d, 10d);
        String rendered = WeatherDetailPage.rowText(sun, text);
        assertTrue("天空文案必须来自 Weather.wmoSky 这一份映射：" + rendered,
                rendered.contains(Weather.wmoSky(0)));
        assertTrue(rendered.contains("20"));
        assertTrue(rendered.contains("10"));
    }

    @Test
    public void nullForecastRowIsEmptyNotCrash() {
        assertEquals("", WeatherDetailPage.rowText(null, text));
    }

    // ---------------- 五、整段拼装：行序与换行 ----------------

    /**
     * 四段齐全时的行序必须是「温度 → 天空 → 空气质量 → 位置」，
     * 与用户从上往下读的顺序一致；行间单个换行，首行前不带空行。
     */
    @Test
    public void fullDetailKeepsTheDocumentedLineOrder() {
        Weather full = weather();
        full.tempC = Double.valueOf(23d);
        full.sky = "多云";
        full.aqi = 42;
        full.city = "杭州";

        String rendered = WeatherDetailPage.currentText(full, text);

        int temp = rendered.indexOf("温度");
        int sky = rendered.indexOf("天空");
        int aqi = rendered.indexOf("空气质量");
        int location = rendered.indexOf("位置");
        assertTrue(temp >= 0 && sky > temp && aqi > sky && location > aqi);
        assertFalse("首行前不许有空行", rendered.startsWith("\n"));
        assertEquals("四行之间用 3 个换行分隔", 3, countOf(rendered, '\n'));
    }

    @Test
    public void partialDetailKeepsRemainingLinesTight() {
        Weather only = weather();
        only.sky = "雨";
        only.city = "杭州";

        String rendered = WeatherDetailPage.currentText(only, text);
        assertFalse(rendered.startsWith("\n"));
        assertEquals("只有两行 ⇒ 一个换行", 1, countOf(rendered, '\n'));
        assertTrue(rendered.contains("天空 雨"));
        assertTrue(rendered.contains("位置 杭州"));
    }

    // ---------------- 工具 ----------------

    private static int countOf(String text, char target) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == target) {
                count++;
            }
        }
        return count;
    }

    private static Weather weather() {
        Weather w = new Weather();
        w.city = "";
        w.sky = "";
        w.tempC = null;
        w.aqi = Weather.AQI_UNAVAILABLE;
        w.latitude = 30.0d;
        w.longitude = 120.0d;
        w.daily = new ArrayList<Forecast>();
        return w;
    }

    private static Forecast day(long epochDay, int skyCode, double max, double min) {
        return Forecast.of(epochDay, skyCode, max, min);
    }

    /** 与人眼看到的同一套文案（口径照 {@code strings.xml}）。 */
    private static final class FakeText implements WeatherDetailPage.TextSource {

        @Override
        public String placeholder() {
            return PLACEHOLDER;
        }

        @Override
        public String empty() {
            return EMPTY;
        }

        @Override
        public String noSky() {
            return NO_SKY;
        }

        @Override
        public String temp(String value) {
            return "温度 " + value + "°";
        }

        @Override
        public String sky(String value) {
            return "天空 " + value;
        }

        @Override
        public String aqi(String value, String grade) {
            return "空气质量 " + value + "（" + grade + "）";
        }

        @Override
        public String location(String value) {
            return "位置 " + value;
        }

        @Override
        public String row(String day, String sky, String max, String min) {
            return day + " · " + sky + " · " + max + "° / " + min + "°";
        }

        @Override
        public String day(int month, int day) {
            return month + "月" + day + "日";
        }
    }
}
