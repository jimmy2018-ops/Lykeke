package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AppAliasStore;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.OneTimeHint;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.motion.OverlayRevealMotion;
import com.lykeke.launcher.ui.AppRenamePage;
import com.lykeke.launcher.ui.PageOverlay;

import java.util.List;

/**
 * 应用抽屉接线点（ui 层）。
 *
 * <p>把抽屉的叠加层显隐、点击拉起、长按菜单、卸载 / 应用信息 / 改名路由、应用列表加载装配在一起，
 * 与 {@link DockHost} / {@link DayNightHost} 同一模式：
 * {@link LauncherActivity} 已贴单文件行数上限，抽屉接线不该继续堆在桌面里。
 *
 * <p>职责边界：本类不落盘业务配置、不直接读 prefs；拉起应用走 domain 层的
 * {@link ILauncherManager#launchApp}，失败回落内置音乐页由上层注入的
 * {@link LauncherPages} 决定，本类不自己判断「哪个包是音乐」。
 * 走 domain 层 {@link OneTimeHint}（键 {@code hint_drawer_long_press_seen}），
 * 熄火不丢——不落盘的话每次开抽屉都得再看一遍同一句话。
 *
 * {@code launchApp}（整屏打开）；现在「能内嵌就内嵌、嵌不进去自动整屏打开」那条策略
 * 收在 {@link HostEmbedHost} 一处，本类只把包名递过去。传 {@code null} 时退回旧行为
 * （直接 {@code launchApp}），单测与没有桌面的入口因此不受影响。
 *
 * <p>卸载、应用信息与改名三件事的出口各不相同：前两个发系统 Intent
 * （{@link Intent#ACTION_DELETE} / {@link Settings#ACTION_APPLICATION_DETAILS_SETTINGS}），
 * 由系统自己确认；改名是本应用自己的事，开 {@link AppRenamePage} 弹层，不新增 Activity。
 */
final class AppDrawerHost {

    private final Activity activity;
    private final View drawerOverlay;
    private final AppDrawerView appDrawerView;
    private final ILauncherManager launcherManager;
    private final LauncherPages pages;
    /** 「点了这个应用」的出口（内嵌 / 整屏打开由它决定）；null 时直接走 launchApp。 */
    private final IAppOpener opener;

    /** 浮层开合的两块：遮罩（淡入淡出）与面板（抽屉走整屏推入，其它浮层仍上浮 6dp）。缺一个也能开合。 */
    private View scrim;
    private View drawerPanel;

    /** 是否已有一趟扫码在跑：启动时预扫 + 打开抽屉都会调 {@link #loadApps()}，别扫两遍。 */
    private boolean loading;

    /** 改名页弹层；同一时刻只留一个（{@link PageOverlay} 内部也保证这点）。 */
    private PageOverlay renameOverlay;

    private final OneTimeHint longPressHint;

    private AppDrawerHost(Activity activity, View drawerOverlay, AppDrawerView appDrawerView,
                          ILauncherManager launcherManager, LauncherPages pages,
                          IAppOpener opener) {
        this(activity, drawerOverlay, appDrawerView, launcherManager, pages, opener,
                activity == null ? null : OneTimeHint.drawerLongPress(SettingsStores.get(activity)));
    }

    /** 单测注入用：提示状态（看过没有）由外部给，不碰真存储。 */
    AppDrawerHost(Activity activity, View drawerOverlay, AppDrawerView appDrawerView,
                  ILauncherManager launcherManager, LauncherPages pages, IAppOpener opener,
                  OneTimeHint longPressHint) {
        this.activity = activity;
        this.drawerOverlay = drawerOverlay;
        this.appDrawerView = appDrawerView;
        this.launcherManager = launcherManager;
        this.pages = pages;
        this.opener = opener;
        this.longPressHint = longPressHint;
    }

    /**
     * 装配并接线；为 null 的入参返回空壳，不抛异常。
     *
     * @param activity        宿主桌面，用于 Toast 与拉起
     * @param drawerOverlay   抽屉叠加层，显隐由本类控制
     * @param appDrawerView   抽屉视图，点击/关闭回调挂在这里
     * @param launcherManager 拉起应用的 domain 层出口
     * @param pages           内置音乐页出口（应用拉起失败回落）
     */
    static AppDrawerHost attach(Activity activity, View drawerOverlay, AppDrawerView appDrawerView,
                                ILauncherManager launcherManager, LauncherPages pages,
                                IAppOpener opener) {
        AppDrawerHost host = new AppDrawerHost(activity, drawerOverlay, appDrawerView,
                launcherManager, pages, opener);
        host.wire();
        return host;
    }

    /** 挂 scrim 点击关闭、抽屉关闭按钮、应用点击拉起、长按弹菜单与三条动作路由。 */
    private void wire() {
        if (drawerOverlay != null) {
            scrim = drawerOverlay.findViewById(R.id.drawer_scrim);
            drawerPanel = drawerOverlay.findViewById(R.id.app_drawer_view);
            if (scrim != null) {
                scrim.setOnClickListener(v -> close());
            }
        }
        if (appDrawerView != null) {
            appDrawerView.setOnCloseClickListener(v -> close());
            appDrawerView.setOnAppClickListener(this::openApp);
            appDrawerView.setOnAppLongClickListener(item -> appDrawerView.showActionMenu(item));
            appDrawerView.setOnAppActionListener(new AppDrawerView.OnAppActionListener() {
                @Override
                public void onUninstall(AppItem item) {
                    uninstallApp(item);
                }

                @Override
                public void onAppInfo(AppItem item) {
                    openAppInfo(item);
                }

                @Override
                public void onRename(AppItem item) {
                    openRename(item);
                }
            });
        }
    }

    /**
     * 打开抽屉叠加层。
     *
     * <p>第一次打开这一刻先把「正在加载」铺出来：扫码是异步的，列表没到之前面板不能是空白，
     * 否则用户会认为抽屉里没有应用。已经加载过就直接显示上次的结果，不重复扫盘、
     * 也不把已有列表盖成「加载中」。
     */
    void open() {
        setDesktopHintHostVisible(false);
        // 转场档：全屏抽屉整屏推入（浮层入场档的 6dp 上浮看不出方向）
        OverlayRevealMotion.revealVertical(drawerOverlay, scrim, drawerPanel);
        boolean loaded = appDrawerView != null && appDrawerView.isLoaded();
        if (appDrawerView != null) {
            if (!loaded) {
                appDrawerView.showLoading();
            }
            // 一次性提示先行：在场时焦点归「知道了」，下面的 focusFirst 会自动让路
            showLongPressHintIfNeeded();
            appDrawerView.refreshGlassBackdrop();
            // 已有列表直接给焦点；没有的话等 onLoaded 里 setApps 补一次
            if (loaded) {
                appDrawerView.focusFirst();
            }
        }
        if (!loaded) {
            loadApps();
        }
    }

    /**
     * 「长按图标可以加到桌面」只提示一次：没看过才挂。
     *
     * <p><b>为什么挂在抽屉底部而不是浮在中间</b>：它说的是抽屉里网格上的操作，
     * 贴着网格底部最不容易被当成广告；且不挡任何一格应用。
     */
    private void showLongPressHintIfNeeded() {
        if (activity == null || longPressHint == null || !longPressHint.shouldShow()) {
            return;
        }
        appDrawerView.showFirstTimeHint(activity.getString(R.string.hint_drawer_long_press),
                new Runnable() {
                    @Override
                    public void run() {
                        longPressHint.markSeen();
                        // 提示收掉后焦点别悬空：落回第一格，方向键立刻能用
                        appDrawerView.focusFirst();
                    }
                });
    }

    /**
     * 收起抽屉叠加层；顺手关掉可能还挂着的应用菜单与改名页。
     *
     * <p>显隐交给 {@link OverlayRevealMotion}：面板等动画结束才置 GONE，遮罩跟着淡出，
     * 收口（dismissActionMenu / dismissRenamePage）放在动画结束之后执行，与视觉上「关完了」同一时刻。
     * 走转场档（向下整屏滑出），与 {@link #open()} 的整屏推入成对。
     */
    void close() {
        OverlayRevealMotion.concealVertical(drawerOverlay, scrim, drawerPanel, new Runnable() {
            @Override
            public void run() {
                if (appDrawerView != null) {
                    appDrawerView.dismissActionMenu();
                }
                dismissRenamePage();
                setDesktopHintHostVisible(true);
            }
        });
    }

    /** 抽屉开着时隐藏桌面层提示容器（避免焦点与无障碍泄漏到被盖住的桌面提示上）。 */
    private void setDesktopHintHostVisible(boolean visible) {
        if (activity == null) {
            return;
        }
        View host = activity.findViewById(R.id.fl_desktop_hint_host);
        if (host == null) {
            return;
        }
        host.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
        if (host instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) host).setDescendantFocusability(visible
                    ? android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
                    : android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
    }

    /**
     * 异步加载已安装应用列表并灌进抽屉视图。
     *
     * <p>{@link ILauncherManager#loadInstalledApps} 的回调已经在主线程（domain 层负责 post），
     * {@link AppDrawerView#setApps} 内部还会再兜一次主线程断言，两层都不省。
     */
    void loadApps() {
        if (launcherManager == null || appDrawerView == null || loading) {
            return;
        }
        loading = true;
        launcherManager.loadInstalledApps(new ILauncherManager.AppCallback() {
            @Override
            public void onLoaded(final List<AppItem> apps) {
                loading = false;
                appDrawerView.setApps(apps);
            }
        });
    }

    /**
     * 抽屉点应用：先走策略出口（能内嵌就内嵌，否则整屏打开）；失败时音乐类回落内置音乐页，
     * 其余如实提示。
     *
     * 用户已经看到那个应用在屏上了，再弹一句「打不开」就是自相矛盾。所以判定与提示
     * 都只看 {@link IAppOpener#open(String)} 那一个布尔。
     */
    private void openApp(AppItem item) {
        if (item == null || launcherManager == null || activity == null) {
            return;
        }
        String pkg = item.getPackageName();
        if (opened(pkg)) {
            return;
        }
        if (pkg != null && pkg.contains("music")) {
            if (pages != null) {
                pages.openMusic();
            }
            return;
        }
        Toast.makeText(activity, activity.getString(R.string.app_drawer_open_failed, item.getLabel()),
                Toast.LENGTH_SHORT).show();
    }

    /** 走策略出口；没注入出口时退回旧行为（直接整屏打开）。 */
    private boolean opened(String packageName) {
        if (opener != null) {
            return opener.open(packageName);
        }
        return launcherManager.launchApp(activity, packageName, null);
    }

    /**
     * 卸载：拉起系统卸载器，由用户在系统弹窗里确认。
     *
     * <p>用 {@link Intent#ACTION_DELETE}（API 1+）而不是 {@code ACTION_UNINSTALL_PACKAGE}，
     * 后者 API 14 起才有且已废弃，ACTION_DELETE 在老车机上兼容性更好。
     * 卸载完成后由宿主 onResume 重载列表。
     */
    private void uninstallApp(AppItem item) {
        if (item == null || activity == null) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_DELETE);
        intent.setData(Uri.parse("package:" + item.getPackageName()));
        startIntent(intent);
    }

    /** 应用信息：跳系统「应用详情」设置页。 */
    private void openAppInfo(AppItem item) {
        if (item == null || activity == null) {
            return;
        }
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + item.getPackageName()));
        startIntent(intent);
    }


    /**
     * 打开改名页。
     *
     * <p>照 {@code MainActivity} 的页面入口范式走 {@link PageOverlay}：弹层铺满屏幕、
     * 自带遮罩与返回键、不新增 Activity。{@code hostClose} 传 false——本页自己有三个出口
     * （保存 / 恢复原名 / 取消），弹层再补一个右上角「返回」就是第四个同样的东西。
     *
     * <p>能力门落 {@link FeatureFlags#FEATURE_APP_DRAWER}：改名是抽屉里的一个动作，
     * 抽屉打不开时它本来也到不了；不另立一个恒为 true 的业务功能点，
     * 那种开关只会让人以为「这里有版本门槛」。
     *
     * <p>别名表取 domain 层的 {@link SettingsStores#aliases}，与 {@code LauncherManager}
     * 读的是同一个实例——写完立刻读得到，抽屉才会立刻换名。
     */
    private void openRename(AppItem item) {
        if (item == null || activity == null || activity.isFinishing()) {
            return;
        }
        if (renameOverlay == null) {
            renameOverlay = new PageOverlay(activity);
        }
        final AppAliasStore aliases = SettingsStores.aliases(activity);
        final AppRenamePage[] opened = new AppRenamePage[1];
        boolean shown = renameOverlay.open(FeatureFlags.FEATURE_APP_DRAWER,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        opened[0] = new AppRenamePage(activity, aliases, item.getPackageName(),
                                item.getLabel(), new RenameHost());
                        return opened[0];
                    }
                }, false);
        if (shown && opened[0] != null) {
            opened[0].requestInitialFocus();
        }
    }

    /** 关闭残留的改名页（重复打开 / 收起抽屉时调用），避免窗口泄漏。 */
    void dismissRenamePage() {
        if (renameOverlay != null) {
            renameOverlay.close();
        }
    }

    /**
     * 改名页的出口：改成功就先重查列表再关页，取消只关页。
     *
     * <p>重查走 {@link #loadApps()} 而不是只改那一格的文字：改了名之后列表按新名字
     * 重新排序，格子位置会变，只改文字会让顺序与排序口径不一致。
     */
    private final class RenameHost implements AppRenamePage.Host {
        @Override
        public void onAliasChanged() {
            dismissRenamePage();
            loadApps();
        }

        @Override
        public void onCancelled() {
            dismissRenamePage();
        }
    }

    /** 系统页可能被裁剪过的车机固件摘掉，拉起失败要如实提示而不是静默崩。 */
    private void startIntent(Intent intent) {
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, R.string.app_action_unavailable, Toast.LENGTH_SHORT).show();
        }
    }
}
