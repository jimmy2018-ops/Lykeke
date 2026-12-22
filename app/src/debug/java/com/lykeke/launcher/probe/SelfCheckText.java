package com.lykeke.launcher.probe;

import java.util.Locale;

/**
 * 自检页的**脱敏与格式化**（纯函数，零 {@code android.*} 依赖的部分都在这里）。
 *
 * <p><b>为什么脱敏写在纯函数里</b>：脱敏是最容易出错的一处——写在页面里，
 * 复制按钮那一路很可能**忘了走脱敏**，于是「拷给 PM 的那段文字」里带着完整经纬度。
 * 收成纯函数之后，页面上**只有一条路**能把坐标变成文字，那条路必然是脱敏的。
 *
 * <p><b>为什么能脱敏</b>：定位只用来确认「这台车到底能不能定位」，
 * 精确到米的经纬度对验收没有价值（车机在动，10 米误差是常态），
 * 而它是最敏感的隐私位——留两位小数（百米级）足够回答「有没有定位到」。
 */
final class SelfCheckText {

    /** 无数据占位（全页统一一处定义，别处不自己写字符串）。 */
    static final String NONE = "—";

    /** SSID 脱敏后保留的字符数（派单硬要求：前 3 字符 + ***）。 */
    private static final int SSID_KEEP = 3;

    /** 坐标保留的小数位（派单硬要求：前 2 位小数）。 */
    private static final int COORD_DECIMALS = 2;

    private SelfCheckText() {
    }

    /**
     * 经纬度脱敏：只留 {@value #COORD_DECIMALS} 位小数。
     *
     * @param latitude  纬度；{@code NaN} / 无穷大返回「无定位」
     * @param longitude 经度；同上
     * @return 形如 {@code 31.23, 121.47}；没有定位时返回 {@link #NONE}
     */
    static String coordinate(double latitude, double longitude) {
        if (Double.isNaN(latitude) || Double.isNaN(longitude)
                || Double.isInfinite(latitude) || Double.isInfinite(longitude)) {
            return NONE;
        }
        return String.format(Locale.US, "%." + COORD_DECIMALS + "f, %."
                + COORD_DECIMALS + "f", latitude, longitude);
    }

    /**
     * SSID 脱敏：只留前 {@value #SSID_KEEP} 个字符，其余一律打成 {@code ***}。
     *
     * <p>Android 在没连上或权限不够时会给 {@code "<unknown ssid>"} 这类占位串，
     * 它本身不是真名字——原样打码反而看不出「其实连上了但拿不到名字」，
     * 所以占位串按「未知」如实说，不打码。
     *
     * @param ssid 原始 SSID；可为 {@code null}
     * @return 脱敏后的 SSID；拿不到时返回「未知（未连接或缺权限）」
     */
    static String ssid(String ssid) {
        if (ssid == null) {
            return "未知（未连接或缺权限）";
        }
        String text = ssid.trim();
        if (text.isEmpty()) {
            return "未知（未连接或缺权限）";
        }
        if (text.startsWith("<") && text.endsWith(">")) {
            return "未知（系统占位：" + text + "）";
        }
        if (text.startsWith("\"") && text.endsWith("\"") && text.length() >= 2) {
            text = text.substring(1, text.length() - 1);
        }
        if (text.length() <= SSID_KEEP) {
            return text + "***";
        }
        return text.substring(0, SSID_KEEP) + "***";
    }

    /**
     * 字节数 → 人话（KB / MB / GB）。
     *
     * @param bytes 字节数；负数（拿不到）返回 {@link #NONE}
     * @return 形如 {@code 12.3 MB}
     */
    static String bytes(long bytes) {
        if (bytes < 0L) {
            return NONE;
        }
        double value = bytes;
        String unit = "B";
        if (value >= 1024d * 1024d * 1024d) {
            value = value / (1024d * 1024d * 1024d);
            unit = "GB";
        } else if (value >= 1024d * 1024d) {
            value = value / (1024d * 1024d);
            unit = "MB";
        } else if (value >= 1024d) {
            value = value / 1024d;
            unit = "KB";
        }
        return String.format(Locale.US, "%.1f %s", value, unit);
    }

    /**
     * 字节数 → 兆字节（内存那一栏要的是「多少 MB」，不是「多少字节」）。
     *
     * @param bytes 字节数；负数返回 {@link #NONE}
     * @return 形如 {@code 128 MB}
     */
    static String megabytes(long bytes) {
        if (bytes < 0L) {
            return NONE;
        }
        return String.format(Locale.US, "%d MB", bytes / (1024L * 1024L));
    }
}
