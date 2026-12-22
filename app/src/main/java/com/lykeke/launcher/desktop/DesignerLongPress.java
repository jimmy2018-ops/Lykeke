package com.lykeke.launcher.desktop;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

/**
 *
 * <hr>
 * <p><b>为什么需要它</b>：起拖由「按住满一个长按时长」决定，而按住不动时系统
 * 一个 {@code ACTION_MOVE} 都不会发。只在移动事件里判时长的话，用户按住 3 秒
 * 也看不到卡片浮起来，得等手指动一下才「突然」放大——那不是长按的反馈，
 * 是「延迟响应」。真正的手感是：按住不动，到点卡片自己浮起来。
 *
 * <p><b>为什么单独一个类</b>：{@link DesignerOverlayView} 贴着 500 行代码门槛，
 * 而这一块是「排一次延迟 + 撤一次延迟 + 到点拿起来」三件事的完整闭环，
 * 散在宿主的 {@code onTouchEvent} / {@code onDetachedFromWindow} 里各写一半必然漏掉一路。
 *
 * <p><b>时长取平台值</b>（{@link TileLongPressGate#timeoutOf(View)}），不在这里写死数字。
 *
 * <p><b>每次都先撤上一次</b>：未到点就松手、系统取消、已经起拖、或视图被摘下，
 * 都必须让那个回调失效——否则会有一帧迟到的 {@code run()} 在「用户已经松手之后」
 * 把卡片拿起来，表现为「松手了卡片还黏在手上」。
 */
final class DesignerLongPress {

    /** 排延迟的宿主（通常是覆盖层自己，{@code View#postDelayed} 的载体）。 */
    private final View host;

    /** 触摸路由：拿起来的动作与「现在有没有按下等着到点」都在它里面。 */
    private final DesignerTouchRoute route;

    /** 磁贴容器（起拖要拿卡片的几何）。 */
    private ViewGroup desktop;

    /**
     * @param host 排延迟用的视图（覆盖层），不得为 null
     * @param route 触摸路由，不得为 null
     */
    DesignerLongPress(View host, DesignerTouchRoute route) {
        this.host = host;
        this.route = route;
    }

    /**
     * 绑定磁贴容器。
     *
     * @param container 当前桌面模式的磁贴容器；可为 null（此时到点也拿不起来）
     */
    void bind(ViewGroup container) {
        this.desktop = container;
        cancel();                            // 容器换了：上一笔的延迟不再指向同一批卡片
    }

    /**
     * 处理一笔触摸：按下就排一次延迟，其余动作一律先撤掉。
     *
     * @param event   事件
     * @param overlay 覆盖层（坐标系原点）
     */
    void onTouch(MotionEvent event, View overlay) {
        cancel();
        if (event.getActionMasked() != MotionEvent.ACTION_DOWN || !route.isPressPending()) {
            return;
        }
        host.postDelayed(tick, TileLongPressGate.timeoutOf(overlay));
    }

    /** 撤掉未到点的那一次回调（松手 / 取消 / 退出编辑态 / 视图被摘下时调用）。 */
    void cancel() {
        host.removeCallbacks(tick);
    }

    /** 到点：把卡拿起来并重绘（卡片放大与影子在这一帧出现）。 */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (route.armLongPress(desktop, host)) {
                host.invalidate();
            }
        }
    };
}
