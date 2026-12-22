package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.DayNightHelper;

import org.junit.Test;

import java.util.Calendar;

/**
 * 智能座舱日夜模式及双重源判定单元测试。
 * 覆盖时间边界断言：05:59(夜)、06:00(昼)、12:00(昼)、17:59(昼)、18:00(夜)、23:59(夜)
 * 以及高德车机版广播优先级的双重源决策。
 */
public class DayNightTest {

    @Test
    public void testTimeBoundaryAssertions() {
        // 05:59 (夜间模式)
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.calculateModeByTime(5, 59));

        // 06:00 (日间模式)
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.calculateModeByTime(6, 0));

        // 12:00 (日间模式)
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.calculateModeByTime(12, 0));

        // 17:59 (日间模式)
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.calculateModeByTime(17, 59));

        // 18:00 (夜间模式)
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.calculateModeByTime(18, 0));

        // 23:59 (夜间模式)
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.calculateModeByTime(23, 59));
    }

    @Test
    public void testMidnightAndEarlyMorning() {
        // 00:00 (午夜属于夜间模式)
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.calculateModeByTime(0, 0));
        // 03:30 (凌晨属于夜间模式)
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.calculateModeByTime(3, 30));
    }

    @Test
    public void testDualSourcePriorityWithAmapBroadcast() {
        // 高德广播指定夜间 (1)，即使在正午 12:00 (车辆驶入隧道)，优先遵循高德广播 -> 夜
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.resolveMode(DayNightHelper.MODE_NIGHT, 12, 0));

        // 高德广播指定日间 (0)，即使在深夜 23:59，优先遵循高德广播 -> 昼
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.resolveMode(DayNightHelper.MODE_DAY, 23, 59));
    }

    @Test
    public void testDualSourceFallbackToSystemTime() {
        int unset = DayNightHelper.MODE_UNSET; // -1: 未收到广播

        // 未收到高德广播时，系统时间边界自动判定
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.resolveMode(unset, 5, 59));
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.resolveMode(unset, 6, 0));
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.resolveMode(unset, 12, 0));
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.resolveMode(unset, 17, 59));
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.resolveMode(unset, 18, 0));
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.resolveMode(unset, 23, 59));
    }

    @Test
    public void testCalendarCalculation() {
        Calendar cal = Calendar.getInstance();

        cal.set(Calendar.HOUR_OF_DAY, 6);
        cal.set(Calendar.MINUTE, 0);
        assertEquals(DayNightHelper.MODE_DAY, DayNightHelper.calculateModeByCalendar(cal));

        cal.set(Calendar.HOUR_OF_DAY, 18);
        cal.set(Calendar.MINUTE, 0);
        assertEquals(DayNightHelper.MODE_NIGHT, DayNightHelper.calculateModeByCalendar(cal));
    }

    @Test
    public void testModeValidation() {
        assertTrue(DayNightHelper.isValidMode(DayNightHelper.MODE_DAY));
        assertTrue(DayNightHelper.isValidMode(DayNightHelper.MODE_NIGHT));
        assertFalse(DayNightHelper.isValidMode(-1));
        assertFalse(DayNightHelper.isValidMode(2));

        assertTrue(DayNightHelper.isDayMode(DayNightHelper.MODE_DAY));
        assertFalse(DayNightHelper.isDayMode(DayNightHelper.MODE_NIGHT));
        assertTrue(DayNightHelper.isNightMode(DayNightHelper.MODE_NIGHT));
        assertFalse(DayNightHelper.isNightMode(DayNightHelper.MODE_DAY));
    }
}
