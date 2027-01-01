package com.lykeke.launcher.desktop;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.music.NowPlaying;
import com.lykeke.launcher.music.PlayingListener;
import com.lykeke.launcher.pip.EmbedCardHost;
import com.lykeke.launcher.safety.SafeModeBanner;
import com.lykeke.launcher.volume.VolumeDialogHost;

/**
 * 车机桌面：三模式磁贴容器（壁纸 / 车辆 / 地图）+ Dock 栏（快捷按钮段 + 媒体信息段）
 * + 快捷菜单调度 + 应用抽屉与全屏页入口 + 悬浮球启停。
 *
 * <p>模式与磁贴显隐落盘走 {@link LauncherManager}（持久化业务层），
 * 快捷动作统一走 {@link QuickActions}，全屏页宿主在 {@link LauncherPages}，
 * 快捷菜单动作转发在 {@link QuickMenuHost}，应用清单弹层在 {@link AppPickerHost}，
 * 本类只做视图组装、回调转发与按键路由，不含领域逻辑。
 *
 * {@link LauncherNavigation}（返回策略 + 悬浮返回钮按层显隐）、
 * {@link LauncherGestures}（模式区手势 + 模式切换 + 长按进编辑）、
 * {@link LauncherTeardown}（销毁清账清单）。本类只留「装配 + 转发」。
 *
 * 装配时把 `navBarController` 与快捷行传进去（见 {@code onCreate} 里的 `wireDockBar` 之后）。
 *
 * 各自成规模的代码，<b>方法体逐行原样搬移、零行为变化</b>：
 * <ul>
 *   <li>{@link LauncherWiring}——按 id 找控件 + 取进程单例 + 造三模式派生对象 + 建手势宿主；</li>
 *   <li>{@link LauncherInputRoute}——按键 / 菜单 / 手势 / 歌词舞台 / 触摸导航 / 音量弹层
 *       与 BACK 层清单的各个判据。</li>
 * </ul>
 * 本类留下的正是它独有的三样：<b>生命周期编排、全部宿主装配的接线事实、
 * 收桌面的共用落点</b>。装配那一段（{@code setupEvents} / {@code wireQuickMenu} /
 * {@code wireDockBar}）刻意不搬：外部静态守卫点名要在这里读到那些接线。
 *
 * 本类不再自己持有 {@code DockBarController}。
 */
public class LauncherActivity extends ImmersiveActivity {

    LauncherWiring wiring;
    LauncherInputRoute inputRoute;

    // ---------------- 视图（{@link LauncherWiring#wireViews} 按 id 装配） ----------------
    FrameLayout rootLayout;
    FrameLayout pageOverlay;
    FrameLayout drawerOverlay;
    AppDrawerView appDrawerView;
    ModeSwipeContainer modeContainer;
    WallpaperModeView modeWallpaper;
    VehicleModeView modeVehicle;
    MapModeView modeMap;
    LauncherModeSwitcher modeSwitcher;
    QuickMenuView quickMenu;
    DockBarView dockBar;
    LauncherTheme theme;
    ThemeHost themeHost;

    // ---------------- 服务与宿主（装配在 onCreate / setupEvents） ----------------
    LauncherManager launcherManager;
    AmapBridge amapBridge;
    CustomKeyManager keyManager;
    LauncherPages pages;
    NavBarController navBarController;
    DockHost dockHost;
    /** 底栏应用槽位与桌面快捷方式共用一个弹层实现，各自一份清单来源。 */
    AppPickerHost dockAppHost;
    AppPickerHost shortcutHost;

    /**
     * 壁纸模式「显示桌面快捷方式」开关（出厂隐藏）。
     *
     * <p>建在 {@link #setupEvents()} 里、{@code wireQuickMenu()} 之前——快捷菜单那一路要读它
     * 决定「点『桌面快捷方式』时要不要先替用户把开关打开」。字段形式而不是局部变量，
     * 是因为 {@code wireQuickMenu()} 与 {@code wireDockBar()} 两个方法都要它。
     */
    DesktopShortcutVisibility shortcutsVisible;
    AppDrawerHost appDrawerHost;
    DesignerHost designerHost;
    DesktopTilesHost tilesHost;  // 小部件卡 + 他 App 小窗卡（早期迭代合并）：装配在 DesktopTilesHost
    /** 首帧后才开始的六件重活，见 {@link LauncherDeferredStart}。 */
    LauncherDeferredStart deferredStart;
    DayNightHost dayNightHost;
    LauncherGestures gestures;
    OpenIntentHost openIntentHost;
    LauncherNavigation navigation;
    DesktopMusicHost musicHost;
    CommonSettingsHost commonSettings;
    FirstRunHintHost firstRunHintHost;
    FloatBallPermissionHintHost floatBallHintHost;
    LyricStageHost lyricStageHost;

    /**
     *
     * <p>装配点与显隐都在 {@link ScreensaverHost}，本类只做三处一行转发：
     * 时间点了开、{@code onPause} 退、{@code onDestroy} 摘。
     */
    ScreensaverHost screensaver;

    /**
     *
     * <p>它是桌面根容器里的<b>顶层浮层</b>（§4A.4 允许的两条路之一），不占版面、
     * 不触发 4→3 卡重排。装配在 {@code setupEvents} 末段、Dock 之后——
     * 它要读 Dock 的实测矩形来定位（同宽 / 贴住 / 同高，§4A.3）。
     *
     * <p><b>开关关着（出厂默认）时是一个空壳</b>：{@code AlertBandHost#attach} 第一句
     * 见到 {@code AlertFeature.enabled()==false} 就返回不建视图的实例，
     * 本类照常持有它，各处调用都是安全空操作——桌面行为与本功能加入之前一字不差。
     */
    AlertBandHost alertBand;

    /** 信号订阅（高德广播 + 播放态）：翻译细节在 {@link LauncherSignalAdapters}。 */
    LauncherSignalAdapters signals;

    /**
     *
     * 「整屏内嵌壳」。四个应用入口（抽屉 / 底栏槽位 / 桌面快捷方式 / 最近任务页）
     * 全走 {@link #openApp(String)}，于是不会出现「抽屉里能嵌、Dock 上不能嵌」
     * 这种只在一处复现的差异。
     *
     * <p><b>能嵌就嵌、嵌不进去自动整屏打开</b>：整屏那一半仍落在
     * {@code LauncherManager#launchApp}（最近任务历史的唯一记录点）。
     */
    EmbedCardHost embedHost;

    /**
     *
     * <p><b>为什么在首帧之后才建</b>：它要装一个 {@code BroadcastReceiver} 并建一份记忆表
     * （一次键值读取）。插盘不是启动路径上会发生的事，冷启动没有理由为它付成本——
     * 与 {@link LauncherDeferredStart} 那六件事同一口径，装配点也在那里。
     */
    UsbStickHost usbStickHost;

    /**
     *
     * <p>装载清单、包变更刷新与四条动作路由全收在 {@link AppContainerHost}；
     * 本类只持引用、在生命周期里各调一句。首帧后的扫盘挂在
     * {@link LauncherDeferredStart}（与抽屉扫盘同一条路，启动路径不付成本）。
     */
    AppContainerHost appContainerHost;

    /**
     *
     * <p>用 {@code Dialog} 承载而不是悬浮窗：不需要 {@code SYSTEM_ALERT_WINDOW}，
     * 也不会飘在别的应用（导航）上面；关掉即彻底消失，不残留窗口。
     * 它挂在桌面自己的 Activity 上，因此<b>不会</b>顶掉设置页 / 设计器——
     * 那几层是桌面内部的视图叠加，从来没被销毁过。
     */
    final VolumeDialogHost volumeHost = new VolumeDialogHost(this);

    final Handler mainHandler = new Handler(Looper.getMainLooper());

    /**
     * 翻成真实视图操作。两处都复用既有出口：返回走 {@link #handleBack()}（与实体 BACK 同策略），
     * 回桌面走 {@link #closeDockOverlays()}（与 Dock「主页」同一条路）。
     */
    final NavBarController.NavigationTarget navigationTarget =
            new NavBarController.NavigationTarget() {
                @Override
                public boolean onBackRequested() {
                    return handleBack();
                }

                @Override
                public boolean onHomeRequested() {
                    closeDockOverlays();
                    return true;
                }
            };

    // ---------------- 生命周期 ----------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_launcher);
        wiring = new LauncherWiring(this);
        inputRoute = new LauncherInputRoute(this);
        wiring.wireViews();
        wiring.wireServices();
        musicHost = new DesktopMusicHost(this);
        pages = new LauncherPages(this, pageOverlay, musicHost);
        pages.attachHost(this::syncBackButton, modeContainer);
        openIntentHost = OpenIntentHost.attach(
                () -> pages.openMusic(), this::openAppDrawer, this::requestModeSwitch);
        setupEvents();
        updateDayNightTheme();
        // 启动即读落盘模式：熄火断电后仍是用户最后选的那个
        modeSwitcher.apply(launcherManager.getLauncherMode());
        openIntentHost.consume(getIntent());
        startDayNightLater();
        deferredStart = new LauncherDeferredStart(this, mainHandler,
                () -> {
                    appDrawerHost.loadApps();
                    if (appContainerHost != null) appContainerHost.loadApps();
                },
                weather -> modeWallpaper.updateWeather(weather));
        deferredStart.start();
        // 首次启动的每一毫秒都要花在能看到的东西上），且只弹一次、落盘可回读。
        // 整屏三页引导已删；唯一保留的是「不是默认桌面」这一条轻提示
        AfterFirstFrame.runOnce(this, new Runnable() {
            @Override
            public void run() {
                if (firstRunHintHost != null) {
                    firstRunHintHost.showIfFirstRun();
                }
                // 两条一起在屏上时顺序固定，不随调用先后跳动。
                if (floatBallHintHost != null) {
                    floatBallHintHost.showIfNeeded();
                }
            }
        });
        // 才显示一行提示 + 一个「继续启动」；按钮的出口是 LauncherApp 那条唯一的启动编排，
        // 本类不自己拉服务，也不碰 keepalive/。
        SafeModeBanner.attach(this, R.id.fl_safe_mode_host, () -> {
            SafeModeBanner.hide(this, R.id.fl_safe_mode_host);
            com.lykeke.launcher.LauncherApp.resumeAfterSafeMode(
                    (com.lykeke.launcher.LauncherApp) getApplication());
        });
    }

    private void setupEvents() {
        // 一处装配、一个实例：它既管他 App 小窗卡，又是四个入口共用的 openApp。
        // 整屏打开那一路仍走 LauncherManager#launchApp（最近任务历史的唯一记录点）。
        embedHost = EmbedCardHost.attach(this, launcherManager,
                (pkg) -> launcherManager != null && launcherManager.launchApp(this, pkg, null));
        pages.setAppOpener(this::openApp);
        appDrawerHost = AppDrawerHost.attach(this, drawerOverlay, appDrawerView,
                launcherManager, pages, (pkg) -> openApp(pkg));
        // 快捷菜单那几行转发到的就是它；首启提示宿主只要 Dock 引用，一起在这里建
        commonSettings = CommonSettingsHost.attach(this);
        // 设置页里切了「显示桌面快捷方式」之后，壁纸模式那一段要立即跟上（无需重启）。
        // 判定本身就是同一个单例，这里只是催一次重算。
        commonSettings.setOnShortcutsVisibilityChanged(
                visible -> {
                    if (modeWallpaper != null) modeWallpaper.refreshShortcutsVisibility();
                });
        // 显示开关与清单同一个单例入口：设置页与桌面读的是同一份落盘
        shortcutsVisible = DesktopShortcuts.visibilityInstance(this);
        firstRunHintHost = new FirstRunHintHost(this, dockBar);
        // 新装且还不是默认桌面时两条都该出现，所以它自己抬一个条身坐在上面（见宿主注释）。
        floatBallHintHost = new FloatBallPermissionHintHost(this, dockBar);
        wireQuickMenu();
        new NaviQuickHost(this, com.lykeke.launcher.domain.CapabilityGate.getInstance())
                .attach(quickMenu);
        // 投屏编排 + 投屏开关的注入，装配细节都在 KeyActionHost；返回的开关出口给三指横滑用
        // （同一个实例，三指与方控不会各记一份 casting）
        com.lykeke.launcher.domain.INaviCastSwitch castSwitch = KeyActionHost.attach(this,
                keyManager, amapBridge,
                com.lykeke.launcher.domain.CapabilityGate.getInstance());
        wireDockBar();
        // 磁贴设计器：覆盖层挂在桌面根容器上，配置入口在快捷菜单里，按当前模式接壁纸 / 车辆视图。
        designerHost = new DesignerHost(this, rootLayout, modeWallpaper, modeVehicle,
                navBarController, dockBar == null ? null : dockBar.quickSlotRow(),
                this::syncBackButton);
        wiring.wireModeGestures();
        if (gestures != null) gestures.setNaviCastSwitch(castSwitch);
        modeWallpaper.setMusicOpenListener(() -> pages.openMusic());
        modeWallpaper.setWeatherDetailListener(() -> pages.openWeatherDetail(modeWallpaper.weather()));
        Runnable openTireSettings = () -> commonSettings.openTireSettings();
        modeWallpaper.setTireSettingsListener(openTireSettings);
        modeVehicle.setTireSettingsListener(openTireSettings);
        modeWallpaper.setVehicleControlListener(
                VehicleControlActions.create(this, commonSettings));
        modeWallpaper.bindMusicSourceHost(musicHost.sourceHost());
        inputRoute.wireLyricStage();
        inputRoute.wireNavTouch();
        // 「查看」的出口是车辆模式页（告警详情：胎压四轮值就在那一页的胎压卡上）。
        alertBand = AlertBandHost.attach(this, rootLayout, dockBar,
                () -> requestModeSwitch(LauncherMode.MODE_VEHICLE));
        // 退出只有屏保层自己那一个出口，本类不另接一遍按键。
        screensaver = ScreensaverHost.attach(this, rootLayout);
        modeWallpaper.clockTap().setAction(v -> {
            if (screensaver != null) {
                screensaver.show();
            }
        });
        appContainerHost = AppContainerHost.attach(this, modeWallpaper.appContainer(),
                launcherManager, this::openApp, this::syncBackButton);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // 顺序固定：音乐 → 抽屉 → 模式，反了会让开放服务的切模式被 HOME 分支改写回壁纸
        if (openIntentHost != null && openIntentHost.consume(intent)) return;
        // 实体 HOME 键：系统会把桌面重新置顶并回调这里，回壁纸模式（不弹菜单）
        if (intent != null && intent.hasCategory(Intent.CATEGORY_HOME)) {
            requestModeSwitch(LauncherMode.MODE_WALLPAPER);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (tilesHost != null && tilesHost.onActivityResult(requestCode, resultCode)) return;
        if (!pages.onActivityResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override
    protected void onDestroy() {
        if (alertBand != null) {
            alertBand.release();
            alertBand = null;
        }
        if (screensaver != null) {
            screensaver.release();
            screensaver = null;
        }
        inputRoute.releaseNavTouch();
        inputRoute.releaseLyricStage();
        // 忘放不会自己消失，会一直挂到进程死（那是系统资源，不是本应用的 view）。
        if (embedHost != null) {
            embedHost.release();
            embedHost = null;
        }
        if (usbStickHost != null) {
            usbStickHost.stop();
            usbStickHost = null;
        }
        if (dockHost != null) {
            dockHost.release();
            dockHost = null;
        }
        if (appContainerHost != null) {
            appContainerHost.release();
            appContainerHost = null;
        }
        // 清账清单在 LauncherTeardown：顺序与理由写在那边的类注释里
        LauncherTeardown.release(new LauncherTeardown.Parts(this, amapBridge, signals,
                theme, dayNightHost, deferredStart, keyManager, tilesHost, mainHandler),
                () -> TireHost.get(this).stopAll());
        signals = null;
        deferredStart = null;
        if (musicHost != null) {
            musicHost.release();
            musicHost = null;
        }
        super.onDestroy();
    }

    // ---------------- 按键路由 ----------------

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return inputRoute.handleKeyDown(keyCode, event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return inputRoute.handleKeyUp(keyCode, event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (handleBack()) return;
        super.onBackPressed();
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        return (navigation != null && navigation.dispatchEdgeBack(e)) || super.dispatchTouchEvent(e);
    }

    /** 统一的 BACK 策略：层清单与优先级都在 {@link LauncherNavigation}（唯一出口）。 */
    boolean handleBack() {
        return inputRoute != null && inputRoute.handleBack();
    }

    /**
     * 把当前视图对象翻译成路由要的「判定 + 关闭」两组函数（层清单只有这一份）。
     *
     * {@link LauncherBackRouter.Layers} 各字段头上——那里才是「这一层是什么」的正文。
     *
     * 判据必须与 {@link LauncherBackRouter#handle()} 用同一份——留在这里，
     * 「哪几层、什么顺序」在这一个方法里一眼看完。
     */
    LauncherBackRouter.Layers backLayers() {
        return new LauncherBackRouter.Layers(
                // 它是桌面之上的浮层，用户看到的最靠近自己的一层；排第一层意味着第一下 BACK
                // 只收带（焦点回 Dock 最后一站），第二下才轮到下面的层次。
                () -> alertBand != null && alertBand.bandVisible(),
                () -> {
                    if (alertBand != null) {
                        alertBand.retractBand();
                    }
                },
                inputRoute::isReordering, inputRoute::cancelReordering,
                () -> designerHost != null && designerHost.isTileEditing(),
                () -> designerHost.endEdit(false),
                () -> designerHost != null && designerHost.isDockEditing(),
                () -> designerHost.endDockEdit(false),
                inputRoute::isLyricStageShowing, inputRoute::closeLyricStage,
                inputRoute::isContextMenuOpen, inputRoute::dismissContextMenu,
                () -> quickMenu != null && quickMenu.isShowing(),
                () -> quickMenu.hide(),
                inputRoute::isVolumePanelShowing, inputRoute::closeVolumePanel,
                inputRoute::isGuideOpen, inputRoute::closeGuide,
                () -> drawerOverlay != null && drawerOverlay.getVisibility() == View.VISIBLE,
                () -> appDrawerHost.close(),
                () -> pages != null && pages.isPageOpen(), () -> pages.closeTopPage(),
                () -> embedHost != null && embedHost.isEmbedded(), () -> hideEmbed()).withAppContainer(inputRoute::isAppContainerExpanded, inputRoute::collapseAppContainer);
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateDayNightTheme();
        if (deferredStart != null) deferredStart.refreshWeather();   // 回前台补一次最新天气
        if (modeWallpaper.columns().syncFromSettings()) {
            modeWallpaper.rearrange();
        }
        modeWallpaper.refreshClock();
        modeWallpaper.updateNowPlaying(PlayingListener.current());
        if (dockHost != null) dockHost.onResume(PlayingListener.current());
        // 从系统卸载器 / 系统设置回来：应用可能已被卸掉，抽屉开着就重载列表
        inputRoute.refreshDrawerIfOpen();
        if (appContainerHost != null) appContainerHost.loadApps();
        // 没有任何一处会再叫它——这里重判一次授权，给到了就立刻把球与桌宠拉回来。
        // 幂等（已在屏时只是把服务再叫一遍），关着球时什么都不做。
        com.lykeke.launcher.floatball.FloatBallSwitch.restartAfterGrant(this);
        //
        // **为什么在这**：焦点可能在桌面卡片、Dock、抽屉、快捷菜单、页面板之间来回走，
        // 每一处各挂一个 `setOnFocusChangeListener` 一定漏得掉（新增控件忘了挂），
        // 而且会覆盖控件自己的回调。`OnGlobalFocusChangeListener` 是整棵树上的一次订阅。
        com.lykeke.launcher.ui.GlassFocusGlow.watch(getWindow().getDecorView());
        com.lykeke.launcher.ui.GlassFocusGlow.refresh(getWindow().getDecorView());
        resumeAfterFirstFrame();
    }

    /**
     * {@link #onResume} 里那两件「首帧看不见」的活，推到第一帧之后再做：小部件监听
     * 要读 {@code AppWidgetManager} 并逐个小部件建宿主视图，副屏歌词要去找副屏并建悬浮窗。
     */
    private void resumeAfterFirstFrame() {
        AfterFirstFrame.runOnce(this, () -> {
            if (tilesHost != null) tilesHost.onResume();
            // 先立歌词意愿，再按开关挂皮肤：皮肤挂上时才能正确判断是否该让位
            // 并抑制歌词窗（反过来则歌词后加窗压在皮肤上）。
            com.lykeke.launcher.cluster.ClusterLyricOverlay.show(this);
            com.lykeke.launcher.cluster.skin.ClusterSkinOverlay.applyEnabled(this);
            // 而插盘不发生在冷启动路径上（理由见字段处注释）。
            if (usbStickHost == null) {
                usbStickHost = new UsbStickHost(this,
                        com.lykeke.launcher.data.DiagnosticExporter.worker(), () -> musicHost);
                usbStickHost.start(com.lykeke.launcher.domain.CapabilityGate
                        .getInstance().sdkInt());
            }
        });
    }

    @Override
    protected void onPause() {
        // 桌面不在前台时撤掉副屏歌词：别在仪表盘上留一条过期的歌词行
        com.lykeke.launcher.cluster.ClusterLyricOverlay.hide();
        // 皮肤同样跟着走：撤窗即停跟随，不留后台取词与广播监听
        com.lykeke.launcher.cluster.skin.ClusterSkinOverlay.hide();
        if (screensaver != null) {
            screensaver.onPause();
        }
        // 小部件宿主立刻停监听：与 onResume 成对，不留常驻注册
        if (tilesHost != null) tilesHost.onPause();
        super.onPause();
    }

    // ---------------- 快捷菜单 / 底栏 ----------------

    /**
     * 菜单动作出口：转发细节在 {@link QuickMenuHost}（不占本类行数预算）。
     *
     * <p>「设置」开本应用的工具箱而不是系统设置：车机固件常把系统设置裁掉，
     * 点了没反应才是用户反馈的「进不去」；系统设置放工具箱里当二级入口。
     * 「编辑布局」的对象是当前模式的磁贴版式；地图模式只有一块导航卡，不支持编辑。
     */
    private void wireQuickMenu() {
        // 否则按层清单刷新的返回钮会一直亮着——用户看到的就是「返回箭头不会消失」。
        // 这一句与 toggleQuickMenu() 里那次 syncBackButton 不是重复：那条管「宿主发起的开合」，
        // 这条管「菜单自己发起的收起」，两条入口都在，判据仍是同一个 hasOpenLayer()。
        quickMenu.setOnHideListener(this::syncBackButton);
        QuickMenuHost.attach(quickMenu,
                this::openAppDrawer,
                () -> beginDesignEdit(),
                () -> designerHost.beginDockEdit(),
                () -> dockHost.beginReorder(),
                () -> dockAppHost.openPicker(),
                () -> dockHost.openReorderDialog(),
                () -> openShortcutPicker(shortcutsVisible),
                () -> tilesHost.openWidgetPicker(),
                () -> pages.openRecentTasks(),
                () -> QuickActions.launchToolbox(this),
                () -> commonSettings.openDayNight(),
                () -> commonSettings.openCloudSettings(),
                this::openVolumePanel,
                () -> commonSettings.openUsageGuide());
    }

    /** 底栏应用槽位段 + 桌面快捷方式。 */
    private void wireDockBar() {
        // 与三模式的卡片同一套外观，同一次装配里刷齐，不留「卡片是新的、底栏是旧的」。
        if (dockBar != null) {
            dockBar.setSoftGlassLook(wiring.currentDayNightMode());
        }
        // 两处清单各用独立落盘 key（dock_app_slots / desktop_shortcuts），互不覆盖。
        // 装 / 卸广播的挂与摘跟着 Dock 的生命周期走（不在这里另调，免得漏一句）
        dockHost = DockHost.attach(this, dockBar, navBarController, DockAppSlots.getInstance(this),
                PlayingListener.current(), this::closeDockOverlays, this::openMusicPage,
                this::toggleQuickMenu, this::openAppDrawer);
        dockAppHost = AppPickerHost.attachDock(this, dockBar, launcherManager,
                DockAppSlots.getInstance(this), this::openApp);
        final DesktopShortcuts shortcuts = DesktopShortcuts.getInstance(this);
        // 壁纸模式的快捷方式段出厂隐藏（见 DesktopShortcutVisibility）：这里注入的是
        // **判定**而不是值，于是设置页改了开关之后，桌面下一次 syncSmallRow() 读到的
        // 就是新值——不需要重启，也不用宿主再搬一遍。
        modeWallpaper.setShortcutsVisibility(new java.util.concurrent.Callable<Boolean>() {
            @Override
            public Boolean call() {
                return shortcutsVisible.isVisible();
            }
        });
        modeWallpaper.bindShortcuts(shortcuts);
        shortcutHost = AppPickerHost.attach(this, launcherManager, AppPickerSource.of(shortcuts),
                this::openApp);
        modeWallpaper.setOnShortcutActivate(shortcutHost::onActivate);
        modeWallpaper.setOnShortcutAdd(shortcutHost::openPicker);
        // 第三方小部件 + 他 App 小窗：装配与接线全在 DesktopTilesHost，
        tilesHost = DesktopTilesHost.attach(this, launcherManager, modeWallpaper, modeVehicle,
                embedHost);
    }

    /**
     * 快捷菜单的「桌面快捷方式」出口。
     *
     * <p><b>隐藏状态下不能是死路</b>：这一段出厂隐藏，用户从菜单点进来是要「配快捷方式」，
     * 若只开选择器、配完回来屏幕上什么都没有，那就是一条死路（也会被读成「加了但不生效」）。
     * 所以先替用户把显示开关打开、让桌面立即跟上，再开选择器——顺序不能反。
     *
     * <p>开关已经是开的就什么都不多做（幂等），直接落到选择器上。
     *
     * @param visible 显示开关（与设置页同一份落盘）；null 时只开选择器
     */
    private void openShortcutPicker(DesktopShortcutVisibility visible) {
        if (visible != null && !visible.isVisible()) {
            visible.show();
            // 落盘之后立刻重算一次：用户配完关掉弹层回来就能看到那一段
            if (modeWallpaper != null) modeWallpaper.refreshShortcutsVisibility();
        }
        if (shortcutHost != null) shortcutHost.openPicker();
    }

    /**
     * 会自动退回整屏打开；它再失败返回 false，由调用方决定怎么提示。
     *
     * @param packageName 目标包名
     * @return true 表示用户已经能看到那个应用
     */
    boolean openApp(String packageName) {
        if (embedHost == null) {
            return launcherManager != null && launcherManager.launchApp(this, packageName, null);
        }
        boolean opened = embedHost.openApp(packageName);
        syncBackButton();
        return opened;
    }

    /**
     * Dock「主页」动作：先收起所有叠加层，再按与实体 HOME 键<b>同一条</b>判定回首页。
     *
     * 从不改模式，于是在车辆页 / 地图页点底栏「主页」屏幕上什么都不变（用户实报
     * 「主页键没用」）。现在两个入口共用同一条判定。
     * 先收叠加层再判页，顺序不能反——叠加层开着时判定读到的是它底下的模式。
     */
    void closeDockOverlays() {
        hideEmbed();            // 早期迭代：底栏「主页」也能退出内嵌
        if (modeWallpaper != null) modeWallpaper.appContainer().collapse();
        appDrawerHost.close();
        pages.closeTopPage();
        quickMenu.hide();
        syncBackButton();
        inputRoute.handleHomeKey();
        modeSwitcher.focus(launcherManager.getLauncherMode());
    }

    /** 收起内嵌（若真嵌着），幂等。四个退出路径的共用落点。 */
    void hideEmbed() {
        if (embedHost != null) embedHost.hide();
    }

    /** 播放态 → 壁纸播放磁贴 + Dock 媒体格（信号适配器的出口）。 */
    void onNowPlaying(NowPlaying now) {
        modeWallpaper.updateNowPlaying(now);
        if (dockHost != null) dockHost.bindMedia(now);
    }

    // ---------------- 转发给输入翻译层（本类只留一行，逻辑在那边） ----------------

    void beginDesignEdit() {
        inputRoute.beginDesignEdit();
    }

    void requestModeSwitch(int mode) {
        inputRoute.requestModeSwitch(mode);
    }

    void toggleQuickMenu() {
        inputRoute.toggleQuickMenu();
    }

    void openAppDrawer() {
        inputRoute.openAppDrawer();
    }

    void openMusicPage() {
        inputRoute.openMusicPage();
    }

    void openVolumePanel() {
        inputRoute.openVolumePanel();
    }

    void syncBackButton() {
        inputRoute.syncBackButton();
    }

    // ---------------- 日夜调度接线 ----------------

    /** 日夜调度延迟到首帧画完之后：启动路径上不碰闹钟与传感器服务。 */
    private void startDayNightLater() {
        dayNightHost = DayNightHost.attach(this, theme);
    }

    /**
     * 高德广播优先，未收到广播按系统时钟算日夜档（onCreate / onResume 各一次）。
     *
     * <p>只走 {@code follow}：它内部会先把 -1（未收到广播）解析成按系统时钟算的真档；
     */
    private void updateDayNightTheme() {
        int mode = amapBridge.getCurrentDayNightMode();
        theme.follow(mode);
        if (quickMenu != null) quickMenu.setDayNightMode(mode);
        // #108：窗口级亮度挂在这次窗口的属性上，切走应用 / 系统弹过亮度面板后会被重置，
        // 每次回前台重贴一次；不重贴就退化成系统背光（界面还是夜间档、屏幕却亮得像白天）。
        theme.reapplyBrightness();
    }
}
