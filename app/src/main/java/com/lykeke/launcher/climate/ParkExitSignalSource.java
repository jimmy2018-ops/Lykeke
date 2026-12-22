package com.lykeke.launcher.climate;

/**
 *
 * <p><b>先说事实</b>：本工程能拿到的车辆状态只有三类——
 * {@code data/ParkingState}（档位广播里确证过 P）、{@code data/EcarxDoorSignalSource}
 * （门/窗开关的<b>计数</b>，且本批次刻意不读 {@code isDoorLocked}）、
 * 以及点火 / 里程这类只读量。**没有**「驾驶员离座 / 车辆已上锁」这一路信号：
 * 广播族里没有对应 action，820A SDK 的 {@code IDoorAndWindow} 只有开关与锁的 getter、
 * 没有事件回调（见 {@code docs/820A车门车窗信号源架构.md}）。
 *
 * <p>所以 #90 不能靠猜一个来源来实现。本接口就是那条缝：现在没有任何实现能确证
 * 「人走了」，默认实现 {@link UnavailableParkExitSignalSource} 恒返回不可用，
 * 界面据此把策略选择器置灰并写明原因；将来固件开放了这一路（广播 / Binder / 厂商属性），
 * 写一个实现交给 {@link ParkExitCoordinator#setSignalSource} 即可，
 * 策略、落盘、执行三条链路一个字都不用改。
 *
 * <p><b>契约口径</b>：
 * <ul>
 *   <li>{@link #isAvailable()} 回答「本机此刻能不能确证下车」，判不出来一律 false；</li>
 *   <li>{@link #isParkExited()} 是<b>瞬时</b>读数，边沿判定（只在「没下车 → 下车」
 *       这一刻动作一次）归 {@link ParkExitCoordinator}，源自己不做去抖；</li>
 *   <li>所有方法不得抛异常，读失败降级为 {@code false} 并写 {@link #reason()}。</li>
 * </ul>
 *
 * <p>零 Android import，可在 JVM 单测里直接实现与断言。
 */
public interface ParkExitSignalSource {

    /** 本机此刻能不能确证「驾驶员已下车 / 车辆已上锁」。 */
    boolean isAvailable();

    /**
     * 读一次瞬时状态。
     *
     * @return true 表示此刻确证已下车；不可用时恒为 false
     */
    boolean isParkExited();

    /** 不可用原因（人话文案）；可用时返回空串，绝不返回 null。 */
    String reason();
}
