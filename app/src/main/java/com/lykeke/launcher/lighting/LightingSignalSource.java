package com.lykeke.launcher.lighting;

/**
 * 820A 灯光信号源契约（domain 层，无状态）。
 *
 * <p>把「读一次灯光设备开闭 → 转 {@link LightingSnapshot} 摘要」这段编排抽出来，
 * 由 {@code LightingHost} 轮询并推入车辆卡片灯光行。
 *
 * <p>与车门车窗契约一致：只有 {@link #readSnapshot()} 与 {@link #reason()}，
 * 没有 release —— 本源用轮询取态，不注册厂商回调。
 *
 * <p>实现方约定：
 * <ul>
 *   <li>{@link #readSnapshot()} 单次无参读口；六个布尔没有「未知」态，
 *       任一设备读不到即整块返回 null（不填默认 false 冒充「全关」）；</li>
 *   <li>本契约无状态：源不持有线程、不维护 running，轮询线程归驱动器管理；</li>
 *   <li>所有异常不抛出，内部 catch 转 {@link #reason()} 文案。</li>
 * </ul>
 */
public interface LightingSignalSource {

    /**
     * 读一次灯光设备开闭摘要。
     *
     * @return 摘要结构；SDK 未就绪 / 取不到灯光接口 / 任一设备读失败时返回 null，
     *         由驱动器保持卡片占位符
     */
    LightingSnapshot readSnapshot();

    /** 降级原因文案（读失败时给可读原因）；正常返回空串，绝不返回 null。 */
    String reason();
}
