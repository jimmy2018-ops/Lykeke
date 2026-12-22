package com.lykeke.launcher;

import android.app.Activity;
import android.view.View;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;

/**
 * 一个页面的日夜配色接线（UI 表现层）。
 *
 * <p><b>只做接线</b>：把「页面根背景」与「页面自己的换档出口」挂到进程单例
 * {@link ThemeApplier} 上，切档时刷底色、并把档位转交给调用方
 * （{@link ModeSink}）。本类<b>不写任何颜色值</b>——底色来自
 * {@link ThemeColors#background()}，页面内的色值映射由各页面自己按
 * {@code ui/ToolboxTileColors} 一处取。
 *
 * <p><b>为什么走回调而不是 {@code values-night/}</b>：{@code UiModeManager#setNightMode}
 * 需要 {@code MODIFY_DAY_NIGHT_MODE}（signature|privileged 级），本工程不依赖平台签名，
 * 系统 UiMode 只读不写（见 {@code daynight/DayNightApplier} 类注释）。资源限定符
 * {@code -night} 因此永远不会被激活，加了就是死资源。
 *
 * <p><b>生命周期</b>：{@link #bind()} 注册时立刻收到一次当前色，所以首帧就有颜色；
 * {@link #release()} 必须由宿主在销毁时调用——{@link ThemeApplier} 是进程单例，
 * 不摘就一直持有已销毁的页面视图，属 Activity 泄漏。可重复 {@code release()}。
 *
 * <p><b>与 {@code desktop/LauncherTheme} 同一模式</b>：那边是桌面的上色落地，这边是
 * 单页的薄壳，两者都只认 {@code ThemeApplier} 一个来源，不各自解释日夜档。
 */
final class PageThemeBinder implements IThemeApplier.Listener {

    /** 页面自己的换档出口：收到档位后去刷自己的视图。 */
    interface ModeSink {

        /**
         * @param dayNightMode {@link DayNightHelper#MODE_DAY} / {@link DayNightHelper#MODE_NIGHT}
         */
        void applyDayNight(int dayNightMode);
    }

    private final Activity host;
    private final int rootViewId;
    private final ModeSink sink;

    /** 注入的应用器（单测用）；为 null 时 {@link #bind()} 取进程单例。 */
    private final IThemeApplier injected;

    private IThemeApplier applier;
    private boolean bound;

    /**
     * 生产构造：应用器取进程单例 {@link ThemeApplier#getInstance()}。
     *
     * @param host       宿主页；为 null 时 {@link #bind()} 退化为「按日间档刷一次」
     * @param rootViewId 页面根视图的 id（刷底色的那个）
     * @param sink       页面自己的换档出口，可为 null
     */
    PageThemeBinder(Activity host, int rootViewId, ModeSink sink) {
        this(host, rootViewId, sink, null);
    }

    /**
     * 便于单测注入应用器：JVM 上没有真 Activity，也拿不到要能力门的进程单例。
     *
     * @param injected 显式应用器；为 null 时退回进程单例
     */
    PageThemeBinder(Activity host, int rootViewId, ModeSink sink, IThemeApplier injected) {
        this.host = host;
        this.rootViewId = rootViewId;
        this.sink = sink;
        this.injected = injected;
    }

    /**
     * 注册回调并立刻上色。
     *
     * <p>拿不到应用器（极端情况）时退化为「按日间档刷一次」：页面保留可读配色，
     * 不许因为一个还没建好的单例就整页无颜色。
     */
    void bind() {
        if (bound) {
            return;
        }
        bound = true;
        applier = injected != null ? injected : (host == null ? null : ThemeApplier.getInstance());
        if (applier == null) {
            paint(null);
            return;
        }
        applier.addListener(this);   // 注册即回调当前色：首帧不会没颜色
    }

    /** 摘掉回调；可重复调用。宿主销毁时必须调，否则 Activity 泄漏。 */
    void release() {
        if (applier != null) {
            applier.removeListener(this);
            applier = null;
        }
        bound = false;
    }

    @Override
    public void onThemeChanged(ThemeColors colors) {
        paint(colors);
    }

    /** 唯一上色点：根背景 + 把档位转给页面。 */
    private void paint(ThemeColors colors) {
        if (host != null && colors != null) {
            View root = host.findViewById(rootViewId);
            if (root != null) {
                root.setBackgroundColor(colors.background());
            }
        }
        if (sink != null) {
            sink.applyDayNight(modeOf(colors));
        }
    }

    /**
     * 当前该转给页面哪个档。
     *
     * {@code ThemeColors.nightColors().equals(colors)} 反推档位。主题色板引入之后，
     * 用户选了任意一支非出厂色，当前那套色就不再等于任何一个常量，反推会一律落到日间档
     * ——界面在夜里被刷成浅色版。档位只有一个真相：应用器记着的那个日夜档，
     * 因此改成直接问它；没有应用器（纯 JVM 单测 / 极端情况）时才按日间。
     *
     * @param colors 刚拿到的这套色；为 null 表示无应用器
     */
    private int modeOf(ThemeColors colors) {
        if (applier != null) {
            return applier.isNight() ? DayNightHelper.MODE_NIGHT : DayNightHelper.MODE_DAY;
        }
        return colors == null ? DayNightHelper.MODE_DAY
                : (ThemeColors.nightColors().equals(colors)
                ? DayNightHelper.MODE_NIGHT : DayNightHelper.MODE_DAY);
    }
}