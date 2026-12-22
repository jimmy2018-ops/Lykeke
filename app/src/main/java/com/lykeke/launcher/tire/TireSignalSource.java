package com.lykeke.launcher.tire;

/**
 * 胎压信号源契约（轮询器，domain 层）。
 *
 * <p>把「轮询数据源 → 调 {@link TireModel#applyReadings}」这段编排抽出来，
 * 让 OBD 蓝牙和 820A 原生胎压各做一个实现，由 {@code TireHost.buildSource} 按平台能力门选源。
 *
 * <p>实现方约定：
 * <ul>
 *   <li>{@link #start()} 后在内部线程轮询，拿到读数调 {@code model.applyReadings(readings, nowMs)}；</li>
 *   <li>连不上 / 不支持时调 {@code model.enterDemoState()}，给可读 {@link #reason()}；</li>
 *   <li>所有异常不抛出，内部 catch 转 reason 文案；</li>
 *   <li>{@link #stop()} 可在任意线程调用，打断阻塞中的轮询。</li>
 * </ul>
 */
public interface TireSignalSource {

    /** 启动轮询。幂等（已启动不重复启动）。 */
    void start();

    /** 停止轮询。幂等（已停止不重复停止）。 */
    void stop();

    /** 当前是否在轮询读数（true=正在读，false=空闲/降级）。 */
    boolean isReading();

    /**
     * 信号源是否存活（true=已启动在跑，false=空闲/降级/已停）。
     *
     * <p>只读查询，供编排层（{@code TireHost}）做守卫：判断要不要新建信号源。
     * 与 {@link #isReading()} 的区别：isActive() 含连接中/启动中（如 OBD
     * CONNECTING）也会是 true，只回答「这路信号源还活着吗」，不回答
     * 「正在读数值吗」。
     */
    boolean isActive();

    /** 降级原因文案（连不上/不支持等）；正常时返回空串。 */
    String reason();
}