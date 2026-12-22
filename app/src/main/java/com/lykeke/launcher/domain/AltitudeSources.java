package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.altitude.AltitudePlatform;
import com.lykeke.launcher.altitude.AltitudeSource;

/**
 * 海拔信号源工厂（domain 层）：**全工程唯一**允许 UI 侧拿到 altitude 实现的出口。
 *
 * <p><b>为什么要有这一层</b>：架构文档 §1.2 明确「禁止 UI 直接 new data 类」。
 * {@code desktop/AltitudeHost} 若自己 {@code new AltitudePlatform(...)}，
 * 等于 UI 层直连数据层——与 {@code TireHost} / {@code DoorHost} / {@code EnergyHost} /
 * 本类把「造哪个实现」收进一处，Host 只认 {@link AltitudeSource} 这个接口。
 *
 * <p><b>只做构造，不做生命周期</b>：本类不 start / stop 任何源，
 * 起停仍归调用方的 Host——它是「磁贴真可见才跑」的编排点
 * （与 {@link VehicleSignalSources} 同一职责）。
 *
 * <p><b>为什么海拔不在 {@link VehicleSignalSources} 里</b>：那一份是
 * 「820A 原生车辆本态」的工厂（车门 / 能量 / 里程 / 灯光 / 胎压），
 * 每一样都要过 {@code FEATURE_CAR_CONTROL} 那道车型能力门；
 * 而海拔走的是车机自带的 GPS，<b>每台车都有</b>、不过车型门。
 * 混进那一份会让「这台车支不支持海拔」变成一个车型问题——
 * 它不是，它是定位能力问题。
 *
 * <p>单例与 Context：只持有 {@code getApplicationContext()}，与既有 Controller 范式一致。
 */
public final class AltitudeSources {

    private static volatile AltitudeSources instance;

    private final Context appContext;

    private AltitudeSources(Context context) {
        this.appContext = context == null ? null : context.getApplicationContext();
    }

    /** 进程内单例：选源规则与实例无关，没必要每次都重建。 */
    public static AltitudeSources getInstance(Context context) {
        if (instance == null) {
            synchronized (AltitudeSources.class) {
                if (instance == null) {
                    instance = new AltitudeSources(context);
                }
            }
        }
        return instance;
    }

    /**
     * 海拔信号源。
     *
     * <p><b>拿不到就返回 null</b>：调用方据此保持占位符「—」，
     * **不编造 0 米**（0 米在陆地上是错的，见 {@code AltitudeFormatter} 的类注释）。
     *
     * @return 海拔来源；上下文为空时返回 null
     */
    public AltitudeSource altitude() {
        if (appContext == null) {
            return null;
        }
        try {
            return new AltitudePlatform(appContext);
        } catch (RuntimeException e) {
            // 个别车机的定位服务被裁掉：按「这台机没有海拔」处理，不崩
            return null;
        }
    }
}
