package com.lykeke.launcher.desktop;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.altitude.AltitudeReading;
import com.lykeke.launcher.altitude.AltitudeSource;

/**
 * 海拔的**惰性运行时**（UI 接入点，照 {@link MileageHost} 范式）。
 *
 * <p><b>它管三件事</b>：选源、按可见性起停、把读数推到车辆状态卡上。
 *
 * <p><b>不在首屏启动时注册 GPS 监听</b>（{@code 项目约定.md} §3「极简启动」）：
 * {@link AltitudeSource#start()} 只在<b>用户把车辆模式打开</b>那一下调。
 * 冷启动（落盘模式是壁纸或地图）一个定位监听都不注册。
 *
 * <p><b>为什么进车辆模式才起</b>：车辆模式是「这台车现在怎么样」那一屏
 * （挡位 / 手刹 / 车门 / 续航 / 电量 / 里程 / 灯光 / 海拔），
 * 海拔属于这一屏；而壁纸模式是「桌面」，放一块海拔上去是另起一件事，
 * 且桌面是首屏——在首屏注册定位监听就是违了极简启动。
 *
 * <p><b>为什么是 Host 而不是直接 new {@code AltitudePlatform}</b>：
 * 平台层是数据层的东西，UI 不直接 new 它——本类就是那一层「选源 + 起停 + 转发」的桥
 * （与 {@code MileageHost} / {@code EnergyHost} 同一职责）。
 */
final class AltitudeHost {

    /** 进程内单例：一份海拔采集链路。 */
    private static volatile AltitudeHost instance;

    /** 应用上下文（只用于取系统服务，不持有 Activity）。 */
    private final Context appContext;

    /** 海拔来源（数据层契约；null = 这台机没有定位能力）。 */
    private AltitudeSource source;

    /** 订阅者（车辆状态卡）。 */
    private volatile VehicleCardView boundCard;

    /** 是否有人在看（车辆模式开着 → true）。 */
    private volatile boolean demand;

    /** 已起的定时刷新（读数刷新节拍）。 */
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 刷新节拍（ms）：海拔变化以「分钟」为单位，5 秒一次足够。 */
    private static final long TICK_INTERVAL_MS = 5_000L;

    /** 定时刷新任务。 */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            deliver();
            if (demand) {
                main.postDelayed(this, TICK_INTERVAL_MS);
            }
        }
    };

    private AltitudeHost(Context context) {
        this.appContext = context == null ? null : context.getApplicationContext();
    }

    /** 进程内单例：一份海拔采集链路。 */
    static AltitudeHost get(Context context) {
        if (instance == null) {
            synchronized (AltitudeHost.class) {
                if (instance == null) {
                    instance = new AltitudeHost(context);
                }
            }
        }
        return instance;
    }

    /** 绑定车辆状态卡（进车辆模式时调）。 */
    void bind(VehicleCardView card) {
        if (card != null) {
            boundCard = card;
        }
    }

    /** 解绑车辆状态卡（离开车辆模式时必调，否则单例拖住已销毁的视图）。 */
    void unbind(VehicleCardView card) {
        if (boundCard == card) {
            boundCard = null;
        }
    }

    /**
     * 车辆模式开着 → 记下这份需求并起采集。
     *
     * <p><b>这是唯一调 {@code start()} 的地方</b>：调用方（模式视图）在车辆模式
     * 真正可见时才调它，因此冷启动（落盘是壁纸 / 地图）不注册定位监听。
     */
    void setDemand(boolean wanted) {
        if (demand == wanted) {
            return;
        }
        demand = wanted;
        if (wanted) {
            start();
        } else {
            stop();
        }
    }

    /** 起采集：选源 → {@code start()} → 开始刷新节拍。 */
    private void start() {
        if (source == null) {
            source = newSource();
        }
        if (source != null) {
            source.start();
        }
        main.removeCallbacks(tick);
        main.postDelayed(tick, 0L);
    }

    /** 停采集：反注册 + 停节拍。 */
    private void stop() {
        main.removeCallbacks(tick);
        if (source != null) {
            source.stop();
        }
    }

    /** 选源（经 domain 层的工厂拿，UI 不直接 new 数据层实现）。 */
    private AltitudeSource newSource() {
        if (appContext == null) {
            return null;
        }
        return com.lykeke.launcher.domain.AltitudeSources.getInstance(appContext).altitude();
    }

    /** 把当前读数推到车辆状态卡上。 */
    private void deliver() {
        VehicleCardView card = boundCard;
        if (card == null) {
            return;
        }
        AltitudeReading reading = source == null ? AltitudeReading.UNAVAILABLE : source.current();
        card.setAltitude(reading);
    }
}
