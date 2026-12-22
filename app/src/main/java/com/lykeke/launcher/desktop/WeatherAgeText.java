package com.lykeke.launcher.desktop;

/**
 * 天气数据的「多旧了」标注（纯 Java，零 Android 依赖）。
 *
 * <p><b>为什么单独成类</b>：卡片上那句「3 小时前」与「数据已过期」是同一个判断的两种输出，
 * 而它只由「获取时刻 + 现在」两枚毫秒数决定。放进 {@link WeatherCardView} 就只能靠真机肉眼看，
 * 收在这里可以纯 JVM 单测把每个档位、每次时钟回拨都钉死。
 *
 * <p><b>阈值的取舍</b>：
 * <ul>
 *   <li>{@code < 5 分钟}——不标注。刚刷出来的数据说「刚刚」是废话，白占一行；</li>
 *   <li>{@code 5 ~ 59 分钟}——「N 分钟前」，分钟粒度内还值得知道；</li>
 *   <li>{@code 1 小时 ~ 23 小时}——「N 小时前」，这是本条功能的主场景（停放一夜后上车）；</li>
 *   <li>{@code 1 天 ~ 2 天}——「N 天前」；</li>
 *   <li>{@code >= 3 天}——整段判为过期（{@link #isExpired(long, long)} 为 true），卡片据此
 *       把整块天气灰掉并只写「数据已过期」，不再让人误以为是现在的天气。</li>
 * </ul>
 * 3 天这个线不是拍的：天气实况的半衰期按常识就是一天量级，第三天还当实时读数摆着已经没有意义；
 * 而 2 天（48 小时）仍算「可读的历史」，所以过期线取在 72 小时。
 *
 * <p><b>时钟回拨</b>：车机 GPS 校时、电瓶断电恢复都可能让「现在」小于「获取时刻」。
 * 这类差值按 0 处理（即「刚刚」），不返回负数、不返回 null、不抛异常——
 * 顺序一定是「先显示这份数据，再谈它多旧」，宁可少标一句，也不能因为算了个负数把卡片搞崩。
 */
public final class WeatherAgeText {

    /** 一分钟毫秒数。 */
    private static final long MINUTE_MS = 60_000L;

    /** 一小时毫秒数。 */
    private static final long HOUR_MS = 60L * MINUTE_MS;

    /** 一天毫秒数。 */
    private static final long DAY_MS = 24L * HOUR_MS;

    /** 小于这个时长不标注（刚拿到的数据说「刚刚」是废话）。 */
    static final long FRESH_WINDOW_MS = 5L * MINUTE_MS;

    /** 超过这个时长整段判过期。 */
    public static final long EXPIRY_MS = 3L * DAY_MS;

    private static final String MINUTES_AGO = " 分钟前";
    private static final String HOURS_AGO = " 小时前";
    private static final String DAYS_AGO = " 天前";

    /** 过期态的固定文案（卡片整块灰掉，只留这一句）。 */
    public static final String EXPIRED = "数据已过期";

    private WeatherAgeText() {
    }

    /**
     * 相对时间标注。
     *
     * @param fetchedAtMs 数据获取时刻（毫秒）；{@code <= 0} 表示「就是现在」
     * @param nowMs       当前时刻（毫秒）
     * @return 如 {@code "3 小时前"}；5 分钟内或时刻不可用时返回空串（调用方据此藏掉这一行）
     */
    public static String of(long fetchedAtMs, long nowMs) {
        long age = ageOf(fetchedAtMs, nowMs);
        if (age < FRESH_WINDOW_MS) {
            return "";
        }
        if (age >= EXPIRY_MS) {
            return EXPIRED;
        }
        long minutes = age / MINUTE_MS;
        if (minutes < 60) {
            return minutes + MINUTES_AGO;
        }
        long hours = age / HOUR_MS;
        if (hours < 24) {
            return hours + HOURS_AGO;
        }
        return (age / DAY_MS) + DAYS_AGO;
    }

    /**
     * 数据是否已经旧到不该当实时读数摆着。
     *
     * @param fetchedAtMs 数据获取时刻（毫秒）；{@code <= 0} 表示「就是现在」，永不过期
     * @param nowMs       当前时刻（毫秒）
     * @return 超过 {@link #EXPIRY_MS} 返回 true
     */
    public static boolean isExpired(long fetchedAtMs, long nowMs) {
        return fetchedAtMs > 0 && ageOf(fetchedAtMs, nowMs) >= EXPIRY_MS;
    }

    /**
     * 数据年龄（毫秒），永不为负。
     *
     * <p>时钟回拨（{@code nowMs < fetchedAtMs}）与「没有时刻」（{@code fetchedAtMs <= 0}）
     * 两种异常输入都归一到 0，调用方拿到的永远是一个可以直接比较的非负数。
     *
     * @param fetchedAtMs 数据获取时刻；{@code <= 0} 表示就是现在
     * @param nowMs       当前时刻
     * @return {@code >= 0} 的毫秒差
     */
    public static long ageOf(long fetchedAtMs, long nowMs) {
        if (fetchedAtMs <= 0 || nowMs <= fetchedAtMs) {
            return 0L;
        }
        long age = nowMs - fetchedAtMs;
        // 相减溢出（两个极端值相减）时 age 会变负：同样归一到 0，不让它流出去
        return age < 0 ? 0L : age;
    }
}
