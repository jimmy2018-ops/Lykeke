package com.lykeke.launcher.energy;

/**
 * 820A 能量信号源契约（domain 层，线程与 running 状态全归 {@code EnergyHost}）。
 *
 * <p>把「读一次能量状态 → 转 {@link EnergySnapshot} 摘要」这段编排抽出来，
 * 由 {@code EnergyHost} 轮询并推入车辆卡片电池行与续航行。
 *
 * <p><b>与车门车窗契约的唯一偏差是多一个 {@link #release()}</b>：
 * 能量源在 {@link #readSnapshot()} 里注册了 PHEV 行驶信息回调（厂商 SDK 的 listener），
 * 该回调句柄由车机系统层持有，{@code Host.stop()} 若不解注册会一直挂在远端，
 * 造成整机生命周期内的泄漏。车门车窗源不注册任何回调，故没有 release。
 *
 * <p>实现方约定：
 * <ul>
 *   <li>{@link #readSnapshot()} 单次无参读口，字段级降级（读不到填 -1），
 *       只有整条取值链的入口拿不到时才返回 null；</li>
 *   <li>本契约无状态：源不持有线程、不维护 running，轮询线程归驱动器管理；</li>
 *   <li>所有异常不抛出，内部 catch 转 {@link #reason()} 文案。</li>
 * </ul>
 */
public interface EnergySignalSource {

    /**
     * 读一次能量状态摘要。
     *
     * @return 摘要结构；SDK 未就绪 / 取不到能量接口时返回 null，由驱动器保持卡片占位符
     */
    EnergySnapshot readSnapshot();

    /** 降级原因文案（读失败时给可读原因）；正常返回空串，绝不返回 null。 */
    String reason();

    /**
     * 释放资源：解注册 PHEV 行驶信息回调（若已注册）。
     *
     * <p>幂等：重复调用不重复解注册、不抛异常。驱动器 {@code stop()} 必调。
     */
    void release();
}
