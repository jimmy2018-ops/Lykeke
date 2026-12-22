package com.lykeke.launcher.desktop;

import android.content.Intent;

/**
 * 桌面带回的开放服务 extra 消费点（UI 层）。
 *
 * <p>开放服务（{@link OpenServiceReceiver}）与悬浮球都不直接改桌面 UI：它们只带 extra
 * 拉起 {@link LauncherActivity}，由本类在 {@code onCreate} / {@code onNewIntent} 里消费，
 * 消费即移除 extra。抽屉、模式、音乐都是桌面的实例状态，跨组件直接改会破坏
 * 「UI 层自己拥有视图」的边界。
 *
 * <p><b>为什么单独成类</b>：{@link LauncherActivity} 已贴单文件行数上限（500 行），
 * 与 {@link AppDrawerHost} / {@link DockHost} 同一拆法；本类只做 extra 判定与转发，
 * 不碰 View、不读存储。
 *
 * <p><b>顺序固定</b>：音乐 → 抽屉 → 模式。反了会让 A6 被 HOME 分支改写成壁纸模式。
 */
final class OpenIntentHost {

    /** 打开内置音乐全屏页。 */
    interface MusicSink {
        void openMusicPage();
    }

    /** 打开应用抽屉（抽屉已开时保持现状）。 */
    interface DrawerSink {
        void openAppDrawer();
    }

    /** 切桌面模式；落盘与视图刷新归桌面，本类不碰。 */
    interface ModeSink {
        void requestModeSwitch(int mode);
    }

    private final MusicSink musicSink;
    private final DrawerSink drawerSink;
    private final ModeSink modeSink;

    private OpenIntentHost(MusicSink musicSink, DrawerSink drawerSink, ModeSink modeSink) {
        this.musicSink = musicSink;
        this.drawerSink = drawerSink;
        this.modeSink = modeSink;
    }

    /** 装配；三个出口都不可为 null。 */
    static OpenIntentHost attach(MusicSink musicSink, DrawerSink drawerSink, ModeSink modeSink) {
        return new OpenIntentHost(musicSink, drawerSink, modeSink);
    }

    /**
     * 按固定顺序消费一条 Intent 上的桌面 extra。
     *
     * @return true 表示这条 Intent 已被某条 extra 处理，调用方不要再走 HOME 分支
     */
    boolean consume(Intent intent) {
        if (intent == null) {
            return false;
        }
        return consumeMusic(intent) || consumeAppDrawer(intent) || consumeSwitchMode(intent);
    }

    /** 悬浮球「音乐」兜底：无外部应用时带回本 Intent，打开内置音乐全屏页。 */
    private boolean consumeMusic(Intent intent) {
        if (!intent.getBooleanExtra(QuickActions.EXTRA_OPEN_MUSIC, false)) {
            return false;
        }
        intent.removeExtra(QuickActions.EXTRA_OPEN_MUSIC);
        musicSink.openMusicPage();
        return true;
    }

    /** 开放服务 A5：打开应用抽屉；抽屉已开时保持现状，不重复扫盘。 */
    private boolean consumeAppDrawer(Intent intent) {
        if (!intent.getBooleanExtra(QuickActions.EXTRA_OPEN_APP_DRAWER, false)) {
            return false;
        }
        intent.removeExtra(QuickActions.EXTRA_OPEN_APP_DRAWER);
        drawerSink.openAppDrawer();
        return true;
    }

    /** 开放服务 A6：切模式；缺 extra / 类型不符整条忽略，越界由 clamp 钳制。 */
    private boolean consumeSwitchMode(Intent intent) {
        Integer mode = QuickActions.readLauncherModeExtra(intent);
        if (mode == null) {
            return false;
        }
        intent.removeExtra(QuickActions.EXTRA_LAUNCHER_MODE);
        modeSink.requestModeSwitch(LauncherMode.clamp(mode));
        return true;
    }
}
