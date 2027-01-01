package com.lykeke.launcher.desktop;

import android.os.Handler;

import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.cluster.ClusterLyricOverlay;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.music.BluetoothMusicSource;
import com.lykeke.launcher.music.MusicSessionTracker;

/**
 *
 * {@code LauncherActivity} 顶穿了单文件 500 行门槛。而 {@code onDestroy} 那一段
 * 是<b>纯清单</b>——按顺序把十几个订阅 / 线程 / 单例引用逐个摘掉，没有分支、
 * 没有业务判断。把它搬出去，桌面本身只留一句调用。
 *
 * <p><b>顺序不能乱</b>：先摘本类自己挂的回调（导航 / 信号），再停进程级单例
 * （音乐会话、蓝牙音乐、副屏歌词），最后停线程与定时器。反过来的话，
 * 已经在停的线程可能回调到一个正在摘订阅的监听器上。
 *
 * <p>分层：只调各层的「释放」入口，不读业务数据、不落盘。
 */
final class LauncherTeardown {

    /** 钉住宿主 Context：停进程级单例要它（音乐会话 / 蓝牙广播都要注销在真实 Context 上）。 */
    static final class Parts {
        final android.content.Context context;
        final AmapBridge amapBridge;
        final LauncherSignalAdapters signals;
        final LauncherTheme theme;
        final DayNightHost dayNightHost;
        final LauncherDeferredStart deferredStart;
        final CustomKeyManager keyManager;
        final DesktopTilesHost tilesHost;
        final Handler mainHandler;

        Parts(android.content.Context context, AmapBridge amapBridge,
              LauncherSignalAdapters signals, LauncherTheme theme,
              DayNightHost dayNightHost, LauncherDeferredStart deferredStart,
              CustomKeyManager keyManager, DesktopTilesHost tilesHost, Handler mainHandler) {
            this.context = context;
            this.amapBridge = amapBridge;
            this.signals = signals;
            this.theme = theme;
            this.dayNightHost = dayNightHost;
            this.deferredStart = deferredStart;
            this.keyManager = keyManager;
            this.tilesHost = tilesHost;
            this.mainHandler = mainHandler;
        }
    }

    private LauncherTeardown() {
    }

    /**
     * 按固定顺序摘掉订阅 / 线程 / 单例引用。
     *
     * <p>每一段都自己兜 null：桌面可能在 {@code setupEvents} 中途被销毁
     * （系统回收、崩溃前的最后一次回调），那时后面几个字段根本没赋值。
     *
     * @param parts   桌面持有的可释放引用；null 时什么都不做
     * @param tireStop 胎压释放动作（{@code TireHost.get(this).stopAll()}），null 时跳过
     */
    static void release(Parts parts, Runnable tireStop) {
        if (parts == null) {
            return;
        }
        releaseSignals(parts);
        releaseProcessSingletons(parts.context);
        releaseThreads(parts);
        releaseTire(tireStop);
        releaseCallbacks(parts);
    }

    /** 1) 先摘本类自己挂的订阅：高德广播 + 播放态。 */
    private static void releaseSignals(Parts parts) {
        if (parts.signals != null && parts.amapBridge != null) {
            parts.signals.unsubscribe(parts.amapBridge);
        }
        if (parts.amapBridge != null) {
            parts.amapBridge.stopListening();
        }
    }

    /**
     * 2) 停进程级单例：音乐会话、蓝牙音乐源、副屏歌词。
     *
     * <p>这三件都是「跨 Activity 存活」的，桌面销毁时必须显式停——
     * 它们不随 Activity 一起死，留着就会在后台继续抓通知、占蓝牙、往副屏画字。
     */
    private static void releaseProcessSingletons(android.content.Context context) {
        MusicSessionTracker.stop(context);
        BluetoothMusicSource.stop(context);
        ClusterLyricOverlay.hide();
        com.lykeke.launcher.cluster.skin.ClusterSkinOverlay.hide();
    }

    /** 3) 停线程与定时器：首帧后启动的那批、日夜调度、主题，以及桌面主线程消息队列。 */
    private static void releaseThreads(Parts parts) {
        if (parts.dayNightHost != null) {
            parts.dayNightHost.stop();
        }
        if (parts.theme != null) {
            parts.theme.release();
        }
        if (parts.deferredStart != null) {
            parts.deferredStart.shutdown();
        }
        if (parts.mainHandler != null) {
            parts.mainHandler.removeCallbacksAndMessages(null);
        }
    }

    /** 4) 胎压：摘订阅 + 断开 OBD（视图不能留在单例模型上）。 */
    private static void releaseTire(Runnable tireStop) {
        if (tireStop != null) {
            tireStop.run();
        }
    }

    /**
     * 5) 最后摘桌面自己的引用：小部件监听、投屏开关注入。
     *
     * <p>放在最后是因为它们会被上面几步的回调反向查到——先摘的话，
     * 停线程期间触发的一次回调就会看到一个半拆的桌面。
     */
    private static void releaseCallbacks(Parts parts) {
        if (parts.tilesHost != null) {
            parts.tilesHost.release();
        }
        if (parts.keyManager != null) {
            KeyActionHost.detach(parts.keyManager);
        }
    }
}
