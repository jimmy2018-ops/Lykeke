package com.lykeke.launcher.desktop;

import android.app.Activity;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.HvacController;
import com.lykeke.launcher.music.NowPlaying;

/**
 * Dock 栏接线点（ui 层）。
 *
 * <p>把 {@link DockBarView}、domain 层控制器 {@link INavBarController} 与动作路由
 * {@link DockActionRouter} 三样装配起来，并把「当前播放态」灌进媒体宽格。
 * 与 {@link DayNightHost} / {@link HudHost} 同一模式：桌面只持有一个薄壳，
 * 装配细节不外溢到 {@link LauncherActivity}——桌面已经贴着单文件行数上限，
 * 接线不该继续堆在它里面。
 *
 * <p>职责边界：本类不落盘、不读存储、不判系统版本，也不自己执行动作；
 * 动作由宿主经构造传入的出口决定怎么收叠加层、怎么开音乐页。
 *
 * <p>无触摸屏：重排入口 {@link #beginReorder()} 与取消 {@link #cancelReorder()}
 * 由宿主的按键路由调用，换位与确认全在 {@link DockBarView} 内部落到控制器。
 */
final class DockHost {

    private final DockBarView dockBar;
    private final NavBarHost navBarHost;

    /** 槽位数据源：对话框重排要用它（内联重排走 {@link NavBarHost}，两者共用同一份控制器）。 */
    private final INavBarController controller;

    private SlotReorderDialog reorderDialog;

    private IDockAppSlots appSlots;

    private PackageChangeWatcher packageWatcher;

    private DockHost(DockBarView dockBar, NavBarHost navBarHost, INavBarController controller) {
        this.dockBar = dockBar;
        this.navBarHost = navBarHost;
        this.controller = controller;
    }

    /**
     * 装配并接线；可重复调用，槽位视图与媒体宽格都复用不重建。
     *
     * @param activity       宿主桌面，用于动作路由；为 null 时仍可装配（动作静默）
     * @param dockBar        Dock 容器视图，为 null 时返回空壳
     * @param controller     槽位数据来源，为 null 时快捷段为空
     * @param closeOverlays  收起叠加层的出口，可为 null
     * @param openMusicPage  打开内置音乐页的出口，可为 null
     * @param openQuickMenu  打开快捷菜单的出口（底栏不再有「更多」按钮，快捷键仍由菜单键触发）
     * @param openAppDrawer  打开应用抽屉的出口，可为 null
     * @return 宿主持有的接线对象
     */
    /**
     *
     * <p><b>为什么媒体那两句并进来</b>：Dock 的媒体宽格、歌词槽、媒体槽用的是同一条播放回调，
     * 而「点宽格开音乐页」落的也是同一条出口。三件事都在宿主里各写一句时，
     * 装配点就有三行只跟 Dock 有关的代码散在 {@code LauncherActivity} 里；
     * 收进本方法之后，桌面那边只剩一句调用。
     *
     * @param activity       宿主桌面，用于动作路由；为 null 时仍可装配（动作静默）
     * @param dockBar        Dock 容器视图，为 null 时返回空壳
     * @param controller     槽位数据来源，为 null 时快捷段为空
     * @param appSlots       底栏应用槽位清单，可为 null（该段保持 GONE）
     * @param nowPlaying     当前播放信息，可为 null（媒体格按「未播放」占位）
     * @param closeOverlays  收起叠加层的出口，可为 null
     * @param openMusicPage  打开内置音乐页的出口，可为 null（媒体格与「音乐」槽位共用）
     * @param openQuickMenu  打开快捷菜单的出口
     * @param openAppDrawer  打开应用抽屉的出口，可为 null
     * @return 宿主持有的接线对象
     */
    static DockHost attach(Activity activity, DockBarView dockBar, INavBarController controller,
                           IDockAppSlots appSlots, NowPlaying nowPlaying, Runnable closeOverlays,
                           Runnable openMusicPage, Runnable openQuickMenu, Runnable openAppDrawer) {
        if (dockBar == null) {
            return new DockHost(null, null, controller);
        }
        DockActionRouter router = new DockActionRouter(activity, closeOverlays, openMusicPage,
                openAppDrawer);
        NavBarHost host = new NavBarHost(activity, dockBar, controller, router);
        host.attach();
        DockHost dockHost = new DockHost(dockBar, host, controller);
        dockHost.bindClimate(activity);
        dockHost.bindAppSlots(appSlots);
        dockHost.bindMedia(nowPlaying);
        if (openMusicPage != null) {
            dockHost.bindMediaActivate(openMusicPage::run);
        }
        return dockHost;
    }

    /**
     * @deprecated 用带 {@code appSlots} 与 {@code nowPlaying} 的那条重载。
     *     保留旧签名只为既有单测不动（它们只验动作路由，不碰应用段与媒体段）。
     */
    @Deprecated
    static DockHost attach(Activity activity, DockBarView dockBar, INavBarController controller,
                           Runnable closeOverlays, Runnable openMusicPage,
                           Runnable openQuickMenu, Runnable openAppDrawer) {
        return attach(activity, dockBar, controller, null, null, closeOverlays,
                openMusicPage, openQuickMenu, openAppDrawer);
    }

    /**
     *
     * <p><b>三个触发点缺一不可</b>（派单 §2.3）：
     * <ol>
     *   <li><b>安装 / 卸载广播</b>：{@link PackageChangeWatcher}，装完应用当场跳出来；</li>
     *   <li><b>回到桌面</b>：宿主 {@code onResume} → {@link #refreshAppSlots()}；</li>
     *   <li><b>重排页返回</b>：宿主在关掉重排层之后再走同一条 {@link #refreshAppSlots()}。</li>
     * </ol>
     * 三者都落到同一个入口，因此不会出现「某条路上看到的 Dock 是旧的」。
     *
     * @param slots 应用槽位数据来源，可为 null（该段保持 GONE）
     */
    void bindAppSlots(IDockAppSlots slots) {
        appSlots = slots;
        if (dockBar != null) {
            dockBar.bindAppSlots(slots);
        }
        startWatchingPackages();
    }

    /**
     *
     * <p>幂等：内容没变时不重建视图、不算宽度变化，连续调用不会闪。
     */
    void refreshAppSlots() {
        if (dockBar != null) {
            dockBar.refreshAppSlots();
        }
        if (packageWatcher != null) {
            packageWatcher.update(watchedPackages());
        }
    }

    /** 关心名单 = 当前配置里那些包名（清单没配过时为空，等于不回调）。 */
    private String[] watchedPackages() {
        if (appSlots == null) {
            return new String[0];
        }
        java.util.List<AppItem> items = appSlots.getSlots();
        String[] out = new String[items == null ? 0 : items.size()];
        int size = 0;
        for (int i = 0; i < out.length; i++) {
            AppItem item = items.get(i);
            if (item != null && item.getPackageName() != null
                    && !item.getPackageName().trim().isEmpty()) {
                out[size++] = item.getPackageName();
            }
        }
        return size == out.length ? out : java.util.Arrays.copyOf(out, size);
    }

    /** 挂安装 / 卸载监听；已挂过时只更新关心名单（不重复注册）。 */
    private void startWatchingPackages() {
        if (dockBar == null) {
            return;
        }
        android.content.Context context = dockBar.getContext();
        if (context == null) {
            return;
        }
        if (packageWatcher == null) {
            packageWatcher = new PackageChangeWatcher();
        }
        packageWatcher.start(context, watchedPackages(), new PackageChangeWatcher.Listener() {
            @Override
            public void onWatchedPackagesChanged() {
                refreshAppSlots();      // 装 / 卸当场生效，不需要重启应用
            }
        });
    }

    /** 桌面销毁：摘广播（不摘会把已销毁的视图钉在内存里）。 */
    void release() {
        if (packageWatcher != null) {
            packageWatcher.stop();
            packageWatcher = null;
        }
    }

    /**
     *
     * <p><b>为什么把 onResume 那两句并进来</b>：Dock 的两个「回前台」动作
     * （媒体态、应用装没装）本来就是同一件事的两半，分在宿主里各写一句，
     * 迟早会出现「补了媒体忘了应用段」这种只在一处复现的漏。收在这里只有一份。
     *
     * @param nowPlaying 当前播放信息，可为 null
     */
    void onResume(NowPlaying nowPlaying) {
        bindMedia(nowPlaying);
        refreshAppSlots();
    }

    /** 刷新媒体信息段；null 按「未播放」占位显示。 */
    void bindMedia(NowPlaying nowPlaying) {
        if (dockBar == null) {
            return;
        }
        dockBar.bindMedia(nowPlaying);
        // 歌词槽与媒体槽与宽格同源：同一条播放回调推三处，不会一个换歌一个不换
        dockBar.bindTrack(nowPlaying);
    }

    /**
     *
     * <p>宿主传的是它已有的 {@code openMusicPage}——与 Dock「音乐」槽位、
     * 壁纸卡「音乐」入口落到的是<b>同一个</b>方法，所以三条入口不会各开一页。
     *
     * @param listener 出口；null 表示不响应（格子仍可聚焦）
     */
    void bindMediaActivate(DockMediaInfo.OnActivate listener) {
        if (dockBar != null) {
            dockBar.setOnMediaActivate(listener);
        }
    }

    /** 绑定空调快控段；自取 climate 单例，不可用时整段置灰。 */
    void bindClimate(android.content.Context context) {
        if (dockBar == null || context == null) {
            return;
        }
        dockBar.bindClimate(ClimateModel.getInstance(context), HvacController.getInstance(context));
    }

    /** 进入重排模式；控制器不可用时静默不进入。 */
    void beginReorder() {
        if (navBarHost != null) {
            navBarHost.beginReorder();
        }
    }

    /**
     * 取消重排并回滚到进入前的顺序（不落盘）。
     *
     * @return true 表示确实取消了一次进行中的重排
     */
    /**
     * 取消重排并回滚到进入前的顺序（不落盘）。
     *
     * 而「哪一格该上屏」取决于装没装——不刷的话回到桌面看到的可能是上一次的判定。
     * 放在这里而不是宿主里，是为了让「重排 → 返回 → Dock 该是什么样」只有一个出口。
     *
     * @return true 表示确实取消了一次进行中的重排
     */
    boolean cancelReorder() {
        boolean cancelled = navBarHost != null && navBarHost.cancelReorder();
        refreshAppSlots();
        return cancelled;
    }

    /**
     * 当前是否处于重排模式。
     *
     * 只看 {@link #cancelReorder()} 的返回值不够——它只在真的取消成功时才返 true，
     * 用它当判定会让「重排模式开着」这一层在非重排时也被判成可以消费。
     */
    boolean isReordering() {
        return dockBar != null && dockBar.isReordering();
    }

    /**
     * 打开「槽位重排对话框」（差距表 #49）。
     *
     * <p><b>与 {@link #beginReorder()} 的差别</b>：那个是内联重排——焦点必须落在底栏上，
     * 屏幕上只有一行提示；本方法是管理弹层，四个格子列出来、选中哪格改哪格。
     * 两者共用同一份 {@link INavBarController} 与同一套重排事务
     * （{@code enterReorderMode} / {@code exitReorderMode}），所以不会出现
     * 「对话框里改了、底栏没跟上」。
     *
     * <p>已经在重排模式时直接复用（不重复进），避免把回滚快照覆盖成当前状态。
     *
     * @return true 表示对话框确实显示了出来
     */
    boolean openReorderDialog() {
        if (controller == null || dockBar == null) {
            return false;
        }
        Activity activity = activityOf(dockBar);
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        if (reorderDialog != null && reorderDialog.isShowing()) {
            return true;
        }
        reorderDialog = new SlotReorderDialog(activity, controller);
        return reorderDialog.show();
    }

    /** 当前对话框是否开着（返回层清单用）。 */
    boolean isReorderDialogShowing() {
        return reorderDialog != null && reorderDialog.isShowing();
    }

    /** 收掉对话框（返回层清单的「关」那一半）。 */
    void dismissReorderDialog(boolean save) {
        if (reorderDialog != null) {
            reorderDialog.dismiss(save);
            reorderDialog = null;
        }
    }

    /** 视图所属的 Activity（对话框要一个真实宿主）。 */
    private static Activity activityOf(android.view.View view) {
        android.content.Context context = view == null ? null : view.getContext();
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) {
                return (Activity) context;
            }
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return null;
    }
}
