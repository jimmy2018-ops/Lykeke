package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.door.DoorSignalSource;
import com.lykeke.launcher.door.DoorSnapshot;

/**
 * 820A 原生车门车窗信号源（data 层，推模型）。
 *
 * <p>实现 {@link DoorSignalSource}，反射调
 * {@code VehicleAPI.get(ctx).getBcm().getDoorAndWindowState()}（三级链式）拿 IDoorAndWindow，
 * 对 1~4 号门/窗位分别反射 {@code isDoorOpened(int)} / {@code isWindowOpened(int)} 收集逐门/逐窗布尔，
 * 转 {@link DoorSnapshot} 摘要（计数由逐门/逐窗布尔推导）给 {@code DoorHost} 推入车辆卡片车门行。
 *
 * <p><b>不 import 任何 com.ecarx.* 类</b>，全反射（防非 820A 车机 ClassNotFoundError）。
 * 三级链式每级 try-catch（catch Throwable），失败降级不崩。
 *
 * <p><b>只读监控</b>：IDoorAndWindow 只有 3 个 getter 读状态 + 2 个 setXxxListener 注册回调，
 * 无状态写入 setter；本批次不注册监听、继续轮询、不下发任何车控指令（本文档只读展示）。
 * {@code isDoorLocked} 本批次<b>不读取</b>（无消费=死代码，见架构 §6.4）。
 *
 * <p><b>无状态</b>：源不持有线程、不维护 running/isActive（与 {@code EcarxTireSignalSource}
 * 的源自带轮询线程不同），轮询线程与 running 状态全归 {@code DoorHost} 管理（见架构 §3.1）。
 * 单测可直接对 {@link #readSnapshot()} 测反射降级，无需起线程。
 */
public final class EcarxDoorSignalSource implements DoorSignalSource {

    /** 门/窗位标识：1 左前 / 2 右前 / 3 左后 / 4 右后（SDK 协议必需数值）。 */
    private static final int[] POS = {1, 2, 3, 4};

    private static final String REASON_OK = "";
    private static final String REASON_READ_FAILED = "820A 车门车窗读取失败";

    /** 厂商车控 SDK 单例；反射持有，可为 null（SDK 未就绪）。 */
    private final Object vehicleApi;

    private volatile String reason = REASON_OK;

    public EcarxDoorSignalSource(Context context) {
        this.vehicleApi = VehicleApiReflect.reflectGetVehicleApi(context);
    }

    @Override
    public String reason() {
        return reason == null ? REASON_OK : reason;
    }

    /**
     * 读一次车门/车窗状态摘要；任一步反射失败返回 null（驱动器保持卡片占位符，不编造）。
     *
     * <p>vehicleApi=null（SDK 未就绪 / 非 820A）直接降级返回 null 不崩。
     * 无状态，重复调用稳定返回（天然幂等）。
     */
    @Override
    public DoorSnapshot readSnapshot() {
        if (vehicleApi == null) {
            return null;
        }
        try {
            Object bcm = reflectGetBcm(vehicleApi);              // getBcm()
            if (bcm == null) {
                return null;
            }
            Object dw = reflectGetDoorAndWindow(bcm);            // getDoorAndWindowState()
            if (dw == null) {
                return null;
            }
            boolean[] doors = new boolean[POS.length];
            boolean[] windows = new boolean[POS.length];
            for (int i = 0; i < POS.length; i++) {
                Boolean d = reflectBool(dw, "isDoorOpened", POS[i]);
                Boolean w = reflectBool(dw, "isWindowOpened", POS[i]);
                // isDoorLocked 本批次不读取（无消费=死代码，见架构 §6.4）
                if (d == null || w == null) {
                    return null; // 任一缺失判不可用，不返回半份数据
                }
                doors[i] = d;
                windows[i] = w;
            }
            reason = REASON_OK;
            // 数组构造：计数由逐门/逐窗布尔推导，保证计数与真值个数一致
            return new DoorSnapshot(doors, windows);
        } catch (Throwable t) {
            reason = REASON_READ_FAILED;
            return null;
        }
    }

    // ---- 反射辅助（全部 try-catch，失败返回 null，绝不崩）----

    /** 反射 vehicleApi.getBcm() 拿 IBcm；失败返回 null。 */
    private static Object reflectGetBcm(Object api) {
        try {
            return api.getClass().getMethod("getBcm").invoke(api);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 反射 bcm.getDoorAndWindowState() 拿 IDoorAndWindow；失败返回 null。 */
    private static Object reflectGetDoorAndWindow(Object bcm) {
        try {
            return bcm.getClass().getMethod("getDoorAndWindowState").invoke(bcm);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 反射带 int 参的布尔 getter（is*）；失败返回 null。 */
    private static Boolean reflectBool(Object target, String name, int pos) {
        try {
            Object v = target.getClass().getMethod(name, int.class).invoke(target, pos);
            return v == null ? null : Boolean.TRUE.equals(v);
        } catch (Throwable t) {
            return null;
        }
    }
}