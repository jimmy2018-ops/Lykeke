package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.View;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.INaviCastSwitch;
import com.lykeke.launcher.domain.NaviCastGesture;
import com.lykeke.launcher.wallpaper.WallpaperController;

/**
 *
 * 接进来、又给返回钮加了按层显隐之后，{@code LauncherActivity} 顶穿了单文件 500 行门槛。
 * 这一块（模式切换 + 模式区手势 + 空白处长按菜单）本身是完整的一整件事：
 * <b>什么时候换模式、怎么换、换完落盘</b>。
 *
 * <ul>
 *   <li><b>长按弹上下文菜单</b>，不再直接进编辑态——空白处长按的终点是设置面板，
 *       编辑态是另一条路（见
 *       {@link DesktopContextActions} 的类注释）。菜单的三个动作都在本类里接，
 *       宿主只递三个 {@link Runnable}。</li>
 *   <li><b>下拉重新映射业务</b>（{@link TouchGestureRules#allowsPullDown()}），
 *       带外中部下滑 = 上一条视频壁纸。</li>
 *   <li><b>三指横滑 = 切仪表投屏</b>：接本工程既有 {@link INaviCastSwitch}
 *       （落点是 {@code desktop/DashboardCastHost} → {@code data/DimCastClient}），
 *       无通道时 {@code Toast} 如实提示，不静默。</li>
 * </ul>
 *
 * <p>分层：只碰视图与 domain 出口（{@code LauncherManager} 落盘模式、
 * {@code WallpaperController} 切视频壁纸、{@link INaviCastSwitch} 切投屏），
 * 不 import data。
 */
final class LauncherGestures {

    /** 宿主出口：本类不认识桌面的具体视图，全部经这几个回调。 */
    interface Target {

        /** 切到目标模式（落盘 + 应用视图）。 */
        void switchMode(int mode);

        /** 打开应用抽屉（下部带上滑）。 */
        void openDrawer();

        /** 空白处单击：开关快捷菜单。 */
        void toggleQuickMenu();

        /** 叠加层是否占着方向键（开着时 DPAD 归叠加层，不切模式）。 */
        boolean blocksModeKey();
    }

    private final Activity activity;
    private final ModeSwipeContainer modeContainer;
    private final LauncherModeSwitcher modeSwitcher;
    private final LauncherManager launcherManager;
    private final Target target;

    /** 空白处长按菜单的三个动作出口，由宿主递给既有方法。 */
    private final Runnable beginEdit;
    private final Runnable openWallpaper;
    private final Runnable openSettings;

    private DesktopContextMenu contextMenu;

    /** 模式手势宿主；装配后留着接 DPAD 按键。 */
    private DesktopGestureHost gestureHost;

    /** 三指横滑的投屏开关出口；null 表示本机没有可用通道。 */
    private INaviCastSwitch castSwitch;

    /**
     * @param activity        宿主桌面（取 density、WallpaperController、Toast）
     * @param modeContainer   三模式容器（手势挂它身上）
     * @param modeSwitcher    三个模式视图的显隐与焦点（宿主已构造好）
     * @param launcherManager 模式落盘出口
     * @param target          四个手势回调
     * @param beginEdit       菜单「编辑布局」出口（进当前模式编辑态）
     * @param openWallpaper   菜单「更换壁纸」出口
     * @param openSettings    菜单「桌面设置」出口
     */
    LauncherGestures(Activity activity, ModeSwipeContainer modeContainer,
                     LauncherModeSwitcher modeSwitcher, LauncherManager launcherManager,
                     Target target, Runnable beginEdit, Runnable openWallpaper,
                     Runnable openSettings) {
        this.activity = activity;
        this.modeContainer = modeContainer;
        this.modeSwitcher = modeSwitcher;
        this.launcherManager = launcherManager;
        this.target = target;
        this.beginEdit = beginEdit;
        this.openWallpaper = openWallpaper;
        this.openSettings = openSettings;
    }

    /** 装配模式手势、空白处点击与长按菜单。 */
    void wire() {
        gestureHost = DesktopGestureHost.attach(activity, launcherManager, modeContainer,
                target::switchMode, target::blocksModeKey);
        gestureHost.setVerticalGestureTarget(
                new VerticalGestureRouter(target::openDrawer,
                        new WallpaperVideoSwitch(activity,
                                WallpaperController.getInstance(activity)))
                        ::onVerticalGesture);
        gestureHost.setThreeFingerGestureTarget(this::onThreeFingerSwipe);
        contextMenu = new DesktopContextMenu(activity, this::onContextMenuAction);
        modeContainer.setOnClickListener(v -> target.toggleQuickMenu());
        modeContainer.setOnLongClickListener(v -> {
            if (contextMenu != null) {
                contextMenu.show();
            }
            return true;
        });
    }

    /** 菜单选中一项：接到宿主递进来的三个出口。取消项在菜单里已过滤，走不到这里。 */
    private void onContextMenuAction(int action) {
        if (action == DesktopContextActions.ACTION_EDIT_LAYOUT && beginEdit != null) {
            beginEdit.run();
        } else if (action == DesktopContextActions.ACTION_WALLPAPER && openWallpaper != null) {
            openWallpaper.run();
        } else if (action == DesktopContextActions.ACTION_SETTINGS && openSettings != null) {
            openSettings.run();
        }
    }

    /** 长按菜单此刻是否开着（BACK 层清单与返回钮显隐要用）。 */
    boolean isContextMenuOpen() {
        return contextMenu != null && contextMenu.isShowing();
    }

    /** 收起长按菜单（BACK 收一层 / 桌面销毁前都要调）。 */
    void dismissContextMenu() {
        if (contextMenu != null) {
            contextMenu.dismiss();
        }
    }

    /**
     *
     * <p>为什么要注入而不是本类自己建：投屏出口是 {@code DashboardCastHost}，
     * 它由 {@link KeyActionHost} 装配并同时注入方控单例——两处必须是<b>同一个实例</b>，
     * 否则方控开着的投屏与三指开着的投屏会各记一份 {@code casting} 状态。
     *
     * @param castSwitch 投屏开关出口；null 表示本机没有可用通道
     */
    void setNaviCastSwitch(INaviCastSwitch castSwitch) {
        this.castSwitch = castSwitch;
    }

    /**
     * 三指横滑：切一次仪表投屏。
     *
     * <p><b>不做方向区分</b>：{@link INaviCastSwitch#toggle()} 是开 / 关同一个动作，
     * 左滑右滑都翻到「另一个状态」，把方向翻译成两个不同意图反而会出现
     * 「左滑开、右滑也开」这种用户猜不到的行为。三指手势只承担「切一次」。
     *
     * <p><b>无通道如实提示，不认领</b>：本机没有投屏通道时弹一句 Toast 并返回 false，
     * 事件放行给子视图，不静默吞掉用户的动作。
     *
     * <p><b>已识别但执行失败，提示并认领</b>：本机有通道但切换失败（执行前后
     * {@code isCasting()} 未翻转）时弹 {@code gesture_cast_failed} 并返回 true，
     * 防止手势被子视图误触。成功时不提示（不打扰）。
     *
     * <p>成败判定通过 {@link NaviCastGesture#attempt(INaviCastSwitch)} 完成：
     * 判据是执行前后 {@code isCasting()} 是否翻转，不依赖 {@code toggle()} 返回值
     * （该值无法区分「关失败固定 false」与「执行后真关着」两种情形）。
     *
     * @param dx 三指中心点横向位移（像素，可负）；方向不进业务，三指只承担「切一次」
     * @return 是否认领本笔手势
     */
    private boolean onThreeFingerSwipe(int dx) {
        NaviCastGesture.Outcome outcome = NaviCastGesture.attempt(castSwitch);
        switch (outcome) {
            case UNAVAILABLE:
                toast(R.string.gesture_cast_unavailable);
                return false;
            case FAILED:
                toast(R.string.gesture_cast_failed);
                return true;
            default:
                // OPENED 或 CLOSED：成功不提示
                return true;
        }
    }

    /**
     * 一句短提示。
     *
     * <p><b>用 {@link Toast#LENGTH_LONG} 而不是 SHORT</b>：车机是行车环境，司机不可能在
     * 2 秒内读完一行字再决定下一步；这条提示说的是「本机没有投屏通道」，
     * 读不完就等于没说，用户会反复三指滑。4 秒是能读完的最短一档。
     */
    private void toast(int resId) {
        if (activity != null) {
            Toast.makeText(activity, resId, Toast.LENGTH_LONG).show();
        }
    }

    // ---------------- 模式切换 ----------------

    /** 三模式互斥切换：装配细节在 {@link LauncherModeSwitcher}（视图逻辑不占本类行数预算）。 */
    void applyMode(int mode) {
        modeSwitcher.apply(mode);
    }

    /**
     * 手势 / 方向键 / 实体 HOME 切模式：先落盘再应用，熄火断电后仍是用户最后选的模式。
     *
     * <p>编辑态拦一下：编辑中途切模式会让回滚快照与真实布局错位
     * （判据在 {@code DesignerHost.canSwitchMode()}，本类不自己判编辑态）。
     */
    void requestModeSwitch(int mode, boolean editingLocked) {
        if (editingLocked) {
            return;
        }
        launcherManager.setLauncherMode(mode);
        applyMode(mode);
    }

    /**
     * DPAD 左右键：先移焦点，移不动才切模式。
     *
     * @return true 表示本类已消费该按键
     */
    boolean handleKeyDown(int keyCode, int repeatCount) {
        return gestureHost != null && gestureHost.handleKeyDown(keyCode, repeatCount);
    }

    /** 供诊断：模式手势宿主，可能为 null。 */
    DesktopGestureHost gestureHost() {
        return gestureHost;
    }

    /** 当前容器所在的模式页下标（诊断 / 核对用）。 */
    int currentMode() {
        return modeContainer == null ? -1 : modeContainer.getMode();
    }

    /** 供诊断：模式容器，可能为 null。 */
    View modeContainerView() {
        return modeContainer;
    }
}
