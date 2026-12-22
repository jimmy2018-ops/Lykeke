package com.lykeke.launcher.domain;

import android.content.Context;

import com.lykeke.launcher.data.EcarxDoorSignalSource;
import com.lykeke.launcher.data.EcarxEnergySignalSource;
import com.lykeke.launcher.data.EcarxLightingSignalSource;
import com.lykeke.launcher.data.EcarxMileageSignalSource;
import com.lykeke.launcher.data.EcarxScenemodWriter;
import com.lykeke.launcher.data.EcarxSeatSignalSource;
import com.lykeke.launcher.data.EcarxTireSignalSource;
import com.lykeke.launcher.data.ObdTireSignalSource;
import com.lykeke.launcher.climate.ISeatWriteChannel;
import com.lykeke.launcher.climate.OutsideTempSignalSource;
import com.lykeke.launcher.climate.SeatSignalSource;
import com.lykeke.launcher.data.EcarxSeatWriteChannel;
import com.lykeke.launcher.door.DoorSignalSource;
import com.lykeke.launcher.drive.DriveSceneWriter;
import com.lykeke.launcher.energy.EnergySignalSource;
import com.lykeke.launcher.lighting.LightingSignalSource;
import com.lykeke.launcher.mileage.MileageSignalSource;
import com.lykeke.launcher.tire.TireModel;
import com.lykeke.launcher.tire.TireSettings;
import com.lykeke.launcher.tire.TireSignalSource;

/**
 * 车辆信号源工厂（domain 层）：**全工程唯一**允许 UI 侧拿到 data 实现的出口。
 *
 * <p><b>为什么要有这一层</b>：架构文档 §1.2 明确「禁止 UI 直接 new data 类」。
 * 桌面上的 {@code TireHost} / {@code DoorHost} / {@code EnergyHost} / {@code MileageHost} /
 * {@code LightingHost} 原来各自 {@code new EcarxXxxSignalSource(...)}，等于 UI 层直连数据层。
 * 本批只做**断直连**：把「选哪个实现、传什么参数」收进本类一处，
 * 五个 Host 只认 {@code tire} / {@code door} / {@code energy} / {@code mileage} /
 * {@code lighting} 五个包里的接口。数据流本身（谁轮询、谁推卡片）一行没改。
 *
 * <p><b>选源规则集中在这里</b>：能力门判定（{@link ICapabilityGate#FEATURE_CAR_CONTROL}）
 * 与「820A 原生 / OBD 蓝牙」的取舍只写一遍。原先这段 if-else 散在五个 Host 里，
 * 现在统一到本类，Host 拿到 null 就保持占位符，不编造数据。
 *
 * <p><b>只做构造，不做生命周期</b>：本类不 start / stop / release 任何源，
 * 起停仍归调用方的 Host——它们是「用户进车辆模式才跑」的编排点。
 *
 * <p>单例与 Context：只持有 {@code getApplicationContext()}，与既有 Controller 范式一致。
 */
public final class VehicleSignalSources {

    private static volatile VehicleSignalSources instance;

    private final Context appContext;
    private final ICapabilityGate gate;

    private VehicleSignalSources(Context context, ICapabilityGate gate) {
        this.appContext = context.getApplicationContext();
        this.gate = gate;
    }

    /** 进程内单例：选源规则与能力门结果与实例无关，没必要每次进车辆模式重建。 */
    public static VehicleSignalSources getInstance(Context context) {
        if (instance == null) {
            synchronized (VehicleSignalSources.class) {
                if (instance == null) {
                    instance = new VehicleSignalSources(context, CapabilityGate.getInstance());
                }
            }
        }
        return instance;
    }

    /** 单测入口：注入能力门，跳过系统探测。 */
    static VehicleSignalSources forTest(Context context, ICapabilityGate gate) {
        return new VehicleSignalSources(context, gate);
    }

    // ---------------- 胎压 ----------------

    /**
     * 胎压信号源：820A 车控就绪用原生胎压（反射读），否则走 OBD 蓝牙。
     *
     * @param model 胎压模型，原生源会把读数推进去
     * @return 信号源；无 OBD 地址时仍返回 OBD 源（由它自己落演示态），不返回 null
     */
    public TireSignalSource tire(TireModel model) {
        if (hasCarControl()) {
            return new EcarxTireSignalSource(appContext, model);
        }
        return new ObdTireSignalSource(model, TireSettings.obdAddress(appContext));
    }

    // ---------------- 820A 原生本态 ----------------

    /**
     * 车门车窗信号源。
     *
     * @return 信号源；非 820A（无车控能力）时返回 null，调用方保持占位符不轮询
     */
    public DoorSignalSource door() {
        return hasCarControl() ? new EcarxDoorSignalSource(appContext) : null;
    }

    /**
     * 能量信号源（注册了厂商 PHEV 回调，用完必须 {@code release()}）。
     *
     * @return 信号源；非 820A 时返回 null
     */
    public EnergySignalSource energy() {
        return hasCarControl() ? new EcarxEnergySignalSource(appContext) : null;
    }

    /**
     * 仪表里程信号源。
     *
     * @return 信号源；非 820A 时返回 null
     */
    public MileageSignalSource mileage() {
        return hasCarControl() ? new EcarxMileageSignalSource(appContext) : null;
    }

    /**
     * 灯光信号源。
     *
     * @return 信号源；非 820A 时返回 null
     */
    public LightingSignalSource lighting() {
        return hasCarControl() ? new EcarxLightingSignalSource(appContext) : null;
    }


    /**
     * 座椅信号源：820A 车控就绪时用「读 820A 座椅加热属性」那份实现，
     * 否则返回 {@link SeatSignalSource#UNAVAILABLE}（恒不可用，界面置灰）。
     *
     * <p><b>为什么不返回 null</b>：{@code climate/SeatMemoryStore} 的构造参数就是
     * 一个 {@code SeatSignalSource}，本工程既有写法是「拿不到就给它 UNAVAILABLE」
     * （见 {@code SeatMemoryStore} 入参）；这里同样给 UNAVAILABLE，
     * 而不是让调用方多写一层判空。
     *
     * @return 信号源：820A 为真实实现，其余平台为不可用哨兵；非 null
     */
    public SeatSignalSource seatSignal() {
        return hasCarControl() ? new EcarxSeatSignalSource(appContext) : SeatSignalSource.UNAVAILABLE;
    }

    /**
     * 那份实现，否则返回 {@link ISeatWriteChannel#CLOSED}（恒关闭，
     * 座椅记忆界面置灰并报「写通路未开启」）。
     *
     * <p><b>为什么不返回 null</b>：与 {@link #seatSignal()} 同一口径——
     * {@code SeatMemoryStore} 的写通路字段就是 {@code ISeatWriteChannel}，
     * 给 CLOSED 比让调用方多写一层判空更符合本工程既有写法。
     *
     * @return 写通路：820A 为反射实现，其余平台为关闭哨兵；非 null
     */
    public ISeatWriteChannel seatWriteChannel() {
        return hasCarControl() ? new EcarxSeatWriteChannel(appContext) : ISeatWriteChannel.CLOSED;
    }

    /**
     * （恒不可用，自动调温界面置灰）。
     *
     * <p><b>为什么没有 820A 实现</b>：本批次没有公开的车外温度读取通道；
     * 未来若有，用同一接口注入真实现，装配点不变。
     *
     * <p><b>为什么不返回 null</b>：与 {@link #seatSignal()} 同一口径——
     * {@code AutoTempController} 的构造入参就是 {@code OutsideTempSignalSource}，
     * 给 UNAVAILABLE 比让调用方多写一层判空更符合本工程既有写法。
     *
     * @return 信号源：目前为不可用哨兵；非 null
     */
    public OutsideTempSignalSource outsideTempSource() {
        return OutsideTempSignalSource.UNAVAILABLE;
    }


    /**
     * 驾驶模式场景写通路：820A 车控就绪时用「反射 ECarX 场景模式」那份实现，
     * 否则返回 {@link DriveSceneWriter#UNAVAILABLE}（恒不可用，调用方退化为纯本地语义）。
     *
     * <p><b>为什么不返回 null</b>：与 {@link #seatSignal()} 同一口径——
     * {@code DriveModeController} 的构造入参就是一个 {@code DriveSceneWriter}，
     * 给 UNAVAILABLE 比让调用方多写一层判空更符合本工程既有写法。
     *
     * @return 写通路：820A 为反射实现，其余平台为不可用哨兵；非 null
     */
    public DriveSceneWriter driveSceneWriter() {
        return hasCarControl() ? new EcarxScenemodWriter(appContext)
                : DriveSceneWriter.UNAVAILABLE;
    }

    /** 车控能力：820A 原生本态的统一开关，只判一次。 */
    private boolean hasCarControl() {
        return gate != null && gate.can(ICapabilityGate.FEATURE_CAR_CONTROL);
    }
}
