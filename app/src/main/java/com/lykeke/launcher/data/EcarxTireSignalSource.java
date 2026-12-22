package com.lykeke.launcher.data;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.tire.TireModel;
import com.lykeke.launcher.tire.TireSignalSource;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 820A 原生胎压信号源（data 层）。
 *
 * <p><b>两条互补通路</b>：
 * <ol>
 *       {@code xui.intent.action.TPMS_WARNING}，extra {@code xui.intent.extra.TPMS_WARNING_TIRE}
 *       携带告警轮位枚举字符串（LEFT_FRONT_TIRE / RIGHT_FRONT_TIRE /
 *       LEFT_REAR_TIRE / RIGHT_REAR_TIRE）。广播到达时把对应轮的合成压力写进模型。</li>
 *   <li><b>反射轮询</b>（辅助通路，原有实现）：5 秒一次反射调
 *       {@code VehicleAPI.getTireState(轮位)} 拿单轮 ITireState 读 getPressure()。
 *       820A 实机上该通路有效时优先于合成压力；SDK 未就绪时降级演示态。</li>
 * </ol>
 *
 * <p><b>不 import 任何 com.ecarx.* 类</b>，全反射（防非 820A 车机 ClassNotFoundError）。
 * 所有反射 try-catch（catch Throwable），失败调 {@code model.enterDemoState()} + 给 reason，不崩。
 *
 * <p>能力门：由 {@link com.lykeke.launcher.domain.VehicleSignalSources} 在工厂层把守，
 * 本类不重判——能构造出来就说明能力门已开。非 820A 机型永远拿不到本类实例，
 * 模拟器跑 vehicleApi=null 分支，同样安全。
 *
 * <p>线程：{@link #start()} 注册广播接收器并（若 SDK 可用）启 daemon 轮询线程；
 * {@link #stop()} 注销接收器并打断轮询线程。
 */
public final class EcarxTireSignalSource implements TireSignalSource {

    /** 左前轮胎压信号名。PropertyIdString 下标 0x5B8 (1464)。 */
    public static final String SIGNAL_LF = "LeFrntTireMsgP";
    /** 右前轮胎压信号名。PropertyIdString 下标 0x60A (1546)。 */
    public static final String SIGNAL_RF = "RiFrntTireMsgP";
    /** 左后轮胎压信号名。PropertyIdString 下标 0x5C1 (1473)。 */
    public static final String SIGNAL_LR = "LeReTireMsgP";
    /** 右后轮胎压信号名。PropertyIdString 下标 0x613 (1555)。 */
    public static final String SIGNAL_RR = "RiReTireMsgP";

    /** 告警广播 action。 */
    static final String ACTION_TPMS = "xui.intent.action.TPMS_WARNING";
    /** 告警轮位 extra key；值为枚举名字符串。 */
    static final String EXTRA_TIRE = "xui.intent.extra.TPMS_WARNING_TIRE";
    /** 告警轮位枚举值（原厂固件枚举类名 LEFT_FRONT_TIRE 等）。 */
    static final String TIRE_LF = "LEFT_FRONT_TIRE";
    static final String TIRE_RF = "RIGHT_FRONT_TIRE";
    static final String TIRE_LR = "LEFT_REAR_TIRE";
    static final String TIRE_RR = "RIGHT_REAR_TIRE";

    /**
     * 合成告警压力：用于广播通路写入 TireModel 触发告警级别。
     * 取 warnLow 默认值（2.0 bar）的 90%，使其落入 WARN 区间（< warnLow 且 >= dangerLow）。
     */
    private static final float SYNTHETIC_WARN_PRESSURE =
            CardStateMapper.TIRE_WARN_LOW_BAR * 0.9f;   // ≈ 1.80 bar

    /** 4 个轮位标识（左前/右前/左后/右后），SDK 协议必需数值，见架构文档 §3.4。 */
    private static final int[] TIRE_WHEEL_IDS = {
            5243136, 5243392, 5243648, 5243904
    };

    /** 轮询间隔：胎压变化慢，没必要高频读。 */
    private static final long POLL_INTERVAL_MS = 5_000L;

    private static final String REASON_OK = "";
    private static final String REASON_NO_SDK = "820A 车控 SDK 未就绪，已按离线显示";
    private static final String REASON_READ_FAILED = "820A 原生胎压读取失败，已按离线显示";

    private final TireModel model;
    private final Object vehicleApi;
    private final Context appContext;
    private final AtomicBoolean running = new AtomicBoolean(false);

    /**
     * 合成压力数组（index 0-3 = 左前/右前/左后/右后）。
     * 广播通路写入，轮询通路读取但不覆盖（若轮询失败仍保留广播写入的告警信息）。
     * 只在主线程（广播接收器）写，非 volatile 仍安全（主线程→主线程）。
     */
    private final float[] syntheticPressures = new float[TireModel.WHEEL_COUNT];
    /** 记录哪个轮位是由广播写入的合成值（非 SDK 实测值）。 */
    private final boolean[] syntheticFlags = new boolean[TireModel.WHEEL_COUNT];

    private volatile String reason = REASON_OK;
    private volatile Thread worker;
    private BroadcastReceiver tpmsReceiver;

    public EcarxTireSignalSource(Context context, TireModel model) {
        this.model = model;
        this.appContext = context != null ? context.getApplicationContext() : null;
        this.vehicleApi = VehicleApiReflect.reflectGetVehicleApi(context);
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        reason = REASON_OK;
        registerTpmsReceiver();
        // SDK 未就绪：不启轮询线程，但广播接收器已注册，能接 TPMS 告警
        if (vehicleApi == null) {
            running.set(false);
            reason = REASON_NO_SDK;
            model.enterDemoState();
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                pollLoop();
            }
        }, "ecarx-tire-source");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    @Override
    public void stop() {
        running.set(false);
        unregisterTpmsReceiver();
        if (worker != null) {
            worker.interrupt();
            worker = null;
        }
    }

    @Override
    public boolean isReading() {
        return vehicleApi != null && running.get();
    }

    @Override
    public boolean isActive() {
        return running.get();
    }

    @Override
    public String reason() {
        return reason == null ? REASON_OK : reason;
    }

    // ---- TPMS 广播注册 ----

    private void registerTpmsReceiver() {
        if (appContext == null || tpmsReceiver != null) {
            return;
        }
        tpmsReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                handleTpmsWarning(intent.getStringExtra(EXTRA_TIRE));
            }
        };
        try {
            IntentFilter filter = new IntentFilter(ACTION_TPMS);
            appContext.registerReceiver(tpmsReceiver, filter);
        } catch (Throwable t) {
            tpmsReceiver = null;
        }
    }

    private void unregisterTpmsReceiver() {
        if (appContext == null || tpmsReceiver == null) {
            return;
        }
        try {
            appContext.unregisterReceiver(tpmsReceiver);
        } catch (Throwable ignored) {
        }
        tpmsReceiver = null;
    }

    /**
     * 处理 TPMS 告警：把告警轮位的合成压力设为低警告值，更新模型。
     *
     * <p>告警是事件型信号（有警才发，消警不发）。本实现只做「有警 → 写告警级压力」，
     * 轮询通路若能拿到真实压力会在下次轮询覆盖合成值（真实值优先）。
     */
    private void handleTpmsWarning(String tirePosition) {
        int index = tireIndexOf(tirePosition);
        if (index < 0) {
            return;
        }
        syntheticPressures[index] = SYNTHETIC_WARN_PRESSURE;
        syntheticFlags[index] = true;
        publishSynthetic();
    }

    /**
     * 把当前合成压力数组推进模型（供广播通路单独触发）。
     * 仅有合成值有效时才推送（至少一轮有告警）。
     */
    private void publishSynthetic() {
        boolean hasAny = false;
        for (boolean f : syntheticFlags) {
            if (f) {
                hasAny = true;
                break;
            }
        }
        if (!hasAny) {
            return;
        }
        model.setConnected(true);
        model.applyReadings(syntheticPressures.clone(), System.currentTimeMillis());
    }

    /** 把枚举名转为轮位下标（0=左前 1=右前 2=左后 3=右后）；未知值返回 -1。 */
    private static int tireIndexOf(String position) {
        if (TIRE_LF.equals(position) || "TIRE_WARNING_FRONT_LEFT".equals(position)) {
            return 0;
        }
        if (TIRE_RF.equals(position) || "TIRE_WARNING_FRONT_RIGHT".equals(position)) {
            return 1;
        }
        if (TIRE_LR.equals(position)) {
            return 2;
        }
        if (TIRE_RR.equals(position)) {
            return 3;
        }
        return -1;
    }

    // ---- 轮询（辅助通路，SDK 有效时运行） ----

    private void pollLoop() {
        try {
            while (running.get()) {
                if (!readAndPublish()) {
                    return;
                }
                if (!waitNext()) {
                    return;
                }
            }
        } finally {
            running.set(false);
        }
    }

    private boolean readAndPublish() {
        float[] readings = readWheelPressures();
        if (readings == null) {
            reason = REASON_READ_FAILED;
            // 若广播通路有合成值就继续展示告警，不清掉
            if (!hasAnySynthetic()) {
                model.enterDemoState();
            }
            return false;
        }
        // 轮询值与合成值合并：真实值覆盖合成值
        mergeSynthetic(readings);
        reason = REASON_OK;
        model.setConnected(true);
        model.applyReadings(readings, System.currentTimeMillis());
        return true;
    }

    /**
     * 合并合成值到轮询读数：轮询拿到 0 或 NaN 的轮位用合成值补足。
     * 轮询成功拿到正压力的轮位清掉合成标志（以真实值为准）。
     */
    private void mergeSynthetic(float[] readings) {
        for (int i = 0; i < readings.length && i < TireModel.WHEEL_COUNT; i++) {
            float r = readings[i];
            if (r > 0 && !Float.isNaN(r)) {
                syntheticFlags[i] = false;   // 有真实值，清合成标志
            } else if (syntheticFlags[i]) {
                readings[i] = syntheticPressures[i];   // 轮询无效，用合成值
            }
        }
    }

    private boolean hasAnySynthetic() {
        for (boolean f : syntheticFlags) {
            if (f) {
                return true;
            }
        }
        return false;
    }

    private float[] readWheelPressures() {
        float[] readings = new float[TireModel.WHEEL_COUNT];
        for (int i = 0; i < readings.length; i++) {
            Float pressure = reflectTirePressure(vehicleApi, TIRE_WHEEL_IDS[i]);
            if (pressure == null) {
                return null;
            }
            readings[i] = pressure.floatValue();
        }
        return readings;
    }

    private boolean waitNext() {
        try {
            Thread.sleep(POLL_INTERVAL_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            running.set(false);
        }
        return running.get();
    }

    // ---- 反射辅助（全部 try-catch，失败返回 null/空，绝不崩）----

    private static Float reflectTirePressure(Object api, int wheelId) {
        try {
            Object tireState = api.getClass().getMethod("getTireState", int.class).invoke(api, wheelId);
            if (tireState == null) {
                return null;
            }
            Object value = tireState.getClass().getMethod("getPressure").invoke(tireState);
            if (value == null) {
                return null;
            }
            return ((Number) value).floatValue();
        } catch (Throwable t) {
            return null;
        }
    }
}
