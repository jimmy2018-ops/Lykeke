package com.lykeke.launcher.floatball;

import android.graphics.Rect;
import android.view.TouchDelegate;
import android.view.View;

/**
 *
 * <p><b>要解决的事</b>：球是展开菜单的唯一入口，但它的可点面积原来就等于它的可视尺寸
 * （{@code @dimen/float_ball_size}，640dp 档只有 20.9dp）。审计
 *
 * <p><b>为什么不把球画大</b>：视觉尺寸是既有观感，改大就是改设计。所以热区由两件事凑出来：
 * {@code layout_float_ball.xml} 的根视图带 {@code minWidth/minHeight =
 * @dimen/float_ball_touch_size}（窗口是 WRAP_CONTENT，于是窗口本身就是 ≥48dp），
 * 球仍按原尺寸贴窗口右上角、一个像素不改；多出来的空隙交给 {@link TouchDelegate}：
 * 落在空隙里的按下被平移到球心，点击、拖动、长按三条语义与直接按在球上完全一致
 * （{@code FloatBallDragController} 用的是 {@code getRawX/getRawY}，不受平移影响）。</p>
 *
 * <p><b>为什么委托区取整个窗口</b>：根视图的 minWidth/minHeight 已经保证窗口 ≥ 48dp，
 * 而球就在窗口内，所以「整个窗口」就是那个 ≥48dp 的热区，不必再算几何。
 * 球自己占着的那块仍归球（ViewGroup 先派发子视图），委托只对空隙生效。</p>
 *
 * <p><b>只在收起态挂</b>：菜单展开时窗口变成菜单本身，铺一层委托会把菜单的空白处
 * 全部当成「点球」。宿主在展开时摘掉、收起时重挂（见 {@code FloatBallService}）。</p>
 */
final class FloatBallTouchArea {

    private FloatBallTouchArea() {
    }

    /**
     * 把委托装到窗口根视图上。
     *
     * @param root  窗口根视图（委托挂这里）
     * @param ball  球本身（事件最终交给它）
     * @param minPx 热区下限（像素），宿主从 {@code @dimen/float_ball_touch_size} 取；
     *              根视图还没布局（宽高为 0）时用它兜底，保证热区一开始就够大
     */
    static void attach(View root, View ball, int minPx) {
        if (root == null || ball == null) {
            return;
        }
        Rect bounds = touchBounds(root.getWidth(), root.getHeight(), minPx);
        root.setTouchDelegate(bounds == null ? null : new TouchDelegate(bounds, ball));
    }

    /** 摘掉委托（窗口销毁、菜单展开时调）。 */
    static void detach(View root) {
        if (root != null) {
            root.setTouchDelegate(null);
        }
    }

    /**
     * 委托矩形：整个窗口；还没布局（实测为 0）时用热区下限兜底。
     *
     * <p>实测为 0 才用下限兜底，而不是 {@code max(实测, 下限)}：菜单收起那一刻根视图的
     * 实测值还是菜单宽，取 max 会把「菜单那一整块」也当成热区；而窗口本身已经缩回 48dp，
     * 那块区域根本收不到事件——按实测走既准确又不留悬空矩形。</p>
     *
     * @param rootWidth  根视图实测宽（像素），未布局时为 0
     * @param rootHeight 根视图实测高（像素），未布局时为 0
     * @param minPx      热区下限（像素）
     * @return 矩形；宽度与下限都为 0 时返回 null
     */
    static Rect touchBounds(int rootWidth, int rootHeight, int minPx) {
        int floor = Math.max(minPx, 0);
        int width = rootWidth > 0 ? rootWidth : floor;
        int height = rootHeight > 0 ? rootHeight : floor;
        if (width <= 0 || height <= 0) {
            return null;
        }
        return new Rect(0, 0, width, height);
    }
}
