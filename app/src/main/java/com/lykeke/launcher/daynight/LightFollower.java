package com.lykeke.launcher.daynight;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * 光感跟随（domain 层，可选档）。
 *
 * <p>高档车机有光照传感器时，日 / 夜不必等到点：进隧道、进地库光照骤降就该切夜间。
 * 本类只做一件事——把光照度折算成日 / 夜两档，翻转时回调
 * {@link Callback#onLightModeChanged(int)}；是否采纳由控制器决定（它还要看当前是不是
 * 传感器档、进程是否还在前台），本类不做业务判断。
 *
 * <p><b>低档车机降级</b>：没有 {@code TYPE_LIGHT} 传感器时 {@link #start} 直接返回 false，
 * 控制器据此把「传感器跟随」降级成纯定时，并给用户一句人话说明，不静默失灵。
 * 探测放在运行时（ARCHITECTURE 4.5 节：需要探测的能力不进 {@code CapabilityGate.can()}）。
 *
 * <p>分层：本类不碰 View、不落盘、不判系统版本；采样间隔取
 * {@link SensorManager#SENSOR_DELAY_NORMAL}，够用又省电，老车机上不必高频采样。
 */
public final class LightFollower {

    /** 光照度日间阈值（lux）：低于它按夜间算。车机光感差异大，取一个偏保守的值。 */
    public static final float DAY_LIGHT_LUX = 40f;

    /** 光照档翻转回调。 */
    public interface Callback {
        /**
         * @param mode {@link DayNightHelper#MODE_DAY} 或 {@link DayNightHelper#MODE_NIGHT}
         */
        void onLightModeChanged(int mode);
    }

    private final Context appContext;
    private final Callback callback;

    private SensorManager manager;
    private Listener listener;
    private volatile int lastMode = DayNightHelper.MODE_UNSET;

    /**
     * @param context  任意 Context，内部取 applicationContext；为 null 时永远视为无光感
     * @param callback 翻转回调，可为 null（只探测不通知）
     */
    public LightFollower(Context context, Callback callback) {
        this.appContext = context != null && context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.callback = callback;
    }

    /**
     * 本机有没有光感。没有就别让用户选传感器档。
     *
     * <p>static 版本给控制器在构造前做能力判断用，避免先 new 一个再问。
     */
    public static boolean hasLightSensor(Context context) {
        return findSensor(context) != null;
    }

    /**
     * 开始跟随。
     *
     * @return true 表示已登记监听；false 表示本机没有光感或登记失败，调用方应降级
     */
    public boolean start() {
        if (listener != null) {
            return true;
        }
        Sensor sensor = findSensor(appContext);
        if (sensor == null) {
            return false;
        }
        SensorManager sensorManager =
                (SensorManager) appContext.getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager == null) {
            return false;
        }
        Listener l = new Listener();
        boolean ok;
        try {
            ok = sensorManager.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL);
        } catch (Exception e) {
            ok = false;
        }
        if (!ok) {
            return false;
        }
        manager = sensorManager;
        listener = l;
        return true;
    }

    /** 停止跟随，可重复调用。 */
    public void stop() {
        if (manager != null && listener != null) {
            try {
                manager.unregisterListener(listener);
            } catch (Exception ignored) {
                // 注销失败不影响正确性，下次 start 会重新登记
            }
        }
        manager = null;
        listener = null;
    }

    /**
     * 最近一次采到的档位。
     *
     * @return {@link DayNightHelper#MODE_DAY} / {@link DayNightHelper#MODE_NIGHT}，
     *         还没采到过返回 {@link DayNightHelper#MODE_UNSET}
     */
    public int lastMode() {
        return lastMode;
    }

    /** 运行时探测光感；拿不到（无 Context / 系统异常）返回 null。 */
    private static Sensor findSensor(Context context) {
        if (context == null) {
            return null;
        }
        try {
            SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            return sm != null ? sm.getDefaultSensor(Sensor.TYPE_LIGHT) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** 光照度监听：只在日夜档真的翻转时才回调，避免每次采样都惊动界面。 */
    private final class Listener implements SensorEventListener {

        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length == 0) {
                return;
            }
            int mode = event.values[0] >= DAY_LIGHT_LUX
                    ? DayNightHelper.MODE_DAY : DayNightHelper.MODE_NIGHT;
            if (mode == lastMode) {
                return;
            }
            lastMode = mode;
            if (callback != null) {
                callback.onLightModeChanged(mode);
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
            // 精度变化不影响日 / 夜两档判定
        }
    }
}
