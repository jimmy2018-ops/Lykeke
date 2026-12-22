package com.lykeke.launcher.log;

import java.util.regex.Pattern;

/**
 * 日志脱敏规则（domain 层，纯函数）。
 *
 * <p>项目红线：日志绝不写车架号、定位、账号（见 项目约定.md §3.2）。
 * 这里把规则集中成一份，{@link FileLogger#sanitize(String)} 默认调用它；
 * 需要追加项目特有规则时，继承 {@link FileLogger} 覆写 {@code sanitize} 并先调本类即可。
 *
 * <p>覆盖范围：
 * <ul>
 *   <li>17 位车架号（VIN 不含 I/O/Q）</li>
 *   <li>{@code vin=/user=/token=/password=} 这类带字段名的键值，长度不合规也抹</li>
 *   <li>经纬度字段与裸坐标对（如 {@code 31.2304,121.4737}）</li>
 *   <li>中国大陆手机号与邮箱</li>
 * </ul>
 *
 * <p>只做字符串替换，不联网、不落盘、不抛异常。
 */
public final class LogSanitizer {

    /** 17 位车架号（VIN 不用 I/O/Q）。 */
    private static final Pattern VIN =
            Pattern.compile("\\b[A-HJ-NPR-Z0-9]{17}\\b", Pattern.CASE_INSENSITIVE);

    /** 带字段名的车架号 / 账号 / 口令。 */
    private static final Pattern LABELED =
            Pattern.compile("(?i)\\b(vin|user|account|uid|token|password|passwd|pwd|secret|"
                    + "authorization|appkey|app_key|sign)\\b\\s*[=:]\\s*[^\\s,;]+");

    /** 经纬度字段。 */
    private static final Pattern COORD =
            Pattern.compile("(?i)\\b(lat|lon|lng|latitude|longitude)\\b\\s*[=:]\\s*-?\\d+(\\.\\d+)?");

    /** 裸经纬度对，如 31.2304,121.4737。 */
    private static final Pattern COORD_PAIR =
            Pattern.compile("-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}");

    /** 中国大陆手机号。 */
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");

    /** 邮箱。 */
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+");

    static final String MASK_VIN = "[车架号已脱敏]";
    static final String MASK_LABELED = "$1=[已脱敏]";
    static final String MASK_COORD = "$1=[坐标已脱敏]";
    static final String MASK_COORD_PAIR = "[坐标已脱敏]";
    static final String MASK_PHONE = "[手机号已脱敏]";
    static final String MASK_EMAIL = "[邮箱已脱敏]";

    private LogSanitizer() {
    }

    /**
     * 抹掉文本里的敏感信息。
     *
     * @param text 原始文本，可为 null
     * @return 脱敏后的文本；输入 null / 空串时返回空串，永不返回 null
     */
    public static String sanitize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String out = LABELED.matcher(text).replaceAll(MASK_LABELED);
        out = VIN.matcher(out).replaceAll(MASK_VIN);
        out = COORD.matcher(out).replaceAll(MASK_COORD);
        out = COORD_PAIR.matcher(out).replaceAll(MASK_COORD_PAIR);
        out = PHONE.matcher(out).replaceAll(MASK_PHONE);
        out = EMAIL.matcher(out).replaceAll(MASK_EMAIL);
        return out;
    }
}
