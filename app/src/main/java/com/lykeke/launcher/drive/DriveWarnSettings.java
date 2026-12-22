package com.lykeke.launcher.drive;

import android.content.Context;

import com.lykeke.launcher.storage.StorageRepository;

/**
 * 驾驶告警阈值设置（domain 层，P7 驾驶模式页下半区）。
 *
 * <p>三条提醒：超速阈值、行车未关门提醒、电量低阈值。全部只落本地
 * （{@link StorageRepository} 的 put* 内部即 commit()），满足老车机熄火断电不丢配置。
 *
 * <p>本类不读任何车辆信号：车机上一律拿不到车速/车门/电量时，
 * 判定函数直接返回 false，不做任何猜测。
 */
public class DriveWarnSettings {

    /** 落盘 key：超速阈值 km/h，0 表示关闭该提醒。 */
    public static final String KEY_SPEED_LIMIT = "warn_speed_limit_kmh";

    /** 落盘 key：行车未关门提醒开关。 */
    public static final String KEY_DOOR_ENABLED = "warn_door_enabled";

    /** 落盘 key：电量低阈值 %。 */
    public static final String KEY_BATTERY_LIMIT = "warn_battery_limit_percent";

    /** 速度阈值可选区间上界（与 page_drive_mode.xml 的 SeekBar max 一致）。 */
    public static final int SPEED_MAX = 200;

    /** 电量阈值可选区间上界（与 page_drive_mode.xml 的 SeekBar max 一致）。 */
    public static final int BATTERY_MAX = 50;

    /** 默认超速阈值 km/h（本工程自定默认值）。 */
    public static final int SPEED_DEFAULT = 100;

    /** 默认电量低阈值 %。 */
    public static final int BATTERY_DEFAULT = 20;

    private static volatile DriveWarnSettings instance;

    private final StorageRepository storage;

    private volatile int speedLimit;
    private volatile boolean doorEnabled;
    private volatile int batteryLimit;

    public DriveWarnSettings(StorageRepository storage) {
        this.storage = storage;
        this.speedLimit = clampSpeed(read(KEY_SPEED_LIMIT, SPEED_DEFAULT));
        this.doorEnabled = read(KEY_DOOR_ENABLED, false);
        this.batteryLimit = clampBattery(read(KEY_BATTERY_LIMIT, BATTERY_DEFAULT));
    }

    /** 进程内单例，从 Context 自取 storage，UI 不直接碰存储层。 */
    public static DriveWarnSettings getInstance(Context context) {
        if (instance == null) {
            synchronized (DriveWarnSettings.class) {
                if (instance == null) {
                    StorageRepository storage = context != null
                            ? StorageRepository.getInstance(context) : null;
                    instance = new DriveWarnSettings(storage);
                }
            }
        }
        return instance;
    }

    // ---------------- 读写 ----------------

    /** 超速阈值 km/h；0 表示未开启超速提醒。 */
    public int getSpeedLimit() {
        return speedLimit;
    }

    /** 设置超速阈值，越界钳制到 0 ~ {@link #SPEED_MAX}，立即落盘。 */
    public void setSpeedLimit(int kmh) {
        int next = clampSpeed(kmh);
        if (next == speedLimit) {
            return;
        }
        speedLimit = next;
        write(KEY_SPEED_LIMIT, next);
    }

    /** 行车未关门提醒是否开启。 */
    public boolean isDoorEnabled() {
        return doorEnabled;
    }

    /** 开关行车未关门提醒，立即落盘。 */
    public void setDoorEnabled(boolean enabled) {
        if (enabled == doorEnabled) {
            return;
        }
        doorEnabled = enabled;
        write(KEY_DOOR_ENABLED, enabled);
    }

    /** 电量低阈值 %。 */
    public int getBatteryLimit() {
        return batteryLimit;
    }

    /** 设置电量低阈值，越界钳制到 0 ~ {@link #BATTERY_MAX}，立即落盘。 */
    public void setBatteryLimit(int percent) {
        int next = clampBattery(percent);
        if (next == batteryLimit) {
            return;
        }
        batteryLimit = next;
        write(KEY_BATTERY_LIMIT, next);
    }

    // ---------------- 纯判定（可单测） ----------------

    /** 通用钳制：负数归 0，超上界归上界。 */
    public static int clamp(int value, int max) {
        if (value < 0) {
            return 0;
        }
        return value > max ? max : value;
    }

    /** 速度阈值钳制：负数归 0，超上界归上界。 */
    public static int clampSpeed(int kmh) {
        return clamp(kmh, SPEED_MAX);
    }

    /** 电量阈值钳制：负数归 0，超上界归上界。 */
    public static int clampBattery(int percent) {
        return clamp(percent, BATTERY_MAX);
    }

    // ---------------- 内部 ----------------

    private int read(String key, int defValue) {
        return storage == null ? defValue : storage.getInt(key, defValue);
    }

    private boolean read(String key, boolean defValue) {
        return storage == null ? defValue : storage.getBoolean(key, defValue);
    }

    private void write(String key, int value) {
        if (storage != null) {
            storage.putInt(key, value);
        }
    }

    private void write(String key, boolean value) {
        if (storage != null) {
            storage.putBoolean(key, value);
        }
    }
}
