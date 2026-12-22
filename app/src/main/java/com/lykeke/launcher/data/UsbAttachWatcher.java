package com.lykeke.launcher.data;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.lykeke.launcher.domain.UsbStickSession;
import com.lykeke.launcher.log.AppLog;

import java.util.concurrent.Executor;

/**
 * U 盘插入监听（data 层平台适配）：接广播 → <b>后台</b>探卷 → 回主线程跑判定。
 *
 * <p><b>这一层只解决「不许阻塞主线程」</b>：{@code onReceive} 在主线程跑，而
 * {@link UsbMountProbe#resolve} 要问 {@code StorageManager} 并做 {@code File} 探测
 * （部分固件上要几十到几百毫秒）。所以收到广播后只把 {@code Uri} 记下来，探卷扔进
 * 调用方给的 IO 执行器，探完再 {@code post} 回主线程交给
 * {@link UsbStickSession#onAttached}。
 *
 * <p><b>为什么只认 MOUNTED / EJECT / REMOVED / BAD_REMOVAL 四条</b>：
 * 「挂上了」才谈得上用途，「拔了 / 弹出了 / 非正常拔出」才谈得上优雅停。
 * {@code UNMOUNTED} 与 {@code SHARED}（开了 U 盘模式）是「正要拔」的中间态，
 * 此刻发停止信号会让正在播的歌白停一次，所以不接。
 *
 * <p><b>为什么不像 {@code StorageEvents} 那样带 {@code file} scheme</b>：
 * 本类<b>只</b>关心卷挂载事件，而这些 action 的 data 恒为 {@code file://}——
 * 带上 scheme 反而更准；API 24 以下带上也无害。
 *
 * <p><b>为什么动态注册</b>：与 {@code StorageEvents} 同一理由——
 * Android 7.0 起存储广播不再投递给 manifest 静态声明的接收器。
 */
public final class UsbAttachWatcher {

    private static final String TAG = "UsbAttach";

    /** Android 7.0：存储广播只走 file scheme，且不再投递给静态声明的接收器。 */
    private static final int API_FILE_SCHEME = 24;

    /** 插入 / 拔出回调（主线程）。 */
    public interface Listener {
        /**
         * 一块盘挂上了（已经在后台探好卷）。
         *
         * @param stick 这块盘；读不了时 {@code readable == false}
         */
        void onAttached(UsbStickSession.Stick stick);

        /**
         * 一块盘拔了。
         *
         * @param volumeKey 卷标识；探不到时为空串（调用方按「全部停」处理）
         */
        void onDetached(String volumeKey);
    }

    private UsbAttachWatcher() {
    }

    /**
     * 造过滤器（纯函数，供单测直调）。
     *
     * @param sdkInt 系统版本号
     * @return 含四条 action 的过滤器
     */
    public static IntentFilter buildFilter(int sdkInt) {
        IntentFilter filter = new IntentFilter();
        for (String action : actions()) {
            filter.addAction(action);
        }
        for (String scheme : dataSchemes(sdkInt)) {
            filter.addDataScheme(scheme);
        }
        return filter;
    }

    /**
     * 订阅哪四条 action（纯函数，单测直接断言——{@code IntentFilter.hasAction} 在 JVM 桩里不可靠）。
     *
     * @return 四条 action 的数组，顺序不影响语义
     */
    static String[] actions() {
        return new String[]{
                Intent.ACTION_MEDIA_MOUNTED,
                Intent.ACTION_MEDIA_EJECT,
                Intent.ACTION_MEDIA_REMOVED,
                Intent.ACTION_MEDIA_BAD_REMOVAL,
        };
    }

    /**
     * 该版本号下必须登记的 data scheme。
     *
     * <p><b>为什么这条单独成一个纯函数</b>：7.0 起存储广播的 data 恒为 {@code file://}，
     * 过滤器不写 {@code file} 就一条都收不到，而且<b>没有任何报错</b>，表现为「插了 U 盘
     * 什么都不问」。这个判定必须能在 JVM 上被断言，不能只靠插一次真盘去试。
     *
     * @param sdkInt 系统版本号
     * @return 需要的 scheme；API 24 以下为空数组（低版本广播没有 data，带 scheme 反而更窄）
     */
    static String[] dataSchemes(int sdkInt) {
        if (sdkInt < API_FILE_SCHEME) {
            return new String[0];
        }
        return new String[]{"file"};
    }

    /**
     * 开始监听；重复调用前先 {@link #stop(Context, Handle)}。
     *
     * @param context 任意 Context（内部只留应用上下文）
     * @param sdkInt  系统版本号
     * @param worker  探卷用的后台执行器；null 时退化成在广播线程上同步探（不推荐，仅兜底）
     * @param listener 主线程回调；null 时什么都不做
     * @return 句柄；注册失败返回 null（按「不监听」降级，桌面照常）
     */
    public static Handle start(Context context, int sdkInt, Executor worker,
                               final Listener listener) {
        final Context app = appContext(context);
        if (app == null || listener == null) {
            return null;
        }
        final Handler main = new Handler(Looper.getMainLooper());
        android.content.BroadcastReceiver receiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (intent == null) {
                    return;
                }
                String action = intent.getAction();
                final Uri data = intent.getData();
                if (Intent.ACTION_MEDIA_MOUNTED.equals(action)) {
                    probeLater(app, worker, main, data, listener);
                    return;
                }
                // 拔出这一类：不需要探卷，直接把 data 的路径当键交出去（与插入时同口径）
                final String key = UsbMountProbe.rootOf(data);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onDetached(key == null ? "" : key);
                    }
                });
            }
        };
        try {
            app.registerReceiver(receiver, buildFilter(sdkInt));
        } catch (RuntimeException e) {
            AppLog.w(TAG, "U 盘监听注册失败，按不监听降级", e);
            return null;
        }
        return new Handle(app, receiver);
    }

    /**
     * 停止监听；句柄为 null 或已注销时无副作用。
     *
     * @param context 任意 Context
     * @param handle  {@link #start} 的返回值
     */
    public static void stop(Context context, Handle handle) {
        if (handle == null) {
            return;
        }
        try {
            handle.context.unregisterReceiver(handle.receiver);
        } catch (RuntimeException ignored) {
            // 已注销 / 进程正在退：静默
        }
    }

    /** 后台探卷，完成后回主线程回调。 */
    private static void probeLater(final Context app, Executor worker, final Handler main,
                                   final Uri data, final Listener listener) {
        final int sdkInt = android.os.Build.VERSION.SDK_INT;
        Runnable task = new Runnable() {
            @Override
            public void run() {
                final UsbStickSession.Stick stick =
                        UsbMountProbe.resolve(app, sdkInt, data);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onAttached(stick);
                    }
                });
            }
        };
        if (worker == null) {
            // 没有执行器只能就地跑：这条兜底路径会占广播线程，但至少功能还在
            task.run();
            return;
        }
        try {
            worker.execute(task);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "探卷任务投递失败，就地执行", e);
            task.run();
        }
    }

    /** 已注册的句柄。 */
    public static final class Handle {
        private final Context context;
        private final android.content.BroadcastReceiver receiver;

        Handle(Context context, android.content.BroadcastReceiver receiver) {
            this.context = context;
            this.receiver = receiver;
        }
    }

    private static Context appContext(Context context) {
        if (context == null) {
            return null;
        }
        try {
            Context app = context.getApplicationContext();
            return app != null ? app : context;
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
