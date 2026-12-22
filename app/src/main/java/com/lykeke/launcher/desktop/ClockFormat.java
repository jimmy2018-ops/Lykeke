package com.lykeke.launcher.desktop;

import java.text.SimpleDateFormat;
import java.util.TimeZone;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：用户实报「日期时间不能同步车机时间」。真因不是「没读系统时间」——
 * 三处时钟都在用 {@code System.currentTimeMillis()}，读的就是系统时间。真因是
 * <b>{@link SimpleDateFormat} 把时区缓存进了自己的 {@code Calendar}</b>：格式器在构造那一刻
 * 就把 {@code TimeZone.getDefault()} 抄了一份，之后用户在系统设置里改时区（或者车机联网对时
 * 顺带改了时区），所有<b>已经建好</b>的格式器仍然按旧时区算。
 *
 * <p>实测证据（API 19 模拟器，1280×768@320dpi）：把时区从 {@code GMT} 改成
 * {@code Asia/Shanghai}（+8）后，{@code adb shell date} 立刻变成 {@code 22:26 CST}，
 * 而桌面大字时钟<b>仍显示 {@code 14:26}</b>，两者差整整 8 小时。这不是「刷新慢」，
 * 是「永远差 8 小时」——刷新多少次都不会变回来。
 *
 * <p>所以每次格式化之前把当前时区重新灌进去，格式器就成了「跟着系统走」的。
 * 刷新节拍另有一件事：改时间后最多等一分钟（见 {@code SystemTimeWatcher}）。
 *
 * <p><b>为什么单独一个类</b>：三处时钟（{@code WallpaperClock} / {@code DockClockSlot} /
 * {@code WeatherCardView}）各写一遍 {@code setTimeZone} 就是三份真相，漏一处就有一块表是错的。
 * 对齐整分钟的算式原先在 {@code WallpaperClock} 与 {@code DockClockSlot} 各有一份拷贝，
 * 本轮一并收到这里，只留一处。
 *
 * <p>零 Android import（只碰 {@link SimpleDateFormat} 与 {@link TimeZone}），因此
 * 这两条口径都能在 JVM 单测里逐条钉死。
 */
final class ClockFormat {

    /** 一分钟毫秒数：所有时钟 tick 都对齐到整分钟，不空转。 */
    static final long MINUTE_MS = 60_000L;

    /**
     *
     * <p>屏保漂移要「现在是今天的第几分钟」，那一步需要把一天的长度取出来做取模。
     * 与 {@link #MINUTE_MS} 放在同一处，是为了「时间的换算常量只有一份」——
     * 别处再写一个 {@code 86_400_000L} 就会出现两份可能对不上的日长。
     */
    static final long DAY_MS = 86_400_000L;

    private ClockFormat() {
    }

    /**
     * 把设备当前时区灌进格式器，再返回它自己（便于链式调用）。
     *
     * <p>每次格式化前都要调：格式器构造时会把默认时区抄一份进内部 {@code Calendar}，
     * 之后 {@code TimeZone.setDefault(...)} 对它无效。
     *
     * @param format 复用中的格式器；null 时原样返回（调用点已在判空）
     * @return 同一个格式器
     */
    static SimpleDateFormat syncZone(SimpleDateFormat format) {
        if (format != null) {
            format.setTimeZone(deviceZone());
        }
        return format;
    }

    /**
     * 设备当前时区：<b>每次都重新解析，不信任缓存</b>。
     *
     * <p><b>为什么不能只用 {@link TimeZone#getDefault()}</b>：Dalvik / ART 把默认时区
     * 缓存在一个静态字段里，进程启动后就固定了。用户在系统设置里改时区，
     * 框架只把新值写进系统属性并广播 {@code ACTION_TIMEZONE_CHANGED}，
     * <b>不会</b>回头清掉已在跑的进程里那份缓存。实测（API 19 模拟器）：
     * 把时区从 {@code Asia/Shanghai} 改成 {@code Europe/London} 之后，
     * {@code adb shell date} 立刻显示 {@code 15:41 GMT}，而桌面大字时钟仍写着 {@code 23:41}
     * ——差 8 小时，且刷新多少次都不会变。这是用户报「时间不能同步车机时间」的第三个真因。
     *
     * <p>所以这里按优先级取三档：
     * <ol>
     *   <li><b>系统属性 {@code persist.sys.timezone}</b>——改时区时框架写的就是它，永远是最新的；</li>
     *   <li>读不到就清 libcore 缓存（{@code TimeZone.setDefault(null)}）再 {@code getDefault()}；</li>
     *   <li>还拿不到就维持原样，绝不编一个时区出来。</li>
     * </ol>
     *
     * <p><b>为什么第 1 档要单独一个类</b>：{@code android.os.SystemProperties} 是 @hide API，
     * 直接 import 编译不过；而且它 import {@code android.util.Log}，不能在 JVM 单测里跑。
     * 那一句放在 {@link DeviceTimeZone}，本类只收它返回的字符串，因此仍是纯逻辑、可单测。
     *
     * @return 解析出的时区，永不为 null
     */
    static TimeZone deviceZone() {
        return zoneOf(DeviceTimeZone.raw(), TimeZone.getDefault());
    }

    /**
     * 由「属性里的时区 id」+「默认时区」算出要用的 {@link TimeZone}（纯函数，可 JVM 单测）。
     *
     * <p>两支：
     * <ul>
     *   <li>读到合法 id（如 {@code Europe/London}）→ 用它。这是改时区后唯一可靠的最新值。</li>
     *   <li>读不到（JVM 单测 / 固件裁掉属性服务）→ 用调用方传进来的 {@code fallback}
     *       （生产路径就是 {@code TimeZone.getDefault()}）。</li>
     * </ul>
     *
     * <p><b>为什么不在这一层调 {@code TimeZone.setDefault(null)} 清缓存</b>：该调用在
     * Android 上确实能让 libcore 重读系统时区，但在 JVM 单测里它会把默认时区重置成
     * <b>宿主机</b>的真实时区，破坏了「测试自己设定的时区」——单测因此测不出东西
     * （实测：设 GMT 后变成 Asia/Shanghai 的 14:00）。清缓存那件事移到
     * {@link DeviceTimeZone#raw()} 那一侧：读属性失败时先清一次再回读。
     *
     * @param propertyId 属性原文，可为 null / 空串 / 非法值
     * @param fallback   读不到时用的时区，可为 null（此时退 GMT）
     * @return 解析出的时区，永不为 null
     */
    static TimeZone zoneOf(String propertyId, TimeZone fallback) {
        if (propertyId != null && !propertyId.trim().isEmpty()) {
            return TimeZone.getTimeZone(propertyId.trim());
        }
        if (fallback != null) {
            return fallback;
        }
        return TimeZone.getTimeZone("GMT");
    }


    /**
     * 时区同步后的格式化，{@code null} 格式器返回空串。
     *
     * @param format 复用中的格式器，可为 null
     * @param nowMs  要格式化的时刻（{@code System.currentTimeMillis()} 口径）
     * @return 格式化结果；格式器缺席时返回空串（调用方据此留空，不写假时间）
     */
    static String format(SimpleDateFormat format, long nowMs) {
        return format == null ? "" : syncZone(format).format(new java.util.Date(nowMs));
    }

    /**
     * 到下一个整分钟还剩多少毫秒。
     *
     * <p>判断与计算都用设备本地时钟（{@code System.currentTimeMillis()}），因此系统时间
     * 被改早 / 改晚都不影响「下一次对齐到 :00 秒」这件事；改动的时区偏移由
     * {@link #syncZone} 在格式化那一步吸收。
     *
     * @param nowMs 当前时刻；调用方一般传 {@code System.currentTimeMillis()}
     * @return 1~{@link #MINUTE_MS} 之间的毫秒数（不会返回 0，否则会空转一帧）
     */
    static long delayToNextMinute(long nowMs) {
        long remainder = nowMs % MINUTE_MS;
        return remainder == 0L ? MINUTE_MS : MINUTE_MS - remainder;
    }

    /** 便利重载：按此刻算到下一整分钟的等待。 */
    static long delayToNextMinute() {
        return delayToNextMinute(System.currentTimeMillis());
    }
}
