package com.lykeke.launcher.mileage;

/**
 * 820A 仪表里程信号源契约（domain 层，无状态）。
 *
 * <p>把「读一次仪表里程 → 转 {@link MileageSnapshot} 摘要」这段编排抽出来，
 * 由 {@code MileageHost} 轮询并推入车辆卡片里程行。
 *
 * <p>与车门车窗契约一致：只有 {@link #readSnapshot()} 与 {@link #reason()}，
 * 没有 release —— 本源不注册任何厂商回调，无需解注册。
 *
 * <p>实现方约定：
 * <ul>
 *   <li>{@link #readSnapshot()} 单次无参读口，字段级降级（读不到填 -1），
 *       只有取值链入口拿不到时才返回 null；</li>
 *   <li>本契约无状态：源不持有线程、不维护 running，轮询线程归驱动器管理；</li>
 *   <li>所有异常不抛出，内部 catch 转 {@link #reason()} 文案。</li>
 * </ul>
 */
public interface MileageSignalSource {

    /**
     * 读一次仪表里程摘要。
     *
     * @return 摘要结构；SDK 未就绪 / 取不到仪表接口时返回 null，由驱动器保持卡片占位符
     */
    MileageSnapshot readSnapshot();

    /** 降级原因文案（读失败时给可读原因）；正常返回空串，绝不返回 null。 */
    String reason();
}
