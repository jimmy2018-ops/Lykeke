package com.lykeke.launcher.vehicle;

import com.lykeke.launcher.desktop.VehicleCardView;

/**
 * 车辆信号绑定契约（domain 层对外唯一入口）。
 *
 * <p>数据来源只有 {@link Probe}：系统属性 / Build 序列号 / binder 车辆服务 / 导航意图广播，
 * 全部是本地公开途径，<b>不依赖任何厂商密钥</b>（见 docs/车机分档与密钥策略.md §3）。
 * 拿不到就如实报拿不到，不编造、不回落演示值。
 *
 * <p>{@code view} 参数只作为渲染目标由 UI 层传入：实现方只调它的公开显示方法，
 * 不得读取视图状态，更不得在 domain 层构造视图。
 */
public interface IVehicleSignalBinder {

    /**
     * 把探测结果绑定到车辆卡片。
     *
     * <p>必须能在主线程直接调用：已有探测结果时同步渲染；
     * 还没探测过时先把卡片置为「探测中」，探测转后台线程，结果回填后再次渲染。
     *
     * @param view 车辆卡片，为 null 时直接返回
     */
    void bind(VehicleCardView view);

    /** 是否拿到了车辆身份（VIN 或序列号）。探测未完成或失败时为 false。 */
    boolean hasIdentity();

    /** 是否拿到了车辆信号（binder 车辆服务或导航意图接口）。探测未完成或失败时为 false。 */
    boolean hasSignal();
}
