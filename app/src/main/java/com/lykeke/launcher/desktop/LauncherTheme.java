package com.lykeke.launcher.desktop;

import android.content.Context;
import android.widget.FrameLayout;

import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.BrightnessHost;

/**
 * 桌面配色落地（UI 表现层，P6 / 主题系统模块）。
 *
 * <p>把「当前该用哪套主题色」翻译成具体的视图切换：根布局背景 + 壁纸模式 + 车辆模式 +
 * 地图模式 + 应用抽屉。主题色本身不在这里算——配色值全部来自 domain 层的 {@link ThemeApplier}
 * （只有日 / 夜两档），本类<b>不硬编码任何颜色</b>，也不再自己拼 {@code R.color}。
 *
 * <p>日夜来源有三个（高德广播、定时调度、手动切换），但落地方式只有这一份，
 * 不在 Activity 里各写一遍。{@link #applyMode(int)} 把日夜档转给应用器重算，
 * 应用器按 {@link IThemeApplier.Listener} 回调新色，本类据此上色。
 *
 * <p>分层：本类只碰 View，不判系统版本、不读配置、不碰闹钟、不读存储。
 * 生命周期由宿主负责：构造时注册回调，销毁时必须调 {@link #release()} 摘掉，
 * 否则 {@link ThemeApplier} 单例会一直持有已回收的桌面视图。
 */
final class LauncherTheme implements DayNightHost.ThemeSink, IThemeApplier.Listener {

    private final FrameLayout root;
    private final WallpaperModeView wallpaper;
    private final VehicleModeView vehicle;
    private final MapModeView map;
    private final AppDrawerView drawer;
    private final ThemeApplier applier;
    /**
     * 屏幕亮度接线（#108）：日夜档一变就跟着调亮度。
     *
     * <p><b>为什么挂在本类而不是另起一套定时器</b>：本类就是「日夜档落地」的唯一出口
     * （高德广播 / 定时调度 / 手动切换三条来源最后都汇到 {@link #applyMode(int)}）。
     * 亮度另起一套判断，迟早出现「界面已经切夜间、亮度还是白天档」。
     */
    private final BrightnessHost brightness;

    /**
     *
     * <p><b>为什么 Dock 归本类管</b>：本类是「日夜档落地」的唯一出口
     * （高德广播 / 定时调度 / 手动切换三条来源最后都汇到 {@link #applyMode(int)}）。
     * Dock 之前不分日夜，切档后仍是上一档的底与字色——
     * 派单 §4 验收第 5 条明写「Dock 也要接上档位」。
     *
     * <p>装配期由宿主 {@link #setDock(DockBarView)} 挂上；为 null 时本类照旧工作
     * （纯 JVM 单测没有真 Dock）。
     */
    private DockBarView dock;

    /**
     * 挂上 Dock 栏（装配期调用一次）。
     *
     * @param dock Dock 栏；为 null 时解绑
     */
    void setDock(DockBarView dock) {
        this.dock = dock;
    }

    /**
     * @param root      桌面根布局，用于铺主题背景色
     * @param wallpaper 壁纸模式页
     * @param vehicle   车辆模式页
     * @param map       地图模式页
     * @param drawer    应用抽屉
     * @param applier   主题色应用器（domain），取当前色并注册变化回调
     */
    LauncherTheme(FrameLayout root, WallpaperModeView wallpaper, VehicleModeView vehicle,
                  MapModeView map, AppDrawerView drawer, ThemeApplier applier) {
        this(root, wallpaper, vehicle, map, drawer, applier,
                root == null ? null : root.getContext());
    }

    /**
     * 便于单测：亮度接线由调用方注入（JVM 上没有真窗口）。
     *
     * @param context 挂载亮度接线用的 Context；为 null 时只保留状态、不写窗口
     */
    LauncherTheme(FrameLayout root, WallpaperModeView wallpaper, VehicleModeView vehicle,
                  MapModeView map, AppDrawerView drawer, ThemeApplier applier, Context context) {
        this.root = root;
        this.wallpaper = wallpaper;
        this.vehicle = vehicle;
        this.map = map;
        this.drawer = drawer;
        this.applier = applier;
        this.brightness = BrightnessHost.attach(context);
        if (applier != null) {
            applier.addListener(this);   // 注册即拿到当前色，首帧不会没有底色
        } else {
            paint(null);
        }
    }

    /** 高德广播优先，未收到广播按系统时钟算日夜档（onCreate / onResume 各一次）。 */
    void follow(int amapDayNightMode) {
        applyMode(DayNightHelper.resolveMode(amapDayNightMode));
    }

    @Override
    public void applyMode(int mode) {
        if (root == null) {
            return;
        }
        int resolved = DayNightHelper.resolveMode(mode);
        if (applier != null) {
            applier.onDayNightChanged(resolved);   // 重算主题色，变化时回调本类上色
        }
        paint(applier != null ? applier.currentColors() : null);
        if (wallpaper != null) {
            wallpaper.setDayNightMode(resolved);
        }
        if (vehicle != null) {
            vehicle.setDayNightMode(resolved);
        }
        if (map != null) {
            map.setDayNightMode(resolved);
        }
        if (drawer != null) {
            drawer.setDayNightMode(resolved);
        }
        // 不刷这一句，柔和玻璃 外观就会一直停在装配期那一档：切到夜间后卡片还是白底黑字。
        refreshSoftGlassLook(resolved);
        if (dock != null) {
            dock.setSoftGlassLook(resolved);
        }
        brightness.applyMode(resolved);        // #108：亮度跟着同一档走，不另起定时器
    }

    @Override
    public void onThemeChanged(ThemeColors colors) {
        paint(colors);
    }

    /** 摘掉主题回调。页面销毁时调用，可重复调用。 */
    void release() {
        if (applier != null) {
            applier.removeListener(this);
        }
        brightness.release();      // 进程单例 / 窗口都不能被已销毁的桌面钉住
    }

    /**
     * 亮度重贴入口（#108）：桌面回前台时由宿主叫一次，让窗口属性重新贴回来。
     *
     * <p>为什么不能只在 {@link #applyMode(int)} 里贴：切走应用、系统弹过亮度面板之后，
     * 窗口属性会被系统重置；回前台不重贴就会退化成系统背光——
     * 界面还是夜间档、屏幕却亮得像白天。
     */
    void reapplyBrightness() {
        brightness.reapply();
    }

    /** 唯一上色点：主题色没拿到（无应用器）时保留布局自带背景，不刷成透明。 */
    private void paint(ThemeColors colors) {
        if (root == null || colors == null) {
            return;
        }
        root.setBackgroundColor(colors.background());
    }


    /**
     *
     * <p><b>为什么放在这里而不是各模式自己判</b>：三模式的卡片（天气 / 胎压 / 音乐 /
     * 车辆 / 导航）都要走同一套 柔和玻璃 外观，而「柔和玻璃 外观长什么样」这件事
     * 只有一处真相（{@link com.lykeke.launcher.ui.SoftGlassScheme} 的角色映射）。
     * 本类是三模式共有的上色出口，
     * 一次调用把三边都刷齐——各模式各判一次就成了三份可能走样的真相。
     *
     * 用户口径「领克主题色要么黑要么白，所以白天模式就是白，黑夜模式就是黑」。
     *
     * @param mode 日夜档（未判定按日间）
     */
    void applySoftGlassLook(int mode) {
        if (wallpaper != null) {
            wallpaper.setSoftGlassLook(mode);
        }
        if (vehicle != null) {
            vehicle.setSoftGlassLook(mode);
        }
        if (map != null) {
            map.setSoftGlassLook(mode);
        }
    }

    /**
     *
     * （{@code LauncherActivity#initViews} 里一句 {@code theme.applySoftGlassLook()}），
     * 因为它当时是「不分日夜」的单一体系，切档不影响它。
     * 现在它跟档了，切档后就必须重刷——否则屏幕上留的是上一档的底与字色。
     *
     * {@code setSoftGlassDayNight}</b>。
     *
     * <p><b>为什么</b>：老口径是「卡片与小部件的档位由各自的
     * {@code setDayNightMode} 内部处理，不必从外面刷一遍」。
     * 可<b>桌面快捷方式段</b>（{@code DesktopShortcutRow}）不是卡片——
     * 底与字必须一起按档换；只靠它自己的 {@code setDayNightMode} 换字色，
     * 底不会被换到。
     *
     * <p>实拍（浅色壁纸·夜间档）量到那一格：底 (253,254,255)（纯白）、
     * 字也是白 —— <b>白底白字</b>，整行看不见。
     * 根因就是切档时那一格只换了字、没换底（或连字也没换）。
     *
     * <p><b>为什么只推「壁纸底座」那一层</b>：卡片与小部件的档位由各自的
     * {@code setDayNightMode} 内部处理（{@link #applyMode(int)} 上面那一链已经推过），
     * 不必再从外面刷一遍——刷两遍就是两份会走样的真相。
     * 只有壁纸底座的蒙层不归任何卡片管，需要宿主单独推一次。
     *
     * <p><b>为什么不用「记住当前档再判断」的写法</b>：本类已经有一条
     * {@link #applyMode(int)} 链，柔和玻璃 外观的档与那一链的档<b>必然是同一个</b>
     * （{@code DayNightHelper.resolveMode} 之后传下去），
     * 再记一份就是第二份状态，两份迟早不一样。
     *
     * @param mode 已解析过的日夜档
     */
    private void refreshSoftGlassLook(int mode) {
        if (wallpaper != null) {
            wallpaper.setSoftGlassLook(mode);
            wallpaper.setSoftGlassDayNight(mode);
        }
        if (vehicle != null) {
            vehicle.setSoftGlassLook(mode);
            vehicle.setSoftGlassDayNight(mode);
        }
        if (map != null) {
            map.setSoftGlassLook(mode);
        }
    }
}
