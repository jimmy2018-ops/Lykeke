package com.lykeke.launcher.dockoverlay;

/**
 * 悬浮 Dock 栏的编排器（业务领域层，纯 Java）。
 *
 * <p><b>本类零 {@code android.view} / {@code android.content} / {@code android.app} import</b>，
 * 因此能在 JVM 单测里用一个假窗口 + 一个假定时器把整条生命周期跑通：
 * 开关 → 退到后台 → 挂窗 → 点开 → 无操作 5 秒收回 → 桌面回前台 → 摘窗。
 *
 * <p><b>它只干三件事</b>：把状态迁移交给 {@link DockOverlayState}、把窗口动作交给
 * {@link DockWindow}、把「无操作 5 秒」交给 {@link Scheduler}。三件事本身各有自己的
 * 唯一实现，本类不复制其中任何一条判断——否则改一处忘一处，就是「点了没反应」的来历。
 *
 * <p><b>为什么定时器也要抽接口</b>：{@code Handler.postDelayed} 在 JVM 单测里拿不到 Looper，
 * 而「5 秒无操作就收回」恰恰是最容易写错的一条（忘了在收起时取消、每次触摸不重置）。
 * 抽出 {@link Scheduler} 之后，单测能直接喊 {@code fire()} 验时序，不必等 5 秒。
 *
 * <p><b>窗口挂载失败不抛异常</b>：车机上开不出悬浮窗（没授权 / 被厂商裁掉）是常态，
 * 失败只表现为「状态说该显示、窗口其实没挂上」，下一次状态变化会再试一次；
 * 用户从界面上看到的就是「没有那一条」，与历次悬浮窗功能的降级口径一致。
 */
public final class DockOverlayController {

    /**
     * 承载这条 Dock 的窗口（ui 层实现）。
     *
     * <p>用接口而不是直接持有 {@code WindowManager}，是为了让本类留在纯 JVM 可测的范围里。
     */
    public interface DockWindow {

        /**
         * 把窗口挂上屏幕（已挂上时应是幂等的）。
         *
         * @return true 表示窗口确实在屏上了
         */
        boolean attach();

        /** 摘掉窗口；没挂上时是空操作。 */
        void detach();

        /**
         * 按状态重画：收起态只留细横条，展开态铺开一行。
         *
         * @param expanded true 表示展开态
         */
        void render(boolean expanded);
    }

    /** 「无操作 N 秒后收回」的定时器（ui 层用 {@code Handler} 实现，单测用假实现）。 */
    public interface Scheduler {

        /**
         * 延迟执行一次。
         *
         * @param delayMs 延迟毫秒
         * @param task    到点执行的任务
         */
        void postDelayed(long delayMs, Runnable task);

        /** 取消所有挂着的延迟任务；没挂着时是空操作。 */
        void cancel();
    }

    private final DockOverlayState state = new DockOverlayState();
    private final DockWindow window;
    private final Scheduler scheduler;
    private final long autoCollapseMs;

    /** 窗口此刻是否真在屏上。 */
    private boolean attached;

    /** 到点收回的那一个任务；与 {@link Scheduler#cancel()} 成对使用。 */
    private final Runnable autoCollapseTask = new Runnable() {
        @Override
        public void run() {
            onAutoCollapse();
        }
    };

    /**
     * @param window         窗口实现，可为 null（无窗口时状态照常迁移，只是什么都不挂）
     * @param scheduler      定时器，可为 null（此时不自动收回，展开态只能手动收起）
     * @param autoCollapseMs 无操作多久收回，调用方应已用
     *                      {@link DockOverlayStyle#clampAutoCollapseMs(long)} 夹过
     */
    public DockOverlayController(DockWindow window, Scheduler scheduler, long autoCollapseMs) {
        this.window = window;
        this.scheduler = scheduler;
        this.autoCollapseMs = autoCollapseMs;
    }

    // ---------------- 状态查询 ----------------

    /** 当前状态，取值见 {@link DockOverlayState#MODE_HIDDEN} 等。 */
    public int mode() {
        return state.mode();
    }

    /** 窗口此刻是否该挂着。 */
    public boolean isShowing() {
        return state.isShowing();
    }

    /** 是否展开态。 */
    public boolean isExpanded() {
        return state.isExpanded();
    }

    /** 窗口是否真的在屏上（{@link #isShowing()} 说的是「该显示」，本方法说的是「挂上了」）。 */
    public boolean isAttached() {
        return attached;
    }

    // ---------------- 状态驱动 ----------------

    /**
     * 用户开关（设置页 / 工具箱磁贴）。
     *
     * @return 状态是否因此变化
     */
    public boolean setEnabled(boolean enabled) {
        if (!state.setEnabled(enabled)) {
            return false;
        }
        settle();
        return true;
    }

    /**
     * 本应用是否有 Activity 在前台（由 {@link DockOverlayForeground} 上报）。
     *
     * @return 状态是否因此变化
     */
    public boolean setSelfForeground(boolean foreground) {
        if (!state.setSelfForeground(foreground)) {
            return false;
        }
        settle();
        return true;
    }

    /**
     *
     * <p><b>只接一个布尔</b>：不可知已经被上游折算成 false，本类不再做第二套判断
     * （见 {@code domain/ForegroundYield#shouldYield}）。
     *
     * @param hidden true 表示要按包名隐藏
     * @return 状态是否因此变化
     */
    public boolean setHiddenByPackage(boolean hidden) {
        if (!state.setHiddenByPackage(hidden)) {
            return false;
        }
        settle();
        return true;
    }

    /**
     * 点细横条 / 点展开态空白：收起与展开放进同一个入口。
     *
     * @return 状态是否因此变化
     */
    public boolean handleTap() {
        if (!state.tap()) {
            return false;
        }
        settle();
        return true;
    }

    /** 展开（已展开时无动作）；返回是否真的展开了。 */
    public boolean expand() {
        if (!state.expand()) {
            return false;
        }
        settle();
        return true;
    }

    /** 收起（已收起时无动作）；返回是否真的收起了。 */
    public boolean collapse() {
        if (!state.collapse()) {
            return false;
        }
        settle();
        return true;
    }

    /**
     * 展开态里发生了任何操作（点应用 / 方向键移焦点）：把 5 秒倒计时重新起算。
     *
     * <p>不重置就变成「展开后第五秒收掉、不管用户正在选第几个应用」，那是最难用的一种。
     */
    public void onInteraction() {
        if (state.isExpanded()) {
            scheduleAutoCollapse();
        }
    }

    /**
     * 倒计时到点。
     *
     * @return 是否真的收起了；已经收起 / 已隐藏时为 false
     */
    public boolean onAutoCollapse() {
        if (!state.collapse()) {
            return false;
        }
        settle();
        return true;
    }

    /**
     * 服务销毁：摘窗、停表，不留任何还活着的定时任务。
     *
     * <p>顺序给死了：先停表再摘窗——反过来的话，摘窗后到点的那一次回调会把
     * 已经扔掉的窗口对象再操作一遍。
     */
    public void release() {
        cancelAutoCollapse();
        if (attached && window != null) {
            window.detach();
        }
        attached = false;
    }

    // ---------------- 内部：把状态同步到窗口与定时器 ----------------

    /** 状态变了之后唯一要做的事：窗口该不该挂、该画哪一态、倒计时起不起。 */
    private void settle() {
        if (!state.isShowing()) {
            hideWindow();
            return;
        }
        if (!attached && window != null) {
            attached = window.attach();
        }
        if (attached) {
            window.render(state.isExpanded());
        }
        scheduleAutoCollapse();
    }

    /** 该藏起来了：先停表，再摘窗。 */
    private void hideWindow() {
        cancelAutoCollapse();
        if (attached && window != null) {
            window.detach();
        }
        attached = false;
    }

    /** 收起态不要表、展开态重新起表；每次调用都把旧表撤掉，因此不会并存两个倒计时。 */
    private void scheduleAutoCollapse() {
        if (scheduler == null) {
            return;
        }
        scheduler.cancel();
        if (state.isExpanded()) {
            scheduler.postDelayed(autoCollapseMs, autoCollapseTask);
        }
    }

    /** 单独抽出来是为了让 {@link #release()} 不必重复判空。 */
    private void cancelAutoCollapse() {
        if (scheduler != null) {
            scheduler.cancel();
        }
    }
}
