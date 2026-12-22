package com.lykeke.launcher.data;

import android.content.Context;

/**
 * 厂商车控 SDK 公共反射工具（data 层，六个信号源共用）。
 *
 * <p>把「反射调 {@code VehicleAPI.get(context)} 拿 SDK 单例」这一处收敛到本类，
 * Door / Energy / Lighting / Mileage / Climate / Tire 六个源统一调它
 * ——同样的逻辑只写一处。
 *
 * 由候选表逐个试、命中即停。已知的 820A 车机仍走候选第 1 条，开销与从前一致。
 *
 * <p><b>不 import 任何 com.ecarx.* 类</b>，全反射，防非 820A 车机 ClassNotFoundError。
 * 反射异常由 {@link VendorApiResolver} 全部吞掉，失败返回 null，绝不崩。
 */
public final class VehicleApiReflect {

    private VehicleApiReflect() {
    }

    /**
     * 反射 SDK 单例工厂 {@code VehicleAPI.get(context)}；失败返回 null。
     *
     * <p>类筛选与反射细节都在 {@link VendorApiResolver} 里：候选表逐个试
     * （{@code Class.forName} → {@code getMethod("get", Context.class)} → {@code invoke}），
     * 第一个返回非 null 的就是它。
     *
     * @param context 上下文，可为 null（模拟器/无厂商 SDK 的车机上返回 null）
     * @return SDK 单例实例；候选全不通或 SDK 未就绪时为 null
     */
    public static Object reflectGetVehicleApi(Context context) {
        return VendorApiResolver.resolveVehicleApi(context);
    }
}
