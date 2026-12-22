package com.lykeke.launcher.widget;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * {@code android.appwidget} 的真实平台实现（平台层单例）。
 *
 * <p><b>它只做一件事</b>：把系统给的那套 {@code AppWidgetHost} / {@code AppWidgetManager}
 * 调用翻译成 {@link IAppWidgetPlatform} 的十二个方法，<b>不做任何决策</b>——
 * 「绑定失败该算哪种结果」在 {@link WidgetBindPolicy}，「挂哪个、解哪个」在
 * {@link AppWidgetHostController}。本类不落盘、不碰存储、不认识磁贴。
 *
 * <p><b>为什么 {@link #createView} 也在这</b>：系统只肯把已绑定实例渲染成
 * {@link AppWidgetHostView}，绕不开这个类型。放在平台层让 UI 层直接调，
 * 业务层的控制器依旧一次都不碰 View。
 *
 * <p><b>监听不是常驻</b>：{@link #startListening} 在被调用时才注册宿主监听与安装包变化
 * 广播，{@link #stopListening} 立刻全部摘掉。桌面在 {@code onResume} / {@code onPause}
 * 成对调用，熄火断电期间不留任何注册。
 *
 * <p><b>无网络、无遥测</b>：本类只与系统服务交互，不发请求、不写日志内容。
 */
public final class AppWidgetPlatform implements IAppWidgetPlatform {

    private static volatile AppWidgetPlatform instance;

    private final Context context;
    private final AppWidgetManager manager;

    /** 宿主；首次用到时按 controller 给的宿主号建，之后复用。 */
    private AppWidgetHost host;

    /** 宿主号由业务层决定（并落盘），平台层只记下来用于建宿主。 */
    private int hostId = -1;

    /** 安装包变化广播接收器；未监听时为 null。 */
    private BroadcastReceiver packageReceiver;

    /** 变化回调；未监听时为 null。 */
    private Runnable changeCallback;

    private AppWidgetPlatform(Context context) {
        this.context = context.getApplicationContext();
        this.manager = AppWidgetManager.getInstance(this.context);
    }

    /**
     * 进程单例。
     *
     * @param context 任意 Context；为 null 时返回 null（调用方需判空）
     * @return 平台实现
     */
    public static AppWidgetPlatform getInstance(Context context) {
        if (context == null) {
            return null;
        }
        if (instance == null) {
            synchronized (AppWidgetPlatform.class) {
                if (instance == null) {
                    instance = new AppWidgetPlatform(context);
                }
            }
        }
        return instance;
    }

    @Override
    public void prepareHost(int id) {
        // 宿主一旦建出来就锁死宿主号：换号等于让系统里已绑定的实例全部失联
        if (host == null && id >= 0) {
            hostId = id;
        }
    }

    @Override
    public int sdkInt() {
        return Build.VERSION.SDK_INT;
    }

    @Override
    public int allocateAppWidgetId() {
        AppWidgetHost target = host();
        return target == null ? -1 : target.allocateAppWidgetId();
    }

    @Override
    public void deleteAppWidgetId(int widgetId) {
        AppWidgetHost target = host();
        if (target != null && widgetId >= 0) {
            target.deleteAppWidgetId(widgetId);
        }
    }

    @Override
    public boolean bindIfAllowed(int widgetId, String packageName, String className) {
        if (manager == null || widgetId < 0 || isEmpty(packageName) || isEmpty(className)) {
            return false;
        }
        return manager.bindAppWidgetIdIfAllowed(widgetId,
                new ComponentName(packageName, className));
    }

    @Override
    public boolean isBoundInSystem(int widgetId) {
        if (manager == null || widgetId < 0) {
            return false;
        }
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(widgetId);
        return info != null && info.provider != null;
    }

    @Override
    public boolean approvalPageAvailable() {
        Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
        List<ResolveInfo> found = queryActivities(intent);
        return found != null && !found.isEmpty();
    }

    /**
     * 系统授权页的 Intent（API 16+ 的系统设置提供）。
     *
     * <p>由 UI 层 {@code startActivityForResult} 发出，回来后再交
     * {@code IAppWidgetHostController.confirmBind(boolean)} 收尾。
     *
     * @param widgetId    待确认的绑定号
     * @param packageName 提供方包名
     * @param className   提供方全限定类名
     * @return Intent；入参非法时返回 null
     */
    public Intent approvalIntent(int widgetId, String packageName, String className) {
        if (widgetId < 0 || isEmpty(packageName) || isEmpty(className)) {
            return null;
        }
        Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,
                new ComponentName(packageName, className));
        return intent;
    }

    @Override
    public List<WidgetProvider> installedProviders() {
        if (manager == null) {
            return Collections.emptyList();
        }
        List<AppWidgetProviderInfo> raw = manager.getInstalledProviders();
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<WidgetProvider> result = new ArrayList<WidgetProvider>(raw.size());
        for (AppWidgetProviderInfo info : raw) {
            WidgetProvider one = toProvider(info);
            if (one != null) {
                result.add(one);
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public void startListening(Runnable onProviderChanged) {
        AppWidgetHost target = host();
        if (target != null) {
            target.startListening();
        }
        changeCallback = onProviderChanged;
        watchPackages();
    }

    @Override
    public void stopListening() {
        AppWidgetHost target = host();
        if (target != null) {
            target.stopListening();
        }
        unwatchPackages();
        changeCallback = null;
    }

    @Override
    public AppWidgetHostView createView(int widgetId, String packageName, String className) {
        AppWidgetHost target = host();
        if (target == null || manager == null || widgetId < 0) {
            return null;
        }
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(widgetId);
        if (info == null || info.provider == null) {
            return null;                       // 提供方已卸载：界面层据此显示空状态
        }
        if (!info.provider.getClassName().equals(className)) {
            return null;                       // 绑定号被系统回收给了别人，不能张冠李戴
        }
        try {
            return target.createView(context, widgetId, info);
        } catch (RuntimeException e) {
            return null;                       // 远端视图坏掉时不让桌面崩
        }
    }

    // ---------------- 内部 ----------------

    /** 宿主的懒创建点：宿主号还没定下来之前不建（建了就再也改不了）。 */
    private AppWidgetHost host() {
        if (hostId < 0) {
            return null;
        }
        if (host == null) {
            host = new AppWidgetHost(context, hostId);
        }
        return host;
    }

    /** {@code AppWidgetProviderInfo} → 业务层值对象；本包自己的提供方跳过（防自挂自）。 */
    private WidgetProvider toProvider(AppWidgetProviderInfo info) {
        if (info == null || info.provider == null) {
            return null;
        }
        String pkg = info.provider.getPackageName();
        String cls = info.provider.getClassName();
        if (isEmpty(pkg) || isEmpty(cls) || pkg.equals(context.getPackageName())) {
            return null;
        }
        return new WidgetProvider(pkg, cls, labelOf(info));
    }

    /**
     * 提供方显示名。
     *
     * <p><b>不用 {@code AppWidgetProviderInfo.loadLabel}</b>：本工程 targetSdk 28 / compileSdk 34
     * 编译，而 {@code loadLabel(PackageManager)} 在部分 Android 4.4 固件（含本机模拟器镜像）上
     * 改为走 {@link PackageManager} 的稳定接口：先取该提供方组件（或它所在应用）的应用名，
     * 两者都取不到就回落包名，绝不让取名字这件事把桌面拖崩。
     *
     * @param info 系统给的提供方描述
     * @return 显示名；一无所获时返回空串（{@code WidgetProvider#displayName()} 会回落包名）
     */
    private String labelOf(AppWidgetProviderInfo info) {
        PackageManager pm = context.getPackageManager();
        ComponentName provider = info.provider;
        if (provider == null) {
            return "";
        }
        CharSequence label = applicationLabel(pm, provider);
        return label == null ? "" : label.toString();
    }

    /** 组件的应用名 / 应用本身的名称；取不到返回 null（调用方据此回落包名）。 */
    private static CharSequence applicationLabel(PackageManager pm, ComponentName provider) {
        try {
            CharSequence label = pm.getApplicationLabel(
                    pm.getApplicationInfo(provider.getPackageName(), 0));
            if (label != null && label.length() > 0) {
                return label;
            }
        } catch (PackageManager.NameNotFoundException e) {
            return null;                     // 包被卸掉了：调用方回落包名
        } catch (RuntimeException e) {
            return null;                     // 固件裁过包管理器：同上，不崩
        }
        return null;
    }

    /** 查 Intent 的解析结果；查不动（包管理器异常）时返回 null，由调用方按「没有」处理。 */
    private List<ResolveInfo> queryActivities(Intent intent) {
        PackageManager pm = context.getPackageManager();
        try {
            return pm.queryIntentActivities(intent, 0);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 注册安装包变化广播：装了 / 卸了带小部件的 App 时，选择器要能自己刷新。 */
    private void watchPackages() {
        if (packageReceiver != null) {
            return;
        }
        packageReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                if (changeCallback != null) {
                    changeCallback.run();
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        context.registerReceiver(packageReceiver, filter);
    }

    /** 摘掉安装包监听；宿主自己的监听在 {@link #stopListening()} 里摘。 */
    private void unwatchPackages() {
        if (packageReceiver == null) {
            return;
        }
        try {
            context.unregisterReceiver(packageReceiver);
        } catch (IllegalArgumentException e) {
            // 已经摘过了，忽略
        }
        packageReceiver = null;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }
}
