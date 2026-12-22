package com.lykeke.launcher.altitude;

/**
 * 海拔 → 显示串。纯函数，零 {@code android.*}。
 *
 * <p><b>无数据必须显示 {@code —}，不许显示 {@code 0 米}</b>：0 米是「海平面」这一个
 * 具体事实，而「还没定到位」是另一件事。陆地上绝大多数地方不是 0 米，把「不知道」
 * 显示成 0 米等于向用户报了一个错数——车机上这种谎报比不显示更糟。
 *
 * <p><b>只给整数</b>：车机 GPS 的垂直误差通常 10~30 米，一位小数是纯粹的虚假精度
 * （派单 §2.3：「GPS 精度不值得给小数」）。所以这里用四舍五入到整数米，
 * 不做 {@code "%.1f"}。
 *
 * <p><b>负数保留符号</b>：吐鲁番盆地、死海沿岸真的是负海拔，把 {@code -154 米}
 * 显示成 {@code 154 米} 是另一种谎报。这里原样保留负号。
 *
 * <p>单位固定「米」不带空格？——带。中文排版里数字与汉字单位之间留一个半角空格
 * 可读性更好，且与本工程其它数值卡口径一致（{@code 12 km}、{@code 32 分钟}）。
 */
public final class AltitudeFormatter {

    /** 无数据占位符。整个工程只在这一处定义它，界面不许自己写字符串。 */
    public static final String NO_DATA = "—";

    private AltitudeFormatter() {
    }

    /**
     * 把读数格式化成界面串。
     *
     * @param reading 读数；{@code null} 当作无数据
     * @return {@code 1234 米} / {@code -154 米} / {@code —}
     */
    public static String format(AltitudeReading reading) {
        if (reading == null || !reading.hasAltitude()) {
            return NO_DATA;
        }
        return formatMeters(reading.meter());
    }

    /**
     * 把米数格式化成界面串。
     *
     * @param meters 海拔米数；{@code NaN} / 无穷大当作无数据
     * @return {@code 1234 米} / {@code -154 米} / {@code —}
     */
    public static String formatMeters(double meters) {
        if (Double.isNaN(meters) || Double.isInfinite(meters)) {
            return NO_DATA;
        }
        return Math.round(meters) + " 米";
    }

    /**
     * 带来源后缀的完整串，给「GPS / 气压计」标注用。
     *
     * @param reading 读数
     * @return {@code 1234 米 · GPS}；无数据时仍是 {@code —}（不补来源）
     */
    public static String formatWithSource(AltitudeReading reading) {
        if (reading == null || !reading.hasAltitude()) {
            return NO_DATA;
        }
        String source = reading.sourceName();
        if (source.isEmpty()) {
            return formatMeters(reading.meter());
        }
        return formatMeters(reading.meter()) + " · " + source;
    }

    /**
     * 刻度值：整数米，供表盘 / 折线这类需要数值的地方用。
     *
     * @param meters 海拔米数
     * @return 四舍五入后的整米数；无数据时返回 {@link Integer#MIN_VALUE} 哨兵，
     *         调用方必须先问 {@link #isNoData(int)}
     */
    public static int roundedMeters(double meters) {
        if (Double.isNaN(meters) || Double.isInfinite(meters)) {
            return Integer.MIN_VALUE;
        }
        return (int) Math.round(meters);
    }

    /** {@link #roundedMeters(double)} 的返回值是不是无数据哨兵。 */
    public static boolean isNoData(int rounded) {
        return rounded == Integer.MIN_VALUE;
    }
}
