package com.lykeke.launcher.probe;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.altitude.AltitudeFormatter;
import com.lykeke.launcher.altitude.AltitudePlatform;
import com.lykeke.launcher.altitude.AltitudeReading;
import com.lykeke.launcher.altitude.AltitudeSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 自检页第一块：**定位与海拔**（仅 debug 源集）。
 *
 * <p><b>三样都要「点一下才开」</b>（派单 §3.3）：GPS 定位、气压计、海拔采集。
 * 理由与 {@code 项目约定.md} §3「极简启动」同一条——但这里多一层：
 * <b>定位权限</b>。车机上 GPS 一开就在耗电，自检页常开着就会一直挂着 GPS。
 * **页面开着的每一秒都不该有后台采集**，所以构造期一个监听都不注册。
 *
 * <p><b>为什么海拔走 {@link AltitudePlatform}</b>：它已经把气压计的量程闸
 * （300~1100 hPa，挡掉胎压 2500 hPa 与冷媒 10000+ hPa）与 GPS 海拔滤波做完了，
 * 复用它比自己再写一遍传感器监听可靠——**不重写**（派单硬要求）。
 * 本类只额外读一遍气压计的<b>原始 hPa</b>（{@link AltitudePlatform} 只给换算后的海拔，
 * 用户问的是「这车到底有没有气压计、现在多少 hPa」，那要原始值）。
 *
 * <p><b>「大气压计有没有」怎么答</b>：{@code SensorManager.getDefaultSensor(TYPE_PRESSURE)}
 * 返回 {@code null} 就是<b>没有</b>，返回非 null 就是<b>有</b>。
 * 领克车上的「气压传感器」多半是空调冷媒压力（10~25 bar）或胎压（约 2.5 bar），
 * 它们<b>不是</b> {@code TYPE_PRESSURE}——所以本块把
 * {@link SensorManager#getSensorList(int)} 里<b>全部传感器名字</b>列出来，
 * 让用户自己看清「这台车到底有哪些传感器」。
 *
 * <p><b>脱敏</b>：经纬度只留两位小数（见 {@link SelfCheckText#coordinate}）。
 *
 * <p><b>线程</b>：传感器与定位回调跑在系统线程上，而 {@link #notifyChanged()}
 * 要改视图——所以回调一律先 post 回主线程（与 {@code music/MusicCastHost} 同一口径）。
 */
final class LocationBlock extends SelfCheckBlock {

    /** 定位最小间隔（毫秒）：自检要的是「能不能定到」，不是轨迹精度。 */
    private static final long MIN_INTERVAL_MS = 2000L;

    /** 定位最小位移（米）：0 表示不按位移过滤。 */
    private static final float MIN_DISTANCE_M = 0f;

    /** 宿主上下文。 */
    private final Context context;

    /** 主线程转发（传感器与定位回调都跑在系统线程上）。 */
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 最近一次定位（{@code null} = 还没定到）。 */
    private volatile Location last;

    /** 定位权限是否给了。 */
    private volatile boolean permissionGranted;

    /** 定位管理器（null = 本机没有定位服务）。 */
    private LocationManager locationManager;

    /** 海拔来源（复用 {@link AltitudePlatform}；构造不注册任何监听）。 */
    private final AltitudeSource altitude;

    /** 气压计当前读数（hPa）；{@code NaN} = 没读到。 */
    private volatile double pressureHpa = Double.NaN;

    /** 气压计传感器（null = 本车没有大气压计）。 */
    private final Sensor pressureSensor;

    /** 传感器管理器（null = 本机没有传感器服务）。 */
    private final SensorManager sensorManager;

    /** 本机全部传感器名字（构造时枚举一次，纯读取）。 */
    private final List<String> sensorNames = new ArrayList<String>();

    /** 定位监听（点按钮时才建）。 */
    private LocationListener listener;

    /** 气压计监听（点按钮时才建）。 */
    private SensorEventListener pressureListener;

    /**
     * @param context 任意 Context
     */
    LocationBlock(Context context) {
        this.context = context;
        this.altitude = new AltitudePlatform(context);
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.pressureSensor = sensorManager == null
                ? null : sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE);
        enumerateSensors();
    }

    /** 列出本机全部传感器（名字 + 类型）。 */
    private void enumerateSensors() {
        if (sensorManager == null) {
            return;
        }
        List<Sensor> all = sensorManager.getSensorList(Sensor.TYPE_ALL);
        if (all == null) {
            return;
        }
        for (Sensor sensor : all) {
            if (sensor == null) {
                continue;
            }
            sensorNames.add(sensor.getName() + "（类型 " + sensor.getType() + "）");
        }
    }

    @Override
    String title() {
        return "① 定位与海拔";
    }

    @Override
    String actionLabel() {
        return "开始定位（点一下才开）";
    }

    @Override
    void onAction() {
        startLocation();
        // 气压计与海拔共用 AltitudePlatform.start()：它内部自己探测气压计，
        // 探测不到就整条气压支路不启用（不报错、不降级猜测）。
        altitude.start();
        startPressure();
        notifyChanged();
    }

    /** 注册定位监听（幂等）。 */
    private void startLocation() {
        if (locationManager == null) {
            locationManager = (LocationManager) context
                    .getSystemService(Context.LOCATION_SERVICE);
        }
        if (locationManager == null || listener != null) {
            return;
        }
        listener = new LocationListener() {
            @Override
            public void onLocationChanged(Location location) {
                last = location;
                postRefresh();
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onStatusChanged(String provider, int status, Bundle extras) {
                // 状态变化不影响读数（有没有海拔由 Location.hasAltitude() 逐帧判断）
            }

            @Override
            public void onProviderEnabled(String provider) {
                // 提供者重新可用时，下一帧回调自然会来
            }

            @Override
            public void onProviderDisabled(String provider) {
                // 提供者被关掉：保留最后一条读数，不改成 0
            }
        };
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                    MIN_INTERVAL_MS, MIN_DISTANCE_M, listener);
            permissionGranted = true;
        } catch (SecurityException e) {
            permissionGranted = false;
        } catch (IllegalArgumentException e) {
            permissionGranted = false;
        }
    }

    /** 注册气压计监听（幂等；本车没有气压计时不启用）。 */
    private void startPressure() {
        if (sensorManager == null || pressureSensor == null || pressureListener != null) {
            return;
        }
        pressureListener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                if (event.values == null || event.values.length == 0) {
                    return;
                }
                pressureHpa = event.values[0];
                postRefresh();
            }

            @Override
            public void onAccuracyChanged(Sensor sensor, int accuracy) {
                // 精度变化不改变读数
            }
        };
        sensorManager.registerListener(pressureListener, pressureSensor,
                SensorManager.SENSOR_DELAY_NORMAL);
    }

    /** 系统线程 → 主线程（改视图只能在主线程）。 */
    private void postRefresh() {
        main.post(new Runnable() {
            @Override
            public void run() {
                notifyChanged();
            }
        });
    }

    @Override
    String report() {
        StringBuilder sb = new StringBuilder(320);
        sb.append("GPS 信号：").append(gpsState()).append('\n');
        sb.append("经纬度：").append(coordinateText()).append('\n');
        sb.append("海拔：").append(altitudeText()).append('\n');
        sb.append("大气压计：").append(barometerText()).append('\n');
        sb.append("本机传感器（").append(sensorNames.size()).append(" 个）：")
                .append(sensorNames.isEmpty() ? SelfCheckText.NONE : "").append('\n');
        for (String name : sensorNames) {
            sb.append("  · ").append(name).append('\n');
        }
        return sb.toString();
    }

    /** GPS 状态：有信号 / 没信号 / 权限没给 / 本机没有定位服务。 */
    private String gpsState() {
        if (locationManager == null) {
            return "本机没有定位服务";
        }
        if (!permissionGranted) {
            return "权限没给（没拿到 ACCESS_FINE_LOCATION）";
        }
        return last == null ? "没信号（已开监听，等第一帧）" : "有信号";
    }

    /** 经纬度（脱敏后两位小数）。 */
    private String coordinateText() {
        if (last == null) {
            return SelfCheckText.NONE;
        }
        return SelfCheckText.coordinate(last.getLatitude(), last.getLongitude());
    }

    /** 海拔 + 来源。 */
    private String altitudeText() {
        AltitudeReading reading = altitude.current();
        if (reading == null || !reading.hasAltitude()) {
            return SelfCheckText.NONE + "（还没定到位）";
        }
        return AltitudeFormatter.formatWithSource(reading);
    }

    /** 大气压计：有没有 + 当前 hPa。 */
    private String barometerText() {
        if (pressureSensor == null) {
            return "没有（Sensor.TYPE_PRESSURE 探测结果为 null）";
        }
        if (Double.isNaN(pressureHpa)) {
            return "有（" + pressureSensor.getName() + "），还没读到读数";
        }
        return String.format(Locale.US, "有（%s），当前 %.1f hPa",
                pressureSensor.getName(), pressureHpa);
    }

    /** 页面关闭时调：停掉采集（不留在后台耗电）。 */
    void release() {
        altitude.stop();
        if (sensorManager != null && pressureListener != null) {
            try {
                sensorManager.unregisterListener(pressureListener);
            } catch (RuntimeException ignored) {
                // 个别车机在传感器热拔后反注册会抛
            }
            pressureListener = null;
        }
        if (locationManager != null && listener != null) {
            // removeUpdates 的权限注解只覆盖 API 22 及以下（apis="..22"），23 起不再要求；
            // 22 及以下按注册时同一权限（精或粗任一）就地确认后调用，无权限则放弃引用。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    || androidx.core.content.ContextCompat.checkSelfPermission(context,
                            Manifest.permission.ACCESS_FINE_LOCATION)
                            == PackageManager.PERMISSION_GRANTED
                    || androidx.core.content.ContextCompat.checkSelfPermission(context,
                            Manifest.permission.ACCESS_COARSE_LOCATION)
                            == PackageManager.PERMISSION_GRANTED) {
                try {
                    locationManager.removeUpdates(listener);
                } catch (SecurityException ignored) {
                    // 权限被中途撤销时也会抛
                }
            }
            locationManager = null;
            listener = null;
        }
    }
}
