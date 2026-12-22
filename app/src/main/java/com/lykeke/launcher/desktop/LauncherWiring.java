package com.lykeke.launcher.desktop;

import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.amap.AmapBridge;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.navi.AmapTrafficLightSource;
import com.lykeke.launcher.navi.TrafficLightView;
import com.lykeke.launcher.ui.PageNightMode;

/**
 *
 * （门槛 500）——顶在上限上，下一轮任何一行改动都会超标。它同时管三件事：
 * Activity 生命周期、视图查找与装配、输入翻译。本类接走第一件里的「按 id 找控件 +
 * 取进程单例 + 造三模式派生对象 + 建手势宿主」这四小段，它们都只做一次、都在
 * {@code onCreate} 的同步路径上，且没有一处判断业务。
 *
 * <p><b>一个字节的行为都不许变</b>：原 {@code initViews} / {@code initServices} /
 * {@code currentDayNightMode} / {@code wireModeGestures} 四个方法的<b>方法体逐行原样搬过来</b>
 * （连注释一起），调用顺序、null 判据、字段赋值对象一字未改。
 *
 * <p><b>为什么字段跨类直写</b>：装配结果本来就是宿主的字段。本类与宿主同在
 * {@code desktop} 包，宿主把这些字段按包内可见声明、本类直接赋值——于是宿主那边
 * 一行「抄进自己字段」的样板都不用写，也不会把状态对包外裸露。这与
 * {@link LauncherTeardown.Parts} / {@link LauncherBackRouter.Layers} 是同一做法。
 *
 * <p><b>为什么 {@code setupEvents} 不搬</b>：那一段里每一行都是「把某台宿主的装配参数接齐」，
 * 而其中若干处正是外部静态守卫点名要留在宿主里的接线事实（{@code EmbedCardHost.attach(this…)}
 * / {@code commonSettings = CommonSettingsHost.attach(this)} / {@code this::openMusicPage} /
 * {@code dockHost.openReorderDialog()} / {@code setOnShortcutAdd(shortcutHost::openPicker)}）。
 * 搬走它们不会改变运行行为，却会让那些守卫在宿主文件里找不到判据——守卫守的是
 * 「接线在宿主身上」，把它们挪走等于把守的东西挪走。因此这一段留在原处。
 *
 * <p><b>分层</b>：本类是**组合根**——只 import {@code R}、{@code amap}（高德广播桥）、
 * 不 import {@code data} / {@code net}，不落盘、不判系统版本、不碰按键事件。
 */
final class LauncherWiring {

    private final LauncherActivity activity;

    /**
     * @param activity 宿主桌面（取 {@code findViewById} 与 {@code Context}）
     */
    LauncherWiring(LauncherActivity activity) {
        this.activity = activity;
    }

    /** 按 id 找齐视图，并造三个由视图派生的对象（原 {@code initViews} 方法体）。 */
    void wireViews() {
        activity.rootLayout = activity.findViewById(R.id.fl_launcher_root);
        activity.pageOverlay = activity.findViewById(R.id.fl_page_overlay);
        activity.drawerOverlay = activity.findViewById(R.id.fl_drawer_overlay);
        activity.appDrawerView = activity.findViewById(R.id.app_drawer_view);
        activity.modeContainer = activity.findViewById(R.id.fl_mode_container);
        activity.modeWallpaper = activity.findViewById(R.id.view_mode_wallpaper);
        activity.modeVehicle = activity.findViewById(R.id.view_mode_vehicle);
        activity.modeMap = activity.findViewById(R.id.view_mode_map);
        activity.quickMenu = activity.findViewById(R.id.view_quick_menu);
        activity.dockBar = activity.findViewById(R.id.view_dock_bar);
        activity.modeSwitcher = new LauncherModeSwitcher(activity.modeContainer,
                activity.modeWallpaper, activity.modeVehicle, activity.modeMap);
        activity.themeHost = new ThemeHost();
        activity.theme = new LauncherTheme(activity.rootLayout, activity.modeWallpaper,
                activity.modeVehicle, activity.modeMap, activity.appDrawerView,
                activity.themeHost.applier());
        activity.theme.setDock(activity.dockBar);
        // Dock 不在壁纸模式页里，由本页转交过去，采样与取值仍只有 CardBackdropHost 那一处。
        if (activity.modeWallpaper != null) {
            activity.modeWallpaper.setDock(activity.dockBar);
        }
        // 之后每次切档由 LauncherTheme#applyMode 统一重刷（不重启、不重建页面）。
        activity.theme.applySoftGlassLook(currentDayNightMode());
    }

    /**
     * 当前该用哪一档（日间 / 夜间）。
     *
     * <p><b>为什么装配期就能问出档</b>：{@code ThemeApplier} 是进程单例、
     * 构造即存在，且记着最近一次被告知的档位；桌面与工具箱都经它同步档位。
     * 取不到就按<b>日间</b>（冷启动第一帧必须是白的，不许先黑再闪白）。
     *
     * @return {@code 0} 日间 / {@code 1} 夜间
     */
    int currentDayNightMode() {
        return PageNightMode.mode();
    }

    /** 取齐单例、挂导航动作出口、订阅信号（原 {@code initServices} 方法体）。 */
    void wireServices() {
        activity.launcherManager = LauncherManager.getInstance(activity);
        activity.amapBridge = AmapBridge.getInstance(activity);
        activity.keyManager = CustomKeyManager.getInstance(activity);
        // 导航条槽位顺序：domain 层单例，首屏同步读盘，熄火断电不丢
        activity.navBarController = NavBarController.getInstance(activity);
        // 悬浮返回钮、Dock「主页」动作与实体 BACK 最后都走这里
        activity.navBarController.setNavigationTarget(activity.navigationTarget);
        activity.amapBridge.startListening();
        // 视图是 UI 层，按 §1.2.1 不许自己 getInstance 拿实现，取哪个实现收在组合根。
        View trafficLight = activity.findViewById(R.id.traffic_light_card);
        if (trafficLight instanceof TrafficLightView) {
            ((TrafficLightView) trafficLight).setSource(AmapTrafficLightSource.get(activity));
        }
        activity.signals = new LauncherSignalAdapters(
                new LauncherGuideBinder(activity, activity.modeMap, activity.theme,
                        activity.quickMenu),
                activity::onNowPlaying);
        activity.signals.subscribe(activity.amapBridge);
    }

    /**
     * 模式区手势 + 模式切换在 {@link LauncherGestures}，宿主只实现 {@link LauncherGestures.Target}。
     *
     * <p>手势宿主的四个出口（切模式 / 开抽屉 / 开合菜单 / 叠加层是否占着方向键）
     * 全在 {@link LauncherInputRoute}，这里只把那一份 target 与三个动作引用接上。
     */
    void wireModeGestures() {
        activity.gestures = new LauncherGestures(activity, activity.modeContainer,
                activity.modeSwitcher, activity.launcherManager,
                activity.inputRoute.gestureTarget(),
                () -> activity.beginDesignEdit(),
                () -> activity.pages.openWallpaper(),
                () -> QuickActions.launchToolbox(activity));
        activity.gestures.wire();
    }
}
