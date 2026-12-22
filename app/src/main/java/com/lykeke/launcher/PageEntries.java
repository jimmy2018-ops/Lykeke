package com.lykeke.launcher;

import android.app.Activity;
import android.view.View;

import com.lykeke.launcher.camera360.Camera360Controller;
import com.lykeke.launcher.camera360.Camera360SettingsStore;
import com.lykeke.launcher.camera360.UnavailableTurnSignalSource;
import com.lykeke.launcher.climate.ClimatePanelView;
import com.lykeke.launcher.climate.HvacController;
import com.lykeke.launcher.cloud.CloudCredentialStore;
import com.lykeke.launcher.data.DiagnosticExporter;
import com.lykeke.launcher.data.FactoryResetRunner;
import com.lykeke.launcher.data.FileBrowserActions;
import com.lykeke.launcher.daynight.DayNightController;
import com.lykeke.launcher.desktop.DockAppSlots;
import com.lykeke.launcher.desktop.LanTransferPageView;
import com.lykeke.launcher.desktop.TireHost;
import com.lykeke.launcher.desktop.UpdatePageView;
import com.lykeke.launcher.dockoverlay.DockOverlaySettings;
import com.lykeke.launcher.dockoverlay.DockOverlaySettingsPage;
import com.lykeke.launcher.drive.DriveModePageView;
import com.lykeke.launcher.files.FileBrowserDialogs;
import com.lykeke.launcher.files.FileBrowserPage;
import com.lykeke.launcher.floatball.FloatBallTileBinder;
import com.lykeke.launcher.floatball.OverlayPermissionRow;
import com.lykeke.launcher.hud.HudDevice;
import com.lykeke.launcher.hud.HudSettingsStore;
import com.lykeke.launcher.keys.CustomKeyManager;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.CarModelSettings;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.task.TaskEditorView;
import com.lykeke.launcher.ui.AboutPage;
import com.lykeke.launcher.ui.AmbientLightPage;
import com.lykeke.launcher.ui.BugReportPage;
import com.lykeke.launcher.ui.Camera360SettingsPage;
import com.lykeke.launcher.ui.CarModelSettingsPage;
import com.lykeke.launcher.ui.CloudSettingsPage;
import com.lykeke.launcher.ui.ClusterPositionPage;
import com.lykeke.launcher.ui.ClockSettingsPage;
import com.lykeke.launcher.ui.DayNightSettingsPage;
import com.lykeke.launcher.ui.FactoryResetPage;
import com.lykeke.launcher.ui.HudSettingsPage;
import com.lykeke.launcher.ui.HomeGuidePage;
import com.lykeke.launcher.ui.KeyCapturePage;
import com.lykeke.launcher.ui.KeyMapPage;
import com.lykeke.launcher.ui.MemoryCleanPage;
import com.lykeke.launcher.ui.PageOverlay;
import com.lykeke.launcher.ui.SettingsDirectPage;
import com.lykeke.launcher.ui.StorageCleanPage;
import com.lykeke.launcher.ui.TireSettingsPage;
import com.lykeke.launcher.ui.ScenesPage;

/**
 *
 * <p><b>为什么抽出来</b>：这些登记长在 {@code MainActivity.initPageEntries()} 里，
 * 派单要求「阈值是硬约束」，所以整段搬到本类：宿主只留三行（建弹层、建侦察页装配点、调这里），
 * 每一页的构造细节仍只有一处。
 *
 * <p><b>为什么不是「按业务拆成好几个小类」</b>：这里全部是同一件事的不同条目——
 * 「哪个控件 id 对应哪个页面」的登记表。拆成多个类只会让「入口在哪」分散到五处，
 * 反而更难查。同包同族的 {@code DefaultModeHelper} / {@code MusicSearchHelper} 是同一个做法。
 *
 * <p><b>能力门判定不在这里</b>：全部交给 {@link PageOverlay#bind} 统一过
 * {@code FeatureAccess}，本类不比较任何版本号，也不判断「能不能开」。
 */
public final class PageEntries {

    private PageEntries() {
    }

    /**
     * 把工具箱上的每一个页面入口登记到弹层上。
     *
     * @param activity   宿主页
     * @param overlay    宿主的全屏页弹层
     * @param probeEntry 接口侦察页的装配点（磁贴已隐藏，入口在关于页版本行的连击门后）
     * @param onClose    页面内「返回」的回调（宿主给的是 {@code overlay.close()}）
     */
    static void register(Activity activity, PageOverlay overlay, VendorProbeEntry probeEntry,
                         View.OnClickListener onClose) {
        if (activity == null || overlay == null) {
            return;
        }
        registerCabinPages(activity, overlay, onClose);
        registerConsolePages(activity, overlay, probeEntry, onClose);
    }

    /** 座舱与桌面页：空调 / 驾驶模式 / 定时任务 / 局域网 / 更新。 */
    private static void registerCabinPages(Activity activity, PageOverlay overlay,
                                           View.OnClickListener onClose) {
        bind(activity, overlay, R.id.btnClimate, FeatureFlags.FEATURE_CLIMATE_PANEL, true,
                () -> climatePage(activity, onClose));
        bind(activity, overlay, R.id.btnDriveMode, FeatureFlags.FEATURE_DRIVE_MODE_PAGE, false,
                () -> new DriveModePageView(activity, onClose));
        bind(activity, overlay, R.id.btnTask, FeatureFlags.FEATURE_TASK_SCHEDULER, false,
                () -> new TaskEditorView(activity, onClose));
        bind(activity, overlay, R.id.btnLanTransfer, FeatureFlags.FEATURE_LAN_TRANSFER, true,
                () -> lanTransferPage(activity, overlay, onClose));
        bind(activity, overlay, R.id.btnUpdate, FeatureFlags.FEATURE_APP_UPDATE, false,
                () -> new UpdatePageView(activity, onClose));
    }

    /**
     *
     * <p>空调面板有两个宿主：Dock 空调格弹出的 {@code HvacPanelManager} 悬浮窗
     * 与这里嵌进 {@link PageOverlay} 的全屏页。面板自己不知道自己在哪个壳里，
     * 所以退出钮的出口由壳注入——本方法负责把 {@code onClose} 递进去。
     *
     * <p>{@code hostClose} 传 true：这一页内容本身可能比屏高，弹层右上角的「返回」
     * 与面板内的「收起面板」是两个不同的东西（前者在壳上、永远可见；后者在内容里、
     * 会跟着滚动），两个都给才保证任何滚动位置都退得出去。
     *
     * 夹高，于是面板只占 564px，底下那一截把<b>工具箱磁贴网格</b>露了出来
     * 读作两层页面叠在一起），面板底部那行说明字还被下一层盖掉一半。
     * 悬浮窗口径（{@code HvacPanelManager}）保持原样——那是独立窗口，比例那一档是对的。
     */
    public static ClimatePanelView climatePage(Activity activity, View.OnClickListener onClose) {
        ClimatePanelView panel = new ClimatePanelView(activity,
                HvacController.getInstance(activity));
        panel.setFillContentArea(true);
        if (onClose != null) {
            panel.setOnCloseRequested(() -> onClose.onClick(panel));
        }
        return panel;
    }

    /**
     * 诊断与控制页：方控诊断 / 按键映射 / 日夜 / 关于 / HUD 设置 / 360 环影 / 故障汇报。
     *
     * {@link VendorProbeEntry} 一处，关于页只拿到一个 {@link Runnable}——它不认识
     * {@code ProbePage} / {@code GetpropSource}，分层不破。
     *
     * <p><b>故障汇报页</b>：执行器用 {@code DiagnosticExporter.worker()} 而不是宿主的单线程池——
     * 后者排着会挂住的 HTTPS 请求，把诊断包导出排在它们后面等于让用户干等。
     */
    private static void registerConsolePages(Activity activity, PageOverlay overlay,
                                             VendorProbeEntry probeEntry,
                                             View.OnClickListener onClose) {
        bind(activity, overlay, R.id.btnKeyCapture, FeatureFlags.FEATURE_CUSTOM_KEY_MAP, false,
                () -> new KeyCapturePage(activity, CustomKeyManager.getInstance(activity), onClose));
        bind(activity, overlay, R.id.btnKeyMap, FeatureFlags.FEATURE_CUSTOM_KEY_MAP, false,
                () -> new KeyMapPage(activity, CustomKeyManager.getInstance(activity), onClose));
        bind(activity, overlay, R.id.btnDayNight, FeatureFlags.FEATURE_DAYNIGHT_LIGHT, false,
                () -> new DayNightSettingsPage(activity,
                        DayNightController.getInstance(activity), onClose));
        bind(activity, overlay, R.id.btnAbout, FeatureFlags.FEATURE_ABOUT_PAGE, false,
                () -> new AboutPage(activity, onClose, probeEntry.unlockAction(overlay)));
        bind(activity, overlay, R.id.btnHudSettings, FeatureFlags.FEATURE_HUD_SETTINGS, false,
                () -> new HudSettingsPage(activity, HudSettingsStore.create(activity),
                        HudDevice.bonded(), onClose));
        bind(activity, overlay, R.id.btnCamera360Settings,
                FeatureFlags.FEATURE_CAMERA360_SETTINGS, false,
                () -> camera360Page(activity, onClose));
        bind(activity, overlay, R.id.btnCloudSettings, FeatureFlags.FEATURE_CLOUD_SETTINGS,
                false, () -> new CloudSettingsPage(activity, new CloudCredentialStore(activity),
                        onClose));
        bind(activity, overlay, R.id.btnCarModelSettings, FeatureFlags.FEATURE_CAR_MODEL_SETTINGS,
                false, () -> new CarModelSettingsPage(activity,
                        CarModelSettings.create(activity), LauncherApp.platformProbe(), onClose));
        // 落盘走 tire/TireSettings，保存后的「生效」由 TireHost 两个现有入口承担，
        // 本类只把两者接到一起——页面不认识 desktop 包，TireHost 也不认识页面。
        bind(activity, overlay, R.id.btnTireSettings, FeatureFlags.FEATURE_TIRE_SETTINGS, false,
                () -> tireSettingsPage(activity, onClose));
        bind(activity, overlay, R.id.btnHomeGuide, FeatureFlags.FEATURE_HOME_GUIDE, false,
                () -> new HomeGuidePage(activity, onClose));
        // 与上一行同一个能力门口径（FEATURE_BASE）：这一页只打开系统页面，不读写任何系统设置。
        bind(activity, overlay, R.id.btnSettingsDirect, FeatureFlags.FEATURE_SYSTEM_SETTINGS_DIRECT,
                false, () -> new SettingsDirectPage(activity, onClose));
        bind(activity, overlay, R.id.btnBugReport, FeatureFlags.FEATURE_DIAGNOSTIC_REPORT, false,
                () -> new BugReportPage(activity, DiagnosticExporter.create(activity),
                        DiagnosticExporter.worker(), onClose));
        // 装配集中在 PrivilegedEntry（组合根），本类只登记「哪个按钮开哪一页」。
        bind(activity, overlay, R.id.btnPrivileged, FeatureFlags.FEATURE_PRIVILEGED_PANEL, false,
                () -> PrivilegedEntry.privilegedPage(activity, onClose));
        bind(activity, overlay, R.id.btnAdvancedColor, FeatureFlags.FEATURE_ADVANCED_COLOR, false,
                () -> PrivilegedEntry.advancedColorPage(activity, onClose));
        // 本页只做「列出来 → 让人勾 → 删勾上的」；执行器用宿主 io 线程，
        // 扫盘与删除都不压主线程（熄火即断电的车机上主线程一卡就是白屏）。
        bind(activity, overlay, R.id.btnStorageClean, FeatureFlags.FEATURE_STORAGE_CLEAN, false,
                () -> new StorageCleanPage(activity, DiagnosticExporter.worker(), onClose));
        // 两者都是「把本机状态收拾干净」这一类事，做成独立磁贴只会让工具箱再多一格。
        // 执行器同步写（熄火即断电），本页只负责两步确认与结果回显。
        bind(activity, overlay, R.id.btnFactoryReset, FeatureFlags.FEATURE_FACTORY_RESET, false,
                () -> new FactoryResetPage(activity, FactoryResetRunner.create(activity), onClose));
        // 「把本机设备对好」这一类事，与系统设置同属一格，不动 ui/ToolboxWiring。
        // 能力门取 FEATURE_BASE：本页只动本应用自己的副屏浮窗摆放，不碰任何系统设置。
        bind(activity, overlay, R.id.btnClusterPosition, FeatureFlags.FEATURE_CLUSTER_POSITION,
                false, () -> new ClusterPositionPage(activity, onClose));
        // 与系统设置同属一格，磁贴目录（domain/ToolboxTiles）与装配表（ui/ToolboxWiring）不动。
        // 两块都只用 FEATURE_BASE 作入口门：真正的门槛是运行时权限探测，
        // 由页面自己问能力门（FEATURE_KILL_BACKGROUND / FEATURE_OFFLINE_CLOCK_*），
        // 拿不到就置灰并写明原因，与早期迭代那五条同一口径。
        bind(activity, overlay, R.id.btnMemoryClean, FeatureFlags.FEATURE_MEMORY_CLEAN, false,
                () -> new MemoryCleanPage(activity, MemoryCleanEntry.killSink(activity), onClose));
        bind(activity, overlay, R.id.btnClockSettings, FeatureFlags.FEATURE_OFFLINE_CLOCK, false,
                () -> new ClockSettingsPage(activity, onClose));
        // 执行口是 data/FileBrowserActions（列 / 装 / 删 / 权限各一处），
        // 确认框是 files/FileBrowserDialogs；页面本身只认两个注入的接口，
        // 不认识 update 包，也不认识 Environment。执行器用宿主 io 线程：
        // 扫描会碰 getPackageArchiveInfo，慢卡上每个包几十毫秒，不能压主线程。
        // 能力门取 FEATURE_BASE：真正的门槛是页面里那条运行时权限。
        bind(activity, overlay, R.id.btnFileManager, FeatureFlags.FEATURE_FILE_MANAGER, false,
                () -> fileBrowserPage(activity, onClose));
        // 所以不走 PageOverlay.bind，由 floatball/FloatBallTileBinder 自己接（那一格里还有状态行）。
        FloatBallTileBinder.attach(activity);
        // 上面那行答「球该不该在屏上」，本行答「系统放不放行」，各占一个类。
        OverlayPermissionRow.attach(activity);
        bindDockOverlay(activity, overlay, onClose);
        bind(activity, overlay, R.id.btnScenes, FeatureFlags.FEATURE_MOTION_SCENES, true,
                () -> new ScenesPage(activity, onClose));
        bind(activity, overlay, R.id.btnAmbientLight, FeatureFlags.FEATURE_AMBIENT_LIGHT, false,
                () -> new AmbientLightPage(activity,
                        LauncherApp.ambientSessionProvider(activity), onClose));
    }

    /**
     *
     * <p><b>为什么要多一层</b>：页面在 {@code files} 包、只认
     * {@code FileBrowserPage.Actions} 与 {@code .Dialogs} 两个接口；
     * 「真实动作落在哪」归 {@code data/FileBrowserActions}，
     * 「弹什么样」归 {@code files/FileBrowserDialogs}。两边都不该认识对方，
     * 所以装配口在这里接。执行器用 {@code DiagnosticExporter.worker()}——
     * 那是全工程唯一的宿主后台池（与存储清理 / 故障汇报同一处），
     * 页面自己不建池，弹层每开一次不会漏一个线程。
     */
    private static View fileBrowserPage(Activity activity, View.OnClickListener onClose) {
        return new FileBrowserPage(activity,
                new FileBrowserPage.Worker() {
                    @Override
                    public void run(Runnable task) {
                        DiagnosticExporter.worker().execute(task);
                    }
                },
                new FileBrowserActions(activity),
                new FileBrowserDialogs(activity),
                onClose);
    }

    /**
     *
     * <p><b>两页不合并，只连一条边</b>：传完的 APK 落在传输目录里，而那正是
     * 文件管理要扫的根之一。所以传输页给一个「打开文件管理」的按钮，
     * 点下去<b>换到</b>文件管理页（关掉当前弹层再开新的），而不是在本页里嵌一份清单。
     *
     * <p>这样连的好处：传输页不必认识扫描、版本解析、存储权限这三件事；
     * 文件管理页也不必知道包是怎么来的。
     */
    private static View lanTransferPage(Activity activity, PageOverlay overlay,
                                        View.OnClickListener onClose) {
        LanTransferPageView page = new LanTransferPageView(activity, onClose);
        page.setOpenFilesAction(new Runnable() {
            @Override
            public void run() {
                // 先关当前弹层再开新页：两层叠着会让返回键的语义变成「退一层」，
                // 用户按 BACK 以为回到了桌面，实际只是退到传输页
                overlay.close();
                overlay.open(FeatureFlags.FEATURE_FILE_MANAGER,
                        () -> fileBrowserPage(activity, onClose), false);
            }
        });
        return page;
    }

    /**
     *
     * <p><b>为什么要多一层</b>：可用性只有一个判定点——控制器里的
     * {@code TurnSignalSource}。页面只认「可用 / 不可用 + 原因」这两个入参，
     * 不去 import 任何信号源实现；控制器也不认识页面。两边都只碰契约。
     *
     * <p>控制器取不到（极端情况，例如单例构造失败）时按<b>不可用</b>处理：
     * 宁可置灰并写明「本机不支持」，也不要给一个按下去没反应的开关。
     */
    private static View camera360Page(Activity activity, View.OnClickListener onClose) {
        Camera360Controller controller = Camera360Controller.getInstance(activity);
        boolean turnAvailable = controller != null && controller.turnSignalAvailable();
        String turnReason = turnAvailable ? "" : (controller != null
                ? controller.turnSignalUnavailableReason() : UnavailableTurnSignalSource.REASON);
        return new Camera360SettingsPage(activity, Camera360SettingsStore.create(activity),
                turnAvailable, turnReason, onClose);
    }

    /**
     *
     * <p><b>为什么要多一层</b>：页面在 {@code ui} 包、只认 {@code tire/TireSettings} 的公开
     * API；「保存完之后怎么生效」归 {@code desktop/TireHost}（信号源起停的唯一编排点）。
     * 两边都不该认识对方，所以生效口在这里接：
     * <ul>
     *   <li>地址保存完 → {@code TireHost.restartForNewAddress()}：正在连就按新地址重连，
     *       没在连就什么都不做（不把蓝牙拉进启动路径）；</li>
     *   <li>阈值保存完 → {@code TireHost.applyThresholds()}：把新线推给正在用的模型并重算分档。</li>
     * </ul>
     *
     * <p>两条都走既有单例的既有入口，<b>这里不 new 任何信号源</b>：选源规则仍然只有
     * {@code domain/VehicleSignalSources} 一处。
     */
    public static View tireSettingsPage(Activity activity, View.OnClickListener onClose) {
        TireSettingsPage page = new TireSettingsPage(activity, new TireSettingsPage.ApplySink() {
            @Override
            public boolean onAddressSaved() {
                return TireHost.get(activity).restartForNewAddress();
            }

            @Override
            public void onThresholdsSaved() {
                TireHost.get(activity).applyThresholds();
            }
        }, onClose);
        // 读数取自 TireHost 那一份（与桌面胎压卡同一个真值）。
        TireHost host = TireHost.get(activity);
        page.setTireReadings(host.pressures(), host.levels());
        return page;
    }

    /**
     *
     * <p>本页的开关与样式<b>按一下就生效并落盘</b>，没有「保存」按钮；
     * 页里同时决定悬浮窗服务的启停（{@code DockOverlayService.sync}），
     * 让「页里改了档」与「窗口里是什么样」不会出现两份真相。
     *
     * <p>预览段要的应用槽位清单来自既有 {@code desktop/DockAppSlots}（与桌面底栏同一份），
     * 本类不另建一份清单。
     */
    private static void bindDockOverlay(final Activity activity, PageOverlay overlay,
                                        View.OnClickListener onClose) {
        overlay.bind(activity.findViewById(R.id.btnDockOverlay), FeatureFlags.FEATURE_DOCK_OVERLAY,
                false, new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        return new DockOverlaySettingsPage(activity,
                                new DockOverlaySettings(SettingsStores.get(activity)),
                                DockAppSlots.getInstance(activity).getSlots(), onClose);
                    }
                });
    }

    /** 单条登记：控件 id → 页面工厂。控件缺席时 {@code PageOverlay.bind} 自己跳过。 */
    private static void bind(Activity activity, PageOverlay overlay, int entryId,
                             int feature, boolean hostClose,
                             PageOverlay.PageFactory factory) {
        overlay.bind(activity.findViewById(entryId), feature, hostClose, factory);
    }
}
