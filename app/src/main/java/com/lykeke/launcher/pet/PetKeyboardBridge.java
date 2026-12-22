package com.lykeke.launcher.pet;

/**
 * 桌宠按键宿主的生产实现适配（UI 表现层）。
 *
 * <p><b>为什么单独一个类</b>：{@link PetKeyboard.Host} 有七个方法，写成匿名内部类会占
 * {@code FloatBallService} 二十多行，把它 497 行的读数直接顶穿单文件红线。
 * 本类只是把七件事转发给一个 {@link Actions} 接口——<b>服务那边于是只剩一句
 * 「new 一次」</b>，与 {@code FloatBallLocator} / {@code FloatBallSwitch} 同一套拆法。
 *
 * <p><b>为什么不让服务直接实现 PetKeyboard.Host</b>：那样 {@code movingMode} /
 * {@code menuExpanded} 两个私有字段就得开包级可见，窗口状态会从服务漏到 pet 包。
 * 转发一层，服务仍是窗口状态的唯一持有者。
 */
public final class PetKeyboardBridge implements PetKeyboard.Host {

    /** 服务侧真正干活的那几个动作。 */
    public interface Actions {

        /** 菜单是否展开。 */
        boolean isMenuExpanded();

        /** 是否处于移动态。 */
        boolean isMovingMode();

        /** 进移动态。 */
        void enterMovingMode();

        /** 退移动态。 */
        void exitMovingMode();

        /** 展开原有菜单。 */
        void expandMenu();

        /**
         * 挪一段位移并落盘。
         *
         * @param dx 横向像素
         * @param dy 纵向像素
         */
        void moveBy(int dx, int dy);

        /** 屏幕密度。 */
        float density();
    }

    private final Actions actions;

    public PetKeyboardBridge(Actions actions) {
        this.actions = actions;
    }

    @Override
    public boolean isMenuExpanded() {
        return actions.isMenuExpanded();
    }

    @Override
    public boolean isMovingMode() {
        return actions.isMovingMode();
    }

    @Override
    public void enterMovingMode() {
        actions.enterMovingMode();
    }

    @Override
    public void exitMovingMode() {
        actions.exitMovingMode();
    }

    @Override
    public void expandMenu() {
        actions.expandMenu();
    }

    @Override
    public void moveBy(int dx, int dy) {
        actions.moveBy(dx, dy);
    }

    @Override
    public float density() {
        return actions.density();
    }
}
