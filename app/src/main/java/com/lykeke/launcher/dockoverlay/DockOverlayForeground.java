package com.lykeke.launcher.dockoverlay;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 「本应用此刻有没有 Activity 在前台」的唯一判定（UI 表现层，进程级）。
 *
 * <p><b>为什么这条判定不能去问系统</b>：要知道「谁在前台」在 Android 上有三条路——
 * 无障碍服务（要用户单独授权）、系统的应用使用统计接口（要授权、且 API 21+）、
 * 截屏取包名（要额外权限）。本项目是<b>桌面本身</b>，只需要知道<b>自己</b>在不在前台，
 * 用 {@link Application.ActivityLifecycleCallbacks} 数一下起来几个 Activity 就够了：
 * 零权限、零跨进程查询、API 14 起就有。
 *
 * <p><b>只数 started，不数 resumed</b>：车机上「桌面被呼叫 / 设置页盖住」时 resumed 会变，
 * started 不会。判定口径与 {@code ForegroundTracker}（同一个 Application 上的日志收尾器）
 * 完全一致，两处不会各说各话。
 *
 * <p><b>配置变更不误判</b>：Activity 因转屏重建时会先 stop 再 start。本工程三个 Activity
 * 都是 {@code configChanges="orientation|screenSize|keyboardHidden"} 且锁横屏，
 * 重建路径实际走不到；即便走到，也只是一次极短的「看起来退到了后台」，
 * 窗口重挂一次即可恢复，不会留下错误状态。
 *
 * <p><b>为什么是进程级静态</b>：{@code Application} 只有一个，Activity 的回调也只有一份。
 * 这是平台标准写法（与 {@code music/PlayingListener} 的静态回调表同一性质），
 * 不持有任何 View，也不会钉住 Activity——回调里只改一个整数。
 */
public final class DockOverlayForeground implements Application.ActivityLifecycleCallbacks {

    /** 前台节拍接收方（悬浮 Dock 服务）。回调在调用线程同步派发。 */
    public interface Listener {

        /**
         * 「本应用是否在前台」变了。
         *
         * @param selfForeground true 表示自家某个 Activity 起来了
         */
        void onSelfForegroundChanged(boolean selfForeground);
    }

    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<Listener>();

    /** 已经装过回调，避免重复注册（重复注册会让计数翻倍）。 */
    private static boolean installed;

    /** 当前起来的自家 Activity 个数。 */
    private static int started;

    private DockOverlayForeground() {
    }

    /**
     * 进程启动时装一次回调；重复调用是空操作。
     *
     * @param context 任意 Context；null 时忽略（不崩，只是判定永远为「不在前台」）
     */
    public static void install(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        if (!(app instanceof Application)) {
            return;
        }
        synchronized (DockOverlayForeground.class) {
            if (installed) {
                return;
            }
            ((Application) app).registerActivityLifecycleCallbacks(new DockOverlayForeground());
            installed = true;
        }
    }

    /** 本应用此刻是否有 Activity 在前台。 */
    public static boolean isSelfForeground() {
        return started > 0;
    }

    /**
     * 订阅前台节拍；注册即回调一次当前值，调用方不必自己先问一遍。
     *
     * @param listener 接收方；null 与重复注册都忽略
     */
    public static void addListener(Listener listener) {
        if (listener == null || LISTENERS.contains(listener)) {
            return;
        }
        LISTENERS.add(listener);
        safeNotify(listener, isSelfForeground());
    }

    /**
     * 退订；服务销毁时必须调，否则静态表会一直引用已销毁的服务。
     *
     * @param listener 接收方；null 忽略
     */
    public static void removeListener(Listener listener) {
        if (listener != null) {
            LISTENERS.remove(listener);
        }
    }

    // ---------------- ActivityLifecycleCallbacks ----------------

    @Override
    public void onActivityStarted(Activity activity) {
        boolean wasForeground = started > 0;
        started++;
        // 只在 0 → 1 这一次上报：页内跳转（1 → 2）不该让窗口重挂一遍
        if (!wasForeground) {
            notifyAll(true);
        }
    }

    @Override
    public void onActivityStopped(Activity activity) {
        if (started > 0) {
            started--;
        }
        // 只在 1 → 0 这一次上报：最后一个自家 Activity 停了才算退到后台
        if (started == 0) {
            notifyAll(false);
        }
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        // 无需处理：起停计数只在 onActivityStarted / onActivityStopped
    }

    @Override
    public void onActivityResumed(Activity activity) {
        // 无需处理：口径只认 started，见类注释
    }

    @Override
    public void onActivityPaused(Activity activity) {
        // 无需处理：同上
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        // 无需处理：不落盘任何界面状态
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
        // 无需处理：停止计数已在 onActivityStopped 结清
    }

    // ---------------- 内部 ----------------

    /** 派发当前值；单个接收方抛异常不影响其余接收方。 */
    private static void notifyAll(boolean selfForeground) {
        for (Listener listener : LISTENERS) {
            safeNotify(listener, selfForeground);
        }
    }

    private static void safeNotify(Listener listener, boolean selfForeground) {
        try {
            listener.onSelfForegroundChanged(selfForeground);
        } catch (RuntimeException ignored) {
            // 界面侧的事：窗口没挂上不该反过来把前台计数拖垮
        }
    }
}
