package com.lykeke.launcher.weather;

/**
 * 一天的天气预报（不可变值对象，domain 层）。
 *
 * <p><b>只管数据，不管文案</b>：天气码到中文描述的映射仍然只有一处——
 * {@link Weather#wmoSky(int)}，本类不重复一遍，也不内联任何字符串。
 * 未知就是未知：{@link #skyCode} 用 {@link #SKY_UNKNOWN}，温度用 {@link Double#NaN}，
 * 绝不拿 0 或 0.0 冒充「读到了 0 度」。四项全缺时 {@link #isEmpty()} 为 true。
 *
 * <p><b>日期用手写换算</b>：{@link #parseEpochDay(String)} <b>只认 {@code yyyy-MM-dd}</b>，
 * 解析失败返回 {@link #INVALID_DAY}（-1）。不用 {@code java.time.LocalDate}（API 26 起才有，
 * 目标车机下限 API 19 会 {@code NoClassDefFoundError}），也不用 {@code SimpleDateFormat}
 * （按默认时区解析，车机时区一改同一天的序号就变）。只按格里高利历。
 */
public final class Forecast {

    /** 天空码未知。 */
    public static final int SKY_UNKNOWN = -1;

    /** 日期不可用。 */
    public static final long INVALID_DAY = -1L;

    /** {@code yyyy-MM-dd} 的总长度。 */
    private static final int DATE_LENGTH = 10;

    /** 各月之前累计的天数（非闰年，索引 = 月份 - 1）。 */
    private static final int[] DAYS_BEFORE_MONTH = {
            0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334,
    };

    /** 自 1970-01-01 的天数序号（Open-Meteo {@code daily.time} 的 {@code yyyy-MM-dd} 换算）。 */
    public final long epochDay;

    /** WMO 天气码，未知为 {@link #SKY_UNKNOWN}。 */
    public final int skyCode;

    /** 最高温，摄氏度；未知为 {@link Double#NaN}。 */
    public final double tempMaxC;

    /** 最低温，摄氏度；未知为 {@link Double#NaN}。 */
    public final double tempMinC;

    private Forecast(long epochDay, int skyCode, double tempMaxC, double tempMinC) {
        this.epochDay = epochDay;
        this.skyCode = skyCode;
        this.tempMaxC = tempMaxC;
        this.tempMinC = tempMinC;
    }

    /**
     * 构造一天预报。
     *
     * @param epochDay 自 1970-01-01 的天数序号，{@link #INVALID_DAY} 表示不可用
     * @param skyCode  WMO 天气码，{@link #SKY_UNKNOWN} 表示不可用
     * @param tempMaxC 最高温（摄氏），{@link Double#NaN} 表示不可用
     * @param tempMinC 最低温（摄氏），{@link Double#NaN} 表示不可用
     * @return 不可变值对象，永不返回 null
     */
    public static Forecast of(long epochDay, int skyCode, double tempMaxC, double tempMinC) {
        return new Forecast(epochDay, skyCode, tempMaxC, tempMinC);
    }

    /** 是否四项全缺（界面用它决定要不要显示这一行）。 */
    public boolean isEmpty() {
        return epochDay < 0 && skyCode == SKY_UNKNOWN
                && Double.isNaN(tempMaxC) && Double.isNaN(tempMinC);
    }

    /**
     * {@code yyyy-MM-dd} → 自 1970-01-01 的天数序号。
     *
     * <p>算法：{@code (年-1970)*365 + 1970 到去年的闰日数 + 今年已过天数}。
     * 口径固定为格里高利历、不带时区，因此同一串在任何时区的车机上都算出同一个数。
     *
     * @param text 形如 {@code "2026-10-26"} 的日期串
     * @return 天数序号；null / 空串 / 格式不符 / 月日越界 / 非数字时返回 {@link #INVALID_DAY}
     */
    public static long parseEpochDay(String text) {
        if (text == null) {
            return INVALID_DAY;
        }
        String raw = text.trim();
        if (raw.length() != DATE_LENGTH || raw.charAt(4) != '-' || raw.charAt(7) != '-') {
            return INVALID_DAY;
        }
        int year = digits(raw, 0, 4);
        int month = digits(raw, 5, 7);
        int day = digits(raw, 8, 10);
        if (year < 0 || month < 1 || month > 12 || day < 1 || day > daysInMonth(year, month)) {
            return INVALID_DAY;
        }
        return (long) (year - 1970) * 365 + leapDaysBefore(year) + dayOfYear(year, month, day) - 1;
    }

    /** 解析定长十进制片段；出现非数字返回 -1（由调用方判越界）。 */
    private static int digits(String text, int from, int to) {
        int value = 0;
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            value = value * 10 + (c - '0');
        }
        return value;
    }

    /** 是否闰年（四年一闰、百年不闰、四百年再闰）。 */
    private static boolean isLeap(int year) {
        return (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
    }

    /** 该年该月的天数；{@code month} 已由调用方保证在 1~12。 */
    private static int daysInMonth(int year, int month) {
        if (month == 2) {
            return isLeap(year) ? 29 : 28;
        }
        return month == 4 || month == 6 || month == 9 || month == 11 ? 30 : 31;
    }

    /**
     * 1970 年到去年（不含今年）的闰日累计数；{@code year < 1970} 时为 0。
     * {@code year/4 - year/100 + year/400} 数的是 [1, year] 的闰年个数，故取 {@code year-1}。
     */
    private static long leapDaysBefore(int year) {
        int last = year - 1;
        return last < 1970 ? 0 : countLeaps(last) - countLeaps(1969);
    }

    /** [1, year] 区间的闰年个数。 */
    private static long countLeaps(int year) {
        return year / 4 - year / 100 + year / 400;
    }

    /** 该日期在本年内的序号（1 月 1 日为 1）；闰年 3 月起的 2 月 29 日补一天。 */
    private static int dayOfYear(int year, int month, int day) {
        int days = DAYS_BEFORE_MONTH[month - 1] + day;
        return month > 2 && isLeap(year) ? days + 1 : days;
    }

    @Override
    public String toString() {
        return "Forecast{epochDay=" + epochDay + ", sky=" + skyCode
                + ", max=" + tempMaxC + ", min=" + tempMinC + '}';
    }
}
