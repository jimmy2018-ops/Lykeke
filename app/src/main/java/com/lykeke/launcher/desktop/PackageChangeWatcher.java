package com.lykeke.launcher.desktop;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：Dock 上「没装的应用」改成整格隐藏之后，「装了应用要跳出来」
 * 这件事就不能再靠用户重启。{@link Intent#ACTION_PACKAGE_ADDED} /
 * {@link Intent#ACTION_PACKAGE_REMOVED} / {@link Intent#ACTION_PACKAGE_REPLACED}
 * 三条广播都不需要任何权限（{@code PACKAGE_REMOVED} 只有「要不要额外信息」才需要
 * {@code BROADCAST_PACKAGE_REMOVED}，本类不申请、也不依赖那个附加信息），API 1 起就有，
 * 因此在 API 19 车机上照常可用。
 *
 * <p><b>为什么不复用 {@code widget/AppWidgetPlatform#watchPackages}</b>：那一份是
 * 「小部件选择器」的私有监听，随选择器开合注册 / 注销（{@code startListening} /
 * {@code stopListening}），生命周期与 Dock 完全不同——Dock 要在桌面存活期间一直听着。
 * 借用它就得把两套生命周期缠在一起，一处改动会同时影响另一处。因此这里按
 * **同一套判据、同一套过滤条件**另起一个短小的监听，不是第二份业务逻辑：
 * 它只回答一个问题——「装的这个包，是不是我 Dock 上配着的那个」。
 *
 * <p><b>不做无过滤的全量刷新</b>：车机上系统自己也会装 / 升包（OTA 组件）。
 * 每个包都重画一遍 Dock 就是无谓的抖动，所以先按包名过滤（{@link #watched}），
 * 只有 Dock 配着的应用发生变化才回调。包名集合由宿主在装配时给一份，变化后再给一份。
 *
 * <p><b>回调在主线程</b>：广播本身就投递到主线程（动态注册、非 goAsync），
 * 但这里仍明确 {@code post} 一次，不依赖投递线程的实现细节——回调里动的是 View。
 */
final class PackageChangeWatcher {

    /** 关心的应用发生安装 / 卸装 / 替换时回调（主线程）。 */
    interface Listener {

        /** Dock 配着的某个应用刚被装上、卸掉或替换，需要重新现取安装状态。 */
        void onWatchedPackagesChanged();
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    /** 应用上下文：只留它，不钉住 Activity / View。 */
    private Context app;
    private BroadcastReceiver receiver;
    /** 需要关心的包名；只在其中某个变化时回调。 */
    private String[] watched = new String[0];
    /**
     * true 时对任意包的安装 / 卸载 / 替换都回调（应用容器用；与 Dock 过滤包名的用法互斥）。
     * 通过 {@link #startAllPackages} 启用，不影响既有 {@link #start} 语义。
     */
    private boolean watchAll;

    /**
     * 开始监听；重复调用安全（已注册时只更新关心名单）。
     *
     * <p>注册失败（极端 ROM 拒收该广播）按「不监听」降级并静默：
     * 桌面每次 {@code onResume} 仍会刷一遍安装状态，功能不丢，只是装完应用要等回到桌面。
     *
     * @param context  任意 Context（内部只留应用上下文）
     * @param packages 需要关心的包名；null 表示不关心任何包（等价于不回调）
     * @param listener 主线程回调；null 时什么都不做
     */
    void start(Context context, String[] packages, final Listener listener) {
        watchAll = false;   // 与 startAllPackages 模式互斥：显式覆写，防止先后调用混态
        update(packages);
        register(context, listener);
    }

    /**
     *
     * <p>容器展示的是<b>全量</b>已装应用清单，任何包变化都可能改变清单内容，
     * 不按包名过滤。注册与降级口径与 {@link #start} 完全一致，只是判据换成
     * {@code watchAll}。
     */
    void startAllPackages(Context context, final Listener listener) {
        update(null);
        watchAll = true;
        register(context, listener);
    }

    /** 注册广播（两种 start 共用）；已注册 / 缺参 / 注册失败均安全。 */
    private void register(Context context, final Listener listener) {
        if (receiver != null || context == null || listener == null) {
            return;
        }
        app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                if (!concerns(intent)) {
                    return;
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onWatchedPackagesChanged();
                    }
                });
            }
        };
        try {
            app.registerReceiver(receiver, filter());
        } catch (RuntimeException e) {
            // 按「不监听」降级：回到桌面时仍会刷一次（见类注释）
            receiver = null;
            app = null;
        }
    }

    /**
     * 更新关心名单（装 / 卸之后宿主重算一次）。
     *
     * @param packages 新的包名集合，可为 null
     */
    void update(String[] packages) {
        watched = packages == null ? new String[0] : packages.clone();
    }

    /** 停止监听并清掉还没跑的回调；可重复调用。宿主 {@code onDestroy} 必须调。 */
    void stop() {
        main.removeCallbacksAndMessages(null);
        if (receiver != null && app != null) {
            try {
                app.unregisterReceiver(receiver);
            } catch (RuntimeException ignored) {
                // 已注销 / 进程正在退：静默
            }
        }
        receiver = null;
        app = null;
        watched = new String[0];
        watchAll = false;
    }

    /** 三条动作都收，且必须带包名 scheme——不带 scheme 的过滤器收不到带 data 的广播。 */
    private static IntentFilter filter() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        filter.addDataScheme("package");
        return filter;
    }

    /**
     * 这条广播算不算「我们关心的应用变了」（<b>纯逻辑</b>，判据本体只有这一份）。
     *
     * <p>拆出来是为了可单测：判据写错的表现是「装完应用 Dock 不出现」，
     * 而界面上完全看不出是哪条规则没命中。本工程的 JVM 单测是
     * {@code returnDefaultValues} 档，{@code Uri} / {@code Intent} 全是空桩，
     * 所以判据必须能把 action 与包名当普通字符串收进来。
     *
     * @param action      广播动作，可为 null
     * @param packageName 广播里带的包名，可为 null
     * @param packages    关心名单，可为 null / 空（表示不关心任何包）
     * @return true 表示需要回调
     */
    static boolean concerns(String action, String packageName, String[] packages) {
        if (!isWatchedAction(action) || packageName == null
                || packages == null || packages.length == 0) {
            return false;
        }
        String pkg = packageName.trim();
        if (pkg.isEmpty()) {
            return false;
        }
        for (String one : packages) {
            if (pkg.equals(one)) {
                return true;
            }
        }
        return false;
    }

    /** 三条动作都收；别的动作（系统时间、无关广播）一律不刷 Dock。 */
    static boolean isWatchedAction(String action) {
        return Intent.ACTION_PACKAGE_ADDED.equals(action)
                || Intent.ACTION_PACKAGE_REMOVED.equals(action)
                || Intent.ACTION_PACKAGE_REPLACED.equals(action);
    }

    /** 生产路径：从真实广播里取 action 与包名，再走同一份判据。 */
    private boolean concerns(Intent intent) {
        if (intent == null) {
            return false;
        }
        if (watchAll) {
            return isWatchedAction(intent.getAction());
        }
        String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
        return concerns(intent.getAction(), pkg, watched);
    }
}
