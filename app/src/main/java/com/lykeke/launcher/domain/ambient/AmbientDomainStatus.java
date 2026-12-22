package com.lykeke.launcher.domain.ambient;

/**
 * 域值状态：对某域的值含义与取值范围是否已核实。
 *
 * <p>用独立类型而不是 {@code -1} 这类哨兵：值域本身未知，任何 int 都可能是合法值。
 * 参见 ARCHITECTURE.md §2.24.3。
 */
public enum AmbientDomainStatus {
    /**
     * 真车素材/读回已确认该值的含义与取值范围。
     * 仅此状态下构造的 {@link DomainIntValue} 可提交写入。
     */
    VERIFIED,
    /**
     * 尚未核实（建议默认）。
     * 对应 {@link DomainIntValue#unknown()} 的写入会被拒绝并返回
     * {@link CommandOutcome#DOMAIN_UNKNOWN}。
     */
    UNKNOWN,
    /**
     * 有实测证据表明此平台无该域（不是推断）。
     */
    UNSUPPORTED
}
