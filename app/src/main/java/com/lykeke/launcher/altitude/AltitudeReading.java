package com.lykeke.launcher.altitude;

/**
 * 海拔值对象（不可变）。纯数据，零 {@code android.*}。
 *
 * <p>四个字段照派单：米数 / 来源 / 时间戳 / 是否可用。**可用性由构造入口决定，
 * 不是靠数值猜**：{@link #meterAltitude} 判不可用时会把米数丢掉，
 * 只剩 {@link #UNAVAILABLE}。这样「无数据」在类型层面就不可能被误显示成 0 米。
 *
 * <p>为什么不用 {@code -1} 或 {@code NaN} 兼作哨兵：这两种写法在比较、格式化、
 * 加减运算里都会「看起来能用」，一次手滑就把不可用值当成了真海拔。
 * 用一个显式布尔把两件事分开，界面只问 {@link #hasAltitude()}。
 */
public final class AltitudeReading {

    /** 来源：没有数据。 */
    public static final int SOURCE_NONE = 0;

    /** 来源：GPS（{@code Location.getAltitude()}）。 */
    public static final int SOURCE_GPS = 1;

    /** 来源：气压计（{@code Sensor.TYPE_PRESSURE} 换算）。 */
    public static final int SOURCE_BAROMETER = 2;

    /** 无数据时的单例；{@link #meter()} 为 {@code NaN}，{@link #hasAltitude()} 恒 false。 */
    public static final AltitudeReading UNAVAILABLE =
            new AltitudeReading(Double.NaN, SOURCE_NONE, 0L, false);

    private final double meters;

    private final int source;

    private final long timestampMillis;

    private final boolean available;

    private AltitudeReading(double meters, int source, long timestampMillis, boolean available) {
        this.meters = meters;
        this.source = source;
        this.timestampMillis = timestampMillis;
        this.available = available;
    }

    /**
     * 造一条可用读数。
     *
     * @param meters          海拔，单位米；{@code NaN} / 无穷大视为无效，退回 {@link #UNAVAILABLE}
     * @param source          {@link #SOURCE_GPS} 或 {@link #SOURCE_BAROMETER}
     * @param timestampMillis 取到该读数的时间戳（毫秒）
     * @return 读数对象；参数不可用时返回 {@link #UNAVAILABLE}
     */
    public static AltitudeReading meterAltitude(double meters, int source, long timestampMillis) {
        if (Double.isNaN(meters) || Double.isInfinite(meters)) {
            return UNAVAILABLE;
        }
        return new AltitudeReading(meters, normalizedSource(source), timestampMillis, true);
    }

    /** GPS 读数的便捷入口。 */
    public static AltitudeReading fromGps(double meters, long timestampMillis) {
        return meterAltitude(meters, SOURCE_GPS, timestampMillis);
    }

    /** 气压计读数的便捷入口。 */
    public static AltitudeReading fromBarometer(double meters, long timestampMillis) {
        return meterAltitude(meters, SOURCE_BAROMETER, timestampMillis);
    }

    private static int normalizedSource(int source) {
        if (source == SOURCE_GPS || source == SOURCE_BAROMETER) {
            return source;
        }
        return SOURCE_NONE;
    }

    /** 海拔米数；不可用时为 {@code NaN}（**不是 0**）。 */
    public double meter() {
        return meters;
    }

    /** 来源码，取值见本类常量。 */
    public int source() {
        return source;
    }

    /** 该读数产生的时间戳（毫秒），不可用时为 0。 */
    public long timestampMillis() {
        return timestampMillis;
    }

    /** 是不是一条真读数。界面只认这一个判据。 */
    public boolean hasAltitude() {
        return available;
    }

    /** 来源的中文短名，给界面直接贴；不可用时返回空串。 */
    public String sourceName() {
        if (!available) {
            return "";
        }
        return source == SOURCE_BAROMETER ? "气压计" : "GPS";
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AltitudeReading)) {
            return false;
        }
        AltitudeReading that = (AltitudeReading) other;
        if (available != that.available || source != that.source) {
            return false;
        }
        if (!available) {
            return true;
        }
        return Double.compare(meters, that.meters) == 0
                && timestampMillis == that.timestampMillis;
    }

    @Override
    public int hashCode() {
        if (!available) {
            return 0;
        }
        long bits = Double.doubleToLongBits(meters);
        int result = (int) (bits ^ (bits >>> 32));
        result = 31 * result + source;
        result = 31 * result + (int) (timestampMillis ^ (timestampMillis >>> 32));
        return result;
    }

    @Override
    public String toString() {
        if (!available) {
            return "AltitudeReading{unavailable}";
        }
        return "AltitudeReading{" + meters + "m, " + sourceName()
                + ", t=" + timestampMillis + "}";
    }
}
