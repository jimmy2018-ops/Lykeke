package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.DesignerController;
import com.lykeke.launcher.designer.DockDesigner;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.ui.PageNightMode;

/**
 * 桌面设计器宿主编排（ui 层）。
 *
 * <p>把「编辑覆盖层 ↔ domain 设计器 ↔ 桌面磁贴视图」三件事从 {@link LauncherActivity}
 * 里抽出来，桌面本身只保留一句构造与弹层里的一个入口，与 {@link NavBarHost} 同一分工。
 *
 * <p>职责边界：配置的唯一真相在 {@link IDesignerController}，本类不读不写存储；
 * 只负责把覆盖层挂到桌面根容器、按当前桌面模式接对应的磁贴容器、把退出结果提示给用户、
 * 把焦点还给桌面。
 *
 * <p><b>按模式接</b>：壁纸模式接 {@link WallpaperModeView}，车辆模式接 {@link VehicleModeView}，
 * 两者都是 {@code ViewGroup}，覆盖层按 {@link TileTag} 遍历子 View 取几何，不认视图类型。
 * 地图模式只有一块导航卡，不做设计器——入口处直接提示「地图模式不支持编辑」，
 * 不切模式、不进编辑态。
 *
 * <p><b>编辑态不切模式</b>：编辑中途切桌面模式会让回滚快照与真实布局错位，
 * 所以编辑期间 {@link #canSwitchMode()} 为 false，宿主据此拦住手势 / 方向键 / 弹层的模式切换。
 *
 * <p>无触摸屏：入口在快捷菜单里（方向键可达），覆盖层自己持有焦点，
 * 上下选磁贴、左右换位、确认键切显隐、返回键放弃，全程不需要触摸。
 */
public final class DesignerHost implements DesignerOverlayView.OnDesignerListener {

    private final Activity activity;
    private final WallpaperModeView wallpaper;
    private final VehicleModeView vehicle;
    private final DesignerOverlayView overlay;

    private final INavBarController navBar;

    /** Dock 快捷行：槽位视图容器，Dock 编辑层按它的子视图取几何。 */
    private final DockQuickSlotRow dockQuickRow;

    private DockDesignerLayer dockLayer;

    private final Runnable refresh;

    /** 当前接入覆盖层的磁贴容器；null 表示还没进过编辑态。 */
    private ViewGroup boundContainer;

    /**
     * 建好覆盖层并挂到桌面根容器上（初始不可见）。可重复构造，但会叠出第二个覆盖层。
     *
     * @param activity      宿主 Activity，仅用于提示与取应用 Context
     * @param root          覆盖层挂载点，应为铺满屏幕的桌面根容器
     * @param wallpaper     壁纸模式视图：壁纸模式的磁贴排布与高亮框坐标取自它
     * @param vehicle       车辆模式视图：车辆模式的磁贴排布与高亮框坐标取自它
     * @param navBar        Dock 槽位来源（{@link INavBarController}），可为 null（则 Dock 不可编辑）
     * @param dockQuickRow  Dock 快捷行，可为 null（则 Dock 编辑层只画标题、不框槽位）
     * @param refreshBack   叠加层状态变化后刷新返回钮的出口；可为 null（单测 / 无返回钮）
     */
    public DesignerHost(Activity activity, ViewGroup root,
                        WallpaperModeView wallpaper, VehicleModeView vehicle,
                        INavBarController navBar, DockQuickSlotRow dockQuickRow,
                        Runnable refreshBack) {
        this.activity = activity;
        this.wallpaper = wallpaper;
        this.vehicle = vehicle;
        this.navBar = navBar;
        this.dockQuickRow = dockQuickRow;
        this.refresh = refreshBack;
        IDesignerController controller = DesignerController.getInstance(activity);
        wallpaper.bindDesigner(controller);
        vehicle.bindDesigner(controller);
        this.overlay = new DesignerOverlayView(activity);
        overlay.setOnDesignerListener(this);
        overlay.setVisibility(View.GONE);
        root.addView(overlay, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /**
     *
     * @see #DesignerHost(Activity, ViewGroup, WallpaperModeView, VehicleModeView,
     *      INavBarController, DockQuickSlotRow, Runnable)
     */
    public DesignerHost(Activity activity, ViewGroup root,
                        WallpaperModeView wallpaper, VehicleModeView vehicle,
                        INavBarController navBar, DockQuickSlotRow dockQuickRow) {
        this(activity, root, wallpaper, vehicle, navBar, dockQuickRow, null);
    }

    /**
     *
     * <p><b>可编辑哪几格由本类算</b>：Dock 快捷行会跳过音乐槽（由媒体宽格承担），
     * 因此「看得见的槽位」不等于「全部槽位」。这里按 {@code DockQuickSlotRow.visibleSlots}
     * 同一口径取一遍，再交给 Dock 编辑层——两处若各算一遍，选中框会落到看不见图标的那一格上。
     *
     * <p><b>与磁贴编辑互斥</b>：磁贴编辑开着时直接返回 false，提示用户先退出，
     * 不让两层叠着抢同一套方向键。
     *
     * @return true 表示确实进入了 Dock 编辑态
     */
    public boolean beginDockEdit() {
        if (navBar == null || overlay.isEditing() || overlay.isDockEditing()) {
            toast(R.string.designer_dock_unavailable);
            return false;
        }
        DockDesigner designer = new DockDesigner(navBar, editableSlots());
        dockLayer = new DockDesignerLayer(activity, designer, dockQuickRow);
        if (!designer.enter()) {
            dockLayer = null;
            toast(R.string.designer_dock_unavailable);
            return false;
        }
        overlay.attachDockLayer(dockLayer);
        if (dockQuickRow != null) {
            dockQuickRow.requestFocus();
        }
        refreshBackButton();
        return true;
    }

    /** 当前是否在编辑 Dock（宿主按键路由与返回层清单用）。 */
    public boolean isDockEditing() {
        return overlay.isDockEditing();
    }

    /**
     * 结束 Dock 编辑态。
     *
     * <p>确认键与返回键在 {@code DockDesignerLayer} 内部就处理掉了；本条是「桌面自己的返回路由」
     * 的出口（{@link LauncherBackRouter} 收层时调它）。两条路都走到同一个收口，
     * 焦点归还因此只写一处。
     *
     * @param save true 确认并落盘；false 放弃并回滚
     */
    public void endDockEdit(boolean save) {
        overlay.exitDockEditing(save);
    }

    /**
     * 可编辑的控制器槽位下标：与 Dock 快捷行「看得见的那几格」同一口径。
     *
     * @return 槽位下标数组；没有 Dock 时为空表
     */
    private int[] editableSlots() {
        if (dockQuickRow == null) {
            int count = navBar == null ? 0 : navBar.slotCount();
            int[] all = new int[count];
            for (int i = 0; i < count; i++) {
                all[i] = i;
            }
            return all;
        }
        return DockQuickSlotRow.visibleSlots(navBar);
    }


    /**
     * 按当前桌面模式进入编辑态。
     *
     * @param launcherMode 当前桌面模式，取值见 {@link LauncherMode}
     * @return true 表示已进入；地图模式、控制器不可用（能力门拦截 / 没有可编辑磁贴）时提示并返回 false
     */
    public boolean beginEdit(int launcherMode) {
        int editMode = editModeOf(launcherMode);
        if (editMode < 0) {
            toast(R.string.designer_unsupported_map);
            return false;
        }
        IDesignerController controller = DesignerController.getInstance(activity);
        controller.setMode(editMode);
        boundContainer = containerOf(editMode);
        overlay.bind(controller, boundContainer);
        // 网格带由壁纸视图自己交出，且**只在双排档交**——单列档交出去会盯着 0 高的带子反查，
        overlay.setGridBand(editMode == IDesignerController.MODE_WALLPAPER && wallpaper != null
                ? wallpaper.columns().dragBand() : null);
        // （它已经是全工程「现在是哪一档」的唯一入口），本类不自己判时钟、不碰存储。
        overlay.setNightMode(PageNightMode.isNight());
        // 判据问 data 层的 GlobalActionBridge（编排放行、UI 层不直连），
        // 每次进编辑态现算一次——用户可能刚在设置里把开关关掉。
        overlay.setAccessibilityReady(com.lykeke.launcher.data.GlobalActionBridge
                .isEnabled(activity));
        if (!overlay.beginEdit()) {
            toast(R.string.designer_unsupported);
            return false;
        }
        refreshBackButton();
        return true;
    }

    /** 当前是否处于编辑态（磁贴编辑与 Dock 编辑都算；宿主按键路由用）。 */
    public boolean isEditing() {
        return overlay.isEditing() || overlay.isDockEditing();
    }

    /**
     *
     * <p><b>为什么要单开一个判断</b>：返回层清单要把两种编辑分开登记（它们的关闭动作不同）。
     * {@link #isEditing()} 把两者并在一起，用它登记会让「放弃磁贴编辑」这一层
     * 在 Dock 编辑态下也判为开着，于是返回键先把磁贴编辑「关」一次（实际什么都没关），
     * 用户得按两次才能退出。
     */
    public boolean isTileEditing() {
        return overlay.isEditing();
    }

    /**
     *
     * <p>与覆盖层自己的返回键 / 菜单键走<b>同一个收口</b> {@link DesignerOverlayView#endEdit}，
     * 屏幕上的返回钮、边缘滑动、实体 BACK 三条路因此给出同一个结果。
     * 幂等：没在编辑时什么都不做。
     *
     * @param save true 确认并落盘；false 放弃并回滚到进入前的布局
     */
    public void endEdit(boolean save) {
        overlay.endEdit(save);
    }

    /**
     * 编辑态是否允许切桌面模式。
     *
     * <p>编辑期间不允许：回滚快照只属于进入时那个模式，切走再切回会让覆盖层对着旧清单画框。
     * Dock 编辑同样算——它也在改一份可回滚的配置。
     */
    public boolean canSwitchMode() {
        return !isEditing();
    }

    @Override
    public void onDesignerExit(boolean saved) {
        toast(saved ? R.string.designer_saved : R.string.designer_rolled_back);
        if (boundContainer == wallpaper) {
            wallpaper.requestInitialFocus();       // 焦点还给桌面，旋钮继续有落点
        } else if (boundContainer == vehicle) {
            vehicle.requestInitialFocus();
        }
        refreshBackButton();
    }

    /**
     *
     * <p><b>进入与退出都要刷</b>：编辑态是返回层清单里的一层，进去该出现返回钮、
     * 出来该消失。上一轮两处都没刷——进去看不到返回钮，出来按钮还亮着，
     * 正是用户实报的「编辑布局页面没开无障碍就返回不了」与「返回箭头不会消失」。
     *
     * <p><b>为什么用回调而不是在这里直接调宿主</b>：本类只认 {@code Activity}，
     * 换成单测里的假宿主也要能跑。回调由宿主构造时传入，刷新策略（是否延后一拍）
     * 因此仍归 {@code LauncherNavigation} 一处管。
     */
    private void refreshBackButton() {
        if (refresh != null) {
            refresh.run();
        }
    }

    /** 桌面模式 → 设计器编辑模式；地图模式与越界值返回 -1（不支持设计器）。 */
    private static int editModeOf(int launcherMode) {
        if (launcherMode == LauncherMode.MODE_VEHICLE) {
            return IDesignerController.MODE_VEHICLE;
        }
        if (launcherMode == LauncherMode.MODE_WALLPAPER) {
            return IDesignerController.MODE_WALLPAPER;
        }
        return -1;
    }

    /** 编辑模式 → 磁贴容器视图。 */
    private ViewGroup containerOf(int editMode) {
        return editMode == IDesignerController.MODE_VEHICLE ? vehicle : wallpaper;
    }

    private void toast(int resId) {
        if (activity != null && !activity.isFinishing()) {
            Toast.makeText(activity, resId, Toast.LENGTH_SHORT).show();
        }
    }
}
