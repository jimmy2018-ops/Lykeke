package com.lykeke.launcher.desktop;

import android.app.Activity;

import com.lykeke.launcher.pip.EmbedCardHost;
import com.lykeke.launcher.pip.EmbedCardView;

/**
 *
 * <p><b>为什么单独一类</b>：{@link LauncherActivity} 已经贴着 500 行门槛，
 * 而这两块卡片的接线都是「两个模式视图各建自己的卡 → 事件回传给一个宿主」的同一副骨架。
 * 把两副骨架合成一句构造，桌面就不必记住「壁纸那块叫什么、车辆那块叫什么、
 * 车辆模式的新卡建好了要转给谁」——这三件事只有这里知道。
 *
 * <p><b>不碰内容</b>：小部件的内容归 {@link WidgetHost}（系统里那份唯一的 host view 由它调配，
 * 两块磁贴各建一份会崩），小窗的开关与启动归 {@code EmbedCardHost}。
 * 本类只做装配与转发，与 {@link ThemeHost} / {@link DockHost} 同一分工。
 */
final class DesktopTilesHost implements VehicleModeView.TileCreatedListener {

    private final WidgetHost widgetHost;
    private final EmbedCardHost embedHost;

    private DesktopTilesHost(WidgetHost widgetHost, EmbedCardHost embedHost) {
        this.widgetHost = widgetHost;
        this.embedHost = embedHost;
    }

    /**
     * 装配两块外来内容的全部接线。
     *
     * 桌面用的是<b>同一个</b> {@link EmbedCardHost}：它既管这张小窗卡，
     * 又是「点任何应用图标」的唯一出口（{@code EmbedCardHost#openApp}）。
     * 两处各建一台的后果是「卡片能嵌、点图标却不会嵌」——
     * 何况虚拟屏是系统级资源，两台实例会各占一块屏。
     *
     * @param activity   宿主桌面
     * @param launcher   已安装应用清单来源（小窗选应用用），可为 null
     * @param wallpaper  壁纸模式视图（它建好了自己那块小部件磁贴）
     * @param vehicle    车辆模式视图（两块新卡都由它建，建成后通过本类回调接线）
     * @param embedHost  小窗宿主（桌面那一台，永不为 null）
     * @return 宿主持有的接线对象
     */
    static DesktopTilesHost attach(Activity activity, ILauncherManager launcher,
                                   WallpaperModeView wallpaper, VehicleModeView vehicle,
                                   EmbedCardHost embedHost) {
        WidgetHost widgets = WidgetHost.attach(activity);
        // 壁纸模式那块磁贴构造期就建好了；车辆模式那块要等设计器把出厂隐藏卡铺出来才建，
        // 因此先在车辆模式视图上挂好回调，建出来那一刻再交过去
        widgets.attachTile(wallpaper == null ? null : wallpaper.widgetTile(),
                LauncherMode.MODE_WALLPAPER);
        DesktopTilesHost host = new DesktopTilesHost(widgets, embedHost);
        if (vehicle != null) {
            vehicle.setTileCreatedListener(host);
        }
        return host;
    }


    /** 桌面 onResume：小部件宿主开始听系统变化。 */
    void onResume() {
        widgetHost.onResume();
    }

    /** 桌面 onPause：立刻停监听（老车机省电，不常驻）。 */
    void onPause() {
        widgetHost.onPause();
    }

    /** 桌面 onDestroy：摘监听 + 收弹层，不漏出进程。 */
    void release() {
        widgetHost.release();
        embedHost.release();
    }

    /** 小部件选择器是否开着（宿主的叠加层判定用）。 */
    boolean isWidgetPickerOpen() {
        return widgetHost.isPickerOpen();
    }

    /** 小窗选应用弹层是否开着（宿主的叠加层判定用）。 */
    boolean isEmbedPickerOpen() {
        return embedHost.isPickerOpen();
    }

    /** 快捷菜单「挂载小部件」入口。 */
    void openWidgetPicker() {
        widgetHost.openPicker();
    }

    /**
     * 系统小部件授权页回来了。
     *
     * @param requestCode 宿主透传的请求码
     * @param resultCode  宿主透传的结果码
     * @return true 表示是本模块的请求码，宿主不必再往下传
     */
    boolean onActivityResult(int requestCode, int resultCode) {
        return widgetHost.onActivityResult(requestCode, resultCode);
    }

    @Override
    public void onWidgetTileCreated(WidgetTileView tile) {
        widgetHost.attachTile(tile, LauncherMode.MODE_VEHICLE);
    }

    @Override
    public void onEmbedCardCreated(EmbedCardView card) {
        embedHost.bind(card);
    }
}
