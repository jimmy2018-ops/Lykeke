package com.lykeke.launcher.desktop;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.lykeke.launcher.domain.AppAliasStore;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.RecentAppHistory;
import com.lykeke.launcher.domain.SettingsStores;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 桌面应用路由与 Dock 管理器实现。
 * 负责扫描已安装应用、应用拉起路由及 Dock 栏排列落盘。
 */
public class LauncherManager implements ILauncherManager {

    public static final String KEY_DOCK_APPS = "launcher_dock_apps";

    /** 落盘 key：上次切的模式（记忆上次，空时回落默认启动模式）。 */
    public static final String KEY_LAUNCHER_MODE = "launcher_mode";

    /** 落盘 key：默认启动模式（开机首进 / 设置页可选，默认壁纸）。 */
    public static final String KEY_DEFAULT_LAUNCHER_MODE = "default_launcher_mode";


    private static volatile LauncherManager instance;
    private final Context context;
    private final ISettingsStore storage;
    private final PackageManager packageManager;
    private final AppAliasStore aliasStore;
    private final RecentAppHistory recentHistory;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Gson gson = new Gson();

    public LauncherManager(Context context, ISettingsStore storage, PackageManager pm) {
        this(context, storage, pm, context != null ? SettingsStores.aliases(context) : null);
    }

    /**
     * 便于单测注入别名表。
     *
     * @param aliases 应用别名表；为 null 时列表用系统原名（不会崩，也不做二次覆盖）
     */
    public LauncherManager(Context context, ISettingsStore storage, PackageManager pm,
                           AppAliasStore aliases) {
        this(context, storage, pm, aliases, null);
    }

    /**
     * 全参构造：多收一份最近任务历史，便于单测注入内存表。
     *
     * @param recentHistory 最近任务历史；为 null 时用进程单例（{@link SettingsStores#recentHistory}）
     */
    public LauncherManager(Context context, ISettingsStore storage, PackageManager pm,
                           AppAliasStore aliases, RecentAppHistory recentHistory) {
        this.context = context != null ? context.getApplicationContext() : null;
        this.storage = storage != null ? storage : (context != null ? SettingsStores.get(context) : null);
        this.packageManager = pm != null ? pm : (context != null ? context.getPackageManager() : null);
        this.aliasStore = aliases;
        this.recentHistory = recentHistory;
    }

    public static LauncherManager getInstance(Context context) {
        if (instance == null) {
            synchronized (LauncherManager.class) {
                if (instance == null) {
                    instance = new LauncherManager(context, null, null);
                }
            }
        }
        return instance;
    }

    @Override
    public void loadInstalledApps(final AppCallback callback) {
        if (packageManager == null) {
            if (callback != null) {
                callback.onLoaded(new ArrayList<AppItem>());
            }
            return;
        }

        executor.execute(new Runnable() {
            @Override
            public void run() {
                List<AppItem> result = null;
                Exception failure = null;
                try {
                    result = queryApps();
                } catch (Exception e) {
                    failure = e;
                }
                final List<AppItem> finalResult = result;
                final Exception finalFailure = failure;
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        dispatchLoadResult(callback, finalResult, finalFailure);
                    }
                });
            }
        });
    }

    public List<AppItem> queryApps() {
        List<AppItem> items = new ArrayList<AppItem>();
        if (packageManager == null) {
            return items;
        }
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolveInfos = packageManager.queryIntentActivities(mainIntent, 0);
        if (resolveInfos != null) {
            for (ResolveInfo info : resolveInfos) {
                if (info.activityInfo == null) {
                    continue;
                }
                String pkg = info.activityInfo.packageName;
                String cls = info.activityInfo.name;
                CharSequence label = info.loadLabel(packageManager);
                String labelStr = label != null ? label.toString() : pkg;
                items.add(new AppItem(pkg, cls, displayLabel(pkg, labelStr)));
            }
        }
        Collections.sort(items, new Comparator<AppItem>() {
            @Override
            public int compare(AppItem o1, AppItem o2) {
                return o1.getLabel().compareToIgnoreCase(o2.getLabel());
            }
        });
        return items;
    }

    /**
     * 把一趟扫盘的终态分发给回调：成功走 {@link AppCallback#onLoaded}（空列表也是成功，
     * 空是空态不是错误态），失败走 {@link AppCallback#onError}。
     *
     * <p>拆成静态纯函数是为了可单测：分发判据写错的表现是「加载骨架永远不消失」或
     * 「失败被当成空列表静默吞掉」，界面上看不出是哪条路没走对。
     * worker 线程里任何一步抛异常都会汇到这里的 failure 分支。
     */
    static void dispatchLoadResult(AppCallback callback, List<AppItem> apps, Exception failure) {
        if (callback == null) {
            return;
        }
        if (failure != null) {
            callback.onError(failure);
        } else {
            callback.onLoaded(apps);
        }
    }

    /**
     * 列表里的名字：用户起的别名优先，没有就用系统标签。
     *
     * <p><b>为什么在 domain 层覆盖</b>：抽屉、Dock 选应用、快捷方式选应用三处都调
     * {@link #queryApps()}，覆盖一次三处一致；放到视图层做就成了三份实现，且排序会按
     * 旧名字排——用户改了名，格子还在原来的位置附近，但顺序看起来是乱的。
     */
    private String displayLabel(String pkg, String fallbackLabel) {
        return aliasStore == null ? fallbackLabel : aliasStore.displayName(pkg, fallbackLabel);
    }

    /**
     * 从桌面打开一个应用。
     *
     * <p><b>本方法是「从桌面启动应用」的唯一收口</b>（抽屉 / Dock / 快捷方式 / 最近任务页
     * 在 {@code startActivity} 成功、方法返回 true 的那条路上记一次。在调用点各记一次
     * 迟早会漏一个入口，或者同一个应用被记两遍。
     *
     * <p>记录失败不影响启动结果：历史是便利记录，不能因为它写不进去就说「打不开」。
     */
    @Override
    public boolean launchApp(Context targetContext, String pkg, String cls) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        Context ctx = targetContext != null ? targetContext : this.context;
        if (ctx == null) {
            return false;
        }
        try {
            Intent intent;
            if (cls != null && !cls.isEmpty()) {
                intent = new Intent();
                intent.setComponent(new ComponentName(pkg, cls));
            } else if (packageManager != null) {
                intent = packageManager.getLaunchIntentForPackage(pkg);
            } else {
                intent = new Intent(Intent.ACTION_MAIN);
                intent.setPackage(pkg);
            }
            if (intent == null) {
                return false;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            recordRecent(pkg);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * 记一次「刚从这个桌面打开了它」。
     *
     * <p>历史表取进程单例（{@link SettingsStores#recentHistory}），与最近任务页读的是同一份；
     * 记录点只有一个（{@link #launchApp}），本方法不外露。
     */
    private void recordRecent(String pkg) {
        RecentAppHistory history = recentHistory;
        if (history == null && context != null) {
            history = SettingsStores.recentHistory(context);
        }
        if (history != null) {
            history.record(pkg);
        }
    }

    @Override
    public List<AppItem> getDockApps() {
        if (storage != null) {
            String json = storage.getString(KEY_DOCK_APPS, null);
            if (json != null && !json.isEmpty()) {
                try {
                    Type type = new TypeToken<List<AppItem>>() {}.getType();
                    List<AppItem> list = gson.fromJson(json, type);
                    if (list != null && !list.isEmpty()) {
                        return list;
                    }
                } catch (Exception ignored) {
                }
            }
        }
        return buildDefaultDockApps();
    }

    @Override
    public void saveDockApps(List<AppItem> apps) {
        if (storage != null && apps != null) {
            String json = gson.toJson(apps);
            storage.putString(KEY_DOCK_APPS, json);
        }
    }

    @Override
    public int getLauncherMode() {
        int def = getDefaultLauncherMode();
        return storage != null
                ? LauncherMode.clamp(storage.getInt(KEY_LAUNCHER_MODE, def))
                : def;
    }

    @Override
    public void setLauncherMode(int mode) {
        if (storage != null) {
            storage.putInt(KEY_LAUNCHER_MODE, LauncherMode.clamp(mode));
        }
    }

    /** 默认启动模式读写（设置页用）：独立 key，与上次切的模式互不覆盖。 */
    public int getDefaultLauncherMode() {
        int def = LauncherMode.MODE_WALLPAPER;
        return storage != null
                ? LauncherMode.clamp(storage.getInt(KEY_DEFAULT_LAUNCHER_MODE, def))
                : def;
    }

    public void setDefaultLauncherMode(int mode) {
        if (storage != null) {
            storage.putInt(KEY_DEFAULT_LAUNCHER_MODE, LauncherMode.clamp(mode));
        }
    }

    /**
     * 下一个模式：0 → 1 → 2 → 0，供边缘滑与 DPAD 右键使用。
     *
     * <p>入参先钳到合法区间，落盘读到脏值也不会把循环算飞。
     * 循环规则放业务层，手势层与按键层不各算一套。</p>
     */
    public int nextMode(int current) {
        return (LauncherMode.clamp(current) + 1) % (LauncherMode.MODE_MAP + 1);
    }

    /** 上一个模式：0 → 2 → 1 → 0，供边缘滑与 DPAD 左键使用。 */
    public int prevMode(int current) {
        return (LauncherMode.clamp(current) + LauncherMode.MODE_MAP) % (LauncherMode.MODE_MAP + 1);
    }


    /**
     * 底栏应用槽位的出厂清单（最多 4 格，见 {@link IDockAppSlots#MAX_APP_SLOTS}）。
     *
     * <p><b>为什么出厂不放第三方音乐 App</b>：快捷段第 3 格是 {@link INavBarController#ACTION_MEDIA}
     * 「音乐」（打开本工程内置音乐页）。以前这里再放一个 {@code com.tencent.qqmusic}「音乐」，
     * 底栏上就并排出现两个同名「音乐」，用户分不清哪个是哪个。
     * 出厂改成高德 / 360 环视 / 设置 / 工具箱四个互不重名的入口；
     * <b>第三方音乐 App 的能力没被删掉</b>——用户随时可在「更多 → 底栏应用槽位」里自己添加。
     */
    public List<AppItem> buildDefaultDockApps() {
        List<AppItem> list = new ArrayList<AppItem>();
        list.add(new AppItem("com.autonavi.amapauto", null, "高德地图"));
        list.add(new AppItem("com.ecarx.avm", null, "360环视"));
        list.add(new AppItem("com.android.settings", null, "设置"));
        String selfPkg = context != null ? context.getPackageName() : "com.lykeke.launcher";
        list.add(new AppItem(selfPkg, "com.lykeke.launcher.MainActivity", "工具箱"));
        for (int i = 0; i < list.size(); i++) {
            AppItem item = list.get(i);
            item.setDock(true);
            item.setOrder(i);
        }
        return list;
    }
}
