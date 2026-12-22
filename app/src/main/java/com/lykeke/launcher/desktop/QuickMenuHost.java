package com.lykeke.launcher.desktop;

/**
 * 桌面快捷菜单的动作接线（ui 层）。
 *
 * <p>从 {@link LauncherActivity} 抽出来只为行数：宿主已经贴着单文件行数上限，
 * 「菜单 6 行 → 6 个动作」这层纯转发不该继续占它的预算。
 *
 * <p>本类不落盘、不读存储、不碰视图细节：只把
 * {@link QuickMenuView.OnQuickMenuListener} 的每一行翻成宿主的一个已有出口
 * （打开抽屉 / 进编辑态 / 导航重排 / 打开应用选择弹层 / 打开工具箱）。
 *
 * 一样只是「转发给宿主的既有方法」，本类仍然不判能力、不碰页面类——
 * 那三页的装配与能力门在 {@link CommonSettingsHost} 里。
 *
 * {@code DockHost.openReorderDialog()}，本类不新写重排逻辑、不碰槽位数据。
 */
final class QuickMenuHost implements QuickMenuView.OnQuickMenuListener {

    private final QuickMenuView menu;

    private final Runnable openAppDrawer;
    private final Runnable beginDesignEdit;
    private final Runnable beginDockDesign;
    private final Runnable beginNavReorder;
    private final Runnable openDockAppPicker;
    private final Runnable openDockReorder;
    private final Runnable openShortcutPicker;
    private final Runnable openWidgetPicker;
    private final Runnable openRecentTasks;
    private final Runnable openToolbox;
    private final Runnable openDayNight;
    private final Runnable openCloudSettings;
    private final Runnable openVolume;
    private final Runnable openUsageGuide;

    private QuickMenuHost(QuickMenuView menu, Runnable[] actions) {
        this.menu = menu;
        this.openAppDrawer = actions[0];
        this.beginDesignEdit = actions[1];
        this.beginDockDesign = actions[2];
        this.beginNavReorder = actions[3];
        this.openDockAppPicker = actions[4];
        this.openDockReorder = actions[5];
        this.openShortcutPicker = actions[6];
        this.openWidgetPicker = actions[7];
        this.openRecentTasks = actions[8];
        this.openToolbox = actions[9];
        this.openDayNight = actions[10];
        this.openCloudSettings = actions[11];
        this.openVolume = actions[12];
        this.openUsageGuide = actions[13];
    }

    /**
     * 接线；可重复调用（后接的覆盖前一个监听）。
     *
     * @param menu              快捷菜单视图，为 null 时什么都不做
     * @param openAppDrawer     打开应用抽屉
     * @param beginDesignEdit   进入当前模式的磁贴编辑态
     * @param beginNavReorder   进入导航栏槽位重排模式
     * @param openDockAppPicker 打开底栏应用选择弹层
     * @param openShortcutPicker 打开桌面快捷方式选择弹层
     * @param openToolbox       打开本应用的工具箱
     */
    static void attach(QuickMenuView menu, Runnable openAppDrawer, Runnable beginDesignEdit,
                       Runnable beginDockDesign, Runnable beginNavReorder,
                       Runnable openDockAppPicker, Runnable openDockReorder,
                       Runnable openShortcutPicker,
                       Runnable openWidgetPicker, Runnable openRecentTasks,
                       Runnable openToolbox, Runnable openDayNight, Runnable openCloudSettings,
                       Runnable openVolume, Runnable openUsageGuide) {
        if (menu == null) {
            return;
        }
        menu.setOnQuickMenuListener(new QuickMenuHost(menu, new Runnable[]{
                openAppDrawer, beginDesignEdit, beginDockDesign, beginNavReorder,
                openDockAppPicker, openDockReorder, openShortcutPicker, openWidgetPicker,
                openRecentTasks, openToolbox, openDayNight, openCloudSettings, openVolume,
                openUsageGuide}));
    }

    /** 选动作前先收菜单：菜单留着会挡住随后的编辑覆盖层 / 抽屉 / 弹层。 */
    private void dismissThen(Runnable action) {
        menu.hide();
        if (action != null) {
            action.run();
        }
    }

    @Override
    public void onAppDrawerPicked() {
        if (openAppDrawer != null) {
            openAppDrawer.run();
        }
    }

    @Override
    public void onDesignPicked() {
        dismissThen(beginDesignEdit);
    }

    @Override
    public void onDockDesignPicked() {
        dismissThen(beginDockDesign);
    }

    @Override
    public void onNavReorderPicked() {
        dismissThen(beginNavReorder);
    }

    @Override
    public void onDockAppsPicked() {
        dismissThen(openDockAppPicker);
    }

    /**
     *
     * <p>先收菜单再开弹层：菜单留着会盖在对话框上面（两者都是浮层，菜单在窗口层、
     * 对话框在窗口之上，叠起来就是「点了没反应」）。出口本身是
     * {@code DockHost.openReorderDialog()}——本类不新写重排逻辑。
     */
    @Override
    public void onDockReorderPicked() {
        dismissThen(openDockReorder);
    }

    @Override
    public void onShortcutsPicked() {
        dismissThen(openShortcutPicker);
    }

    @Override
    public void onWidgetsPicked() {
        dismissThen(openWidgetPicker);
    }

    @Override
    public void onSettingsPicked() {
        dismissThen(openToolbox);
    }

    /** 最近任务：先收菜单再开页，否则菜单面板会盖在最近任务页上面。 */
    @Override
    public void onRecentTasksPicked() {
        dismissThen(openRecentTasks);
    }

    @Override
    public void onDayNightPicked() {
        dismissThen(openDayNight);
    }

    @Override
    public void onCloudSettingsPicked() {
        dismissThen(openCloudSettings);
    }

    /**
     *
     * <p>菜单留着会盖在 Dialog 之上（前者是桌面内的视图层，Dialog 是独立窗口层，
     * 用户会看到菜单底下透出半个音量面板）。出口是宿主已有的 {@code volumeHost}，
     * 本类不新写音量逻辑。
     */
    @Override
    public void onVolumePicked() {
        dismissThen(openVolume);
    }

    /** 使用说明：先收菜单再开页，否则菜单面板会压在说明页上面。 */
    @Override
    public void onUsageGuidePicked() {
        dismissThen(openUsageGuide);
    }
}
