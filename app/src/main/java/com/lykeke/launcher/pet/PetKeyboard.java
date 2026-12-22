package com.lykeke.launcher.pet;

/**
 * 桌宠的方向键通路（UI 表现层的纯逻辑，可 JVM 单测）。
 *
 * <p><b>为什么从服务里拆出来</b>：{@code floatball/FloatBallService} 已经背着窗口生命周期、
 * 菜单交互、无障碍导航、智能显隐四件事，代码行数贴着单文件红线。按键通路自带三段
 * （模式判定 → 动作执行 → 窗口标志位翻转），是完整的一件事，所以单独一个类，
 * 服务那边只剩一句委托。
 *
 * <p><b>为什么常驻态收不到键</b>：悬浮窗一旦常驻可获焦，桌面所有方向键都被它吃掉
 * 「宠物态 + 用户主动进入移动态」时才打开；触摸用户点气泡即可，按键用户用 MENU 键进。
 *
 * <p><b>位移走哪条路</b>：全部经宿主的 {@link Host#moveBy(int, int)}，
 * 而那个实现与手指拖动<b>同一条出口</b>（{@code FloatBallLocator}），
 * 因此边界夹取、落盘时机、菜单方位全都不用重写一份。
 */
public final class PetKeyboard {

    /** 宿主要提供的几件事实与动作，全部由 {@code FloatBallService} 实现。 */
    public interface Host {

        /** 菜单是否展开（展开时按键全归菜单）。 */
        boolean isMenuExpanded();

        /** 是否处于移动态。 */
        boolean isMovingMode();

        /** 进入移动态（窗口短暂可获焦）。 */
        void enterMovingMode();

        /** 退出移动态（还回焦点）。 */
        void exitMovingMode();

        /** 展开原有 6 项菜单（不重造菜单）。 */
        void expandMenu();

        /**
         * 把桌宠挪一段位移并落盘。
         *
         * <p>实现必须与拖动共用同一条出口，否则会出现「方向键挪的位置不落盘」。
         *
         * @param dx 横向位移（像素，正数向右）
         * @param dy 纵向位移（像素，正数向下）
         */
        void moveBy(int dx, int dy);

        /** 屏幕密度，用于把 dp 步长换成像素。 */
        float density();
    }

    private final Host host;

    /**
     * @param host 宿主；null 时所有方法都是空操作（服务销毁后迟到的按键回调可能碰到）
     */
    public PetKeyboard(Host host) {
        this.host = host;
    }

    /**
     * 分发一次按键。
     *
     * <p><b>两个沿都消费、只执行一次</b>：两个沿都执行会一次按键挪两格；
     * 而抬起沿不消费会被系统转成一次点击，又挪一格。
     *
     * @param keyCode 键码
     * @param action  {@code KeyEvent.ACTION_DOWN} / {@code ACTION_UP}
     * @return true 表示已消费（不许漏给底下的桌面）
     */
    public boolean handle(int keyCode, int action) {
        if (host == null) {
            return false;
        }
        PetKeyRouter.Mode mode = modeOf();
        PetKeyRouter.Action routed = PetKeyRouter.actionOf(keyCode, mode);
        if (!PetKeyRouter.consumes(routed)) {
            return mode == PetKeyRouter.Mode.COLLAPSED && handleEntryKey(keyCode, action);
        }
        if (PetKeyRouter.isExecuteEdge(action)) {
            execute(routed);
        }
        return true;
    }

    /** 当前窗口态：菜单优先，其次移动态。 */
    private PetKeyRouter.Mode modeOf() {
        if (host.isMenuExpanded()) {
            return PetKeyRouter.Mode.MENU;
        }
        return host.isMovingMode() ? PetKeyRouter.Mode.MOVING : PetKeyRouter.Mode.COLLAPSED;
    }

    /**
     * 常驻态的入口键：MENU 进移动态。
     *
     * <p>没有这一步，按键用户在宠物态<b>永远进不了</b>移动态——常驻态收不到方向键，
     * 而方向键只在移动态才被认。这是「没有触摸屏也能走完」的关键一环。
     */
    private boolean handleEntryKey(int keyCode, int action) {
        if (keyCode != PetKeyRouter.KEY_ENTRY) {
            return false;
        }
        if (PetKeyRouter.isExecuteEdge(action)) {
            host.enterMovingMode();
        }
        return true;
    }

    /** 执行一次动作。 */
    private void execute(PetKeyRouter.Action action) {
        if (action == PetKeyRouter.Action.OPEN_MENU) {
            host.expandMenu();
            return;
        }
        if (action == PetKeyRouter.Action.EXIT_MOVING) {
            host.exitMovingMode();
            return;
        }
        int step = PetKeyRouter.stepPx(host.density());
        int dx = PetKeyRouter.moveX(action, step);
        int dy = PetKeyRouter.moveY(action, step);
        if (dx != 0 || dy != 0) {
            host.moveBy(dx, dy);
        }
    }
}
