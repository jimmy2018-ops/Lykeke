package com.lykeke.launcher.ui;

import com.lykeke.launcher.theme.ThemeApplier;

/**
 * 弹层页读「现在是哪一档」的唯一入口（UI 表现层）。
 *
 * <p><b>为什么不能各页自己读 {@code DayNightController#peekInstance()}</b>：
 * 那个单例只由 {@code getInstance()} 构造，弹层页一律只 {@code peek}。工具箱进程冷启动
 * 走「工具箱」图标直接进来时，单例还不存在，于是每页都退化成日间档——夜间档下点开
 * 任何一页都是亮的。实测：日间切夜间再开关于页，两档像素差只有 7.22，等于没换档。</p>
 *
 * <p><b>为什么认 {@code ThemeApplier}</b>：它是进程单例、构造即存在，而且桌面与工具箱
 * 都已经把「高德广播推来的当前档」喂给它（{@code LauncherTheme} / {@code AmapThemeBridge}）。
 * 弹层页只问「当前是哪一档」，不参与判定、不自己算时钟、不落盘。</p>
 *
 * {@code currentColors().equals(ThemeColors.nightColors())} 判档。主题色板引入之后，
 * 用户选了任意一支非出厂色，当前那套色就不再等于任何一个常量——判档会一律落到日间档，
 * 表现为「夜里选了个颜色，全站页面立刻变成浅底」。现在直接问应用器记着的档位，
 * 颜色怎么换都不影响判定。</p>
 *
 * <p><b>兜底顺序</b>：应用器可用就认它；不可用（极端情况，或纯 JVM 单测）再退回
 * {@code DayNightController} 的落盘值；两者都没有按日间（与 {@code ThemeApplier}
 * 「未收到通知前按日间」同一口径）。</p>
 */
public final class PageNightMode {

    private PageNightMode() {
    }

    /**
     * 当前是否夜间档。
     *
     * @return true 表示夜间档
     */
    public static boolean isNight() {
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            return applier.isNight();
        }
        com.lykeke.launcher.daynight.DayNightController controller =
                com.lykeke.launcher.daynight.DayNightController.peekInstance();
        return controller != null
                && com.lykeke.launcher.daynight.DayNightHelper.isNightMode(controller.currentMode());
    }

    /**
     * 当前是否夜间档，折算成 {@code DayNightHelper} 的整数档。
     *
     * <p>给仍然收整数档的旧调用点（{@code ToolboxTileColors} 一族）用，
     * 免得它们各自再写一遍三元判断。
     *
     * @return {@code 0} 日间 / {@code 1} 夜间
     */
    public static int mode() {
        return isNight() ? 1 : 0;
    }
}
