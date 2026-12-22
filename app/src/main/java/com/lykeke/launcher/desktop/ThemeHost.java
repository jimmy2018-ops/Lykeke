package com.lykeke.launcher.desktop;

import com.lykeke.launcher.theme.ThemeApplier;

/**
 * 桌面主题接线（ui 层）。
 *
 * <p>与 {@link DayNightHost}、{@link DesignerHost} 同一分工：Activity 只持有一个薄壳，
 * 主题的真相在 {@link ThemeApplier}（domain 层），本类不落盘、不读存储、不判系统版本。
 *
 * <p>主题只剩日夜两档，由 daynight 模块驱动，桌面不再有切主题入口，
 * 所以本类只做一件事：把进程内唯一的应用器交给 {@link LauncherTheme} 取色。
 */
final class ThemeHost {

    private final ThemeApplier applier;

    ThemeHost() {
        this.applier = ThemeApplier.getInstance();
    }

    /** 主题色应用器（domain 层），交给 {@link LauncherTheme} 取色与注册回调。 */
    ThemeApplier applier() {
        return applier;
    }
}
