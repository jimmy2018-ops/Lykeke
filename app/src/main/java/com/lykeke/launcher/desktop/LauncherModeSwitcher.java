package com.lykeke.launcher.desktop;

/**
 * 三模式切换的宿主编排（ui 层，从 {@link LauncherActivity} 抽出的纯视图逻辑）。
 *
 * <p>干两件事，都只碰视图、不碰存储也不碰信号：
 * <ol>
 *   <li>把「当前模式」落到三个模式视图的激活态与容器滚动位置上；</li>
 *   <li>把初始焦点交给当前模式的首块可见磁贴（无触摸屏车机的旋钮落点）。</li>
 * </ol>
 *
 * <p><b>为什么单独一类</b>：{@link LauncherActivity} 已贴单文件行数上限，
 * 这段逻辑与桌面其余职责（Dock / 抽屉 / 叠层 / 手势）无关，抽出来更清楚，
 * 也让 Activity 留出改动余量。
 *
 * <p><b>不在这里起车辆信号</b>：{@code vehicle.setActive(true)} 只记「宿主要车辆模式」，
 * OBD 蓝牙与 4 条轮询由 {@link VehicleModeView} 在页面真可见、首帧之后自己起。
 * 冷启动（落盘模式就是车辆）因此只恢复「哪一页可见」，不进启动路径。
 */
final class LauncherModeSwitcher {

    private final ModeSwipeContainer container;
    private final WallpaperModeView wallpaper;
    private final VehicleModeView vehicle;
    private final MapModeView map;

    LauncherModeSwitcher(ModeSwipeContainer container, WallpaperModeView wallpaper,
                         VehicleModeView vehicle, MapModeView map) {
        this.container = container;
        this.wallpaper = wallpaper;
        this.vehicle = vehicle;
        this.map = map;
    }

    /** 切到指定模式：容器滚到对应页，三个模式视图按互斥置激活态，焦点落首块磁贴。 */
    void apply(int mode) {
        int safeMode = LauncherMode.clamp(mode);
        container.setMode(safeMode);
        wallpaper.setActive(safeMode == LauncherMode.MODE_WALLPAPER);
        vehicle.setActive(safeMode == LauncherMode.MODE_VEHICLE);
        map.setActive(safeMode == LauncherMode.MODE_MAP);
        focus(safeMode);
    }

    /** 只把焦点交给指定模式的磁贴（不改模式、不落盘），Dock「主页」等场景复用。 */
    void focus(int mode) {
        int safeMode = LauncherMode.clamp(mode);
        if (safeMode == LauncherMode.MODE_VEHICLE) {
            vehicle.requestInitialFocus();
        } else if (safeMode == LauncherMode.MODE_MAP) {
            map.requestInitialFocus();
        } else {
            wallpaper.requestInitialFocus();
        }
    }
}
