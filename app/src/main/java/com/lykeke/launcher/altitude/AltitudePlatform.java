package com.lykeke.launcher.altitude;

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

import androidx.core.content.ContextCompat;

/**
 * 海拔的平台层：GPS 取绝对海拔，气压计做运行时探测与校准。
 *
 * <p><b>本包唯一允许 {@code import android.*} 的类</b>。其余五个类（
 * {@link AltitudeReading} / {@link BarometricAltitude} / {@link AltitudeSmoother} /
 * {@link AltitudeFormatter} / {@link AltitudeSource}）一律零 android 依赖，
 * 可在 JVM 上直接单测——这条由 {@code AltitudePurityTest} 静态扫源码钉死。
 *
 * <p><b>海拔为什么走 GPS 而不是气压</b>：领克车上说的「气压传感器」是空调冷媒压力
 * （10~25 bar）与胎压（约 2.5 bar），<b>都不是大气压计</b>；大气压只有约 1 bar。
 * 量程差 10~25 倍，拿它们算海拔会得到负八千多米这种天文数字。所以海拔的<b>唯一
 * 可靠来源是 {@code Location.getAltitude()}</b>；{@code Sensor.TYPE_PRESSURE}
 * 只在真机上真的存在时才作为校准手段，<b>不许假设有</b>。
 *
 * <p><b>启动路径一尘不染</b>：构造函数只存一个 {@link Context}，不取服务、不注册监听。
 * 定位与传感器的注册全部发生在 {@link #start()} 里，而 {@code start()} 只由
 * 「用户打开海拔显示」那一下触发。这条是 {@code 项目约定.md} §3「极简启动」的硬口径，
 * 由 {@code AltitudePlatformTest#constructorRegistersNothing} 用源码结构钉住。
 *
 * <p><b>传感器探测在 {@link #start()} 里、不是启动时</b>：
 * {@code SensorManager.getDefaultSensor(TYPE_PRESSURE)} 返回 {@code null} 就
 * 当作本车没有大气压计，整条气压支路直接不启用，不报错、不降级猜测。
 *
 * <p><b>不申请任何新权限</b>：定位沿用清单里既有的 {@code ACCESS_FINE_LOCATION} 与
 * {@code ACCESS_COARSE_LOCATION}；传感器读取不需要权限。
 *
 * <p><b>为什么这里会有「过时 API」编译注记</b>：{@code requestLocationUpdates(String, long,
 * float, LocationListener)} 与 {@code LocationListener} 的三个 provider 回调在 API 29/30 起
 * 被标 {@code @Deprecated}（新代码该走 {@code LocationRequest} / {@code Executor} 重载）。
 * 但本工程下限是 API 19，那个重载根本不存在，只能走这一条；接口回调在 API 19 上还是
 * 抽象方法，不实现会 {@code AbstractMethodError}。所以这不是遗留债，是版本下限决定的唯一写法。
 * 换 API 21+ 重载的收益为零（同一批数据），代价是这个类在老车机上直接崩。
 *
 * <p>采集只在 {@code start()}~{@code stop()} 之间发生；{@code stop()} 之后
 * {@link #current()} 仍返回最后一次读数（界面还能显示「最后一次已知海拔」），
 * 但不再更新。回调来自系统线程，字段用 {@code volatile} 保证可见性。
 */
public final class AltitudePlatform implements AltitudeSource {

    /** 定位更新的最小间隔，毫秒。车机不需要高频：海拔变化以「分钟」为单位。 */
    private static final long MIN_INTERVAL_MS = 2000L;

    /** 定位更新的最小位移，米。0 表示不按位移过滤，只按时间。 */
    private static final float MIN_DISTANCE_M = 0f;

    /**
     * 一条 GPS 海拔读数的保鲜期，毫秒。
     *
     * <p>超过这个时长的读数仍然显示，但会被标记为「不再更新」——隧道里出来
     * 半天还举着一个旧海拔当作当前值，是另一种谎报。30 秒足够覆盖城市高架下的
     * 短暂遮蔽。
     */
    public static final long STALE_AFTER_MS = 30000L;

    private final Context context;

    private final AltitudeSmoother gpsSmoother = new AltitudeSmoother();

    private LocationManager locationManager;

    private SensorManager sensorManager;

    private Sensor pressureSensor;

    private boolean started;

    private volatile AltitudeReading gpsReading = AltitudeReading.UNAVAILABLE;

    private volatile AltitudeReading barometerReading = AltitudeReading.UNAVAILABLE;

    /** 由 GPS 反解出的当天海平面气压；{@code NaN} = 还没校准过。 */
    private volatile double seaLevelHpa = Double.NaN;

    /** 最近一次气压读数，hPa；{@code NaN} = 没读到过。 */
    private volatile double lastPressureHpa = Double.NaN;

    private final LocationListener locationListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            onGpsLocation(location);
        }

        // 下面三个回调在 API 29 起变成接口的 default 方法、并标了 @Deprecated，
        // 但本工程下限是 API 19——那时候它们是**抽象方法**，不实现就编译不过、
        // 老 Dalvik 上还会 AbstractMethodError。所以必须写，且刻意什么都不做：
        // 有没有海拔由 Location.hasAltitude() 逐帧判断，与 provider 状态无关。
        // 压制告警的理由与上面同一件事：不是遗留债，是版本下限决定的唯一写法。
        @SuppressWarnings("deprecation")
        @Override
        public void onStatusChanged(String provider, int status, Bundle extras) {
            // 状态变化不影响读数
        }

        @Override
        public void onProviderEnabled(String provider) {
            // 提供者重新可用时不用做什么，下一帧回调自然会来
        }

        @Override
        public void onProviderDisabled(String provider) {
            // 提供者被关掉：保留最后一条读数，不把它改成 0
        }
    };

    private final SensorEventListener pressureListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            onPressureChanged(event);
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) {
            // 精度变化不改变换算公式，忽略
        }
    };

    /**
     * @param context 任意 Context；内部只调 {@code getSystemService}，不持有 Activity 引用做别的事
     */
    public AltitudePlatform(Context context) {
        this.context = context;
    }

    // ---------------- AltitudeSource ----------------

    @Override
    public AltitudeReading current() {
        return prefer(gpsReading, barometerReading);
    }

    @Override
    public void start() {
        if (started || context == null) {
            return;
        }
        started = true;
        startLocation();
        startPressure();
    }

    @Override
    public void stop() {
        if (!started) {
            return;
        }
        started = false;
        stopLocation();
        stopPressure();
    }

    /** 本次会话里有没有探测到大气压计（{@link #start()} 之后才有意义）。 */
    public boolean hasBarometer() {
        return pressureSensor != null;
    }

    /** 当前的 GPS 原始读数（滤波前的那条不进这里，这里已是滤波后）。 */
    public AltitudeReading gpsReading() {
        return gpsReading;
    }

    /** 当前的气压计校准读数；没校准过时是 {@link AltitudeReading#UNAVAILABLE}。 */
    public AltitudeReading barometerReading() {
        return barometerReading;
    }

    // ---------------- 注册 / 反注册 ----------------

    private void startLocation() {
        locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) {
            return;
        }
        try {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                    MIN_INTERVAL_MS, MIN_DISTANCE_M, locationListener);
        } catch (SecurityException e) {
            // 没授定位权限：海拔这一项就永远无数据，不去申请权限（派单禁止新增权限）
            locationManager = null;
        } catch (IllegalArgumentException e) {
            // 个别车机的 provider 列表异常：按「没有 GPS」处理，不崩
            locationManager = null;
        }
    }

    private void stopLocation() {
        if (locationManager == null) {
            return;
        }
        // removeUpdates 的权限注解只覆盖 API 22 及以下（SDK annotations: apis="..22"），
        // 23 起系统不再要求；22 及以下按注册时同一权限（精或粗任一）就地确认后调用。
        // 无权限时放弃引用即可——监听随权限失效，后果与 catch 分支一致。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                || ContextCompat.checkSelfPermission(context,
                        Manifest.permission.ACCESS_FINE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(context,
                        Manifest.permission.ACCESS_COARSE_LOCATION)
                        == PackageManager.PERMISSION_GRANTED) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (SecurityException ignored) {
                // 权限被中途撤销时 removeUpdates 也会抛；此时已经没有回调在跑，忽略即可
            }
        }
        locationManager = null;
    }

    private void startPressure() {
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager == null) {
            return;
        }
        pressureSensor = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE);
        if (pressureSensor == null) {
            // 本车没有大气压计：整条气压支路不启用，纯 GPS
            sensorManager = null;
            return;
        }
        sensorManager.registerListener(pressureListener, pressureSensor,
                SensorManager.SENSOR_DELAY_NORMAL);
    }

    private void stopPressure() {
        if (sensorManager != null && pressureSensor != null) {
            try {
                sensorManager.unregisterListener(pressureListener);
            } catch (RuntimeException ignored) {
                // 个别车机在传感器被热拔后反注册会抛，此时监听已经没了
            }
        }
        sensorManager = null;
        pressureSensor = null;
    }

    // ---------------- 回调落地 ----------------

    private void onGpsLocation(Location location) {
        if (location == null || !location.hasAltitude()) {
            return;
        }
        double raw = location.getAltitude();
        // GPS 海拔的抖动必须滤掉：显示值不许自己跳 30 米
        double smoothed = gpsSmoother.push(raw);
        if (Double.isNaN(smoothed)) {
            return;
        }
        gpsReading = AltitudeReading.fromGps(smoothed, location.getTime());
        recalibrateSeaLevel();
    }

    private void onPressureChanged(SensorEvent event) {
        if (event.values == null || event.values.length == 0) {
            return;
        }
        double hpa = event.values[0];
        if (!BarometricAltitude.isPlausible(hpa)) {
            // 量程不对：这不是大气压（多半是胎压 / 冷媒那类传感器被误报成 TYPE_PRESSURE）
            return;
        }
        lastPressureHpa = hpa;
        recalibrateSeaLevel();
        AltitudeReading reading = fromPressure(hpa, seaLevelHpa, event.timestamp / 1000000L);
        if (reading.hasAltitude()) {
            barometerReading = reading;
        }
    }

    /** 气压计只能报「相对变化」，必须先有一个绝对参考才能换算成海拔。 */
    private void recalibrateSeaLevel() {
        double hpa = lastPressureHpa;
        AltitudeReading gps = gpsReading;
        if (!gps.hasAltitude()) {
            return;
        }
        double calibrated = calibrate(hpa, gps.meter(), seaLevelHpa);
        if (!Double.isNaN(calibrated)) {
            seaLevelHpa = calibrated;
        }
    }

    // ---------------- 纯逻辑（可 JVM 单测，不碰上面任何字段） ----------------

    /**
     * 把一条 GPS 读数与一条气压计读数合成界面要的那一条。
     *
     * <p>规则：<b>GPS 优先</b>——它是绝对高度，气压计只是相对变化。
     * 只有在 GPS 暂无读数、而气压计已经被校准过（有绝对参考）时才用气压计顶上。
     * 两条都没有就是 {@link AltitudeReading#UNAVAILABLE}，<b>不是 0 米</b>。
     *
     * @param gps        GPS 读数，可为 {@code null}
     * @param barometer  气压计读数，可为 {@code null}
     * @return 界面该显示的那一条
     */
    public static AltitudeReading prefer(AltitudeReading gps, AltitudeReading barometer) {
        if (gps != null && gps.hasAltitude()) {
            return gps;
        }
        if (barometer != null && barometer.hasAltitude()) {
            return barometer;
        }
        return AltitudeReading.UNAVAILABLE;
    }

    /**
     * 由一次气压读数换算海拔。
     *
     * @param hpa           气压，hPa
     * @param seaLevelHpa   当天海平面气压；{@code NaN} 表示还没校准过
     * @param timestampMillis 时间戳
     * @return 读数；未校准或气压不可信时返回 {@link AltitudeReading#UNAVAILABLE}
     */
    public static AltitudeReading fromPressure(double hpa, double seaLevelHpa,
                                               long timestampMillis) {
        if (Double.isNaN(seaLevelHpa)) {
            // 没有绝对参考的气压只能给出「相对变化」，报不出海拔。宁可不显示。
            return AltitudeReading.UNAVAILABLE;
        }
        double meters = BarometricAltitude.altitudeMeters(hpa, seaLevelHpa);
        if (Double.isNaN(meters)) {
            return AltitudeReading.UNAVAILABLE;
        }
        return AltitudeReading.fromBarometer(meters, timestampMillis);
    }

    /**
     * 用「气压读数 + 已知绝对海拔」反解当天的海平面气压。
     *
     * @param hpa            当时的气压，hPa
     * @param knownMeters    当时已知的绝对海拔（通常来自 GPS），米
     * @param previousSeaLevel 上一次的校准值，可为 {@code NaN}
     * @return 新校准值；样本不可信时<b>原样返回上一次的值</b>（不推翻已知的好校准）
     */
    public static double calibrate(double hpa, double knownMeters, double previousSeaLevel) {
        double candidate = BarometricAltitude.seaLevelPressureFor(hpa, knownMeters);
        if (Double.isNaN(candidate)) {
            return previousSeaLevel;
        }
        return candidate;
    }

    /**
     * 一条读数是否还在保鲜期内。
     *
     * @param reading 读数
     * @param nowMillis 当前时间
     * @return 有海拔且距今不超过 {@link #STALE_AFTER_MS}
     */
    public static boolean isFresh(AltitudeReading reading, long nowMillis) {
        if (reading == null || !reading.hasAltitude()) {
            return false;
        }
        long age = nowMillis - reading.timestampMillis();
        return age >= 0 && age <= STALE_AFTER_MS;
    }
}
