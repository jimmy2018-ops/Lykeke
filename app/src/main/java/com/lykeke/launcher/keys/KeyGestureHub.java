package com.lykeke.launcher.keys;

import android.content.Context;
import android.os.SystemClock;

import com.lykeke.launcher.domain.SettingsStores;

/**
 * 分档这件事的进程级装配处（业务领域层）。
 *
 * <p><b>为什么要有它</b>：{@link KeyGestureDispatcher} 刻意不碰 {@code Context}、不碰
 * {@code Handler}，这样它的每条时序边界都能在 JVM 上跑；但生产环境总得有人把
 * 「触发方式从哪读」「到点谁来叫我」接上去。那个「谁」就是本类，而且<b>全工程只有这一处</b>
 * ——三个通道（桌面前台 / 媒体键广播 / 无障碍键过滤）都从 {@link #dispatcher()} 拿同一个实例。
 * 各拿各的会直接毁掉分档：同一个键被两条通道各数一遍，双击就成了四次单击。
 *
 * <p><b>定案派发只连一个动作出口</b>：{@link #install(Context, KeyGestureDispatcher.Listener)}
 * 的 listener 由调用方给（生产是 {@code CustomKeyManager#executeAction(int)}）。
 * 本类不 import {@code CustomKeyManager}，避免与它互相引用成环。
 *
 * <p><b>进程级静态</b>：与 {@code GlobalKeyRouter} 的去重记账同一性质——「这个键此刻在等什么」
 * 全进程只有一个真值。字段只有三个对象，不持有 Activity / View / Context。
 * 触发方式每次都现读落盘值（{@link KeyTriggerSettings.Store}），因此用户改完立刻生效，
 * 不需要重启，也不需要在这里缓存一份可能与盘上不一致的副本。
 */
public final class KeyGestureHub {

    private static volatile KeyGestureDispatcher dispatcher;

    private static volatile KeyGestureTimer timer;

    private KeyGestureHub() {
    }

    /**
     * 全进程唯一的调度处。
     *
     * @return 永不为 null；首次调用时创建一个未接线的空实例（所有键按单击处理）
     */
    public static KeyGestureDispatcher dispatcher() {
        KeyGestureDispatcher current = dispatcher;
        if (current == null) {
            synchronized (KeyGestureHub.class) {
                if (dispatcher == null) {
                    dispatcher = new KeyGestureDispatcher();
                }
                current = dispatcher;
            }
        }
        return current;
    }

    /**
     * 生产接线：读落盘的触发方式、把窗口定时器挂到主线程、定案交给动作出口。
     *
     * <p>可重复调用（幂等）：第二次调用只换 listener，不重建调度处——
     * 重建会把用户正按着的那半个手势丢掉。
     *
     * @param context  任意 Context；null 时只接 listener，触发方式按默认单击
     * @param listener 定案派发口；null 时只记账不派发
     */
    public static void install(Context context, KeyGestureDispatcher.Listener listener) {
        KeyGestureDispatcher target = dispatcher();
        KeyTriggerSettings.Store store = KeyTriggerSettings.real(
                context == null ? null : SettingsStores.get(context));
        target.bind(modeSourceOf(store), listener, timerOf(target));
    }

    /** 服务/进程收尾时撤掉挂着的手势，避免半个手势跨场景留在内存里。 */
    public static void shutdown() {
        KeyGestureDispatcher target = dispatcher;
        if (target != null) {
            target.reset();
        }
        KeyGestureTimer timers = timer;
        if (timers != null) {
            timers.cancelAll();
        }
    }

    /**
     * 丢掉某个键挂着的半个手势（改了它的映射或触发方式时调）。
     *
     * <p>不丢的话会出现「用户改成双击，而刚好有一次按下正卡在单击窗口里，
     * 那次按下的指纹被带到新配置上」。只丢一个键，不动其它键的状态。
     *
     * @param keyCode 键码
     */
    public static void forget(int keyCode) {
        KeyGestureDispatcher target = dispatcher;
        if (target != null) {
            target.forget(keyCode);
        }
        KeyGestureTimer timers = timer;
        if (timers != null) {
            timers.cancel(keyCode);
        }
    }

    /** 丢掉全部挂起的手势（改了「单击立即响应」这类全局开关时调）。 */
    public static void forgetAll() {
        KeyGestureDispatcher target = dispatcher;
        if (target != null) {
            target.reset();
        }
        KeyGestureTimer timers = timer;
        if (timers != null) {
            timers.cancelAll();
        }
    }

    /** 触发方式读取口：把存储契约收成 {@code ModeSource}，不把 {@code Store} 类型漏给调度处。 */
    private static KeyGestureDispatcher.ModeSource modeSourceOf(final KeyTriggerSettings.Store store) {
        return new KeyGestureDispatcher.ModeSource() {
            @Override
            public int modeOf(int keyCode) {
                return store.modeOf(keyCode);
            }

            @Override
            public boolean immediateSingle() {
                return store.immediateSingle();
            }
        };
    }

    /** 定时器：进程级一个，绑系统单调时钟；Handler 由定时器自己惰性取主线程。 */
    private static KeyGestureTimer timerOf(KeyGestureDispatcher target) {
        KeyGestureTimer current = timer;
        if (current != null) {
            return current;
        }
        synchronized (KeyGestureHub.class) {
            if (timer == null) {
                timer = new KeyGestureTimer(target, new KeyGestureTimer.Clock() {
                    @Override
                    public long nowMs() {
                        return SystemClock.uptimeMillis();
                    }
                });
            }
            return timer;
        }
    }

    /** 当前单调时刻，三条通道统一从这里取，别各自 {@code SystemClock}。 */
    public static long nowMs() {
        return SystemClock.uptimeMillis();
    }
}
