package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;

/**
 * 820A 车控 SDK 空调只读信号源（data 层）。
 *
 * <p>实现 {@link ClimateModel.ClimateSignalSource}，把 com.ecarx.sdk.vehicle SDK 的
 * IHvacState 只读数据转成 {@link ClimateState} 喂给现有 climate 栈。
 * 820A 车机注入后面板从演示态自动升 TIER_LIVE（显示真实空调状态）；
 * 非 820A 车机 readState() 返回 null，模型保持演示态，现有行为完全不变。
 *
 * <p><b>不引入厂商 SDK</b>：全程反射调 VehicleAPI.get() / IHvacState 各 getter，
 * 不 import 任何 com.ecarx.* 类，避免非 820A 车机 ClassNotFoundError。
 * 所有反射调用 try-catch，失败返回 null/false 不崩（架构文档 §5.2）。
 *
 * <p><b>只读监控</b>：SDK HVAC 只有 getter 无 setter（实机实证），
 * 本类只读不写，与现有 HvacController「不下发车控指令」一致。
 *
 * <p>合规：字段独立命名，只取 {@link ClimateState} 现有 14 字段的交集，
 * 常量名独立命名，只让数值含义与实机观测行为对齐。
 */
public final class EcarxClimateSignalSource implements ClimateModel.ClimateSignalSource {

    /** SDK 单例实例；无厂商 SDK / SDK 未就绪时为 null。 */
    private final Object vehicleApi;

    public EcarxClimateSignalSource(Context context) {
        this.vehicleApi = VehicleApiReflect.reflectGetVehicleApi(context);
    }

    /**
     * 是否就绪（拿到可用 SDK 实例）；false 时 ClimateModel 回退演示态。
     *
     * 本类在非 820A 车机上对象能构造出来、但 {@link #readState()} 处处返回 null，
     * 只判「对象非空」会让界面把 {@code ClimateState.demo()} 的假温度当成真值显示。
     * 就绪判定只有这一个依据——厂商 SDK 单例是否拿到。
     */
    @Override
    public boolean isReady() {
        return vehicleApi != null;
    }

    /**
     * 读取当前空调状态快照；任一步反射失败返回 null（模型保持上次值/演示态）。
     */
    @Override
    public ClimateState readState() {
        if (vehicleApi == null) {
            return null;
        }
        try {
            Object hvac = reflectGetHvacState(vehicleApi);
            if (hvac == null) {
                return null;
            }
            Boolean power = reflectBool(hvac, "isHvacOn");
            Boolean ac = reflectBool(hvac, "isAcOn");
            Boolean auto = reflectBool(hvac, "isAcAutoOn");
            Boolean sync = reflectBool(hvac, "isDualOn");
            Boolean front = reflectBool(hvac, "isFrontDefrosting");
            Boolean rear = reflectBool(hvac, "isRearDefrosting");
            Double left = reflectNumber(hvac, "getLeftAreaTemperature");
            Double right = reflectNumber(hvac, "getRightAreaTemperature");
            Double fan = reflectNumber(hvac, "getBlowingLevel");
            Double loop = reflectNumber(hvac, "getLoopMode");
            if (hasNull(power, ac, auto, sync, front, rear, left, right, fan, loop)) {
                return null;
            }
            // 座椅四档位 SDK 未收录到 ClimateState 交集，保持 0（关闭）
            return new ClimateState(
                    power, left.floatValue(), right.floatValue(), fan.intValue(),
                    ac, auto, sync, loop2Inner(loop), front, rear,
                    0, 0, 0, 0);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 任一项为 null（反射缺失/失败）即判定整体不可用，返回 null 由模型保旧值。 */
    private static boolean hasNull(Object... values) {
        for (Object v : values) {
            if (v == null) {
                return true;
            }
        }
        return false;
    }

    /**
     * 循环模式转 ClimateState.circulation（true=内循环，false=外循环）。
     * SDK 循环模式是位标志枚举（观测口径：DEFAULT=1、EXTERNAL=2、INTERNAL=4），
     * 内循环 = INTERNAL 位被置，即 (mode &amp; 4) != 0；其余位不影响判定。
     * 数值含义对齐 SDK 观测行为（B 类通信协议必需），常量名按本工程自定。
     */
    private static boolean loop2Inner(double loop) {
        // 内循环 = INTERNAL 位(位 4)被置，即 (loop & 4) != 0
        int mode = (int) loop;
        return (mode & 4) != 0;
    }

    // ---- 反射辅助（全部 try-catch，失败返回 null，绝不崩）----

    /** 反射 vehicleApi.getHvacState() 拿 IHvacState 实例；失败返回 null。 */
    private static Object reflectGetHvacState(Object api) {
        try {
            return api.getClass().getMethod("getHvacState").invoke(api);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 反射无参布尔 getter（is*）；失败返回 null。 */
    private static Boolean reflectBool(Object target, String name) {
        try {
            Object v = target.getClass().getMethod(name).invoke(target);
            return v == null ? null : Boolean.TRUE.equals(v);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 反射无参数值 getter（get*，float/double/int 一体处理）；失败返回 null。 */
    private static Double reflectNumber(Object target, String name) {
        try {
            Object v = target.getClass().getMethod(name).invoke(target);
            if (v == null) {
                return null;
            }
            if (v instanceof Number) {
                return ((Number) v).doubleValue();
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }
}