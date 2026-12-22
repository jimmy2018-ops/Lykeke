package com.lykeke.launcher.daynight;

import java.util.Calendar;

/**
 * 车载智能座舱日夜模式判定与美学调度助手。
 * 支持高德车机版广播与系统时间双重源判定，遵循严苛的行车安全与护眼标准。
 */
public final class DayNightHelper {

    /** 日间模式 (06:00 ~ 18:00 或高德广播 0) */
    public static final int MODE_DAY = 0;

    /** 夜间模式 (18:00 ~ 06:00 或高德广播 1) */
    public static final int MODE_NIGHT = 1;

    /** 未收到广播或未设置状态 */
    public static final int MODE_UNSET = -1;

    // 白天起始时间：06:00 (含)
    public static final int DAY_START_HOUR = 6;
    public static final int DAY_START_MINUTE = 0;

    // 夜间起始时间：18:00 (含)
    public static final int NIGHT_START_HOUR = 18;
    public static final int NIGHT_START_MINUTE = 0;

    private DayNightHelper() {
    }

    /**
     * 根据时分判断日夜模式。
     * 06:00 ~ 18:00 (不含 18:00) 为日间模式，其余时间为夜间模式。
     *
     * @param hour   小时 (0 ~ 23)
     * @param minute 分钟 (0 ~ 59)
     * @return MODE_DAY 或 MODE_NIGHT
     */
    public static int calculateModeByTime(int hour, int minute) {
        int totalMinutes = hour * 60 + minute;
        int startDay = DAY_START_HOUR * 60 + DAY_START_MINUTE;
        int startNight = NIGHT_START_HOUR * 60 + NIGHT_START_MINUTE;

        if (totalMinutes >= startDay && totalMinutes < startNight) {
            return MODE_DAY;
        }
        return MODE_NIGHT;
    }

    /**
     * 根据 Calendar 实例计算日夜模式。
     *
     * @param calendar 日历实例
     * @return MODE_DAY 或 MODE_NIGHT
     */
    public static int calculateModeByCalendar(Calendar calendar) {
        if (calendar == null) {
            return MODE_DAY;
        }
        int hour = calendar.get(Calendar.HOUR_OF_DAY);
        int minute = calendar.get(Calendar.MINUTE);
        return calculateModeByTime(hour, minute);
    }

    /**
     * 根据系统当前时间计算日夜模式。
     *
     * @return MODE_DAY 或 MODE_NIGHT
     */
    public static int calculateModeBySystemTime() {
        return calculateModeByCalendar(Calendar.getInstance());
    }

    /**
     * 双重源判定核心算法：
     * 优先遵循高德车机版广播模式，若未收到广播 (即 < 0 或非有效值) 则根据系统时间自动判定。
     *
     * @param amapMode 高德广播模式 (0: 日, 1: 夜, -1: 未收到)
     * @param hour     小时
     * @param minute   分钟
     * @return 最终应用的日夜模式
     */
    public static int resolveMode(int amapMode, int hour, int minute) {
        if (isValidMode(amapMode)) {
            return amapMode;
        }
        return calculateModeByTime(hour, minute);
    }

    /**
     * 双重源判定（结合当前系统时间）。
     *
     * @param amapMode 高德广播模式 (0: 日, 1: 夜, -1: 未收到)
     * @return 最终应用的日夜模式
     */
    public static int resolveMode(int amapMode) {
        if (isValidMode(amapMode)) {
            return amapMode;
        }
        return calculateModeBySystemTime();
    }

    /**
     * 判断模式是否为合法日夜模式。
     *
     * @param mode 待校验模式
     * @return true 若为合法模式
     */
    public static boolean isValidMode(int mode) {
        return mode == MODE_DAY || mode == MODE_NIGHT;
    }

    /**
     * 是否为日间模式。
     */
    public static boolean isDayMode(int mode) {
        return mode == MODE_DAY;
    }

    /**
     * 是否为夜间模式。
     */
    public static boolean isNightMode(int mode) {
        return mode == MODE_NIGHT;
    }
}
