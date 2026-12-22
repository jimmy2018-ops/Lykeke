package com.lykeke.launcher.weather;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link Forecast} 单测（纯逻辑，无 Robolectric）。
 *
 * <p>覆盖：{@code yyyy-MM-dd} → 天数序号的手写换算（含闰日与跨年）、非法串一律 -1、
 * {@code isEmpty()} 四态。天数序号以 Python {@code datetime} 算出的真实值为准，
 * 不靠「大约在这个范围」蒙过去。
 */
public class ForecastTest {

    /** 参考值来自 {@code datetime.date(y,m,d) - datetime.date(1970,1,1)}。 */
    @Test
    public void parseEpochDayMatchesCalendar() {
        assertEquals("纪元起点", 0L, Forecast.parseEpochDay("1970-01-01"));
        assertEquals("隔一天", 1L, Forecast.parseEpochDay("1970-01-02"));
        assertEquals("1970 年末", 364L, Forecast.parseEpochDay("1970-12-31"));
        assertEquals("真实值 20752", 20752L, Forecast.parseEpochDay("2026-10-26"));
        assertEquals("2024 年元旦", 19723L, Forecast.parseEpochDay("2024-01-01"));
        assertEquals("2026 年元旦", 20454L, Forecast.parseEpochDay("2026-01-01"));
    }

    @Test
    public void parseEpochDayHandlesLeapDay() {
        assertEquals("2024 是闰年，2 月 29 日存在", 19782L, Forecast.parseEpochDay("2024-02-29"));
        assertEquals("2000 是闰年（四百年规则）", 11016L, Forecast.parseEpochDay("2000-02-29"));
        assertEquals("闰年 3 月 1 日比平年多一天", 19783L, Forecast.parseEpochDay("2024-03-01"));
        assertEquals("2100 不是闰年（百年规则），3 月 1 日仍算 28 天后的次日",
                47541L, Forecast.parseEpochDay("2100-03-01"));
    }

    @Test
    public void parseEpochDayRejectsBadInput() {
        assertEquals("null", Forecast.INVALID_DAY, Forecast.parseEpochDay(null));
        assertEquals("空串", Forecast.INVALID_DAY, Forecast.parseEpochDay(""));
        assertEquals("月越界", Forecast.INVALID_DAY, Forecast.parseEpochDay("2026-13-01"));
        assertEquals("0 月", Forecast.INVALID_DAY, Forecast.parseEpochDay("2026-00-01"));
        assertEquals("非数字", Forecast.INVALID_DAY, Forecast.parseEpochDay("abcd-ef-gh"));
        assertEquals("平年 2 月 29 日不存在", Forecast.INVALID_DAY, Forecast.parseEpochDay("2026-02-29"));
        assertEquals("日越界", Forecast.INVALID_DAY, Forecast.parseEpochDay("2026-04-31"));
        assertEquals("分隔符缺失", Forecast.INVALID_DAY, Forecast.parseEpochDay("20261026"));
        assertEquals("长度不足", Forecast.INVALID_DAY, Forecast.parseEpochDay("2026-1-1"));
        assertEquals("带时间不是纯日期", Forecast.INVALID_DAY,
                Forecast.parseEpochDay("2026-10-26T00:00"));
    }

    @Test
    public void parseEpochDayTrimsSurroundingSpace() {
        assertEquals("首尾空白要容忍（接口偶尔带空白）", 20752L,
                Forecast.parseEpochDay("  2026-10-26 "));
    }

    @Test
    public void isEmptyOnlyWhenAllFourMissing() {
        assertTrue("四项全缺", Forecast.of(Forecast.INVALID_DAY, Forecast.SKY_UNKNOWN,
                Double.NaN, Double.NaN).isEmpty());
        assertFalse("有日期就不算空", Forecast.of(20752L, Forecast.SKY_UNKNOWN,
                Double.NaN, Double.NaN).isEmpty());
        assertFalse("有天气码就不算空", Forecast.of(Forecast.INVALID_DAY, 0,
                Double.NaN, Double.NaN).isEmpty());
        assertFalse("有最高温就不算空", Forecast.of(Forecast.INVALID_DAY, Forecast.SKY_UNKNOWN,
                21.5, Double.NaN).isEmpty());
        assertFalse("有最低温就不算空", Forecast.of(Forecast.INVALID_DAY, Forecast.SKY_UNKNOWN,
                Double.NaN, -3.5).isEmpty());
    }

    @Test
    public void ofKeepsEveryField() {
        Forecast one = Forecast.of(20752L, 61, 22.5, 13.25);
        assertEquals(20752L, one.epochDay);
        assertEquals(61, one.skyCode);
        assertEquals(22.5, one.tempMaxC, 0.0001);
        assertEquals(13.25, one.tempMinC, 0.0001);
        assertFalse(one.isEmpty());
    }
}
