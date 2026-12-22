package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AppAliasStore;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.ui.AppRenamePage;
import com.lykeke.launcher.ui.PageOverlay;

import java.util.List;

/**
 * 壁纸模式「应用容器卡片」（方向 B）的业务/数据接线点（ui 层）。
 *
 * <p>职责：
 * <ol>
 *   <li>首帧后非阻塞地加载已安装应用列表，并把结果推给 {@link AppContainerWiring}；</li>
 *   <li>监听包安装 / 卸载 / 替换广播，当场刷新列表（复用已有
 *       {@link PackageChangeWatcher}，全量刷新，不过滤）；</li>
 *   <li>实现 {@link AppContainerContract.ActionListener} 的全部四条动作路由：
 *       启动走 {@link IAppOpener}（统一内嵌 / 整屏出口），
 *       应用信息 / 卸载发系统 Intent，重命名走 {@link AppRenamePage} 弹层，
 *       刷新重走加载流程；</li>
 *   <li>把展开态变化同步给 {@link Runnable syncBackButton}（返回钮显隐依赖此状态）。</li>
 * </ol>
 *
 * <p><b>分层约束</b>：本类只 import {@code desktop}、{@code domain}、{@code ui} 包；
 * 不直接操作 View、不落盘业务配置、不判系统版本。
 *
 * <p><b>空列表 ≠ 加载失败</b>：{@link ILauncherManager#loadInstalledApps} 回调带空列表
 * 表示「扫到了但没有」（进空态），只有抛异常才进错误态。
 *
 * <p><b>生命周期</b>：{@link #attach} 在 {@code setupEvents} 末段调用（Dock 之后）；
 * {@link #release} 在 {@code onDestroy} 里随 {@link DockHost#release} 一并调用。
 */
final class AppContainerHost {

    private final Activity activity;
    private final AppContainerWiring wiring;
    private final ILauncherManager launcherManager;
    /** 点应用的统一出口（能内嵌就内嵌，否则整屏打开）。 */
    private final IAppOpener opener;
    /** 叠加层状态变化后刷新返回钮（与 DockHost 展开判据同口径）。 */
    private final Runnable syncBackButton;

    /** 全量包变更监听（安装 / 卸载 / 替换三条广播，不按包名过滤）。 */
    private final PackageChangeWatcher packageWatcher = new PackageChangeWatcher();

    /** 是否已有一趟加载在跑；防止重入。 */
    private boolean loading;

    /** 改名弹层；同一时刻只留一个。 */
    private PageOverlay renameOverlay;

    private AppContainerHost(Activity activity, AppContainerWiring wiring,
                             ILauncherManager launcherManager,
                             IAppOpener opener, Runnable syncBackButton) {
        this.activity = activity;
        this.wiring = wiring;
        this.launcherManager = launcherManager;
        this.opener = opener;
        this.syncBackButton = syncBackButton;
    }

    /**
     * 装配并接线；返回宿主供桌面持有。
     *
     * @param activity        宿主桌面，用于 Toast 与系统 Intent
     * @param wiring          UI 层接线对象（从 {@code modeWallpaper.appContainer()} 取）
     * @param launcherManager 应用列表与启动路由
     * @param opener          「点了这个应用」的统一出口；null 时退回直接 {@code launchApp}
     * @param syncBackButton  展开 / 收起后刷返回钮显隐
     */
    static AppContainerHost attach(Activity activity, AppContainerWiring wiring,
                                   ILauncherManager launcherManager,
                                   IAppOpener opener, Runnable syncBackButton) {
        AppContainerHost host = new AppContainerHost(
                activity, wiring, launcherManager, opener, syncBackButton);
        host.wire();
        return host;
    }

    // ---------------- 内部装配 ----------------

    private void wire() {
        if (wiring == null) {
            return;
        }
        wiring.setActionListener(new AppContainerContract.ActionListener() {
            @Override
            public void onAppActivated(AppItem item) {
                activateApp(item);
            }

            @Override
            public void onAppInfoRequested(AppItem item) {
                openAppInfo(item);
            }

            @Override
            public void onAppRenameRequested(AppItem item) {
                openRename(item);
            }

            @Override
            public void onAppUninstallRequested(AppItem item) {
                uninstallApp(item);
            }

            @Override
            public void onRefreshRequested() {
                loadApps();
            }
        });
        wiring.setExpandedChangeListener(expanded -> {
            if (syncBackButton != null) {
                syncBackButton.run();
            }
        });
        // 全量包变更监听：三条广播任意一条都重扫（应用容器不限定关心的包名）
        packageWatcher.startAllPackages(activity, this::loadApps);
    }

    // ---------------- 加载 ----------------

    /**
     * 非阻塞加载已安装应用列表。
     *
     * <p>先把容器切到加载骨架态，回调到主线程后推结果：
     * 非空列表进正常态，空列表进空态（空 ≠ 失败），异常进错误态（showError + 点击刷新可重试）。
     * 防重入：{@link ILauncherManager#loadInstalledApps} 一次只跑一趟。
     */
    void loadApps() {
        if (launcherManager == null || wiring == null) {
            return;
        }
        if (loading) {
            return;
        }
        loading = true;
        wiring.showLoading();
        launcherManager.loadInstalledApps(new ILauncherManager.AppCallback() {
            @Override
            public void onLoaded(List<AppItem> apps) {
                loading = false;
                // 空列表是空态（没装应用），不是错误态；不可把两者混淆
                wiring.setApps(apps);
            }

            @Override
            public void onError(Exception cause) {
                loading = false;
                // 加载失败：展示错误重试态；空列表不走此路
                wiring.showError();
            }
        });
    }

    // ---------------- 动作路由 ----------------

    /**
     * 启动应用：走统一出口 {@link IAppOpener}（能内嵌就内嵌，否则整屏打开）。
     * 成功后高亮选中包名；失败如实 Toast。
     */
    private void activateApp(AppItem item) {
        if (item == null || activity == null) {
            return;
        }
        String pkg = item.getPackageName();
        boolean opened;
        if (opener != null) {
            opened = opener.open(pkg);
        } else {
            opened = launcherManager != null && launcherManager.launchApp(activity, pkg, item.getActivityName());
        }
        if (opened) {
            wiring.setSelectedPackage(pkg);
        } else {
            Toast.makeText(activity,
                    activity.getString(R.string.app_drawer_open_failed, item.getLabel()),
                    Toast.LENGTH_SHORT).show();
        }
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
     * 卸载：拉起系统卸载器，由用户在系统弹窗里确认。
     * 卸载完成后由 {@code onResume} → {@link #loadApps} 刷新列表。
     */
    private void uninstallApp(AppItem item) {
        if (item == null || activity == null) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_DELETE);
        intent.setData(Uri.parse("package:" + item.getPackageName()));
        startIntent(intent);
    }

    /**
     * 重命名：打开 {@link AppRenamePage} 弹层，只改本桌面别名，不动应用本身。
     *
     * <p>能力门 {@link FeatureFlags#FEATURE_APP_DRAWER}（与抽屉改名同一个门槛，
     * 不另立一个恒 true 的开关）。别名表取 domain 层的 {@link SettingsStores#aliases}，
     * 与 {@link LauncherManager} 读同一个实例——写完立刻读得到。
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
                    public android.view.View create() {
                        opened[0] = new AppRenamePage(activity, aliases,
                                item.getPackageName(), item.getLabel(),
                                new RenameHost());
                        return opened[0];
                    }
                }, false);
        if (shown && opened[0] != null) {
            opened[0].requestInitialFocus();
        }
    }

    private void dismissRenamePage() {
        if (renameOverlay != null) {
            renameOverlay.close();
        }
    }

    /**
     * 改名页出口：改成功先重扫列表再关页（列表按新名重排），取消只关页。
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

    /** 系统页可能被裁剪，拉起失败如实提示。 */
    private void startIntent(Intent intent) {
        try {
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, R.string.app_action_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------- 生命周期 ----------------

    /**
     * 桌面销毁：摘广播，关改名弹层（进程单例不能钉住已销毁的桌面）。
     * 在 {@code LauncherActivity.onDestroy} 里随 {@link DockHost#release} 一并调用。
     */
    void release() {
        packageWatcher.stop();
        dismissRenamePage();
    }
}
