package com.lykeke.launcher.desktop;

import android.view.View;
import android.view.ViewConfiguration;

/**
 *
 * <p><b>为什么单独一个类</b>：容器贴到单文件 500 行门槛，而「按下—没移出 touch slop—抬手」
 * 这件事与切模式 / 多指识别毫无关系，是独立的一小块。抽出来之后，
 * {@link ModeSwipeContainer} 只留一句 {@code tap.begin(event)} / {@code tap.move(event)} / {@code tap.up()}。
 *
 * <p><b>长按走 {@link View#performLongClick()}</b> 而不是自己记回调：视图上挂的
 * {@code OnLongClickListener}（宿主接的是上下文菜单）与系统语义完全一致，
 * 无障碍与方向键路径也共用同一个出口。
 *
 * <p><b>多指即取消</b>：第二根手指落下就不再算单击——手掌压屏时主指会跳，
 * 按它算出来的「没移动」不是真的没移动。这条与「三指手势」互不影响：
 * 三指出口在容器那一层已经先把事件接管了，走不到这里。
 */
final class TapTracker {

    private final View view;
    private final Runnable longPressAction;
    private final int slopPx;

    /** 本轮按下是否还算一次点击。 */
    private boolean pending;
    private float downX;
    private float downY;

    /**
     * @param view 宿主视图（长按通过它的 {@code performLongClick()} 触发）
     * @param slopPx 系统 touch slop（像素），移出就不算点击
     */
    TapTracker(View view, int slopPx) {
        this.view = view;
        this.slopPx = Math.max(1, slopPx);
        this.longPressAction = new Runnable() {
            @Override
            public void run() {
                fireLongPress();
            }
        };
    }

    /** 按下：记起点并起长按计时。 */
    void begin(float x, float y) {
        pending = true;
        downX = x;
        downY = y;
        view.postDelayed(longPressAction, ViewConfiguration.getLongPressTimeout());
    }

    /**
     * 移动：移出 touch slop 或多指参与就不算点击。
     *
     * @param pointerCount 本帧的指头数；{@code > 1} 直接作废
     */
    void move(float x, float y, int pointerCount) {
        if (!pending) {
            return;
        }
        if (pointerCount > 1) {
            cancel();
            return;
        }
        float dx = x - downX;
        float dy = y - downY;
        if (dx * dx + dy * dy > (float) slopPx * slopPx) {
            cancel();
        }
    }

    /** 抬手：仍在点击有效区内就补一次点击，然后清干净状态。 */
    void up() {
        boolean clicked = pending;
        cancel();
        if (clicked) {
            view.performClick();
        }
    }

    /** 作废本轮点击：摘掉长按计时并清状态（手势成立 / 被父层打断时调）。 */
    void cancel() {
        pending = false;
        view.removeCallbacks(longPressAction);
    }

    /** 长按到点：还在按下态就执行长按，并作废随后的单击。 */
    private void fireLongPress() {
        if (!pending) {
            return;
        }
        pending = false;
        view.performLongClick();
    }
}
