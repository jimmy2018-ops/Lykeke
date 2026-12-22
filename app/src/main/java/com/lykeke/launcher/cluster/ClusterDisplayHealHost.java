package com.lykeke.launcher.cluster;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.log.AppLog;

/**
 * 副屏自愈的平台接线（platform 层）：把 {@link ClusterDisplayHealer} 的两种依赖
 * 换成真实实现——{@code DisplayManager} 能力判定与主线程 {@link Handler} 定时器，
 * 并挂 {@code DisplayManager.DisplayListener} 收插拔事件。
 *
 * <p><b>为什么要单拎一个类</b>：{@link ClusterDisplayHealer} 是纯逻辑（可 JVM 单测），
 * 一旦把 {@code Handler} / {@code DisplayManager} 写进去就再也测不了。
 * 平台侧这三件事（能力、定时、监听）收在这里，逻辑侧只认三个小接口。
 *
 * <p><b>线程</b>：全部在主线程。{@code DisplayListener} 的回调本来就在主线程，
 * 探测（{@code getDisplays()}）也是一次轻量系统服务查询——不涉及 IO，
 * 因此不需要切后台；老车机上多一个线程比多一次查询更贵。
 *
 * <p><b>零重试的情形</b>：取不到 {@code DisplayManager}（这台车没有多屏服务）时
 * {@link #start(Context, Listener)} 直接返回 false，一个任务都不排、一次探测都不做。
 */
public final class ClusterDisplayHealHost {

    private static final String TAG = "ClusterHealHost";

    /** 当前活着的自愈宿主；null 表示没在自愈。 */
    private static ClusterDisplayHealHost active;

    private final Handler handler;
    private final DisplayManager manager;
    private final ClusterDisplayHealer healer;

    /** 已挂上的插拔监听；撤销时要用同一份。 */
    private DisplayManager.DisplayListener listener;

    private ClusterDisplayHealHost(Handler handler, DisplayManager manager,
                                   ClusterDisplayHealer healer) {
        this.handler = handler;
        this.manager = manager;
        this.healer = healer;
    }

    /**
     * 开始自愈；重复调用只会有一个在跑。
     *
     * @param context  任意 Context
     * @param listener 探到副屏时要通知谁（通常是「把歌词层重新贴上去」）；可为 null
     * @return true 表示已在自愈；false 表示本机没有多屏服务，零动作
     */
    public static boolean start(Context context, ClusterDisplayHealer.Listener listener) {
        stop();
        final Context app = appContext(context);
        final DisplayManager manager = displayManager(app);
        if (manager == null) {
            return false;
        }
        final Handler handler = new Handler(Looper.getMainLooper());
        ClusterDisplayHealer healer = buildHealer(app, manager, handler, listener);
        ClusterDisplayHealHost host = new ClusterDisplayHealHost(handler, manager, healer);
        active = host;
        if (!healer.start()) {
            active = null;
            return false;
        }
        host.attachListener();
        return true;
    }

    /** 停止自愈并撤监听；可重复调用。 */
    public static void stop() {
        ClusterDisplayHealHost host = active;
        active = null;
        if (host == null) {
            return;
        }
        host.detachListener();
        host.healer.stop();
        host.handler.removeCallbacksAndMessages(null);
    }

    /** 当前是否在自愈（供宿主与单测核对）。 */
    public static boolean running() {
        ClusterDisplayHealHost host = active;
        return host != null && host.healer.running();
    }

    // ---------------- 装配 ----------------

    /** 组出纯逻辑那一半：能力判定直接问 {@code DisplayManager} 在不在，探测走既有 Finder。 */
    private static ClusterDisplayHealer buildHealer(final Context app, final DisplayManager manager,
                                                    final Handler handler,
                                                    ClusterDisplayHealer.Listener listener) {
        ClusterDisplayHealer healer = new ClusterDisplayHealer(
                new ClusterDisplayHealer.Available() {
                    @Override
                    public boolean isAvailable() {
                        return manager != null;
                    }
                },
                new ClusterDisplayHealer.Probe() {
                    @Override
                    public boolean probe() {
                        return ClusterDisplayFinder.findClusterDisplay(app) != null;
                    }
                },
                new MainThreadTimer(handler),
                new DisplayRetryBackoff());
        healer.setListener(listener);
        return healer;
    }

    /** 挂插拔监听：插上立刻重试，拔掉停止。 */
    private void attachListener() {
        listener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
                AppLog.w(TAG, "检测到副屏插入（id=" + displayId + "），立即重试");
                healer.onDisplayAdded();
            }

            @Override
            public void onDisplayRemoved(int displayId) {
                healer.onDisplayRemoved();
            }

            @Override
            public void onDisplayChanged(int displayId) {
                // 分辨率 / 状态变化不改变「屏在不在」，本类不需要动作：
                // 重排窗口由 ClusterLyricOverlay 自己的层序逻辑负责。
            }
        };
        try {
            manager.registerDisplayListener(listener, handler);
        } catch (RuntimeException e) {
            // 个别固件拒绝注册：退化成「只靠定时重试」，功能不消失
            AppLog.w(TAG, "副屏插拔监听注册失败，退化为定时重试", e);
            listener = null;
        }
    }

    /** 撤监听；已撤过或注册失败时是空操作。 */
    private void detachListener() {
        DisplayManager.DisplayListener current = listener;
        listener = null;
        if (current == null) {
            return;
        }
        try {
            manager.unregisterDisplayListener(current);
        } catch (RuntimeException ignored) {
            // 服务已死 / 已撤销：静默
        }
    }

    private static Context appContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    private static DisplayManager displayManager(Context context) {
        if (context == null) {
            return null;
        }
        try {
            Object service = context.getSystemService(Context.DISPLAY_SERVICE);
            return service instanceof DisplayManager ? (DisplayManager) service : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 主线程 Handler 定时器：排新的先撤旧的，保证同一时刻只有一个任务。 */
    private static final class MainThreadTimer implements ClusterDisplayHealer.Timer {

        private final Handler handler;
        private Runnable pending;

        MainThreadTimer(Handler handler) {
            this.handler = handler;
        }

        @Override
        public void schedule(long delayMs, Runnable task) {
            cancel();
            if (task == null) {
                return;
            }
            pending = new Runnable() {
                @Override
                public void run() {
                    pending = null;
                    task.run();
                }
            };
            handler.postDelayed(pending, delayMs < 0L ? 0L : delayMs);
        }

        @Override
        public void cancel() {
            Runnable current = pending;
            pending = null;
            if (current != null) {
                handler.removeCallbacks(current);
            }
        }
    }
}
