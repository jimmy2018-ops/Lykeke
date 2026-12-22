package com.lykeke.launcher.desktop;

/**
 * 壁纸模式「应用容器卡片」（方向 B）与宿主 / 业务层之间的 UI 接线契约（UI 表现层）。
 *
 * <p>本接口只定义 UI 层向上上报交互意图与状态变更的出口，不引入任何存储、扫描或
 * 平台权限实现；后续工程师接线时只需实现本契约并向 {@link AppContainerWiring}
 * 注入已装应用快照与动作路由（{@link IAppOpener} / {@link AppActionMenu} / 重扫回调）。
 */
public final class AppContainerContract {

    /** 加载中：展示骨架占位块，不显示假图标与假应用名。 */
    public static final int STATE_LOADING = 0;

    /** 已加载且无可用应用：展示空态与刷新 / 重扫入口。 */
    public static final int STATE_EMPTY = 1;

    /** 读取失败：展示错误状态点与重试入口。 */
    public static final int STATE_ERROR = 2;

    /** 已加载且有可用应用：展示单行横条 / 4×2 疏排分页网格。 */
    public static final int STATE_CONTENT = 3;

    private AppContainerContract() {
    }

    /**
     * 容器内交互事件回调，由桌面宿主或工程师注入的控制器实现。
     */
    public interface ActionListener {

        /** 点击或确认键启动某款应用。 */
        void onAppActivated(AppItem item);

        /** 长按或 MENU 键请求应用详情。 */
        void onAppInfoRequested(AppItem item);

        /** 长按或 MENU 键请求应用重命名。 */
        void onAppRenameRequested(AppItem item);

        /** 长按或 MENU 键请求卸载应用。 */
        void onAppUninstallRequested(AppItem item);

        /** 空态或错误态下点击「刷新 / 重新扫描 / 重试」。 */
        void onRefreshRequested();
    }

    /**
     * 开闭态变化监听：通知桌面宿主刷新返回钮显隐与按键守卫。
     */
    public interface ExpandedChangeListener {

        /**
         * @param expanded true 表示疏排分页浮卡已展开；false 表示已收起回底部横条
         */
        void onExpandedChanged(boolean expanded);
    }
}
