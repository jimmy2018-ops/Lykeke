package com.lykeke.launcher.keys;

import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

/**
 * 手势窗口的定时器（业务领域层，唯一碰 {@code Handler} 的一处）。
 *
 * <p><b>为什么单独一个类</b>：{@link KeyGestureDispatcher} 要能在 JVM 单测里跑，
 * 所以它只认 {@code Scheduler} 接口；把 {@code Handler} 塞进去就等于把整条分档链
 * 绑死在主线程上，边界一条都测不了。本类只做「延迟回调 + 按 keyCode 取消」两件事，
 * 判定一个字节都不写。
 *
 * <p><b>为什么按 keyCode 取消</b>：一个键的窗口到点后可能又排了一次
 * （双击窗口 → 长按窗口），不先撤旧的就可能出现两个到点回调依次触发，
 * 第二个把已经定案的手势再判一遍。每个键只允许挂一个回调，
 * 与 {@code DockOverlayController} 的自动收回定时器同一范式。
 *
 * <p><b>没有 Looper 时不崩</b>：JVM 单测里 {@code Looper.getMainLooper()} 为 null
 * （{@code returnDefaultValues = true}），此时本类静默退化——判定不再自动到点，
 * 只能由下一次按键推动，功能降级但不抛异常。这条与 {@code DockOverlayController}
 * 对 {@code scheduler == null} 的处置同一口径。
 */
final class KeyGestureTimer implements KeyGestureDispatcher.Scheduler {

    /** 时刻来源：生产用 {@code SystemClock.uptimeMillis}，单测可注入。 */
    interface Clock {
        long nowMs();
    }

    private final KeyGestureDispatcher dispatcher;
    private final Clock clock;
    private final Map<Integer, Runnable> pending = new HashMap<Integer, Runnable>();

    /** 主线程 Handler；首次需要排表时才建（没 Looper 时一直为 null）。 */
    private Handler handler;

    /**
     * @param dispatcher 到点要推进的调度处
     * @param clock      时刻来源；null 时用系统单调时钟
     */
    KeyGestureTimer(KeyGestureDispatcher dispatcher, Clock clock) {
        this.dispatcher = dispatcher;
        this.clock = clock != null ? clock : new Clock() {
            @Override
            public long nowMs() {
                return android.os.SystemClock.uptimeMillis();
            }
        };
    }

    @Override
    public void schedule(int keyCode, long delayMs) {
        cancel(keyCode);
        Handler target = handler();
        if (target == null) {
            return;                          // 无 Looper（单测）：退化为下一次按键推动判定
        }
        final int code = keyCode;
        Runnable task = new Runnable() {
            @Override
            public void run() {
                pending.remove(Integer.valueOf(code));
                dispatcher.tick(code, clock.nowMs());
            }
        };
        pending.put(Integer.valueOf(keyCode), task);
        target.postDelayed(task, delayMs);
    }

    @Override
    public void cancel(int keyCode) {
        Handler target = handler;
        if (target == null) {
            pending.remove(Integer.valueOf(keyCode));
            return;
        }
        Runnable task = pending.remove(Integer.valueOf(keyCode));
        if (task != null) {
            target.removeCallbacks(task);
        }
    }

    /** 撤掉全部挂着的回调（进程收尾 / 测试复位）。 */
    void cancelAll() {
        Handler target = handler;
        if (target == null) {
            pending.clear();
            return;
        }
        for (Runnable task : pending.values()) {
            target.removeCallbacks(task);
        }
        pending.clear();
    }

    /** 惰性取主线程 Handler：没有 Looper（JVM 单测）时返回 null，调用方据此退化。 */
    private Handler handler() {
        if (handler != null) {
            return handler;
        }
        Looper looper;
        try {
            looper = Looper.getMainLooper();
        } catch (RuntimeException unavailable) {
            return null;
        }
        if (looper == null) {
            return null;
        }
        handler = new Handler(looper);
        return handler;
    }
}
