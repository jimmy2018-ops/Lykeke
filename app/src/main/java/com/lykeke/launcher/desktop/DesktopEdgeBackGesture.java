package com.lykeke.launcher.desktop;

import android.view.MotionEvent;
import android.view.View;

import com.lykeke.launcher.floatball.ExitFallbackPolicy;

/**
 *
 * <hr>
 * <p><b>补的是用户被困住的问题</b>：车主原话——「当没有打开无障碍功能，没办法返回桌面，
 * 没办法点悬浮球的返回。要么你就跳转到无障碍页面，要么你就搞些操作手势让车机用户可以
 * 滑动屏幕返回」。
 *
 * <p><b>为什么在 {@code Activity#dispatchTouchEvent} 上看，而不是挂在某个 View 上</b>：
 * 桌面的叠加层（应用抽屉、快捷菜单、主机内嵌壳）都盖在模式容器<b>之上</b>，
 * 挂在 {@code ModeSwipeContainer} 上收不到那些层的触摸；而「抽屉开着要能滑出去」
 * 正是最需要这条退路的时刻。Activity 的 dispatch 是所有触摸的最外层入口，
 * 任何一层开着都经过这里。
 *
 * <p><b>为什么只看不消费（除非成立）</b>：本类在 dispatch 阶段只「观察」手势，
 * 子视图照常收到全部事件；只有「从边缘起手 + 横向划够距离」成立的那一刻才返回 true，
 * 把这一笔剩下的部分从子视图那里拿走。这与 {@code ModeSwipeContainer} 对磁贴的
 * 处置同一个口径——不抢别人的手势。
 *
 * <p><b>判据只有一处</b>：边缘带宽度与最小位移全在
 * {@link ExitFallbackPolicy}（纯函数、可单测）。本类只负责把像素喂进去。
 *
 * <p><b>与返回键同一个出口</b>：成立后调 {@link Target#onEdgeBack()}，它落到
 * {@code LauncherActivity#handleBack()} → {@code LauncherNavigation} →
 * {@code LauncherBackRouter}。层清单仍然只有一份。
 */
final class DesktopEdgeBackGesture {

    /** 手势成立后的出口（宿主的 handleBack）。 */
    interface Target {
        /**
         * @return true 表示收掉了一层
         */
        boolean onEdgeBack();
    }

    private final View root;
    private final Target target;

    /** 按下点 x（屏幕坐标）。 */
    private float downX;
    /** 按下点 y。 */
    private float downY;
    /** 本笔是否从边缘起手（起手那一刻就定死，中途手抖不改变结论）。 */
    private boolean fromEdge;
    /** 本笔是否已经触发过返回（一次手势只退一层）。 */
    private boolean consumed;

    private DesktopEdgeBackGesture(View root, Target target) {
        this.root = root;
        this.target = target;
    }

    /**
     * 建一个判定器。
     *
     * @param root   取屏幕宽度的容器（桌面根视图）；null 时返回 null
     * @param target 返回出口；null 时返回 null
     * @return 判定器；参数不全时返回 null（调用方据此不接这条手势）
     */
    static DesktopEdgeBackGesture create(View root, Target target) {
        if (root == null || target == null) {
            return null;
        }
        return new DesktopEdgeBackGesture(root, target);
    }

    /**
     * 喂一笔触摸进来，返回「这一笔是否被本类接管」。
     *
     * @param event 触摸事件
     * @return true 表示已经触发返回、调用方应把这一笔从子视图那里拿走
     */
    boolean onDispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                // 起手就定死「是不是边缘」：中途位移不算，与 EdgeSwipeDetector 同口径
                fromEdge = ExitFallbackPolicy.isEdgeStart(Math.round(downX), root.getWidth());
                consumed = false;
                return false;               // DOWN 一律放行：不抢子视图的点击
            case MotionEvent.ACTION_MOVE:
                return check(event);
            default:
                fromEdge = false;
                consumed = false;
                return false;
        }
    }

    /**
     * MOVE：从边缘起手、横向为主、位移够长才升级成返回。
     *
     * <p>只触发一次（{@code consumed} 记住）：否则每一帧都会退一层，一划退到底。
     */
    private boolean check(MotionEvent event) {
        if (consumed || !fromEdge) {
            return false;
        }
        float dx = event.getX() - downX;
        float dy = event.getY() - downY;
        // 竖直为主的那一笔交给子视图（可能是列表滚动），本类不认领
        if (Math.abs(dy) > Math.abs(dx)) {
            return false;
        }
        if (!ExitFallbackPolicy.isEdgeBackGesture(Math.round(downX), Math.round(dx),
                root.getWidth())) {
            return false;
        }
        consumed = true;
        // 只要「真的收掉了一层」才算接管：没层可收时把事件还给子视图，别让一次划动变死划
        return target.onEdgeBack();
    }
}
