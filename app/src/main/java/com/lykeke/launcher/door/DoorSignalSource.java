package com.lykeke.launcher.door;

/**
 * 车门车窗信号源契约（轮询器，推模型，domain 层）。
 *
 * <p>把「读一次车门/车窗状态 → 转 {@link DoorSnapshot} 摘要」这段编排抽出来，
 * 由 {@code DoorHost} 轮询并推入现有 {@code VehicleCardView} 车门行。
 *
 * <p>实现方约定：
 * <ul>
 *   <li>{@link #readSnapshot()} 是单次无参读口：任一分项拿不到视为整体不可用，返回 null
 *       （驱动器保持卡片占位符，不编造）；</li>
 *   <li>本契约<b>无状态</b>：源不持有线程、不维护 running/isActive，轮询线程与 running 状态
 *       全归驱动器（{@code DoorHost}）管理，避免「源内 running」与「驱动器 running」
 *       双状态机漂移；</li>
 *   <li>所有异常不抛出，内部 catch 转 {@link #reason()} 文案，返回 null 降级。</li>
 * </ul>
 */
public interface DoorSignalSource {

    /**
     * 读一次车门/车窗状态摘要。
     *
     * @return 摘要结构；任一分项不可用（SDK 未就绪 / 反射失败）返回 null，由驱动器保持卡片占位符
     */
    DoorSnapshot readSnapshot();

    /** 降级原因文案（读失败时给可读原因）；正常返回空串，绝不返回 null。 */
    String reason();
}