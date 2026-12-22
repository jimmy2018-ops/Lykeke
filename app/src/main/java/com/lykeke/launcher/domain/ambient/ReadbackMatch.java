package com.lykeke.launcher.domain.ambient;

/**
 * 读回是否可能对应该命令。
 *
 * <p>即使 {@link #MATCHES} 也不证明因果：读回只说明当前值与该命令期望一致，
 * 不说明是这一次命令造成的。参见 ARCHITECTURE.md §2.24.4。
 */
public enum ReadbackMatch {
    /** 读回观测值与该命令期望值形状/域一致（不证明因果）。 */
    MATCHES,
    /** 读回与期望不一致。 */
    MISMATCH,
    /** 读回无关联性（迟到/无法判定是哪次命令造成）。 */
    UNATTRIBUTED
}
