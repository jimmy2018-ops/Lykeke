package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>阈值档位是本轮唯一自定的数值，因此逐档钉死：5 分钟内不标、分钟 / 小时 / 天三档文案、
 * 3 天判过期。再加上两条异常输入——时钟回拨（现在早于获取）与没有时刻——
 * 都必须归一成「刚刚」而不是负数或崩溃。
 */
public class WeatherAgeTextTest {

    private static final long MINUTE = 60_000L;
    private static final long HOUR = 60L * MINUTE;
    private static final long DAY = 24L * HOUR;

    /** 固定的「现在」，用例只按差值断言，不跟真实时钟走。 */
    private static final long NOW = 1_767_000_000_000L;

    /** 曾经在 {@code ageMs} 之前拿到数据时，标注应该是什么。 */
    private static String textAt(long ageMs) {
        return WeatherAgeText.of(NOW - ageMs, NOW);
    }

    // ---------------- 1. 刚拿到：不标注 ----------------

    @Test
    public void justFetchedShowsNothing() {
        assertEquals("0 秒前说「刚刚」是废话，直接不显示", "", textAt(0));
        assertEquals("", textAt(1_000L));
        assertEquals("", textAt(4 * MINUTE));
        assertEquals("边界：4 分 59 秒仍算刚拿到", "", textAt(5 * MINUTE - 1));
    }

    @Test
    public void exactlyFiveMinutesStartsShowing() {
        assertEquals("5 分钟整开始有话说", "5 分钟前", textAt(5 * MINUTE));
    }

    // ---------------- 2. 分钟档 ----------------

    @Test
    public void minutesAreRoundedDown() {
        assertEquals("6 分钟前", textAt(6 * MINUTE));
        assertEquals("分钟向下取整：59 分 59 秒写成 59 分钟前", "59 分钟前", textAt(HOUR - 1));
    }

    // ---------------- 3. 小时档 ----------------

    @Test
    public void exactlyOneHourSwitchesToHours() {
        assertEquals("1 小时前", textAt(HOUR));
    }

    @Test
    public void hoursAreRoundedDown() {
        assertEquals("3 小时前", textAt(3 * HOUR));
        assertEquals("3 小时 59 分的余数舍掉，不写成 4 小时前（宁可显得旧一点）",
                "3 小时前", textAt(4 * HOUR - 1));
        assertEquals("23 小时前", textAt(DAY - 1));
    }

    // ---------------- 4. 天档 ----------------

    @Test
    public void exactlyOneDaySwitchesToDays() {
        assertEquals("1 天前", textAt(DAY));
    }

    @Test
    public void daysAreRoundedDown() {
        assertEquals("2 天前", textAt(2 * DAY));
        assertEquals("过期前一刻仍是 2 天前", "2 天前", textAt(3 * DAY - 1));
    }

    // ---------------- 5. 过期档 ----------------

    @Test
    public void exactlyThreeDaysIsExpired() {
        assertEquals(WeatherAgeText.EXPIRED, textAt(3 * DAY));
        assertTrue(WeatherAgeText.isExpired(NOW - 3 * DAY, NOW));
    }

    @Test
    public void expiredTextIsTheFixedSentence() {
        assertEquals("数据已过期", textAt(5 * DAY));
        assertEquals("再久也还是同一句：不写「120 天前」这种没人关心的数字",
                WeatherAgeText.EXPIRED, textAt(120 * DAY));
    }

    @Test
    public void notExpiredBeforeTheLine() {
        assertFalse(WeatherAgeText.isExpired(NOW - (3 * DAY - 1), NOW));
        assertFalse(WeatherAgeText.isExpired(NOW, NOW));
        assertFalse("没有时刻 = 就是现在，永不过期", WeatherAgeText.isExpired(0L, NOW));
        assertFalse(WeatherAgeText.isExpired(-123L, NOW));
    }

    @Test
    public void expiryLineIsThreeDays() {
        assertEquals("阈值表写进文档，也要能被一条断言钉住",
                3L * DAY, WeatherAgeText.EXPIRY_MS);
        assertEquals("5 分钟的不标注线同理", 5L * MINUTE, WeatherAgeText.FRESH_WINDOW_MS);
    }

    // ---------------- 6. 时钟回拨与无时刻 ----------------

    @Test
    public void futureTimestampDoesNotCrashNorGoNegative() {
        // GPS 校时 / 电瓶断电恢复都可能让「现在」早于「获取时刻」
        assertFalse(WeatherAgeText.isExpired(NOW + HOUR, NOW));
        assertEquals("回拨按「刚刚」处理，绝不显示负数", "", WeatherAgeText.of(NOW + HOUR, NOW));
        assertEquals("", WeatherAgeText.of(NOW + 1000 * DAY, NOW));
        assertEquals(0L, WeatherAgeText.ageOf(NOW + HOUR, NOW));
    }

    @Test
    public void missingTimestampMeansNow() {
        assertEquals("没有时刻 = 就是现在，不标注", "", WeatherAgeText.of(0L, NOW));
        assertEquals("", WeatherAgeText.of(-1L, NOW));
        assertEquals(0L, WeatherAgeText.ageOf(0L, NOW));
        assertEquals(0L, WeatherAgeText.ageOf(-1L, NOW));
    }

    @Test
    public void identicalTimestampsMeanNow() {
        assertEquals("", WeatherAgeText.of(NOW, NOW));
        assertEquals(0L, WeatherAgeText.ageOf(NOW, NOW));
    }

    @Test
    public void extremeValuesDoNotOverflowIntoNegative() {
        // Long.MIN_VALUE / Long.MAX_VALUE 是异常输入，相减溢出后必须被兜住，不能流出负数
        assertEquals("负的时刻按「就是现在」处理", 0L, WeatherAgeText.ageOf(Long.MIN_VALUE, NOW));
        assertTrue("任何输入都不许算出负的年龄",
                WeatherAgeText.ageOf(1L, Long.MAX_VALUE) >= 0L);
        assertTrue(WeatherAgeText.ageOf(Long.MIN_VALUE + 1, Long.MAX_VALUE) >= 0L);
    }

    // ---------------- 7. 整段文案自洽 ----------------

    @Test
    public void neverReturnsBothEmptyAndExpired() {
        long[] ages = {0L, MINUTE, 5 * MINUTE, HOUR, DAY, 3 * DAY, 30 * DAY};
        for (long age : ages) {
            String text = textAt(age);
            boolean expired = WeatherAgeText.isExpired(NOW - age, NOW);
            if (expired) {
                assertEquals("判过期就必须写「数据已过期」：age=" + age,
                        WeatherAgeText.EXPIRED, text);
            } else {
                assertFalse("没过期就不许出现「已过期」：age=" + age,
                        WeatherAgeText.EXPIRED.equals(text));
            }
        }
    }
}
