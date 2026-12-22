package com.lykeke.launcher.pip;

/**
 * 飞屏（副屏 Presentation）的状态机（业务领域层，纯 Java，零 android import）。
 *
 * <p><b>它只干两件事</b>：
 * <ol>
 *   <li>维护「是否应该显示副屏内容」的状态（开关 × 有没有副屏）；</li>
 *   <li>把「要显示 / 要隐藏」的命令发给 {@link Presenter} 接口，由上层（服务）实现。</li>
 * </ol>
 *
 * <p><b>状态迁移规则（状态机完整）</b>：
 * <ul>
 *   <li>已开启 + 有副屏 → {@link Presenter#show(int)}（displayId 透传）；</li>
 *   <li>关闭 / 无副屏 → {@link Presenter#hide()}。</li>
 * </ul>
 *
 * <p><b>幂等设计</b>：同一个副屏 ID 重复 attach 安全，已显示的不会再开一次；
 * 重复 detach / disable 也安全。
 *
 * <p><b>不落盘</b>：设置落盘在 {@link FlyScreenSettings}，本类不持有存储引用。
 */
public final class FlyScreenController {

    /**
     * 副屏 Presentation 的呈现出口（由 FlyScreenService 实现）。
     */
    public interface Presenter {

        /**
         * 在指定副屏上显示导航内容（已显示时应幂等）。
         *
         * @param displayId 副屏 Display ID（来自 DisplayManager）
         */
        void show(int displayId);

        /** 隐藏并释放 Presentation；未显示时是空操作。 */
        void hide();
    }

    private final Presenter presenter;

    private boolean enabled;
    private int connectedDisplayId = FlyScreenSettings.NO_DISPLAY;
    private boolean showing;

    /**
     * @param presenter 呈现出口；为 null 时状态迁移照常，只是什么都不渲染（单测场景）
     */
    public FlyScreenController(Presenter presenter) {
        this.presenter = presenter;
    }

    // ---- 状态驱动 ----

    /**
     * 用户开关变更。
     *
     * @param enabled true 表示要显示
     * @return 状态是否因此变化
     */
    public boolean setEnabled(boolean enabled) {
        if (this.enabled == enabled) {
            return false;
        }
        this.enabled = enabled;
        settle();
        return true;
    }

    /**
     * 副屏连接（DisplayManager.DisplayListener.onDisplayAdded 时调）。
     *
     * @param displayId 新接入的副屏 ID
     * @return 状态是否因此变化
     */
    public boolean onDisplayConnected(int displayId) {
        if (connectedDisplayId == displayId) {
            return false;
        }
        connectedDisplayId = displayId;
        settle();
        return true;
    }

    /**
     * 副屏断开（DisplayManager.DisplayListener.onDisplayRemoved 时调）。
     *
     * @param displayId 断开的副屏 ID；若与当前不符则忽略
     * @return 状态是否因此变化
     */
    public boolean onDisplayDisconnected(int displayId) {
        if (connectedDisplayId != displayId) {
            return false;
        }
        connectedDisplayId = FlyScreenSettings.NO_DISPLAY;
        settle();
        return true;
    }

    // ---- 状态查询 ----

    /** 当前是否开启。 */
    public boolean isEnabled() {
        return enabled;
    }

    /** 当前是否正在副屏显示。 */
    public boolean isShowing() {
        return showing;
    }

    // ---- 内部 ----

    /** 按当前状态决定显示还是隐藏，并执行。 */
    private void settle() {
        boolean wantShow = enabled && connectedDisplayId != FlyScreenSettings.NO_DISPLAY;
        if (wantShow == showing) {
            return;
        }
        showing = wantShow;
        if (presenter == null) {
            return;
        }
        if (wantShow) {
            presenter.show(connectedDisplayId);
        } else {
            presenter.hide();
        }
    }
}
