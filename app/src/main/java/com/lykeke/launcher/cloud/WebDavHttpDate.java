package com.lykeke.launcher.cloud;

/**
 * WebDAV 的 HTTP 日期解析（domain 层纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么不用 {@code SimpleDateFormat}</b>：
 * <ol>
 *   <li>RFC 4918 §15.7 允许三种日期格式（RFC 1123 / RFC 850 / asctime），
 *       {@code SimpleDateFormat} 要配三套 pattern + 三套 Locale，代码比手写长；</li>
 *   <li>{@code SimpleDateFormat} 不是线程安全的，而这个解析会被 PROPFIND 解析器
 *       在多个目录请求里并发调用；</li>
 *   <li>它对本工程唯一要用的信息（条目最后修改时间的**先后**）只要到秒级精度，
 *       不需要时区数据库。</li>
 * </ol>
 *
 * <p>解析失败返回 0（表示"未知"），绝不抛异常——一个坏日期不该让整个目录列不出来。
 */
public final class WebDavHttpDate {

    private static final String[] MONTHS = {
            "JAN", "FEB", "MAR", "APR", "MAY", "JUN",
            "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"
    };

    private WebDavHttpDate() {
    }

    /**
     * 解析 WebDAV 日期串。
     *
     * <p>支持的三种形态（分隔符 {@code space / , / - / +} 一律当分隔，简化实现）：
     * <ul>
     *   <li>RFC 1123：{@code Sun, 06 Nov 1994 08:49:37 GMT}</li>
     *   <li>RFC 850：{@code Sunday, 06-Nov-94 08:49:37 GMT}</li>
     *   <li>asctime：{@code Sun Nov  6 08:49:37 1994}</li>
     * </ul>
     *
     * @param raw 原始串
     * @return 毫秒时间戳（UTC）；无法解析返回 0
     */
    public static long parse(String raw) {
        if (raw == null) {
            return 0L;
        }
        String[] tokens = raw.trim().toUpperCase(java.util.Locale.ROOT)
                .replace(',', ' ').replace('-', ' ').replace('+', ' ').split("[\\s]+");
        if (tokens.length < 4) {
            return 0L;
        }
        Fields f = new Fields();
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            if (!f.accept(token)) {
                return 0L;                   // 时钟段非法：整个日期作废
            }
        }
        return f.isComplete() ? f.toEpochMs() : 0L;
    }

    /**
     * 解析过程中的累加器：三种格式的分隔符不同，但字段含义一致，
     * 所以统一「见到什么填什么」，最后一次性校验完整性。
     */
    private static final class Fields {
        int day = -1;
        int month = -1;
        int year = -1;
        int hour = -1;
        int minute = -1;
        int second;

        /**
         * 吃下一个 token。
         *
         * @return false 表示时钟段格式非法（调用方应立刻放弃整条日期）
         */
        boolean accept(String token) {
            if (token.indexOf(':') > 0) {
                return acceptClock(token);
            }
            if (!isDigits(token)) {
                int m = monthOf(token);
                if (m >= 0 && month < 0) {
                    month = m;
                }
                return true;
            }
            acceptNumber(token);
            return true;
        }

        private boolean acceptClock(String token) {
            int[] hms = clock(token);
            if (hms == null) {
                return false;
            }
            hour = hms[0];
            minute = hms[1];
            second = hms[2];
            return true;
        }

        /**
         * 吃下一个纯数字 token。
         *
         * <p>歧义全在 RFC 850：{@code 06-Nov-94} 里 {@code 94} 是两位年份，
         * 而 {@code Sun, 06 Nov ...} 里 {@code 06} 是日。按长度 + 取值区分：
         * 四位数字必是年；两位且 70~99 且还没年份 → 19xx；其余当"日"。
         */
        private void acceptNumber(String token) {
            int value = (int) Math.min(Integer.MAX_VALUE, WebDavPropfind.parseLong(token));
            if (token.length() == 4) {
                year = value;
                return;
            }
            if (token.length() > 2) {
                return;                      // 三位数字：既不是年也不是日，丢弃
            }
            if (value >= 70 && value <= 99 && year < 0) {
                year = 1900 + value;         // RFC 850 两位数年份按 HTTP 惯例 19xx
                return;
            }
            if (day < 0) {
                day = value;
            }
        }

        boolean isComplete() {
            int fullYear = normalizeYear();
            return day > 0 && month >= 0 && fullYear > 0 && hour >= 0 && minute >= 0;
        }

        long toEpochMs() {
            return WebDavHttpDate.toEpochMs(normalizeYear(), month, day, hour, minute, second);
        }

        /** 两位年份补齐成四位（{@code 24} → 2024，{@code 94} → 1994）。 */
        private int normalizeYear() {
            if (year <= 0 || year >= 100) {
                return year;
            }
            return year >= 70 ? 1900 + year : 2000 + year;
        }
    }

    /** {@code hh:mm[:ss]} → 三元组；非法返回 null。 */
    private static int[] clock(String token) {
        String[] parts = token.split(":");
        if (parts.length < 2 || parts.length > 3) {
            return null;
        }
        try {
            int h = Integer.parseInt(parts[0]);
            int m = Integer.parseInt(parts[1]);
            int s = parts.length == 3 ? Integer.parseInt(parts[2]) : 0;
            if (h < 0 || h > 24 || m < 0 || m > 59 || s < 0 || s > 60) {
                return null;
            }
            return new int[]{h, m, s};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static boolean isDigits(String token) {
        for (int i = 0; i < token.length(); i++) {
            if (!Character.isDigit(token.charAt(i))) {
                return false;
            }
        }
        return !token.isEmpty();
    }

    private static int monthOf(String token) {
        String prefix = token.length() > 3 ? token.substring(0, 3) : token;
        for (int i = 0; i < MONTHS.length; i++) {
            if (MONTHS[i].equals(prefix)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 年月日时分秒 → 毫秒（UTC）。
     *
     * <p>自己算而不是用 {@code Calendar}：{@code Calendar} 依赖默认时区，
     * 在车机上被设成 GMT+8 时会把「服务端报的时间」整体平移 8 小时。
     */
    static long toEpochMs(int year, int monthIndex, int day, int hour, int minute, int second) {
        long daysBeforeYear = 365L * (year - 1970)
                + leapsBefore(year) - leapsBefore(1970);
        long daysBeforeMonth = 0L;
        int[] monthDays = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
        for (int i = 0; i < monthIndex; i++) {
            daysBeforeMonth += monthDays[i];
            if (i == 1 && isLeap(year)) {
                daysBeforeMonth += 1;
            }
        }
        long days = daysBeforeYear + daysBeforeMonth + (day - 1L);
        long seconds = days * 86400L + hour * 3600L + minute * 60L + second;
        return seconds * 1000L;
    }

    private static long leapsBefore(int year) {
        long y = year - 1L;
        return y / 4L - y / 100L + y / 400L;
    }

    private static boolean isLeap(int year) {
        return (year % 4 == 0 && year % 100 != 0) || year % 400 == 0;
    }
}
