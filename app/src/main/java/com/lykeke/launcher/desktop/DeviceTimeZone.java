package com.lykeke.launcher.desktop;

import android.util.Log;

/**
 *
 * <hr>
 * <p><b>为什么需要单独一个类</b>：{@link java.util.TimeZone#getDefault()} 在 Android 上
 * 把时区缓存在一个静态字段里，<b>进程启动后就固定了</b>。用户在系统设置里改时区时，
 * 框架只把新值写进系统属性 {@code persist.sys.timezone} 并广播
 * {@code ACTION_TIMEZONE_CHANGED}，<b>不会</b>回头清掉已在跑的进程里那份缓存。
 *
 * <p>实测（API 19 模拟器）：把时区从 {@code Asia/Shanghai} 改成 {@code Europe/London} 之后，
 * {@code adb shell date} 立刻显示 {@code 15:41 GMT}，而桌面大字时钟仍写着 {@code 23:41}
 * ——差 8 小时，且无论刷新多少次都不会变。这就是用户报「时间不能同步车机时间」的第三个真因。
 *
 * <p><b>为什么不直接 import {@code android.os.SystemProperties}</b>：它是 @hide API，
 * 不在公开 SDK 里，直接引用编译不过。这里用反射调，失败时返回 null 由
 * {@link ClockFormat} 兜底到「清缓存后重读 {@code getDefault()}」那条路。
 *
 * <p><b>为什么单独成类</b>：它 import 了 {@code android.util.Log}，不能被 JVM 单测跑；
 * 而 {@link ClockFormat} 是纯逻辑、整套时钟口径都靠它单测。把「碰 Android 的那一句」
 * 隔离在这里，纯逻辑那侧就能继续在 JVM 里逐条钉死。
 */
final class DeviceTimeZone {

    /** 系统属性名：改时区时框架写的就是这一条。 */
    static final String PROPERTY = "persist.sys.timezone";

    private static final String TAG = "DeviceTimeZone";

    private DeviceTimeZone() {
    }

    /**
     * 读 {@code persist.sys.timezone} 的原始值。
     *
     * <p>每次调用都真的去问一次属性服务，不吃进程内缓存——这正是它与
     * {@code TimeZone.getDefault()} 的区别。
     *
     * <p><b>读不到时不清缓存</b>：{@code TimeZone.setDefault(null)} 在 Android 上确实能让
     * libcore 重读系统时区，但它在 JVM 单测里会把默认时区重置成宿主机真实时区，
     * 破坏单测自己设定的时区（实测：设成 GMT 后读出来是宿主机东八区的 14:00）。
     * 而正常路径上属性总是读得到（改时区时框架写的就是它），所以清缓存并不需要；
     * 读不到就如实降级到平台默认时区，并在日志里记一笔。
     *
     * @return 时区 id（如 {@code Asia/Shanghai}）；读不到 / 空串 / 反射失败时返回 null
     */
    static String raw() {
        try {
            Class<?> props = Class.forName("android.os.SystemProperties");
            Object value = props.getMethod("get", String.class).invoke(null, PROPERTY);
            if (!(value instanceof String)) {
                Log.w(TAG, "SystemProperties.get 返回了非字符串，按读不到处理");
                return null;
            }
            String id = ((String) value).trim();
            if (id.isEmpty()) {
                return null;
            }
            return id;
        } catch (Throwable error) {
            // 类不存在 / 反射被拒 / 方法签名变了：如实记一笔，由上层降级到平台默认时区
            Log.w(TAG, "读系统时区属性失败，改用平台默认时区", error);
            return null;
        }
    }
}
