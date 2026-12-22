package com.lykeke.launcher.domain.ambient;

/**
 * 一个可能读取到的整数值：要么是已知域内的 int，
 * 要么是「域未核实故无值」。
 *
 * <p><b>不保留 raw 透传通道</b>：颜色/亮度的写入参数类型是本类，
 * 未核实域无法构造可写入的值——调用方无法误把「未核实」当某个合法值使用。
 * 参见 ARCHITECTURE.md §2.24.3。
 */
public final class DomainIntValue {

    private final AmbientDomainStatus status;
    private final int value;

    private DomainIntValue(AmbientDomainStatus status, int value) {
        this.status = status;
        this.value = value;
    }

    /** 已验证域内的值：仅真车素材/读回确认过含义与范围后才可用。 */
    public static DomainIntValue ofVerified(int value) {
        return new DomainIntValue(AmbientDomainStatus.VERIFIED, value);
    }

    /** 域未核实：无值，写入会被拒绝并返回 DOMAIN_UNKNOWN。 */
    public static DomainIntValue unknown() {
        return new DomainIntValue(AmbientDomainStatus.UNKNOWN, 0);
    }

    /** 域有实测证据表明此平台无该域：无值。 */
    public static DomainIntValue unsupported() {
        return new DomainIntValue(AmbientDomainStatus.UNSUPPORTED, 0);
    }

    /** 域状态：仅 {@link AmbientDomainStatus#VERIFIED} 时 {@link #readValue()} 有效。 */
    public AmbientDomainStatus status() {
        return status;
    }

    /**
     * 读出域内值。仅当 {@link #status()} 为
     * {@link AmbientDomainStatus#VERIFIED} 时可调，否则抛出 IllegalStateException。
     */
    public int readValue() {
        if (status != AmbientDomainStatus.VERIFIED) {
            throw new IllegalStateException(
                    "DomainIntValue has no verified value (status=" + status + ")");
        }
        return value;
    }

    /** 是否可提交写入：仅 VERIFIED 域内的值才允许下发。 */
    public boolean isWritable() {
        return status == AmbientDomainStatus.VERIFIED;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DomainIntValue)) return false;
        DomainIntValue other = (DomainIntValue) o;
        return status == other.status && (status != AmbientDomainStatus.VERIFIED || value == other.value);
    }

    @Override
    public int hashCode() {
        return status == AmbientDomainStatus.VERIFIED ? 31 * status.hashCode() + value : status.hashCode();
    }

    @Override
    public String toString() {
        return status == AmbientDomainStatus.VERIFIED
                ? "DomainIntValue{VERIFIED," + value + "}"
                : "DomainIntValue{" + status + "}";
    }
}
