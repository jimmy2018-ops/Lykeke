package com.lykeke.launcher.desktop;

/**
 * 桌面三模式常量（对应 docs/桌面磁贴化架构.md 2 节）。
 *
 * <p>纯常量与合法性校验，不做任何 View 操作；
 * 落盘存取走 {@link ILauncherManager#getLauncherMode()} / {@link ILauncherManager#setLauncherMode(int)}。</p>
 */
public final class LauncherMode {

    /** 壁纸模式：壁纸铺底 + 大字时间 + 磁贴（默认档）。 */
    public static final int MODE_WALLPAPER = 0;

    /** 车辆模式：壁纸底 + 车辆磁贴网格。 */
    public static final int MODE_VEHICLE = 1;

    /** 地图模式：地图底 + 顶部导航条磁贴。 */
    public static final int MODE_MAP = 2;

    private LauncherMode() {
    }

    /**
     * 越界钳制到合法区间：小于 0 回默认壁纸模式，大于上限回地图模式。
     * 落盘前与读取后都要过一次，保证进程里永远拿到合法模式。
     */
    public static int clamp(int mode) {
        if (mode < MODE_WALLPAPER) {
            return MODE_WALLPAPER;
        }
        if (mode > MODE_MAP) {
            return MODE_MAP;
        }
        return mode;
    }
}
