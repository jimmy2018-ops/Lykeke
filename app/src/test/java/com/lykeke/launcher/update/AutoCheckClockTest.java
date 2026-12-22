package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.TimeZone;

/**
 *
 * <p>派单点名三条：同一天多次启动只查一次、跨天后再启动会查、手动检查不受限；
 * 外加一条硬约束：<b>时钟回拨不许变成每天查多次</b>。
 *
 * <p>时间戳全部用 {@code GregorianCalendar} 造，时区显式钉成 UTC，
 * 因此结论与跑测试的机器所在时区无关。
 */
public class AutoCheckClockTest {

    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");

    @Test
    public void firstEverRunChecks() {
        assertTrue("从没查过必须查", AutoCheckClock.shouldCheck(AutoCheckClock.NEVER, now(), UTC));
    }

    @Test
    public void sameDayIsDeduplicated() {
        long last = at(2026, Calendar.NOVEMBER, 6, 8, 0);
        long sameDayLater = at(2026, Calendar.NOVEMBER, 6, 22, 30);

        assertFalse("同一天多次启动只查一次",
                AutoCheckClock.shouldCheck(last, sameDayLater, UTC));
    }

    /** 跨天就放行：即便只过了几分钟（23:59 → 次日 00:01）也算新的一天。 */
    @Test
    public void nextDayIsAllowedEvenMinutesLater() {
        long last = at(2026, Calendar.NOVEMBER, 6, 23, 59);
        long justAfterMidnight = at(2026, Calendar.NOVEMBER, 7, 0, 1);

        assertTrue("跨天后再启动会查",
                AutoCheckClock.shouldCheck(last, justAfterMidnight, UTC));
    }

    /** 隔了很多天当然要查。 */
    @Test
    public void severalDaysLaterIsAllowed() {
        long last = at(2026, Calendar.NOVEMBER, 1, 12, 0);
        long later = at(2026, Calendar.NOVEMBER, 20, 9, 0);

        assertTrue(AutoCheckClock.shouldCheck(last, later, UTC));
    }

    // ---------------- 时钟回拨 ----------------

    /**
     * 回拨一小时：仍在同一天 → 不查。
     *
     * <p>这是「不许变成每天查多次」的主线：时钟往回跳之后，
     * {@code now - last} 变成负数，若不拦住就会被判成「跨天」。
     */
    @Test
    public void clockRolledBackWithinTheSameDayIsBlocked() {
        long last = at(2026, Calendar.NOVEMBER, 6, 10, 0);
        long rolledBack = at(2026, Calendar.NOVEMBER, 6, 9, 0);

        assertFalse("回拨一小时不许再查一次",
                AutoCheckClock.shouldCheck(last, rolledBack, UTC));
    }

    /** 回拨到昨天：日序号变小 → 不查。绝不出现「一天之内查两次」。 */
    @Test
    public void clockRolledBackToYesterdayIsBlocked() {
        long last = at(2026, Calendar.NOVEMBER, 6, 10, 0);
        long rolledBackYesterday = at(2026, Calendar.NOVEMBER, 5, 23, 0);

        assertFalse("回拨到昨天同样不许再查",
                AutoCheckClock.shouldCheck(last, rolledBackYesterday, UTC));
    }

    /** 回拨一整年：只是让自动检查暂停，绝不变成高频。 */
    @Test
    public void clockRolledBackAYearIsBlocked() {
        long last = at(2026, Calendar.NOVEMBER, 6, 10, 0);
        long rolledBackYear = at(2025, Calendar.NOVEMBER, 6, 10, 0);

        assertFalse(AutoCheckClock.shouldCheck(last, rolledBackYear, UTC));
    }

    /** 回拨一年后再正常走回来：只有真的越过原时间点之后的第二天才放行。 */
    @Test
    public void rollbackDoesNotLeakIntoLaterDays() {
        long last = at(2026, Calendar.NOVEMBER, 6, 10, 0);

        assertFalse("回拨当天不查",
                AutoCheckClock.shouldCheck(last, at(2026, Calendar.NOVEMBER, 5, 10, 0), UTC));
        assertFalse("回到同一天也不查",
                AutoCheckClock.shouldCheck(last, at(2026, Calendar.NOVEMBER, 6, 18, 0), UTC));
        assertTrue("熬到第二天才查",
                AutoCheckClock.shouldCheck(last, at(2026, Calendar.NOVEMBER, 7, 10, 0), UTC));
    }

    // ---------------- 异常时间戳 ----------------

    /** 系统时钟没读到（now ≤ 0）：不自动查，别拿 0 去比。 */
    @Test
    public void zeroClockIsNeverChecked() {
        assertFalse(AutoCheckClock.shouldCheck(0L, 0L, UTC));
        assertFalse(AutoCheckClock.shouldCheck(now(), 0L, UTC));
        assertFalse(AutoCheckClock.shouldCheck(now(), -1L, UTC));
    }

    /** 落盘值是坏值（负数）：当成「没查过」，宁可多查一次也不永久关掉。 */
    @Test
    public void corruptStoredValueIsTreatedAsNever() {
        assertTrue(AutoCheckClock.shouldCheck(-12345L, now(), UTC));
    }

    // ---------------- 跨时区 ----------------

    /**
     * 时区变化不许造成「一天查多次」。
     *
     * <p>把同一对时间戳放到东京时区判一次：日序号可能不同，但<b>回拨闸先兜住</b>——
     * {@code now < last} 时无论日序号怎么算都不查。
     */
    @Test
    public void timeZoneShiftCannotCauseExtraChecks() {
        TimeZone tokyo = TimeZone.getTimeZone("Asia/Tokyo");
        long last = at(2026, Calendar.NOVEMBER, 6, 23, 0);
        long sameMomentish = at(2026, Calendar.NOVEMBER, 6, 23, 30);

        // 同一时刻在两个时区里判，同日去重都必须成立（差 30 分钟到不了第二天）
        assertFalse(AutoCheckClock.shouldCheck(last, sameMomentish, UTC));
        assertFalse(AutoCheckClock.shouldCheck(last, sameMomentish, tokyo));
    }

    /** 时区为 null 时按系统默认，不抛异常。 */
    @Test
    public void nullTimeZoneFallsBackToDefault() {
        long last = at(2026, Calendar.NOVEMBER, 6, 8, 0);
        assertFalse(AutoCheckClock.shouldCheck(last, last + 60_000L, null));
    }

    // ---------------- 下次可查时刻 ----------------

    @Test
    public void nextEligibleIsOneDayAfterTheLastCheck() {
        long last = at(2026, Calendar.NOVEMBER, 6, 8, 0);
        assertEquals(last + AutoCheckClock.DAY_MS, AutoCheckClock.nextEligibleMs(last, last));
    }

    @Test
    public void nextEligibleIsNowWhenNeverChecked() {
        long now = now();
        assertEquals(now, AutoCheckClock.nextEligibleMs(AutoCheckClock.NEVER, now));
    }

    /** 回拨时给出的下次可查时刻必须落在将来，不许指回过去。 */
    @Test
    public void nextEligibleStaysInTheFutureAfterRollback() {
        long last = at(2026, Calendar.NOVEMBER, 6, 10, 0);
        long rolledBack = at(2026, Calendar.NOVEMBER, 5, 10, 0);

        assertTrue("下次可查时刻必须在回拨后的『现在』之后",
                AutoCheckClock.nextEligibleMs(last, rolledBack) > rolledBack);
    }

    // ---------------- 工具 ----------------

    private static long now() {
        return at(2026, Calendar.NOVEMBER, 6, 12, 0);
    }

    /** 造一个 UTC 时间戳。 */
    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar calendar = new GregorianCalendar(UTC);
        calendar.clear();
        calendar.set(year, month, day, hour, minute, 0);
        return calendar.getTimeInMillis();
    }
}
