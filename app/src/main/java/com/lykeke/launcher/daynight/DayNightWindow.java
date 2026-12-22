package com.lykeke.launcher.daynight;

import java.util.Calendar;

/**
 * 日夜时间窗口（domain 层，纯 Java，零 android import，可单测）。
 *
 * <p>把「哪一刻算日间」「下一次该在几点重算」这两件纯计算从控制器里拆出来，
 * 控制器只负责编排（闹钟、落盘、回调），本类只做算术。
 *
 * <p>窗口语义：日间为 {@code [dayStart, nightStart)}，允许跨零点——
 * {@code dayStart > nightStart} 时（例如 20:00 起日间、08:00 起夜间）按环绕处理。
 *
 * <p>默认值只有一份：{@link #DEFAULT_DAY_START} / {@link #DEFAULT_NIGHT_START} 直接取自
 * {@link DayNightHelper}，默认窗口的判定也直接复用
 * {@link DayNightHelper#calculateModeByTime(int, int)}，避免两套口径漂移。
 */
public final class DayNightWindow {

    /** 默认日间起点（当天分钟数）：06:00。 */
    public static final int DEFAULT_DAY_START = DayNightHelper.DAY_START_HOUR * 60 + DayNightHelper.DAY_START_MINUTE;

    /** 默认夜间起点（当天分钟数）：18:00。 */
    public static final int DEFAULT_NIGHT_START =
            DayNightHelper.NIGHT_START_HOUR * 60 + DayNightHelper.NIGHT_START_MINUTE;

    private static final int MINUTES_PER_DAY = 24 * 60;

    private final int dayStart;
    private final int nightStart;

    /**
     * @param dayStart   日间起点（当天分钟数 0 ~ 1439）
     * @param nightStart 夜间起点（当天分钟数 0 ~ 1439），不得与 {@code dayStart} 相同
     */
    public DayNightWindow(int dayStart, int nightStart) {
        this.dayStart = normalize(dayStart);
        this.nightStart = normalize(nightStart);
    }

    /** 按落盘设置构造当前生效的窗口。 */
    public static DayNightWindow from(DayNightSettings settings) {
        if (settings == null) {
            return new DayNightWindow(DEFAULT_DAY_START, DEFAULT_NIGHT_START);
        }
        return new DayNightWindow(settings.dayHour() * 60 + settings.dayMinute(),
                settings.nightHour() * 60 + settings.nightMinute());
    }

    /**
     * 某一时刻（当天分钟数）该用的模式。
     *
     * @return {@link DayNightHelper#MODE_DAY} 或 {@link DayNightHelper#MODE_NIGHT}
     */
    public int modeAt(int hour, int minute) {
        if (isDefault()) {
            return DayNightHelper.calculateModeByTime(hour, minute);
        }
        return isInDayWindow(hour * 60 + minute, dayStart, nightStart)
                ? DayNightHelper.MODE_DAY : DayNightHelper.MODE_NIGHT;
    }

    /**
     * 严格晚于 {@code nowMillis} 的下一个切换点（日间起点与夜间起点里更近的那个）。
     *
     * @return 下一次该重算模式的时刻，恒大于入参且不超过 24 小时
     */
    public long nextSwitchAt(long nowMillis) {
        Calendar base = Calendar.getInstance();
        base.setTimeInMillis(nowMillis);
        int dayHour = dayStart / 60;
        int dayMinute = dayStart % 60;
        int nightHour = nightStart / 60;
        int nightMinute = nightStart % 60;
        return Math.min(nextOccurrence(base, dayHour, dayMinute),
                nextOccurrence(base, nightHour, nightMinute));
    }

    /**
     * 严格早于 {@code nowMillis} 的上一个切换点（日间起点与夜间起点里更近的那个）。
     *
     * 与整点调度（到点来）。开机时要把「上一次决定发生在哪」和「中间跨没跨过切换点」
     * 放在一起判：落在本段内就沿用那个决定，跨过了就按时间重算。
     * 这条判据的边界就是本方法给出的时刻，因此它必须与 {@link #nextSwitchAt} 严格互补——
     * 同一个 {@code nowMillis}，后者给的时刻之后、前者给的时刻之前，正好是「本调度段」。
     *
     * @return 上一个切换点的墙钟毫秒，恒小于入参且不超过 24 小时之前
     */
    public long previousSwitchAt(long nowMillis) {
        Calendar base = Calendar.getInstance();
        base.setTimeInMillis(nowMillis);
        int dayHour = dayStart / 60;
        int dayMinute = dayStart % 60;
        int nightHour = nightStart / 60;
        int nightMinute = nightStart % 60;
        return Math.max(previousOccurrence(base, dayHour, dayMinute),
                previousOccurrence(base, nightHour, nightMinute));
    }

    /**
     * 日间窗口判定；{@code dayStart > nightStart} 时按跨零点处理。
     *
     * @param minuteOfDay 当前时刻的当天分钟数
     * @param dayStart    日间起点分钟数
     * @param nightStart  夜间起点分钟数
     */
    public static boolean isInDayWindow(int minuteOfDay, int dayStart, int nightStart) {
        int now = normalize(minuteOfDay);
        int day = normalize(dayStart);
        int night = normalize(nightStart);
        if (day < night) {
            return now >= day && now < night;
        }
        return now >= day || now < night;
    }

    /** 是否就是默认的 06:00 ~ 18:00。 */
    public boolean isDefault() {
        return dayStart == DEFAULT_DAY_START && nightStart == DEFAULT_NIGHT_START;
    }

    /** 把任意分钟数折算到 [0, 1440)，脏输入也不会算出反向窗口。 */
    private static int normalize(int minute) {
        int value = minute % MINUTES_PER_DAY;
        return value < 0 ? value + MINUTES_PER_DAY : value;
    }

    /** 今天或明天的 hour:minute 里，严格晚于 base 的那个时刻。 */
    private static long nextOccurrence(Calendar base, int hour, int minute) {
        Calendar next = (Calendar) base.clone();
        next.set(Calendar.HOUR_OF_DAY, hour);
        next.set(Calendar.MINUTE, minute);
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= base.getTimeInMillis()) {
            next.add(Calendar.DAY_OF_YEAR, 1);
        }
        return next.getTimeInMillis();
    }

    /** 今天或昨天的 hour:minute 里，严格早于 base 的那个时刻（与 {@link #nextOccurrence} 互补）。 */
    private static long previousOccurrence(Calendar base, int hour, int minute) {
        Calendar prev = (Calendar) base.clone();
        prev.set(Calendar.HOUR_OF_DAY, hour);
        prev.set(Calendar.MINUTE, minute);
        prev.set(Calendar.SECOND, 0);
        prev.set(Calendar.MILLISECOND, 0);
        if (prev.getTimeInMillis() >= base.getTimeInMillis()) {
            prev.add(Calendar.DAY_OF_YEAR, -1);
        }
        return prev.getTimeInMillis();
    }
}
