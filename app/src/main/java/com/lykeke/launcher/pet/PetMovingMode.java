package com.lykeke.launcher.pet;

import android.view.WindowManager;

/**
 *
 * <p><b>为什么单独一个类</b>：移动态只做一件事——把 {@code FLAG_NOT_FOCUSABLE} 拿掉、
 * 让方向键落到悬浮窗上；退出时再放回去。但这件事牵动三处：标志位、窗口重挂、请求焦点，
 * 而且两条路径（进 / 出）必须<b>完全对称</b>，任何一边漏了都会留下一颗吃掉桌面按键的球。
 * 写成一个小类，对称性一眼看得见，{@code floatball/FloatBallService} 也不必为它占行数。
 *
 * 悬浮窗一旦常驻可获焦，桌面所有方向键都被它吃掉——那时用户会觉得「方向键坏了」。
 * 所以这里只做「短暂借焦点」，还回去的时机是返回键（见 {@link PetKeyboard}）。
 */
public final class PetMovingMode {

    /** 窗口出口：服务把 {@code updateViewLayout} 与焦点请求包进来。 */
    public interface WindowHost {

        /** 把当前窗口参数重新应用到屏幕。 */
        void reapply();

        /** 让窗口根视图拿到焦点。 */
        void requestFocus();
    }

    private final WindowManager.LayoutParams params;
    private final WindowHost host;
    private boolean moving;

    /**
     * @param params 窗口参数（本类只改 {@code FLAG_NOT_FOCUSABLE} 这一位，别的位一个不碰）
     * @param host   窗口出口；null 时所有动作静默
     */
    public PetMovingMode(WindowManager.LayoutParams params, WindowHost host) {
        this.params = params;
        this.host = host;
    }

    /** 当前是否处于移动态。 */
    public boolean isMoving() {
        return moving;
    }

    /**
     * 进入移动态：摘掉 NOT_FOCUSABLE、重挂窗口、请求焦点。
     *
     * @return true 表示状态真的变了（重复调用返回 false，不白做一次窗口操作）
     */
    public boolean enter() {
        if (moving || params == null || host == null) {
            return false;
        }
        moving = true;
        params.flags &= ~WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        host.reapply();
        host.requestFocus();
        return true;
    }

    /**
     * 退出移动态：把 NOT_FOCUSABLE 放回去。
     *
     * @return true 表示状态真的变了
     */
    public boolean exit() {
        if (!moving || params == null || host == null) {
            return false;
        }
        moving = false;
        params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        host.reapply();
        return true;
    }

    /** 无条件回到常驻态（换外观 / 收起菜单时用），不看当前态。 */
    public void forceExit() {
        moving = false;
        if (params == null) {
            return;
        }
        params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        if (host != null) {
            host.reapply();
        }
    }
}
