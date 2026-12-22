package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.lighting.LightingSignalSource;
import com.lykeke.launcher.lighting.LightingSnapshot;

/**
 * 820A 灯光信号源（data 层，拉模型）。
 *
 * <p>取值链：{@code VehicleAPI.get(ctx).getBcm().getLightingState()} 拿灯光接口，
 * 对 6 个设备位分别反射 {@code isLightingOrSignallingDeviceOn(int)} 查开闭。
 *
 * <p><b>不 import 任何 com.ecarx.* 类</b>，全反射（防非 820A 车机 ClassNotFoundError）。
 *
 * <p><b>不编造「全关」</b>：六个布尔值没有「未知」态，任一设备读失败（抛异常或返 null）
 * 就整块返回 null，让卡片保持占位符；不用默认 false 冒充全关。
 *
 * <p><b>只读监控</b>：本类只调 getter，不调任何设置灯光的写入接口，也不注册回调。
 */
public final class EcarxLightingSignalSource implements LightingSignalSource {

    private static final String REASON_OK = "";
    private static final String REASON_READ_FAILED = "820A 灯光状态读取失败";

    /**
     * 6 个展示设备的编号（厂商 SDK 协议必需的数值）：
     * 1 近光 / 2 远光 / 4 前雾 / 5 后雾 / 9 日行 / 15 双闪。
     */
    private static final int DEVICE_DIPPED_BEAM = 1;
    private static final int DEVICE_MAIN_BEAM = 2;
    private static final int DEVICE_FRONT_FOG = 4;
    private static final int DEVICE_REAR_FOG = 5;
    private static final int DEVICE_DAYTIME_RUNNING = 9;
    private static final int DEVICE_HAZARD_FLASHER = 15;

    /** 厂商车控 SDK 单例；反射持有，可为 null（SDK 未就绪）。 */
    private final Object vehicleApi;

    private volatile String reason = REASON_OK;

    public EcarxLightingSignalSource(Context context) {
        this.vehicleApi = VehicleApiReflect.reflectGetVehicleApi(context);
    }

    @Override
    public String reason() {
        return reason == null ? REASON_OK : reason;
    }

    @Override
    public LightingSnapshot readSnapshot() {
        if (vehicleApi == null) {
            return null;
        }
        try {
            Object bcm = reflectCall(vehicleApi, "getBcm");
            if (bcm == null) {
                reason = REASON_READ_FAILED;
                return null;
            }
            Object lighting = reflectCall(bcm, "getLightingState");
            if (lighting == null) {
                reason = REASON_READ_FAILED;
                return null;
            }
            LightingSnapshot snapshot = buildSnapshot(lighting);
            if (snapshot == null) {
                reason = REASON_READ_FAILED;
                return null;
            }
            reason = REASON_OK;
            return snapshot;
        } catch (Throwable t) {
            reason = REASON_READ_FAILED;
            return null;
        }
    }

    /** 六个设备全读到才组快照；任一缺失返回 null（不编造全关）。 */
    private static LightingSnapshot buildSnapshot(Object lighting) {
        Boolean dipped = reflectBool(lighting, DEVICE_DIPPED_BEAM);
        Boolean main = reflectBool(lighting, DEVICE_MAIN_BEAM);
        Boolean frontFog = reflectBool(lighting, DEVICE_FRONT_FOG);
        Boolean rearFog = reflectBool(lighting, DEVICE_REAR_FOG);
        Boolean running = reflectBool(lighting, DEVICE_DAYTIME_RUNNING);
        Boolean hazard = reflectBool(lighting, DEVICE_HAZARD_FLASHER);
        if (dipped == null || main == null || frontFog == null
                || rearFog == null || running == null || hazard == null) {
            return null;
        }
        return new LightingSnapshot(dipped, main, frontFog, rearFog, running, hazard);
    }

    // ---- 反射辅助（全部 try-catch，失败返回 null，绝不外抛）----

    /** 反射调无参方法；目标为 null、方法缺失、调用抛异常一律返回 null。 */
    private static Object reflectCall(Object target, String name) {
        try {
            return target.getClass().getMethod(name).invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 反射带设备号参数的布尔查询；失败返回 null（与「关」区分开）。 */
    private static Boolean reflectBool(Object lighting, int deviceId) {
        try {
            Object value = lighting.getClass()
                    .getMethod("isLightingOrSignallingDeviceOn", int.class)
                    .invoke(lighting, deviceId);
            return value == null ? null : Boolean.TRUE.equals(value);
        } catch (Throwable t) {
            return null;
        }
    }
}
