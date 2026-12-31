package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.view.View;
import android.widget.ScrollView;

import com.lykeke.launcher.PageEntries;
import com.lykeke.launcher.R;
import com.lykeke.launcher.climate.ClimatePanelView;
import com.lykeke.launcher.cloud.CloudCredentialStore;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.drive.DriveModePageView;
import com.lykeke.launcher.ui.CloudSettingsPage;
import com.lykeke.launcher.ui.DayNightSettingsPage;
import com.lykeke.launcher.ui.HomeGuidePage;
import com.lykeke.launcher.ui.PageOverlay;
import com.lykeke.launcher.ui.ShortcutsVisibilitySection;

/**
 *
 * <p><b>补的是什么</b>：日夜设置与云盘设置原先只藏在工具箱的磁贴里——车主得先
 * 打开工具箱、再在一屏十几块磁贴里找到它。体检时普通用户的说法是「找不到」，
 * 而这四项（日夜 / 云盘 / 小部件 / 新手引导）恰好都是「装完第一天就要用」的。
 * 现在它们直接挂在桌面快捷菜单的第一组，一按就到。
 *
 * <p><b>为什么不搬磁贴</b>：工具箱里的磁贴一个都不动。诊断类（方控诊断 / 故障汇报）
 * 继续留在原位——那两页是全工程最清楚的页面之一，不该为了重排再碰它。
 * 本类只做「同一个页面，多开一个浅入口」，页面本身仍是同一份实现。
 *
 * 「再看一次新手引导」改成「使用说明」——打开的仍是工具箱那页
 * {@link HomeGuidePage}（四个板块原样），共用同一枚弹层。
 *
 * <p><b>为什么单独一个类</b>：{@link LauncherActivity} 贴着单文件行数上限；
 * 「三个页面 + 一份说明入口」的装配放进去必然顶穿。与 {@link AppPickerHost} /
 * {@link DesktopTilesHost} 同一分工：桌面只持有一个薄壳。
 *
 * <p><b>分层</b>：只 import {@code domain} 与 {@code ui}（页面与弹层），
 * 不碰 {@code data} / {@code storage}；云盘凭据落在 {@code cloud} 包的公开 API 里。
 */
final class CommonSettingsHost {

    /** 弹层同时只承载一页，开第二页前先收上一页。 */
    private final PageOverlay overlay;
    private final Activity activity;

    private CommonSettingsHost(Activity activity) {
        this.activity = activity;
        this.overlay = activity == null ? null : new PageOverlay(activity);
        // 两页常用设置与「使用说明」共用一个弹层：各造一枚会让「说明开着时又点日夜设置」
        // 叠出两个 Dialog（返回键先收谁要看窗口层级，用户会觉得按了没反应）
    }

    /**
     * 「快捷方式显示开关变了」的出口（宿主拿它让桌面立即跟上，不必重启）。
     *
     * <p><b>为什么由宿主注入而不是本类自己动手</b>：本类是弹层的薄壳，不认识桌面视图；
     * 而「刷壁纸模式那一段」是宿主的活（同一件事不许两处写）。
     */
    private ShortcutsVisibilitySection.OnChanged onShortcutsVisibility;

    /**
     * 注入「快捷方式显示开关变了」的出口；可重复调用，下一次开页面即生效。
     *
     * @param l 回调；null 时只落盘
     */
    void setOnShortcutsVisibilityChanged(ShortcutsVisibilitySection.OnChanged l) {
        this.onShortcutsVisibility = l;
    }

    /**
     * @param activity 宿主桌面；null 时所有动作静默（不崩、不弹）
     * @return 宿主持有的接线对象，永不为 null
     */
    static CommonSettingsHost attach(Activity activity) {
        return new CommonSettingsHost(activity);
    }

    // ---------------- 使用说明 ----------------

    /**
     * 快捷菜单的「使用说明」入口：打开工具箱里那页 {@link HomeGuidePage}
     * （自动开机 / 应用抽屉 / 默认桌面 / 拦截规则四个板块原样）。
     *
     * <p>为什么不复制一份说明页：同一份内容两处维护必然后面改岔，
     * 这里就做「同一页面，多一个浅入口」。能力门仍走弹层统一的
     * {@link FeatureFlags#FEATURE_HOME_GUIDE}（能力不足时弹层自己给占位页）。
     */
    void openUsageGuide() {
        if (activity == null || overlay == null) {
            return;
        }
        overlay.open(FeatureFlags.FEATURE_HOME_GUIDE, new PageOverlay.PageFactory() {
            @Override
            public View create() {
                return new HomeGuidePage(activity, CLOSE);
            }
        }, false);
    }

    /** 说明页是否开着（宿主判叠加层用）。 */
    boolean isUsageGuideOpen() {
        return overlay != null && overlay.isOpen();
    }

    /** 收起说明页（BACK 层清单里的一层）。 */
    void closeUsageGuide() {
        if (overlay != null) {
            overlay.close();
        }
    }

    // ---------------- 两页常用设置 ----------------

    /**
     * 日夜设置。
     *
     * <p>与工具箱里那块磁贴<b>同一个页面类、同一个控制器单例</b>，因此两边改的是同一份落盘配置。
     */
    void openDayNight() {
        if (activity == null || overlay == null) {
            return;
        }
        overlay.open(FeatureFlags.FEATURE_DAYNIGHT_LIGHT, new PageOverlay.PageFactory() {
            @Override
            public View create() {
                DayNightSettingsPage page = new DayNightSettingsPage(activity,
                        DayNightController.getInstance(activity), CLOSE);
                // 壁纸模式那一段的显示开关也在这一页（同一屏里，用户不用记两条路）
                page.attachShortcutsSection(onShortcutsVisibility);
                return page;
            }
        }, false);
    }

    /**
     * 云盘设置。
     *
     */
    void openCloudSettings() {
        if (activity == null || overlay == null) {
            return;
        }
        overlay.open(FeatureFlags.FEATURE_CLOUD_SETTINGS, new PageOverlay.PageFactory() {
            @Override
            public View create() {
                return new CloudSettingsPage(activity, new CloudCredentialStore(activity), CLOSE);
            }
        }, false);
    }

    void openTireSettings() {
        if (activity == null || overlay == null) {
            return;
        }
        overlay.open(FeatureFlags.FEATURE_TIRE_SETTINGS, new PageOverlay.PageFactory() {
            @Override
            public View create() {
                return PageEntries.tireSettingsPage(activity, CLOSE);
            }
        }, false);
    }

    void openClimate() {
        openOverlay(FeatureFlags.FEATURE_CLIMATE_PANEL, true,
                () -> PageEntries.climatePage(activity, CLOSE));
    }

    void openSeatMemory() {
        openOverlay(FeatureFlags.FEATURE_CLIMATE_PANEL, true, () -> {
            ClimatePanelView panel = PageEntries.climatePage(activity, CLOSE);
            View scroller = panel.findViewById(R.id.hvacScroll);
            if (scroller instanceof ScrollView) {
                scroller.post(() -> ((ScrollView) scroller).fullScroll(View.FOCUS_DOWN));
            }
            return panel;
        });
    }

    void openDriveMode() {
        openOverlay(FeatureFlags.FEATURE_DRIVE_MODE_PAGE, false,
                () -> new DriveModePageView(activity, CLOSE));
    }

    private void openOverlay(int feature, boolean hostClose, PageOverlay.PageFactory factory) {
        if (activity == null || overlay == null) {
            return;
        }
        overlay.open(feature, factory, hostClose);
    }

    // ---------------- 内部 ----------------

    /** 页面内「返回」的统一出口：收起当前弹层。 */
    private final View.OnClickListener CLOSE = new View.OnClickListener() {
        @Override
        public void onClick(View v) {
            if (overlay != null) {
                overlay.close();
            }
        }
    };
}
