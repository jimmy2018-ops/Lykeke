package com.lykeke.launcher;

import android.app.Activity;
import android.content.Intent;
import android.view.View;

import com.lykeke.launcher.data.AndroidForegroundProbe;
import com.lykeke.launcher.data.SettingsDestinationLauncher;
import com.lykeke.launcher.dockoverlay.DockHideSettings;
import com.lykeke.launcher.dockoverlay.ImmersiveStatusBarHost;
import com.lykeke.launcher.domain.ColorPickerSettings;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.IForegroundProbe;
import com.lykeke.launcher.domain.INavBarHost;
import com.lykeke.launcher.domain.IStatusBarHost;
import com.lykeke.launcher.domain.IWindowController;
import com.lykeke.launcher.domain.SettingsDestination;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.SteeringKeySettings;
import com.lykeke.launcher.domain.UnavailableStatusBarHost;
import com.lykeke.launcher.floatball.AccessibilityNavBarHost;
import com.lykeke.launcher.floatball.AndroidWindowController;
import com.lykeke.launcher.ui.AdvancedColorPage;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.PrivilegedPage;

/**
 *
 * <hr>
 * <p><b>为什么装配单独一个类</b>：五件事各有一个契约、一个真实实现、一个降级实现，
 * 还有一条跳转。全塞进 {@link PageEntries} 会让那个类同时顶到「单文件 500 行」
 * 与「单函数 50 行」两道门槛；而这里每一段都很短，放在一起正是一张
 * 「这台车上哪些能力真能用」的一览表。
 *
 * <p><b>分层</b>：本类在组合根（与 {@code PageEntries} 同包）——只有这里允许
 * 同时认识 {@code ui} 与 {@code data}（与 {@code ProbeWriteBridge} 同一口径）。
 * {@code ui/PrivilegedPage} 里的两条跳转因此经接口注入进来。
 *
 * <p><b>降级一律向保守那侧</b>：任何一个实现取不到，就换成如实报不可用的那一个；
 * 绝不因为「拿不到真的就传 null」，那会让界面在 {@code null} 上崩。
 */
final class PrivilegedEntry {

    /**
     * 本机是否具备强制停止别的应用的权限。
     *
     * {@code KILL_BACKGROUND_PROCESSES} 时探测如实返回 false；有平台签名并补上权限的
     * 实现方，这里自动变可用，界面一行不用改。
     *
     * @param activity 宿主；null 时按「没有权限」处理
     */
    static boolean hasKillPermission(Activity activity) {
        if (activity == null) {
            return false;
        }
        return activity.checkCallingOrSelfPermission(
                "android.permission.KILL_BACKGROUND_PROCESSES")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private PrivilegedEntry() {
    }

    /**
     * 造特权功能面板（唯一生产入口）。
     *
     * @param activity 宿主；可为 null（此时全部方法走降级实现，不返回 null）
     * @param onClose  关闭回调；null 时页内「返回」隐藏
     */
    static PrivilegedPage privilegedPage(Activity activity, View.OnClickListener onClose) {
        PrivilegedPage page = new PrivilegedPage(activity,
                navHostOf(activity),
                statusBarHostOf(activity),
                windowControllerOf(activity),
                steeringSettingsOf(activity),
                dockHideSummaryOf(activity),
                activity == null ? null : new Navigations(activity),
                onClose);
        page.setKillPermissionAvailable(hasKillPermission(activity));
        return page;
    }

    /**
     * 造高级自定义颜色页。
     *
     * <p><b>1034 这个业务功能点在这里被真正问到</b>：{@code FEATURE_ADVANCED_COLOR} 落在
     * BASE（取色是纯本地计算 + 自绘控件，API 19 全档可用），所以这条判断今天恒真；
     * 它存在的意义是把「这一页能不能开」与「用户有没有打开自定义颜色」
     * 分成两件事——前者归能力门，后者归页内的总开关，混成一条会出现
     * 「车机型号不对就打不开设置页」，那不是用户能理解的理由。
     *
     * @param activity 宿主；可为 null
     * @param onClose  关闭回调
     */
    static AdvancedColorPage advancedColorPage(Activity activity, View.OnClickListener onClose) {
        boolean supported = FeatureAccess.canOpen(FeatureFlags.FEATURE_ADVANCED_COLOR,
                EffectiveGate.get());
        return new AdvancedColorPage(activity, colorSettingsOf(activity),
                PageNightMode.isNight(), supported, onClose);
    }

    // ---------------- 五个能力的装配 ----------------

    /**
     * 导航栏动作：真实实现（复用既有无障碍服务）；能力门说不行就换成降级实现。
     *
     * <p><b>1032 这个业务功能点在这里被真正问到</b>：{@code FEATURE_NAV_BAR_ACTIONS}
     * 落到 106 号能力（23+）。19~22 档由能力门判不可用，本方法据此交出
     * {@link com.lykeke.launcher.domain.UnavailableNavBarHost}——
     * 界面照旧画出四个按钮，但每一个都置灰并写明「系统版本较低」，
     * 不是把整段删掉（保留可见、只置灰，是项目约定 §1 的口径）。
     */
    static INavBarHost navHostOf(Activity activity) {
        if (activity == null) {
            return new com.lykeke.launcher.domain.UnavailableNavBarHost();
        }
        if (!FeatureAccess.canOpen(FeatureFlags.FEATURE_NAV_BAR_ACTIONS, EffectiveGate.get())) {
            return new com.lykeke.launcher.domain.UnavailableNavBarHost(
                    com.lykeke.launcher.domain.UnavailableNavBarHost.Cause.VERSION, false);
        }
        return new AccessibilityNavBarHost(activity);
    }

    /**
     *
     * <p>与 Dock 设置页那一段共用 {@link ImmersiveStatusBarHost}（内部即
     * {@code StatusBarImmersiveWiring}）——同一功能不再有两套实现，落盘也只有一个键。
     * 能力门说这台车机没有 {@code policy_control} 机制时，界面由
     * {@link IStatusBarHost#isSupported()} 置灰，并由 {@code unavailableReason()}
     * 说清是哪一步不可用。
     *
     * @param activity 宿主；null 时返回如实报不可用的降级实现
     */
    static IStatusBarHost statusBarHostOf(Activity activity) {
        if (activity == null) {
            return new UnavailableStatusBarHost();
        }
        return new ImmersiveStatusBarHost(activity);
    }

    /**
     * 窗口层级：真实实现（只改本应用自己的窗口）；能力门说不行时返回 null。
     *
     * <p><b>1035 这个业务功能点在这里被真正问到</b>：{@code FEATURE_WINDOW_LAYER} 落在
     * BASE，任何安卓车机都通，所以这条判断今天恒真——但它让「哪天这一档被收窄」
     * 这件事有了唯一的落点，也让界面拿到一个明确的「不可用」而不是一场 NPE。
     */
    static IWindowController windowControllerOf(Activity activity) {
        if (activity == null) {
            return null;
        }
        if (!FeatureAccess.canOpen(FeatureFlags.FEATURE_WINDOW_LAYER, EffectiveGate.get())) {
            return null;
        }
        return new AndroidWindowController(activity);
    }

    /** 转向盘键配置：落盘走进程级设置口。 */
    static SteeringKeySettings steeringSettingsOf(Activity activity) {
        return new SteeringKeySettings(activity == null ? null : SettingsStores.get(activity));
    }

    /** 自定义颜色配置：落盘走进程级设置口。 */
    static ColorPickerSettings colorSettingsOf(Activity activity) {
        return new ColorPickerSettings(activity == null ? null : SettingsStores.get(activity));
    }

    /**
     * 按包名隐藏 Dock 的现状摘要。
     *
     * <p><b>口径来自既有实现，不另建一份</b>：可用性问
     * {@link IForegroundProbe#isSupported()}（与 Dock 设置页那一段同一个判据），
     * 开关与数量读 {@link DockHideSettings}（同一个落盘键）。
     *
     * @param activity 宿主；null 时返回「不支持」摘要
     */
    static PrivilegedPage.DockHideSummary dockHideSummaryOf(Activity activity) {
        if (activity == null) {
            return new PrivilegedPage.DockHideSummary(false, false, 0);
        }
        IForegroundProbe probe = new AndroidForegroundProbe(activity);
        DockHideSettings settings = new DockHideSettings(SettingsStores.get(activity));
        return new PrivilegedPage.DockHideSummary(probe != null && probe.isSupported(),
                settings.isEnabled(), settings.hiddenPackages().size());
    }

    // ---------------- 两条跳转 ----------------

    /**
     * 跳转实现（UI 层不碰 {@code startActivity}，两条跳转都收在这里）。
     *
     * <p>无障碍设置页走既有 {@link SettingsDestinationLauncher} 的同一个探测 + 打开出口，
     * <b>不写第二个实现</b>——那正是「五项目的地」当初要收口的东西。
     */
    private static final class Navigations implements PrivilegedPage.Navigations {

        private final Activity activity;

        Navigations(Activity activity) {
            this.activity = activity;
        }

        @Override
        public boolean openAccessibilitySettings() {
            return SettingsDestinationLauncher.open(activity, SettingsDestination.ACCESSIBILITY);
        }

        @Override
        public void openDockHideSettings() {
            // 「按包名隐藏」那一段在 Dock 设置页里；本页只把用户送到那一页。
            // 跳桌面不是「启动别的应用」——它起的是本工程自己的 LauncherActivity，
            // 与 data/SettingsDestinationLauncher 打开系统设置页是同一类「换一屏」的动作。
            // 传进去的 extra 由 LauncherActivity 忽略即可（它认不得就什么都不做），
            // 所以本类不新增任何接收方，也不改桌面行为。
            if (activity == null || activity.isFinishing()) {
                return;
            }
            Intent intent = new Intent(activity, com.lykeke.launcher.desktop.LauncherActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try {
                activity.startActivity(intent);
            } catch (RuntimeException ignored) {
                // 固件裁掉了桌面入口时静默降级：状态行已经写了完整路径（去 Dock 设置里选）
            }
        }
    }
}
