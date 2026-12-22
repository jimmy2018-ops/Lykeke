package com.lykeke.launcher.daynight;

import com.lykeke.launcher.storage.StorageRepository;

import java.util.HashMap;
import java.util.Map;

/**
 * 日夜设置持久化（domain 层）。
 *
 * <p>只做三件事：读写自定义切换时间、读写调度模式、读最近一次生效模式。
 * 所有写入都走 {@link StorageRepository}（内部 {@code commit()} 同步写闪存），
 * 车机熄火瞬间断电也不会丢配置。
 *
 * <p>没有注入存储源时（单测 / 演示态）退化为纯内存，行为与落盘一致但不持久，
 * 保证任何路径都不会因为拿不到 SharedPreferences 而抛异常。
 *
 * <p>分层：本类不碰闹钟、不碰 View、不判系统版本，可单独单测。
 * 时间合法性校验只放在这里一处，控制器与设置界面都调 {@link #isValidTime}，
 * 不允许各自再写一份。
 */
public final class DayNightSettings {

    /** 落盘 key：日间起始小时。 */
    public static final String KEY_DAY_HOUR = "daynight_day_hour";

    /** 落盘 key：日间起始分钟。 */
    public static final String KEY_DAY_MINUTE = "daynight_day_minute";

    /** 落盘 key：夜间起始小时。 */
    public static final String KEY_NIGHT_HOUR = "daynight_night_hour";

    /** 落盘 key：夜间起始分钟。 */
    public static final String KEY_NIGHT_MINUTE = "daynight_night_minute";

    /** 落盘 key：调度模式（{@link IDayNightController#SCHEDULE_TIMED} 等）。 */
    public static final String KEY_SCHEDULE_MODE = "daynight_schedule_mode";

    /** 落盘 key：最近一次生效的日夜模式（0 日 / 1 夜）。 */
    public static final String KEY_LAST_MODE = "daynight_last_mode";

    /**
     * 落盘 key：上面那一档是**什么时候**定下来的（墙钟毫秒，{@code 0} 表示没有记录）。
     *
     * {@code DayNightController#commitMode}，于是「当前档」有两个决定方——
     * 车机广播（随时来）与整点调度（到点来）。只存档位的话，开机时无从分辨
     * 这一档是十分钟前刚定的、还是昨晚定的：前者必须沿用，后者早该按时间翻过去。
     * 存下决定时刻，控制器才能用一条判据回答「这中间跨过切换点没有」，
     * 两个决定方也就不会互相覆盖（口径见
     */
    public static final String KEY_MODE_DECIDED_AT = "daynight_mode_decided_at";

    /** 默认调度模式：定时（大多数车机没有光感，定时是唯一可靠的自动档）。 */
    public static final int DEFAULT_SCHEDULE_MODE = IDayNightController.SCHEDULE_TIMED;

    /** 存储源；为 null 时全部读写走 {@link #memory}。 */
    private final StorageRepository storage;

    /** 无存储源时的内存副本，保证读写不抛异常。 */
    private final Map<String, Integer> memory = new HashMap<String, Integer>();

    /**
     * 同一个内存副本的 64 位那一张（时间戳）。
     *
     * <p>不与 {@link #memory} 合并成 {@code Map<String, Object>}：那张表被上面一串
     * {@code int} 读写当成 int 表在用，混进 {@code Long} 只会在拆箱处埋一个 ClassCastException。
     * 两张表各按各的类型存，读不出来的键一律给默认值——存储层不该成为崩溃点。
     */
    private final Map<String, Long> memoryLong = new HashMap<String, Long>();

    /**
     * @param storage 存储源；为 null 时退化为纯内存（不落盘，用于单测与演示态）
     */
    public DayNightSettings(StorageRepository storage) {
        this.storage = storage;
    }

    // ---------------- 切换时间 ----------------

    /** 日间起始小时，默认 6。 */
    public int dayHour() {
        return clampHour(read(KEY_DAY_HOUR, 6), 6);
    }

    /** 日间起始分钟，默认 0。 */
    public int dayMinute() {
        return clampMinute(read(KEY_DAY_MINUTE, 0), 0);
    }

    /** 夜间起始小时，默认 18。 */
    public int nightHour() {
        return clampHour(read(KEY_NIGHT_HOUR, 18), 18);
    }

    /** 夜间起始分钟，默认 0。 */
    public int nightMinute() {
        return clampMinute(read(KEY_NIGHT_MINUTE, 0), 0);
    }

    /**
     * 落盘切换时间。
     *
     * @return true 表示全部写入成功；非法时间返回 false 且一个字段都不写
     */
    public boolean saveSwitchTime(int dayHour, int dayMin, int nightHour, int nightMin) {
        if (!isValidTime(dayHour, dayMin, nightHour, nightMin)) {
            return false;
        }
        boolean ok = write(KEY_DAY_HOUR, dayHour);
        ok &= write(KEY_DAY_MINUTE, dayMin);
        ok &= write(KEY_NIGHT_HOUR, nightHour);
        ok &= write(KEY_NIGHT_MINUTE, nightMin);
        return ok;
    }

    // ---------------- 调度模式 ----------------

    /** 当前调度模式；落盘值非法时回落 {@link #DEFAULT_SCHEDULE_MODE}。 */
    public int scheduleMode() {
        return normalizeScheduleMode(read(KEY_SCHEDULE_MODE, DEFAULT_SCHEDULE_MODE));
    }

    /**
     * 落盘调度模式。
     *
     * @return true 表示写入成功；非法模式返回 false 且不落盘
     */
    public boolean saveScheduleMode(int mode) {
        if (!isValidScheduleMode(mode)) {
            return false;
        }
        return write(KEY_SCHEDULE_MODE, mode);
    }

    // ---------------- 最近一次模式 ----------------

    /**
     * 最近一次生效的日夜模式。
     *
     * @return {@code 0} 日 / {@code 1} 夜 / {@code -1} 从未判定过
     */
    public int lastMode() {
        int stored = read(KEY_LAST_MODE, -1);
        return isDayOrNight(stored) ? stored : -1;
    }

    /** 落盘最近一次生效模式；非 0/1 的入参直接拒绝。 */
    public boolean saveLastMode(int mode) {
        if (!isDayOrNight(mode)) {
            return false;
        }
        return write(KEY_LAST_MODE, mode);
    }

    /**
     * 落盘「这一档是什么时候定下来的」。
     *
     * <p>形参用 {@code long}：墙钟毫秒在 2038 年才溢出 32 位，但这里不赌车机的时钟对不对，
     * 也不赌用户手动改过时间——一个整数键省不下什么，换成 64 位就不会有第二个坑。
     *
     * <p>包内可见：写入口只有 {@code DayNightController#commitMode} 一处，
     * 不对外开写口子（开了就会有第二个人来写档位）。
     *
     * @return true 表示写盘成功
     */
    boolean saveModeDecidedAt(long atMillis) {
        return atMillis > 0 && writeLong(KEY_MODE_DECIDED_AT, atMillis);
    }

    /**
     * 最近一次决定当前档的墙钟毫秒。
     *
     * <p><b>为什么这一侧是公开的</b>：它是**只读的事实查询**——「系统上一次定档是什么时候」。
     * 取值要跨包使用（日夜间隔的验收与排障都要看它），而写入口仍然只有包内那一处。
     * 只读开出去、写收回来的这种不对称，正是「状态只有一个写入口」的落地形态。
     *
     * @return 毫秒；{@code 0} 表示没记录（老版本的包升级上来就是这种情况）
     */
    public long modeDecidedAt() {
        if (!isDayOrNight(read(KEY_LAST_MODE, -1))) {
            return 0;
        }
        return readLong(KEY_MODE_DECIDED_AT, 0);
    }

    // ---------------- 校验（唯一口径） ----------------

    /**
     * 切换时间是否合法。
     *
     * <p>规则：时 0~23、分 0~59、两个起点不能相同（相同会让「日间窗口」长度为零，
     * 到点后永远停在夜间，属配置错误）。
     */
    public static boolean isValidTime(int dayHour, int dayMin, int nightHour, int nightMin) {
        if (!isValidHour(dayHour) || !isValidMinute(dayMin)) {
            return false;
        }
        if (!isValidHour(nightHour) || !isValidMinute(nightMin)) {
            return false;
        }
        return dayHour * 60 + dayMin != nightHour * 60 + nightMin;
    }

    /** 调度模式是否合法。 */
    public static boolean isValidScheduleMode(int mode) {
        return mode == IDayNightController.SCHEDULE_MANUAL
                || mode == IDayNightController.SCHEDULE_TIMED
                || mode == IDayNightController.SCHEDULE_SENSOR;
    }

    /** 非法调度模式回落默认档。 */
    public static int normalizeScheduleMode(int mode) {
        return isValidScheduleMode(mode) ? mode : DEFAULT_SCHEDULE_MODE;
    }

    /** 模式是否为 0/1。 */
    public static boolean isDayOrNight(int mode) {
        return mode == 0 || mode == 1;
    }

    // ---------------- 读写（唯一碰存储的地方） ----------------

    private int read(String key, int defValue) {
        if (storage == null) {
            Integer value = memory.get(key);
            return value != null ? value : defValue;
        }
        return storage.getInt(key, defValue);
    }

    private boolean write(String key, int value) {
        if (storage == null) {
            memory.put(key, value);
            return true;
        }
        return storage.putInt(key, value);
    }

    private long readLong(String key, long defValue) {
        if (storage == null) {
            Long value = memoryLong.get(key);
            return value != null ? value : defValue;
        }
        return storage.getLong(key, defValue);
    }

    private boolean writeLong(String key, long value) {
        if (storage == null) {
            memoryLong.put(key, value);
            return true;
        }
        return storage.putLong(key, value);
    }

    private static boolean isValidHour(int hour) {
        return hour >= 0 && hour <= 23;
    }

    private static boolean isValidMinute(int minute) {
        return minute >= 0 && minute <= 59;
    }

    private static int clampHour(int value, int defValue) {
        return isValidHour(value) ? value : defValue;
    }

    private static int clampMinute(int value, int defValue) {
        return isValidMinute(value) ? value : defValue;
    }
}
