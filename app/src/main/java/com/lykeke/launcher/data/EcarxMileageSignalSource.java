package com.lykeke.launcher.data;

import android.content.Context;

import com.lykeke.launcher.mileage.MileageSignalSource;
import com.lykeke.launcher.mileage.MileageSnapshot;

/**
 * 820A 仪表里程信号源（data 层，拉模型）。
 *
 * <p>取值链：{@code VehicleAPI.get(ctx).getDashboard()} 拿仪表接口，再分两路：
 * <ul>
 *   <li>{@code geMileageInfo()} → 总里程 / 小计里程（厂商方法名就是 ge，不是 get，
 *       照写否则取值链断裂，见架构文档 §7.2）；</li>
 *   <li>手刹状态 / 油量 / 点火档位：仪表接口直接给。</li>
 * </ul>
 *
 * <p><b>不 import 任何 com.ecarx.* 类</b>，全反射（防非 820A 车机 ClassNotFoundError）。
 * 字段级降级：某个 getter 读不到只把该字段填 -1，其他字段照常推送。
 *
 * <p><b>只读监控</b>：本类只调 getter，不下发任何车控指令。
 * 车速不取（仪表盘本身有），续航不取（归能量块），油耗本批次不做。
 */
public final class EcarxMileageSignalSource implements MileageSignalSource {

    private static final String REASON_OK = "";
    private static final String REASON_READ_FAILED = "820A 仪表里程读取失败";

    /**
     * 厂商仪表接口的里程信息方法名。
     *
     * <p>厂商 SDK 拼写为 {@code geMileageInfo}（缺 t），必须原样照写。
     */
    private static final String METHOD_MILEAGE_INFO = "geMileageInfo";

    /** 厂商车控 SDK 单例；反射持有，可为 null（SDK 未就绪）。 */
    private final Object vehicleApi;

    private volatile String reason = REASON_OK;

    public EcarxMileageSignalSource(Context context) {
        this.vehicleApi = VehicleApiReflect.reflectGetVehicleApi(context);
    }

    @Override
    public String reason() {
        return reason == null ? REASON_OK : reason;
    }

    @Override
    public MileageSnapshot readSnapshot() {
        if (vehicleApi == null) {
            return null;
        }
        try {
            Object dashboard = reflectCall(vehicleApi, "getDashboard");
            if (dashboard == null) {
                reason = REASON_READ_FAILED;
                return null;
            }
            long total = MileageSnapshot.UNKNOWN;
            long trip = MileageSnapshot.UNKNOWN;
            Object mileageInfo = reflectCall(dashboard, METHOD_MILEAGE_INFO);
            if (mileageInfo != null) {
                total = toLong(reflectCall(mileageInfo, "getTotalMileage"));
                trip = toLong(reflectCall(mileageInfo, "getTripMileage"));
            }
            reason = REASON_OK;
            return new MileageSnapshot(total, trip,
                    toInt(reflectCall(dashboard, "getHandBrakeStatus")),
                    toInt(reflectCall(dashboard, "getFuelLevel")),
                    toInt(reflectCall(dashboard, "getAccStatus")));
        } catch (Throwable t) {
            reason = REASON_READ_FAILED;
            return null;
        }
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

    /** 反射结果转 long：null 或非数值返回 -1（先判空再取值，防拆箱 NPE）。 */
    private static long toLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : MileageSnapshot.UNKNOWN;
    }

    /** 反射结果转 int：null 或非数值返回 -1。 */
    private static int toInt(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : (int) MileageSnapshot.UNKNOWN;
    }
}
