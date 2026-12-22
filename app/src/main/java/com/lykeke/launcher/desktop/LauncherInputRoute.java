package com.lykeke.launcher.desktop;

import android.view.KeyEvent;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.HomeKeyDecision;
import com.lykeke.launcher.domain.HomeKeyTarget;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.keys.KeyGestureDispatcher;
import com.lykeke.launcher.keys.KeyGestureHub;

/**
 *
 * （门槛 500）——顶在上限上，下一轮任何一行改动都会超标。它身上挂了三件不同的事：
 * Activity 生命周期、视图装配、输入翻译。抽出来的正是第三件：
 * 本类只回答「这个键 / 这一次菜单动作 / 这一次点击，该落到哪个既有出口」。
 *
 * <p><b>行为与抽出前逐行等价</b>：下列方法体<b>原样搬移</b>（连注释一起），
 * 调用顺序、短路顺序、null 判据一个字符都没改：
 * {@code onKeyDown} / {@code onKeyUp} → {@link #handleKeyDown} / {@link #handleKeyUp}；
 * {@code handleBack} / {@code requestModeSwitch} / {@code beginDesignEdit} / {@code handleHomeKey} /
 * {@code toggleQuickMenu} / {@code openVolumePanel} / {@code isVolumePanelShowing} /
 * {@code closeVolumePanel} / {@code openAppDrawer} / {@code openMusicPage} /
 * {@code wireLyricStage} / {@code isLyricStageShowing} / {@code handleLyricStageModeKey} /
 * {@code closeLyricStage} / {@code releaseLyricStage} / {@code wireNavTouch} /
 * {@code syncBackButton} / {@code releaseNavTouch} / {@code isPickerOpen} /
 * {@code refreshDrawerIfOpen} / {@code isReordering} / {@code cancelReordering} /
 * {@code isContextMenuOpen} / {@code dismissContextMenu} / {@code isGuideOpen} /
 * {@code closeGuide}，以及内部类 {@code GestureTarget}。
 *
 * <p><b>为什么字段是包内可见</b>：装配出来的十几个宿主与视图都挂在宿主的字段上，
 * 本类要读它们才能回答「这一层开着吗 / 这个键该给谁」。宿主的字段因此去掉了
 * {@code private}（同一个包的 UI 协作类之间互通，与 {@link LauncherTeardown.Parts} /
 * {@link LauncherBackRouter.Layers} 的做法一致）；<b>没有新增任何状态</b>，
 * 本类自己不持有一个字段级的可变值，只是宿主的视图。
 *
 * <p><b>为什么 BACK 层清单不在这里</b>：{@code backLayers()} 里那十一层与返回钮显隐
 * 读的是同一份清单，{@link LauncherBackRouter} 的类注释已把它定为「唯一真相来源」；
 * 层清单留在宿主，本类只把 BACK 交回去（{@link #handleBack()}），不自己判该收哪一层。
 * {@code closeDockOverlays} / {@code hideEmbed} / {@code openApp} 同理留在宿主——
 * 它们是「收桌面」的共用落点，四个退出路径都要落进去，留在宿主才看得见全貌。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code R}、{@code domain}（HOME 键判定与
 * 落盘出口）与 {@code keys}（按键分档）。不 import {@code data} / {@code net}，
 * 不自己落盘、不判系统版本。
 */
final class LauncherInputRoute {

    private final LauncherActivity host;

    /**
     * @param host 宿主桌面（各视图与宿主的字段来源；构造期只存引用，不做任何装配）
     */
    LauncherInputRoute(LauncherActivity host) {
        this.host = host;
    }

    // ---------------- 按键路由 ----------------

    /**
     * DOWN 的全部分支（原 {@code LauncherActivity#onKeyDown} 方法体）。
     *
     * @param keyCode 键码
     * @param event   按键事件（取 {@code getRepeatCount} 与 {@code getAction}）
     * @return true 表示已消费；false 表示交回 {@code super.onKeyDown}
     */
    boolean handleKeyDown(int keyCode, KeyEvent event) {
        // 屏保（ScreensaverView）自己的 onKeyDown 写了「不看键码，任意键退出」，
        // 但那条路永远不会被走到——屏保是桌面根容器里的一个子视图，按键从
        // Activity → LauncherInputRoute 就已被各分支吃掉，根本到不了它的 onKeyDown。
        // 实测：屏保在屏时按下 BACK / DPAD_DOWN，画面一字未变。
        // 此处把它放回 Activity 层最前面：消费该键 → 与触摸走同一个 requestExit 出口。
        if (host.screensaver != null && host.screensaver.isShowing()) {
            host.screensaver.exit();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            handleBack();
            // 桌面角色不退应用：BACK 一律吞掉
            return true;
        }
        // 带不进主焦点链，所以「Dock 最后一站 UP → 查看」与「查看 DOWN → Dock 最后一站」
        // 这两条边只能在这里判；带不在屏上时第一条判据即返回 false，行为与本功能之前一致。
        if (host.alertBand != null && host.alertBand.handleKeyDown(keyCode)) {
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_HOME) {
            // 出厂档（TARGET_WALLPAPER）与这一行在此之前的行为逐字等价；
            // 判定（含「交给系统」那一档）全在 domain/HomeKeyDecision，本类只拿结论。
            handleHomeKey();
            // 桌面角色不退应用：HOME 一律吞掉（消费与否没变，变的只是跳到哪一页）
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            onMenuKeyDown();
            return true;
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
                && handleLyricStageModeKey()) {
            return true;
        }
        // DPAD 左右：焦点树没人消费时切模式（无触摸屏车机兜底）
        if (host.gestures != null && host.gestures.handleKeyDown(keyCode, event.getRepeatCount())) {
            return true;
        }
        if (host.keyManager.handleGestureEvent(keyCode, true,
                KeyGestureDispatcher.CHANNEL_FOREGROUND, KeyGestureHub.nowMs())) return true;
        if (host.keyManager.handleKeyEvent(keyCode, event.getAction())) return true;
        return false;
    }

    /**
     * UP 的全部分支（原 {@code LauncherActivity#onKeyUp} 方法体）。
     *
     * @param keyCode 键码
     * @param event   按键事件
     * @return true 表示已消费；false 表示交回 {@code super.onKeyUp}
     */
    boolean handleKeyUp(int keyCode, KeyEvent event) {
        // 抬起先喂给分档（双击 / 长按要靠它定案），再走老的「一次抬起一个动作」那条路
        if (host.keyManager.handleGestureEvent(keyCode, false,
                KeyGestureDispatcher.CHANNEL_FOREGROUND, KeyGestureHub.nowMs())) return true;
        if (host.keyManager.handleKeyEvent(keyCode, event.getAction())) return true;
        return false;
    }

    /** 统一的 BACK 策略：层清单与优先级都在 {@link LauncherNavigation}（唯一出口）。 */
    boolean handleBack() {
        return host.navigation != null && host.navigation.handleBack();
    }

    // ---------------- 菜单 / 模式 / 编辑态 ----------------

    /**
     *
     * <p><b>根因</b>：{@link MapModeView#dispatchKeyEvent} 实现了「MENU → 底图圆角矩形 ↔ 正圆切换」，
     * 但本类在 Activity 层把 MENU 提前消费（原来只有「开快捷菜单」一条路），
     * {@code MapModeView} 永远收不到这条键——实测按 MENU 只弹出快捷菜单、底图不变。
     *
     * <p><b>修法</b>：按当前模式分路——地图模式 → 底图形态切换；其余模式 → 快捷菜单。
     * 不依赖焦点链（实测焦点常落在 Dock「全景」按钮，而非 {@code MapModeView} 子树），
     * 只看「现在在哪个模式」，判定稳定可预测。
     *
     * <p><b>旋钮可达</b>：地图模式下快捷菜单改走触摸（单击空白区
     * {@code modeContainer.setOnClickListener}），与 {@link MapModeView} 原始设计一致
     * （注释 196-200 行：MENU = 底图切换）。
     */
    private void onMenuKeyDown() {
        if (host.modeWallpaper != null && host.modeWallpaper.appContainer().handleMenuKey()) return;
        if (host.launcherManager != null && host.modeMap != null
                && host.launcherManager.getLauncherMode() == LauncherMode.MODE_MAP) {
            host.modeMap.toggleBackdropShape();
            return;
        }
        toggleQuickMenu();
    }

    /** 开合快捷菜单（MENU 键非地图模式、空白处单击两条入口共用）。 */
    void toggleQuickMenu() {
        if (host.quickMenu.isShowing()) host.quickMenu.hide(); else host.quickMenu.show();
        syncBackButton();
    }

    /**
     * 手势 / 方向键 / HOME 切模式：落盘细节与编辑态拦截在 {@link LauncherGestures}。
     *
     * @param mode 目标模式
     */
    void requestModeSwitch(int mode) {
        if (host.gestures != null) {
            host.gestures.requestModeSwitch(mode,
                    host.designerHost != null && !host.designerHost.canSwitchMode());
        }
    }

    /**
     *
     * <p><b>为什么单独一句而不在入口处直接调 {@code beginEdit}</b>：编辑态一进去，
     * 悬浮返回钮的判据（{@code hasOpenLayer}）就变了。原来两处入口都不刷，
     * 于是编辑页里既看不到返回钮、又只有实体 BACK 能退——无障碍没开就被困住。
     * 进入与退出在同一处刷一次，与菜单开合、抽屉开合同一口径。
     */
    void beginDesignEdit() {
        if (host.designerHost != null) {
            host.designerHost.beginEdit(host.launcherManager.getLauncherMode());
            syncBackButton();
        }
    }

    /**
     *
     * <p><b>这里能拦到 HOME，只有一条原因</b>：本 Activity 此刻在前台，
     * {@code Activity.onKeyDown} 会先拿到 {@code KEYCODE_HOME}。别的应用在前台时
     * 本方法根本不会被调用——那条路本工程没有权限走，如实登记在
     * {@link HomeKeyDecision} 类头里，不假装做到。
     *
     * <p>开关关掉 / 档位是「交给系统」/ 已经在目标页时都<b>不切</b>——
     * 重复切会把目标页自己的状态重置（例如车辆页的滚动位置）。
     */
    void handleHomeKey() {
        host.hideEmbed();   // 早期迭代：内嵌态下按 HOME 先收回内嵌，再走跳页判定
        HomeKeyDecision decision = new HomeKeyDecision(SettingsStores.get(host));
        int current = host.launcherManager != null
                ? host.launcherManager.getLauncherMode() : LauncherMode.MODE_WALLPAPER;
        if (decision.decide(HomeKeyDecision.interceptionAvailable(true), current)
                == HomeKeyDecision.RESULT_SWITCH) {
            requestModeSwitch(HomeKeyTarget.modeOf(decision.target()));
        }
    }


    /**
     *
     * <p>入口挂在快捷菜单的「音量」行上：菜单能 MENU 键一键唤出、方向键全程可达，
     * 因此无触摸屏也走得通。入口视图一并传进去，弹窗关闭时焦点回到那一行，
     * 方向键不会「关掉之后掉到不知哪里」。
     */
    void openVolumePanel() {
        host.volumeHost.show(host.findViewById(R.id.qm_row_volume));
    }

    /** 音量弹窗是否开着（BACK 层清单与返回钮显隐读同一句）。 */
    boolean isVolumePanelShowing() {
        return host.volumeHost.isShowing();
    }

    /** 收起音量弹窗（BACK 层清单的关闭动作）。 */
    void closeVolumePanel() {
        host.volumeHost.handleBack();
        syncBackButton();
    }

    // ---------------- 抽屉 / 音乐页 ----------------

    /** Dock「应用」动作：打开应用抽屉（与快捷菜单里的「应用抽屉」同一条路）。 */
    void openAppDrawer() {
        host.quickMenu.hide();
        host.appDrawerHost.open();
        syncBackButton();
    }

    /** Dock「音乐」动作：打开内置音乐全屏页。 */
    void openMusicPage() {
        host.pages.openMusic();
        syncBackButton();
    }

    /** 卸载回跳刷新：只在抽屉打开时重扫，关着的时候下一次打开会自己 loadApps。 */
    void refreshDrawerIfOpen() {
        if (host.drawerOverlay != null && host.drawerOverlay.getVisibility() == View.VISIBLE) {
            host.appDrawerHost.loadApps();
        }
    }


    /** 接线细节在 {@link LyricStageHost}（挂载 / 展开 / 收起 / 取词四条线都在那边）。 */
    void wireLyricStage() {
        host.lyricStageHost = LyricStageHost.attach(host, host.modeWallpaper);
    }

    boolean isLyricStageShowing() {
        return host.lyricStageHost != null && host.lyricStageHost.isShowing();
    }

    /**
     *
     * <p>返回 false 表示舞台没显示或没挂切换回调，这时左右键仍按老规矩去切模式。
     */
    boolean handleLyricStageModeKey() {
        return host.modeWallpaper != null && host.modeWallpaper.handleLyricStageModeKey();
    }

    void closeLyricStage() {
        if (host.lyricStageHost != null) host.lyricStageHost.hide();
    }

    void releaseLyricStage() {
        if (host.lyricStageHost != null) {
            host.lyricStageHost.release();
            host.lyricStageHost = null;
        }
    }


    /**
     *
     * 但车主实测推翻了那个前提——无障碍没开、又不是默认桌面时三个出口一起断。
     * 现在边缘滑动与返回键、返回钮落到同一个 {@link #handleBack()}。
     */
    void wireNavTouch() {
        host.navigation = new LauncherNavigation(host, host.rootLayout, host.navBarController,
                host::backLayers);
        host.navigation.wire();
        // AppContainerHost 已在 wire() 里通过 wiring.setExpandedChangeListener 注册了
        // syncBackButton 回调；此处不再重复注册，避免两次 setExpandedChangeListener 互相覆盖。
    }

    /** 叠加层状态变化后刷新返回钮显隐（判据与返回策略同源）。 */
    void syncBackButton() {
        if (host.navigation != null) {
            host.navigation.syncBackButton();
        }
    }

    /** 摘掉触摸导航的回调，并把控制器上的宿主引用清空（进程级单例不能钉住已销毁的桌面）。 */
    void releaseNavTouch() {
        if (host.navBarController != null) host.navBarController.setNavigationTarget(null);
        if (host.navigation != null) {
            host.navigation.release();
            host.navigation = null;
        }
    }

    // ---------------- BACK 层清单的各个判据 ----------------

    /** 重排模式（含槽位重排对话框）是否开着。 */
    boolean isReordering() {
        return host.dockHost != null
                && (host.dockHost.isReordering() || host.dockHost.isReorderDialogShowing());
    }

    void cancelReordering() {
        if (host.dockHost == null) return;
        if (host.dockHost.isReorderDialogShowing()) host.dockHost.dismissReorderDialog(false);
        host.dockHost.cancelReorder();
    }

    boolean isContextMenuOpen() {
        return host.gestures != null && host.gestures.isContextMenuOpen();
    }

    /** 收起长按上下文菜单。 */
    void dismissContextMenu() {
        if (host.gestures != null) host.gestures.dismissContextMenu();
    }

    boolean isGuideOpen() {
        return (host.commonSettings != null && host.commonSettings.isUsageGuideOpen())
                || (!isCoveredByOverlay() && hasDesktopHintOpen());
    }

    /** 收起说明层与两条首启轻提示（同一层里，BACK 一次收一层）。 */
    void closeGuide() {
        if (host.commonSettings != null) host.commonSettings.closeUsageGuide();
        if (!isCoveredByOverlay()) {
            if (host.firstRunHintHost != null) host.firstRunHintHost.close();
            if (host.floatBallHintHost != null) host.floatBallHintHost.close();
        }
    }

    private boolean hasDesktopHintOpen() {
        return (host.firstRunHintHost != null && host.firstRunHintHost.isOpen())
                || (host.floatBallHintHost != null && host.floatBallHintHost.isOpen());
    }

    /** 抽屉 / 全屏页 / 快捷菜单盖在桌面之上时，桌面层提示条不可见，BACK 应先收浮层。 */
    private boolean isCoveredByOverlay() {
        return (host.drawerOverlay != null && host.drawerOverlay.getVisibility() == View.VISIBLE)
                || (host.pages != null && host.pages.isPageOpen())
                || (host.quickMenu != null && host.quickMenu.isShowing());
    }

    // ---------------- 手势宿主出口 ----------------

    /** 任一应用选择弹层开着（底栏槽位 / 桌面快捷方式 / 小部件 / 小窗共用同一份弹层实现）。 */
    boolean isPickerOpen() {
        return (host.dockAppHost != null && host.dockAppHost.isPickerOpen())
                || (host.shortcutHost != null && host.shortcutHost.isPickerOpen())
                || (host.tilesHost != null && (host.tilesHost.isWidgetPickerOpen()
                        || host.tilesHost.isEmbedPickerOpen()));
    }

    /** 手势宿主出口：四个动作各接本类 / 宿主一个既有方法，不加新逻辑（长按菜单的出口见 wireModeGestures）。 */
    LauncherGestures.Target gestureTarget() {
        return new GestureTarget();
    }

    /** 手势宿主出口（供 {@code LauncherWiring#wireModeGestures} 取用）。 */
    private final class GestureTarget implements LauncherGestures.Target {
        @Override
        public void switchMode(int mode) {
            requestModeSwitch(mode);
        }

        @Override
        public void openDrawer() {
            openAppDrawer();
        }

        @Override
        public void toggleQuickMenu() {
            LauncherInputRoute.this.toggleQuickMenu();
        }

        @Override
        public boolean blocksModeKey() {
            return host.quickMenu.isShowing()
                    || host.drawerOverlay.getVisibility() == View.VISIBLE
                    || host.pages.isPageOpen() || isPickerOpen() || isLyricStageShowing()
                    || isAppContainerExpanded();
        }
    }

    boolean isAppContainerExpanded() {
        return host.modeWallpaper != null && host.modeWallpaper.appContainer().isExpanded();
    }

    void collapseAppContainer() {
        if (host.modeWallpaper != null) host.modeWallpaper.appContainer().collapse();
    }

    /** 供装配期使用：宿主的自定义键管理器（`wireModeGestures` 之类要它）。 */
    CustomKeyManager keyManager() {
        return host.keyManager;
    }
}
