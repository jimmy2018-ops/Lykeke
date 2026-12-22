package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 * 桌面手势接线（UI 层）：边缘左右滑切模式 + DPAD 左右键兜底。
 *
 * <p>把入口统一到一条出口——{@link ModeRequestListener#onModeRequested(int)}：
 * 手势与按键只负责算「该去哪个模式」，落盘与视图刷新归宿主（{@link LauncherActivity}），
 * 本类不碰存储、不碰模式视图。</p>
 *
 * <p><b>为什么挂在模式容器上</b>：容器铺满屏幕，是模式区的触摸根。跟手位移由容器自己算
 * （它知道每页多宽），抬手时把方向交给本类；只有从左右边缘起手、滑够
 * {@link TouchGestureRules#PAGE_SWIPE_MIN_PX} 的滑动才算数，
 * 中间区域的磁贴拖拽、点击照常收到事件。</p>
 *
 * 实机表现回退为 true（原生手势表里没有「下拉」这一条，没有现成依据），下拉重新交到
 * {@link VerticalGestureRouter}，由它决定带外中部下滑 = 上一条视频壁纸。
 *
 * 只报「三指横滑了多远」，本类原样转给 {@link ThreeFingerGestureTarget}；
 * 具体做什么（切仪表投屏）归 {@code LauncherGestures}，本类仍不判断业务。
 * <b>目标返 false 就是没认领</b>，容器的 track() 据此放行事件（复审 P1），本类不替它改成 true。
 *
 * <p><b>DPAD</b>：先按系统语义移动焦点（{@link #moveFocus(int)}），移不动才切模式。
 * 之所以不能「冒泡上来就切模式」：{@code Activity.onKeyDown} 在系统焦点导航<b>之前</b>被调用，
 * 冒泡到这个位置并不代表焦点树不要这个键。按住不放的重复事件只吞掉、不重复切。
 * 叠加层（快捷菜单 / 应用抽屉 / 音乐全屏页）打开时方向键归叠加层：判定由宿主经
 * {@link KeyGuard} 注入，本类仍然不碰任何弹层视图。</p>
 */
public final class DesktopGestureHost {

    /** 屏幕左右边缘触发区宽度（dp）：中间区域不拦，避让磁贴拖拽。 */
    private static final int EDGE_WIDTH_DP = 48;

    /**
     * 屏幕下部竖直手势带高度（dp）：从这条带里上滑是「开应用抽屉」。
     *
     * <p>取 160dp 而不是最底一枚手指的高度：Dock 自带 72dp + 底边距，站满了屏幕最底部，
     * 模式区根本收不到那里的触摸；160dp 带覆盖 Dock 之上那一段空白与桌面快捷方式行，
     */
    private static final int BOTTOM_BAND_DP = 160;

    /** 切模式请求出口。 */
    public interface ModeRequestListener {
        /** @param mode 目标模式，已由 {@link LauncherManager} 循环算好 */
        void onModeRequested(int mode);
    }

    /** 叠加层是否正占用方向键（快捷菜单 / 应用抽屉 / 音乐全屏页）。 */
    public interface KeyGuard {
        boolean blocksModeKey();
    }

    /**
     * 竖直手势目标：返回 true 表示认领。
     *
     * <p>本类只负责把触摸坐标换成「模式 + 方向 + 是否在下部带内」三个量，
     * 具体是开抽屉还是切视频归 {@link VerticalGestureRouter}，本类不知道也不判断。</p>
     */
    public interface VerticalGestureTarget {
        boolean onVerticalGesture(int mode, boolean up, boolean inBottomBand);
    }

    /**
     * 三指横滑目标：返回 true 表示认领。
     *
     * <p>本类只把「三指横滑了多远」原样转上来，不判「该切哪一路投屏」——
     * 那是业务，归 {@code LauncherGestures}。
     */
    public interface ThreeFingerGestureTarget {
        /**
         * @param dx 三指中心点相对按下点的横向位移（像素，可负）
         * @return 是否认领本笔手势
         */
        boolean onThreeFingerSwipe(int dx);
    }

    private final Context context;
    private final LauncherManager launcherManager;
    private final ModeSwipeContainer modeContainer;
    private final ModeRequestListener modeRequestListener;
    private final KeyGuard keyGuard;
    private final EdgeSwipeDetector edgeDetector;
    /** 竖直手势目标（下部带上滑开抽屉 / 中部竖直滑切视频）；null 表示不接管竖直手势。 */
    private VerticalGestureTarget verticalGestureTarget;
    private ThreeFingerGestureTarget threeFingerTarget;

    private DesktopGestureHost(Context context, LauncherManager launcherManager,
                               ModeSwipeContainer modeContainer,
                               ModeRequestListener modeRequestListener,
                               KeyGuard keyGuard) {
        this.context = context;
        this.launcherManager = launcherManager;
        this.modeContainer = modeContainer;
        this.modeRequestListener = modeRequestListener;
        this.keyGuard = keyGuard;
        this.edgeDetector = new EdgeSwipeDetector(dp(EDGE_WIDTH_DP));
    }

    /**
     * 建好检测器并挂到模式容器上；返回的宿主留着接 DPAD 按键。
     *
     * @param keyGuard 叠加层占键判定，传 null 表示不拦截
     */
    public static DesktopGestureHost attach(Context context, LauncherManager launcherManager,
                                            ModeSwipeContainer modeContainer,
                                            ModeRequestListener modeRequestListener,
                                            KeyGuard keyGuard) {
        DesktopGestureHost host = new DesktopGestureHost(context, launcherManager,
                modeContainer, modeRequestListener, keyGuard);
        host.wire();
        return host;
    }

    private void wire() {
        // 跟手拖动与方向键都汇到同一个出口：容器负责跟手，抬手把方向交回来；
        // 宿主算好目标模式 → 落盘 → setMode → 同一个 settle 吸附到位。
        // 翻页阈值不在这里传：那是车机规范（TouchGestureRules），由检测器自己引用。
        modeContainer.setOnSwipeListener(
                direction -> requestMode(direction == EdgeSwipeDetector.DIRECTION_LEFT));
        modeContainer.setEdgeSwipeDetector(edgeDetector);
        // 竖直滑：容器只把起点与位移交上来（上下都交），这里补「模式」与「是否在下部带内」，
        // 具体动作（开抽屉 / 切视频）归 VerticalGestureRouter，本类不判断业务
        modeContainer.setOnVerticalSwipeListener(this::handleVerticalSwipe);
        // 目标返 false（无通道等）时容器不认领，事件照旧放行——这里不许吞掉结果。
        modeContainer.setOnThreeFingerSwipeListener(
                dx -> threeFingerTarget != null && threeFingerTarget.onThreeFingerSwipe(dx));
    }

    /** 挂竖直手势目标；传 null 表示不启用（默认）。 */
    public void setVerticalGestureTarget(VerticalGestureTarget target) {
        this.verticalGestureTarget = target;
    }

    public void setThreeFingerGestureTarget(ThreeFingerGestureTarget target) {
        this.threeFingerTarget = target;
    }

    /**
     * 竖直滑出口：算「方向 + 是否在下部带内」交给目标；没挂目标就放行。
     *
     * @param startY 按下点 Y（像素），用来判起手在不在下部带内
     * @param dy     相对按下点的纵向位移（像素，向上为负）
     * @return 目标是否认领本笔手势
     */
    private boolean handleVerticalSwipe(float startX, float startY, float dy) {
        if (verticalGestureTarget == null) {
            return false;
        }
        return verticalGestureTarget.onVerticalGesture(modeContainer.getMode(), dy < 0,
                GestureZones.isBottomBand(Math.round(startY), modeContainer.getHeight(),
                        dp(BOTTOM_BAND_DP)));
    }

    /** DPAD 左右：先移焦点，移不动才切模式（无触摸屏兜底）。未接管的按键返回 false，交回原有按键路由。 */
    public boolean handleKeyDown(int keyCode, int repeatCount) {
        boolean next = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean previous = keyCode == KeyEvent.KEYCODE_DPAD_LEFT;
        if (!next && !previous) {
            return false;
        }
        if (keyGuard != null && keyGuard.blocksModeKey()) {
            return false;           // 叠加层开着：方向键归弹层 / 抽屉 / 全屏页，不切模式
        }
        // 先照系统语义移动焦点；移得动就不切模式（否则最右边那张卡片永远走不到）
        if (moveFocus(next ? View.FOCUS_RIGHT : View.FOCUS_LEFT)) {
            return true;
        }
        if (repeatCount == 0) {
            requestMode(next);
        }
        return true;            // 按住的重复事件只吞掉，不重复切模式
    }

    /**
     * 照系统 {@code ViewRootImpl.performFocusNavigation} 的口径移动一次焦点。
     *
     * <p>本类被调用的时机在系统焦点导航之前（{@code Activity.onKeyDown} 先于
     * {@code ViewRootImpl.performFocusNavigation}），所以要自己走一遍这套算法，
     * 移得动就吃掉按键，让系统那一步不再执行。</p>
     *
     * @return 焦点真的换了才返回 true
     */
    private boolean moveFocus(int direction) {
        View root = modeContainer.getRootView();
        if (!(root instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) root;
        View focused = group.findFocus();
        if (focused == null) {
            return false;
        }
        View candidate = focused.focusSearch(direction);
        if (candidate == null || candidate == focused) {
            return false;
        }
        Rect rect = new Rect();
        focused.getFocusedRect(rect);
        group.offsetDescendantRectToMyCoords(focused, rect);
        group.offsetRectIntoDescendantCoords(candidate, rect);
        return candidate.requestFocus(direction, rect);
    }

    private void requestMode(boolean next) {
        int current = modeContainer.getMode();
        int target = next ? launcherManager.nextMode(current) : launcherManager.prevMode(current);
        modeRequestListener.onModeRequested(target);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
