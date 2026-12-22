package com.lykeke.launcher.floatball;

import android.view.MotionEvent;
import android.view.View;

/**
 * 悬浮球菜单「点空白处收起」的外部触摸监听（UI 表现层协作对象）。
 *
 * <p><b>要解决的事</b>：菜单展开后窗口只有 220dp 宽、只处理落在自己身上的触摸，
 * 用户点菜单外的桌面，窗口一个事件都收不到，菜单就那样一直挂着——用户以为「点了空白应该有反应」。
 *
 * <p><b>为什么用 {@code ACTION_OUTSIDE} 而不是铺一层透明遮罩</b>：
 * 遮罩做法要把窗口临时撑到全屏，菜单开着的时候底下桌面全都点不动，体验更差，
 * 还得在两套尺寸语义之间来回切。{@code FLAG_WATCH_OUTSIDE_TOUCH} 只是让窗口
 * 「多听一耳朵」窗口外面落下的第一次触摸，窗口尺寸与桌面响应都不受影响。
 * 代价是那一次外部触摸不会传给底下的应用（被本窗口消费掉了），这恰好就是
 * 「第一下关闭菜单」的预期交互。</p>
 *
 * <p><b>坐标不可信</b>：{@code ACTION_OUTSIDE} 的坐标相对本窗口，可能是负数、
 * 也可能超出窗口，所以本类<b>只看动作类型，不拿坐标算落点</b>。收回到哪由宿主决定：
 * 与菜单里「复位到右上角」那一项共用同一个实现，只差一声 Toast。</p>
 *
 * 实机反馈是「点空白就该回右上角」。本轮改的就是这一句，别再改回去。</p>
 *
 * <p><b>只在展开时挂</b>：监听器由宿主在常驻态移除、展开时挂上；
 * 若常驻态也监听，悬浮球会把桌面所有触摸都抢过来——那是另一个 bug。</p>
 */
final class FloatBallOutsideTouch implements View.OnTouchListener {

    /** 「没有动作」占位码：不是任何真实动作，{@link #isOutside} 对它返回 false。 */
    private static final int ACTION_NONE = -1;


    /** 宿主回调：窗口外面被点了一下。 */
    interface Host {

        void onOutsideTouch();
    }

    private final Host host;

    /**
     * @param host 收起动作的接收方，不可为 null
     */
    FloatBallOutsideTouch(Host host) {
        this.host = host;
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        return onAction(event == null ? ACTION_NONE : event.getActionMasked());
    }

    /**
     * 按动作码分流（{@link #onTouch} 的唯一实现体）。
     *
     * <p>抽出来的理由有两条，都不是为了好看：<b>①</b> 动作码是编译期常量，
     * 单测能直接喂 {@code ACTION_OUTSIDE} 而不必在 JVM 里造一个真实的 {@code MotionEvent}
     * （本工程的单测跑在 android.jar 桩上，桩里的事件取回来的动作码永远是 0）；
     * <b>②</b> 事件为 null 时也有一个明确动作码可用，不必在业务分支里再判一次空。</p>
     *
     * @param actionMasked 动作码；不是 {@code ACTION_OUTSIDE} 时一律不动作
     * @return 是否消费了这次触摸
     */
    boolean onAction(int actionMasked) {
        if (!isOutside(actionMasked)) {
            return false;
        }
        if (host != null) {
            host.onOutsideTouch();
        }
        // 吃掉这一次：外部触摸已达成「关闭菜单」的目的，不再冒泡到别处
        return true;
    }

    /**
     * 这个动作是不是「点在窗口外面」。
     *
     * <p>单独抽成静态纯函数是为了能 JVM 单测：动作码是编译期常量，测试不必起真机。</p>
     *
     * @param actionMasked {@link MotionEvent#getActionMasked()} 的值
     * @return {@code ACTION_OUTSIDE} 返回 true，其余一律 false
     */
    static boolean isOutside(int actionMasked) {
        return actionMasked == MotionEvent.ACTION_OUTSIDE;
    }
}
