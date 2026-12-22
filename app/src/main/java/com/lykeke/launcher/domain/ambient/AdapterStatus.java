package com.lykeke.launcher.domain.ambient;

/**
 * 适配器自身状态，与「能力可用性」正交。
 *
 * <p>连接态属于适配器内部生命周期，对外由 {@link CommandOutcome#DISCONNECTED}
 * 或读取回执表达；能力可用性是 {@link AmbientCapabilities}，与连接态正交。
 * 参见 ARCHITECTURE.md §2.24.1。
 */
public enum AdapterStatus {
    /**
     * 生产适配器尚未完成（默认）；本平台归属/路径未确认。
     * 本阶段唯一生产实现 {@code PendingAmbientLightAdapter}（data 层）恒返回此值。
     */
    PENDING,
    /** 适配器有连接的就绪描述（不代表所有功能都有能力，能力另见 capabilities()）。 */
    READY,
    /** 明确已知无可用接口证据（要有静态/真车证据，不能推断）。 */
    NOT_READY,
    /** 适配器构建/初始化异常。 */
    ERROR
}
