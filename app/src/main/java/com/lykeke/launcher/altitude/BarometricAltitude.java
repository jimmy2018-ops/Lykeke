package com.lykeke.launcher.altitude;

/**
 * 气压（hPa）→ 海拔（米），国际标准大气（ISA）公式。纯函数，零 {@code android.*}。
 *
 * <p><b>公式与出处</b>：{@code h = 44330 × (1 − (p / p₀)^(1 / 5.255))}，
 * 海平面气压 {@code p₀ = 1013.25 hPa}。44330 与 5.255 是 ISA（ISO 2533）给出的
 * 两个常数：前者是「气压降到 0 时对应的大致高度」，后者来自 {@code R·L / g ≈ 5.255}
 * 的倒数。三条实测锚点由单测钉死：1013.25 → 0 m、850 → 1457 m、700 → 3013 m。
 *
 * <p><b>为什么必须带量程校验（{@link #isPlausible}）</b>：领克车上提到的「气压传感器」
 * 是空调冷媒压力（10~25 bar，即 10000~25000 hPa）与胎压（约 2.5 bar，即 2500 hPa），
 * 都不是大气压计——大气压只有约 1 bar（1000 hPa），量程差 10~25 倍。
 * 把 2500 hPa 直接代进公式会算出 −8312 米，那是把胎压当成了珠峰顶上的低气压。
 * 所以本类先用量程把「不是大气压的读数」挡在公式之外，返回 {@code NaN} 表示不可用，
 * <b>绝不编造一个数</b>。
 *
 * <p><b>校准</b>：真实海平面气压随天气在 950~1050 hPa 之间漂，固定用 1013.25 会有
 * 几十米的系统误差。{@link #seaLevelPressureFor} 拿一次「已知海拔」的样本反解出当天的
 * {@code p₀}，之后用 {@link #altitudeMeters(double, double)} 换算即可——这就是
 * 「气压计用来校准」那句话的落地形态：GPS 给绝对海拔，气压计给相对变化。
 */
public final class BarometricAltitude {

    /** 国际标准大气在海平面的气压，单位 hPa。 */
    public static final double SEA_LEVEL_HPA = 1013.25;

    /** ISA 公式里的大气层高度尺度，单位米。 */
    public static final double SCALE_METERS = 44330.0;

    /** ISA 公式指数项的分母：温度递减率换算出的 5.255。 */
    public static final double INVERSE_EXPONENT = 5.255;

    /**
     * 可信大气压下限，单位 hPa。
     *
     * <p>珠峰顶约 340 hPa，民航客机巡航高度约 250 hPa；再低就不可能是地面大气压。
     */
    public static final double MIN_PLAUSIBLE_HPA = 300.0;

    /**
     * 可信大气压上限，单位 hPa。
     *
     * <p>海平面强低压约 870 hPa，台风中心也就 900 上下；1100 hPa 是「地球上最低海拔
     * 死海」的极限值。超过它的一定是别的压力传感器（胎压 2500、冷媒 10000+）。
     */
    public static final double MAX_PLAUSIBLE_HPA = 1100.0;

    /** 反解出的海平面气压可信窗口下限，单位 hPa（校准值不许离谱）。 */
    public static final double MIN_CALIBRATED_HPA = 900.0;

    /** 反解出的海平面气压可信窗口上限，单位 hPa。 */
    public static final double MAX_CALIBRATED_HPA = 1100.0;

    private BarometricAltitude() {
    }

    /**
     * 这个读数像不像大气压。
     *
     * @param hpa 气压读数，单位 hPa
     * @return 落在 300~1100 hPa 之内才算；{@code NaN} 一律不算
     */
    public static boolean isPlausible(double hpa) {
        return !Double.isNaN(hpa) && hpa >= MIN_PLAUSIBLE_HPA && hpa <= MAX_PLAUSIBLE_HPA;
    }

    /**
     * 按标准海平面气压换算海拔。
     *
     * @param hpa 气压，单位 hPa
     * @return 海拔米数；气压不在可信量程内时返回 {@code NaN}
     */
    public static double altitudeMeters(double hpa) {
        return altitudeMeters(hpa, SEA_LEVEL_HPA);
    }

    /**
     * 按指定海平面气压换算海拔（校准后走这个重载）。
     *
     * @param hpa          气压，单位 hPa
     * @param seaLevelHpa  当天的海平面气压，单位 hPa
     * @return 海拔米数；任一参数不在可信量程内时返回 {@code NaN}
     */
    public static double altitudeMeters(double hpa, double seaLevelHpa) {
        if (!isPlausible(hpa) || !isPlausible(seaLevelHpa)) {
            return Double.NaN;
        }
        double ratio = hpa / seaLevelHpa;
        return SCALE_METERS * (1.0 - Math.pow(ratio, 1.0 / INVERSE_EXPONENT));
    }

    /**
     * 用一次「已知海拔」的样本反解当天的海平面气压。
     *
     * <p>即公式的逆运算：{@code p₀ = p / (1 − h / 44330)^5.255}。
     * 反解值落在 900~1100 hPa 之外时返回 {@code NaN}——那是 GPS 跳变或气压计读数
     * 不是大气压的信号，此时<b>宁可保留旧校准值，也不接受一个坏样本</b>。
     *
     * @param hpa         当时的气压，单位 hPa
     * @param knownMeters 当时已知的绝对海拔（通常来自 GPS），单位米
     * @return 反解出的海平面气压；不可信时返回 {@code NaN}
     */
    public static double seaLevelPressureFor(double hpa, double knownMeters) {
        if (!isPlausible(hpa) || Double.isNaN(knownMeters) || Double.isInfinite(knownMeters)) {
            return Double.NaN;
        }
        double factor = 1.0 - knownMeters / SCALE_METERS;
        if (factor <= 0.0) {
            return Double.NaN;
        }
        double seaLevel = hpa / Math.pow(factor, INVERSE_EXPONENT);
        if (seaLevel < MIN_CALIBRATED_HPA || seaLevel > MAX_CALIBRATED_HPA) {
            return Double.NaN;
        }
        return seaLevel;
    }
}
