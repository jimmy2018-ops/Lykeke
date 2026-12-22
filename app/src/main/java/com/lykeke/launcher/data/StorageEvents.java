package com.lykeke.launcher.data;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;

import java.util.ArrayList;
import java.util.List;

/**
 * 存储卷插拔监听（data 层平台适配）。
 *
 * <p><b>为什么需要</b>：本地曲库以 {@code MediaStore} 为主源，媒体库没索引 U 盘时
 * 还要靠直扫兜底（见 {@code music/LocalMusicScanner}）。两条路都需要一个「U 盘变了」的
 * 信号：插上要补扫，拔掉要把已经扫进来的歌从列表里摘掉。
 *
 * <p><b>监听哪 8 条</b>：MEDIA_MOUNTED / REMOVED / EJECT / BAD_REMOVAL /
 * UNMOUNTED / SHARED / SCANNER_STARTED / SCANNER_FINISHED。这是同赛道工具
 * （HY 仪表方控助手的 manifest 声明）采用的同一组，也是系统把「卷挂上了 / 卷走了 /
 * 扫描器正在过一遍」说全的最小集合。
 *
 * <p><b>为什么必须写 {@code file} scheme</b>：Android 7.0 起
 * {@link Intent#ACTION_MEDIA_MOUNTED} 只以 {@code file://} 的形式发出，动态注册时
 * 过滤器如果没写 {@code addDataScheme("file")}，广播<b>一条都收不到</b>——这是本条路线
 * 最容易踩的坑，且没有任何报错，表现为「插了 U 盘列表不动」。
 *
 * <p><b>为什么只能动态注册</b>：7.0 起系统不再向 manifest 静态声明的存储广播投递，
 * 所以本类不往 {@code AndroidManifest.xml} 里加任何 {@code <receiver>}。
 *
 * <p><b>线程</b>：{@code onReceive} 在主线程，本类<b>不做任何 IO</b>，
 * 只把「要不要重扫」这一条结论转给监听者。
 */
public final class StorageEvents {

    /** 8 条存储广播，顺序与 HY 样本的 manifest 一致。 */
    static final String[] ACTIONS = {
            Intent.ACTION_MEDIA_MOUNTED,
            Intent.ACTION_MEDIA_REMOVED,
            Intent.ACTION_MEDIA_EJECT,
            Intent.ACTION_MEDIA_BAD_REMOVAL,
            Intent.ACTION_MEDIA_UNMOUNTED,
            Intent.ACTION_MEDIA_SHARED,
            Intent.ACTION_MEDIA_SCANNER_STARTED,
            Intent.ACTION_MEDIA_SCANNER_FINISHED,
    };

    /** Android 7.0：存储广播只走 file scheme，且不再投递给静态声明的接收器。 */
    public static final int API_FILE_SCHEME = 24;

    /** 插拔监听回调（主线程）。 */
    public interface Listener {
        /**
         * 存储卷变了，要不要重扫已由 {@link StorageEvents#shouldRescan} 判定好。
         *
         * @param rescan true 表示此刻曲库需要重新扫一遍
         */
        void onStorageChanged(boolean rescan);
    }

    private StorageEvents() {
    }

    /**
     * 造一个动态注册用的过滤器。
     *
     * <p>API 24 起必须带 {@code file} scheme；低版本加上也无害，系统照常投递。
     * scheme 由 {@link #dataSchemes(int)} 单独给出，这样「到底加了哪几个 scheme」
     * 能被纯 JVM 单测直接断言——写漏的后果是静默的，只靠真机验证太贵。
     *
     * @param sdkInt 系统版本号（由调用方从能力门取，本类不读 {@code Build}）
     * @return 含 8 条 action 的过滤器
     */
    public static IntentFilter buildFilter(int sdkInt) {
        IntentFilter filter = new IntentFilter();
        for (String action : ACTIONS) {
            filter.addAction(action);
        }
        for (String scheme : dataSchemes(sdkInt)) {
            filter.addDataScheme(scheme);
        }
        return filter;
    }

    /**
     * 该版本号下必须登记的 data scheme。
     *
     * <p><b>为什么这条单独成一个纯函数</b>：7.0 起 {@code MEDIA_MOUNTED} 只以
     * {@code file://} 发出，过滤器不写 {@code file} 就一条都收不到，而且<b>没有任何报错</b>。
     * 这个判定必须能在 JVM 上被断言，不能只靠插一次真 U 盘去试。
     *
     * @param sdkInt 系统版本号
     * @return 需要的 scheme；API 24 以下为空数组（低版本的广播没有 data，带 scheme 反而更窄）
     */
    public static String[] dataSchemes(int sdkInt) {
        if (sdkInt < API_FILE_SCHEME) {
            return new String[0];
        }
        return new String[]{"file"};
    }

    /**
     * 开始监听；重复调用无副作用。
     *
     * @param context  任意 Context（内部只留应用上下文）
     * @param sdkInt   系统版本号
     * @param callback 主线程回调；为 null 时什么都不做
     * @return 注册成功返回句柄（交给 {@link #stop}）；失败返回 null，按「不监听」降级
     */
    public static Handle start(Context context, int sdkInt, final Listener callback) {
        Context app = appContext(context);
        if (app == null || callback == null) {
            return null;
        }
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                if (intent == null) {
                    return;
                }
                callback.onStorageChanged(shouldRescan(intent.getAction()));
            }
        };
        try {
            app.registerReceiver(receiver, buildFilter(sdkInt));
        } catch (RuntimeException ignored) {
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

    /**
     * 这条广播之后要不要重扫曲库。
     *
     * <p>纯函数，8 条 action 逐条给结论，供单测直接断言：
     * <ul>
     *   <li><b>是</b>：{@code MOUNTED}（新卷可用）、{@code SCANNER_FINISHED}（媒体库扫完了，
     *       此时再查一次能拿到新索引）、{@code REMOVED} / {@code EJECT} /
     *       {@code BAD_REMOVAL}（卷没了，已扫到的歌必须从列表里摘掉）；</li>
     *   <li><b>否</b>：{@code UNMOUNTED} 与 {@code SHARED}（卷正走到一半：卸载中 / 开了 U 盘模式，
     *       此刻扫会把同一批歌先删掉再加回来，界面上闪一下），{@code SCANNER_STARTED}
     *       （扫描刚开始，索引还没写完）。</li>
     * </ul>
     * 未知 action 一律不重扫。
     *
     * @param action 广播 action
     * @return true 表示此刻值得重扫
     */
    public static boolean shouldRescan(String action) {
        if (action == null) {
            return false;
        }
        if (Intent.ACTION_MEDIA_MOUNTED.equals(action)
                || Intent.ACTION_MEDIA_SCANNER_FINISHED.equals(action)) {
            return true;
        }
        return Intent.ACTION_MEDIA_REMOVED.equals(action)
                || Intent.ACTION_MEDIA_EJECT.equals(action)
                || Intent.ACTION_MEDIA_BAD_REMOVAL.equals(action);
    }

    /** 8 条 action 的只读副本；诊断页与单测用。 */
    public static List<String> actions() {
        List<String> out = new ArrayList<String>(ACTIONS.length);
        for (String action : ACTIONS) {
            out.add(action);
        }
        return out;
    }

    /** 已注册的句柄：持有应用上下文与接收器，注销后由调用方丢弃。 */
    public static final class Handle {
        private final Context context;
        private final BroadcastReceiver receiver;

        Handle(Context context, BroadcastReceiver receiver) {
            this.context = context;
            this.receiver = receiver;
        }
    }

    /** 应用上下文；拿不到返回 null。 */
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
