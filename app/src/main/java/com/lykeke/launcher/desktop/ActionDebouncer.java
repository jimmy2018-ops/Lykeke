package com.lykeke.launcher.desktop;

import java.util.HashMap;
import java.util.Map;

/**
 * 开放服务 action 防抖（纯 Java，零 Android 依赖，可直接 JVM 单测）。
 *
 * <p>按 action 独立计时：同一 action 在窗口内重复到达只放行第一次，不同 action 互不影响。
 * 时间由调用方传入而不是内部读系统时钟——测试要能精确落在 499 / 500 这类边界上，
 * 运行时由 {@link OpenServiceReceiver} 传 {@code SystemClock.uptimeMillis()}
 * （单调递增，不受 NTP 校时回拨影响）。
 *
 * <p>被拒的请求不刷新计时：否则连续刷广播会让窗口一直后移，合法调用反被饿死。
 *
 * <p>持有方必须是 static 字段：Framework 对每条广播通常新建 Receiver 实例，
 * 写成实例字段等于没防抖（见 docs/自建开放服务架构.md §3.2）。
 */
final class ActionDebouncer {

    private final long windowMs;
    private final Map<String, Long> lastAllowed = new HashMap<>();

    ActionDebouncer(long windowMs) {
        this.windowMs = windowMs;
    }

    /**
     * 该 action 在 {@code nowMs} 这一毫秒是否允许处理；允许则同时记账。
     *
     * @param action 已由调用方过滤过的 action 名；null 一律不放行，也不记账
     * @param nowMs  单调时钟毫秒值
     * @return 窗口外（含正好落在窗口边界）返回 true
     */
    synchronized boolean allow(String action, long nowMs) {
        if (action == null) {
            return false;
        }
        Long last = lastAllowed.get(action);
        if (last != null && nowMs >= last && nowMs - last < windowMs) {
            return false;
        }
        // 时间回拨（nowMs < last）视为允许并重新起算，避免时钟倒退后永久卡死
        lastAllowed.put(action, nowMs);
        return true;
    }
}
