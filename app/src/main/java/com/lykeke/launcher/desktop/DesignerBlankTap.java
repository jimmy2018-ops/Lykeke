package com.lykeke.launcher.desktop;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 *
 * <hr>
 * <p><b>它是三条退路里的第二条</b>（另外两条是返回键与右上角返回钮）。判据是四条同时成立：
 * 按下时没命中磁贴、位移始终没越过系统 slop、抬起时也没命中磁贴、且这一笔没被搬移段接管。
 * 少一条就会误判——例如把「拖动空白处」判成点击，用户一划屏幕编辑态就没了。
 *
 * <p><b>退出走「确认并保存」</b>而不是丢弃：用户点空白是想「编辑完了」，
 * 不是「刚才那些改动都不算」。要丢弃仍按返回键。
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 贴着 500 行代码门槛，
 * 而这块自带「按下点 + 是否空白」两个状态、一条四条件判据与一个出口，
 * 与拖动 / 长按 / 绘制互不相干。抽出来之后退出编辑的判据只有这一处可改。
 *
 * <p>阈值取平台值（{@link DesignerTouchRoute#slopPx(View)}）：车机触摸屏比手机滞涩，
 * 写死一个像素阈值会在颠簸路面上把「轻点」永远判成划动。
 */
final class DesignerBlankTap {

    /** 退出出口（由覆盖层给：{@code endEdit(true)}）。 */
    interface Exit {

        /** 确认并保存退出编辑态。 */
        void confirmAndExit();
    }

    private final DesignerTouchRoute route;
    private final Exit exit;

    /** 按下点（覆盖层坐标）。 */
    private float downX;
    private float downY;

    /** 按下那一刻是不是空白（没命中任何磁贴）。 */
    private boolean blankDown;

    /**
     * @param route 触摸路由（命中判定与 slop 都从它取，与拖动同一套几何）
     * @param exit  退出出口
     */
    DesignerBlankTap(DesignerTouchRoute route, Exit exit) {
        this.route = route;
        this.exit = exit;
    }

    /**
     * 追一笔触摸是否构成「点空白就退出」。
     *
     * @param event   事件
     * @param desktop 磁贴容器
     * @param overlay 覆盖层（坐标系原点，同时也用来取 slop）
     * @param carrying 此刻是否在搬移段（搬移段握着这一笔：不算点空白）
     */
    void onTouch(MotionEvent event, ViewGroup desktop, View overlay, boolean carrying) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            blankDown = route.hitIndexAt(event.getX(), event.getY(), desktop, overlay) < 0;
            return;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            blankDown = false;
            return;
        }
        if (action != MotionEvent.ACTION_UP || !blankDown) {
            return;
        }
        blankDown = false;
        float slop = route.slopPx(overlay);
        if (Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) {
            return;                        // 划动不是点击
        }
        if (carrying || route.hitIndexAt(event.getX(), event.getY(), desktop, overlay) >= 0) {
            return;                        // 搬移段 / 抬在卡上：都不算点空白
        }
        exit.confirmAndExit();
    }
}
