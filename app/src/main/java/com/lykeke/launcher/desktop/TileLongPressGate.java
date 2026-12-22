package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewConfiguration;

/**
 *
 * <hr>
 * 位移一越过系统 slop 就进入拖动。对触摸屏用户这才是问题：想点一下选中某张卡，
 * 手指稍微歪一点，卡片就跟着跑了。本轮把「拖动」的入口收窄成<b>长按</b>：
 * 按住不动满一个长按时长才算「抓起这张卡」，此时卡片放大并浮起来，
 * 用户于是知道「我现在拿着它」，而不是「我刚才点中了它」。
 *
 * <p><b>时长取系统值而不是写死 500ms</b>：{@link ViewConfiguration#getLongPressTimeout()}
 * 跟随厂商 ROM。车机触摸屏普遍比手机滞涩，用户按住 500ms 时手指可能仍在轻微抖动；
 * 各厂商给自己的设备调过长按时长，跟着它走比我们拍一个数字更稳。
 * 取不到时（JVM 单测的空壳 android.jar 返回 0）退到 {@link #FALLBACK_TIMEOUT_MS}。
 *
 * <p><b>为什么单独一个类而不是留在 {@link DesignerTouchRoute} 里</b>：时间是纯算术，
 * 抽出来就能在 JVM 单测里把「刚好到点 / 差 1ms / 松手后不再算 / 重新按下重新计时」逐条钉住；
 * 留在宿主里只能靠真机掐表。
 *
 * <p>本类不碰 View、不碰控制器、不读存储——只有三个时间字段和两个判定。
 */
final class TileLongPressGate {

    /** 取不到系统值时的兜底：500ms，与 AOSP 默认长按时长一致。 */
    static final long FALLBACK_TIMEOUT_MS = 500L;

    /** 「没按住」哨兵。用 -1 而不是 0：开机 0ms 也是一个合法的事件时间。 */
    private static final long NOT_PRESSED = -1L;

    /** 按下那一刻的事件时间；{@link #NOT_PRESSED} 表示当前没有按着。 */
    private long pressedAt = NOT_PRESSED;

    /**
     * 记下一次按下。
     *
     * @param eventTime 按下事件的时间戳（{@link android.view.MotionEvent#getEventTime()}）
     */
    void press(long eventTime) {
        pressedAt = eventTime;
    }

    /** 松手 / 取消 / 长按已经触发：本轮不再计时。 */
    void release() {
        pressedAt = NOT_PRESSED;
    }

    /** 当前是否还按着（没松手、也还没触发过长按）。 */
    boolean isPressed() {
        return pressedAt != NOT_PRESSED;
    }

    /**
     * 到点了吗。
     *
     * <p><b>为什么时间由调用方传进来</b>：单测要能在不睡觉的前提下把边界逐条跑完
     * （499ms 不算、500ms 算）。宿主传 {@code SystemClock.uptimeMillis()}，
     * 与 {@code MotionEvent} 的时间戳同一基准，不会因墙钟跳变而误判。
     *
     * @param now           当前时间（与 {@link #press(long)} 同一基准）
     * @param timeoutMillis 长按时长；非正数按 {@link #FALLBACK_TIMEOUT_MS} 处理
     * @return true 表示已经按满一个长按时长
     */
    boolean isDue(long now, long timeoutMillis) {
        if (pressedAt == NOT_PRESSED) {
            return false;
        }
        return now - pressedAt >= timeoutOf(timeoutMillis);
    }

    /**
     * 平台的长按时长。
     *
     * @param view 取 Context 的视图；为 null 时用兜底值
     * @return 毫秒，恒为正
     */
    static long timeoutOf(View view) {
        if (view == null || view.getContext() == null) {
            return FALLBACK_TIMEOUT_MS;
        }
        return timeoutOf(ViewConfiguration.get(view.getContext()).getLongPressTimeout());
    }

    /** 把平台读出来的值收敛成合法时长（0 / 负数是「没配」，不是「立刻」）。 */
    private static long timeoutOf(long raw) {
        return raw > 0L ? raw : FALLBACK_TIMEOUT_MS;
    }
}
