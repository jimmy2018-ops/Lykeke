package com.lykeke.launcher.domain.ambient;

/**
 * 命令结果：明确区分「被接受」与「生效」。
 *
 * <p>{@link #ACCEPTED} 只表示适配器/服务接受了请求，不表示车端生效。
 * 任何「已生效」判断必须等到关联读回且 {@link ReadbackMatch#MATCHES} 才算观测匹配，
 * 且仍不能断言因果。参见 ARCHITECTURE.md §2.24.4。
 */
public enum CommandOutcome {
    /** 适配器/服务接受了命令；不表示车端生效。 */
    ACCEPTED,
    /** 明确权限不足（系统或服务拒绝）。 */
    NO_PERMISSION,
    /** 该域值含义未核实 → 拒绝下发（不是失败，不是成功）。 */
    DOMAIN_UNKNOWN,
    /** 适配器对该能力未实现（待适配）。 */
    NOT_IMPLEMENTED,
    /** 本平台无有效接口证据。 */
    NO_INTERFACE_EVIDENCE,
    /** 服务未连接或已断开。 */
    DISCONNECTED,
    /** 下发超时（终局，不自动重试写入）。 */
    TIMEOUT,
    /** 其他失败（服务返回失败、参数被拒绝等）。 */
    FAILED
}
