package com.lykeke.launcher.desktop;

/**
 * 竖直手势路由（ui 层）：把「竖直滑」翻译成「开抽屉 / 切视频 / 什么都不做」。
 *
 * 实机表现回退为 true——原生手势表里根本找不到「下拉」这条（它只把滚轮轴值翻成翻页），
 * 「下拉刷新」这件事本身仍然不做（车机上没有「重新加载这一屏」的语义），
 * 这条约束由 {@code WallpaperVideoSwitch} 自己判「是不是在视频壁纸态」实现，
 * 不再用一刀切的方向拦截来冒充。
 *
 * <p><b>上滑仍保留</b>：下部带上滑开应用抽屉、带外上滑在壁纸模式切视频壁纸。
 *
 * <p>分区判定见 {@link GestureZones}，全工程只有本类一处把「竖直滑」翻成业务动作。
 */
public final class VerticalGestureRouter {

    private final Runnable openDrawer;
    private final WallpaperVideoSwitch videoSwitch;

    /**
     * @param openDrawer  打开应用抽屉的出口，传 null 表示本类不接管开抽屉
     * @param videoSwitch 视频壁纸切换出口，传 null 表示不接管切视频
     */
    public VerticalGestureRouter(Runnable openDrawer, WallpaperVideoSwitch videoSwitch) {
        this.openDrawer = openDrawer;
        this.videoSwitch = videoSwitch;
    }

    /**
     * @param mode         当前模式（{@link LauncherMode#MODE_WALLPAPER} 等）
     * @param up           true = 上滑
     * @param inBottomBand 起手点是否在下部手势带内（由调用方用 {@link GestureZones} 算好）
     * @return 是否认领本笔手势
     */
    public boolean onVerticalGesture(int mode, boolean up, boolean inBottomBand) {
        if (!up && !TouchGestureRules.allowsPullDown()) {
            return false;                   // 规范关闭下拉时整条不认
        }
        if (inBottomBand) {
            if (!up) {
                return false;               // 下部带里下拉：没有对应动作，放行给子视图
            }
            if (openDrawer == null) {
                return false;               // 没挂出口：不认领，别把事件吞掉
            }
            openDrawer.run();               // 优先级最高：下部带上滑只做「开抽屉」
            return true;
        }
        if (mode == LauncherMode.MODE_WALLPAPER) {
            // 只有壁纸模式才轮到「切上一条 / 下一条」，是否真的在视频壁纸由 switchVideo 自己判定
            return videoSwitch != null && videoSwitch.switchVideo(up);
        }
        return false;                       // 其余：车辆 / 地图模式的竖直滑照旧放行
    }
}
