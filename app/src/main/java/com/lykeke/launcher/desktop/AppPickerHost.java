package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.View;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.ui.PageOverlay;

import java.util.ArrayList;
import java.util.List;

/**
 * 应用清单接线点（ui 层，P1-1 起，P1-2 起通用）。
 *
 * <p>把「选择弹层 / 拉起动作 / 卸载移除」装配在一起，服务两条清单：
 * 底栏应用槽位（{@link IDockAppSlots}，4 格）与桌面快捷方式
 * （{@link IDesktopShortcuts}，8 格）。与 {@link DockHost} / {@link AppDrawerHost} 同一模式：
 * 桌面只持有一个薄壳，装配细节不外溢到 {@link LauncherActivity}——桌面已经贴着单文件行数上限。
 *
 * <p>两条清单的差别全部收在 {@link AppPickerSource} 里（清单从哪来、上限、文案），
 * 本类只认 {@code source}，因此<b>不需要第二个弹层、也不需要第二个宿主</b>。
 *
 * <p>职责边界：本类不落盘、不读存储（清单读写全走 {@code source}）、
 * 不查包管理器判能力（图标由 {@link AppIcons} 现取）；拉起应用走
 * （能内嵌就内嵌，嵌不进去由它自动退到整屏打开）。
 *
 * <p><b>弹层不新增 Activity</b>：选择弹层经 {@link PageOverlay} 承载，
 * 返回键天然关闭；能力门复用 {@link FeatureFlags#FEATURE_APP_DRAWER}
 * （同样是「枚举并打开已安装应用」，API 19 起全档可用），不新增功能点。
 *
 * <p><b>卸载的应用</b>（派单 §2 第 8 条）：清单不清空，渲染置灰；点下去提示
 * 「应用未安装」并给「移除」入口，确认后把该包名从清单里挑掉并落盘。
 *
 * 桌面快捷方式 / 抽屉）现在共用同一条策略：「能内嵌就内嵌，嵌不进去自动整屏打开」。
 * 传 {@code null} 时退回旧行为（直接 {@code launchApp}），既有单测与无桌面入口不受影响。
 */
public final class AppPickerHost {

    private final Activity activity;
    private final ILauncherManager launcherManager;
    private final AppPickerSource source;
    private final PageOverlay overlay;
    private final IAppOpener opener;

    /** 当前弹层里的选择页；未打开时为 null。 */
    private DockAppPickerView picker;

    private AppPickerHost(Activity activity, ILauncherManager launcherManager,
                          AppPickerSource source, IAppOpener opener) {
        this.activity = activity;
        this.launcherManager = launcherManager;
        this.source = source;
        this.opener = opener;
        this.overlay = activity != null ? new PageOverlay(activity) : null;
    }

    /**
     * 装配选择弹层与清单动作。
     *
     * @param activity        宿主桌面，用于 Toast / 弹层 / 拉起；为 null 时动作静默
     * @param launcherManager 拉起应用的 domain 层出口，可为 null
     * @param source          清单来源与上限，可为 null（弹层只读）
     * @return 宿主持有的接线对象
     */
    public static AppPickerHost attach(Activity activity, ILauncherManager launcherManager,
                                       AppPickerSource source) {
        return new AppPickerHost(activity, launcherManager, source, null);
    }

    /**
     *
     * @param opener 点图标的策略出口（能内嵌就内嵌，否则整屏打开）；null 时直接 launchApp
     * @return 宿主持有的接线对象
     */
    public static AppPickerHost attach(Activity activity, ILauncherManager launcherManager,
                                       AppPickerSource source, IAppOpener opener) {
        return new AppPickerHost(activity, launcherManager, source, opener);
    }

    /**
     * 装配底栏应用槽位段：绑定渲染段 + 点击转发。
     *
     * 回到桌面、重排页返回」三个刷新触发点收在 {@link DockHost#bindAppSlots} 一处，
     * 否则同一个 Dock 会有两条各刷各的路径，其中一个必然落后。
     *
     * @param dockBar 底栏容器，为 null 时只装弹层与动作
     * @param slots   应用槽位数据来源，可为 null（槽位段整段隐藏）
     * @return 宿主持有的接线对象
     */
    public static AppPickerHost attachDock(Activity activity, DockBarView dockBar,
                                           ILauncherManager launcherManager, IDockAppSlots slots) {
        return attachDock(activity, dockBar, launcherManager, slots, null);
    }

    /**
     *
     * @param opener 点图标的策略出口；null 时直接 launchApp
     */
    public static AppPickerHost attachDock(Activity activity, DockBarView dockBar,
                                           ILauncherManager launcherManager, IDockAppSlots slots,
                                           IAppOpener opener) {
        final AppPickerHost host = attach(activity, launcherManager, AppPickerSource.of(slots),
                opener);
        if (dockBar != null) {
            dockBar.setOnAppSlotActivate(new DockBarView.OnAppSlotActivate() {
                @Override
                public void onAppSlotActivate(AppItem item, boolean present) {
                    host.onActivate(item, present);
                }
            });
        }
        return host;
    }

    // ---------------- 选择弹层 ----------------

    /** 打开应用选择弹层（快捷菜单「底栏应用」/「桌面快捷方式」入口）。 */
    public void openPicker() {
        if (overlay == null || overlay.isOpen()) {
            return;
        }
        boolean opened = overlay.open(FeatureFlags.FEATURE_APP_DRAWER,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        picker = new DockAppPickerView(activity, source,
                                new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        closePicker();
                                    }
                                });
                        picker.showLoading();
                        // 「重新读取应用列表」就能重扫，不用退出本页再进来
                        picker.setOnReloadRequested(new Runnable() {
                            @Override
                            public void run() {
                                loadInstalledApps();
                            }
                        });
                        return picker;
                    }
                }, false);
        if (opened) {
            loadInstalledApps();
        }
    }

    /** 关闭选择弹层（返回键由弹层自己处理，这里给页内「返回」用）。 */
    public void closePicker() {
        picker = null;
        if (overlay != null) {
            overlay.close();
        }
    }

    /** 弹层是否开着（宿主的叠加层判定用）。 */
    public boolean isPickerOpen() {
        return overlay != null && overlay.isOpen();
    }

    /** 异步扫已安装应用并灌进选择页；扫码回调已在主线程（domain 层负责 post）。 */
    private void loadInstalledApps() {
        if (launcherManager == null) {
            return;
        }
        launcherManager.loadInstalledApps(new ILauncherManager.AppCallback() {
            @Override
            public void onLoaded(List<AppItem> apps) {
                if (picker != null) {
                    picker.setInstalledApps(apps);
                }
            }
        });
    }

    // ---------------- 清单项点击 ----------------

    /**
     * 清单项点击 / 确认键：已装就拉起，未装就提示并给移除入口。
     *
     * @param item    清单项
     * @param present 应用是否还装着
     */
    public void onActivate(AppItem item, boolean present) {
        if (item == null || activity == null) {
            return;
        }
        if (!present) {
            promptRemove(item);
            return;
        }
        if (opened(item)) {
            return;
        }
        // 已装却拉不起来（无启动入口 / 被固件裁掉）：如实提示，不假装成功
        toast(activity.getString(R.string.dock_app_open_failed, labelOf(item)));
    }

    /**
     *
     * 不以 {@link IAppOpener#open(String)} 的「只认包名」出口去猜。
     * 出厂底栏第四格「工具箱」就是这种项（{@code com.lykeke.launcher} 的
     * {@code com.lykeke.launcher.MainActivity}）：旧路径拿包名发 LAUNCHER intent，
     * 拉回的是 {@code LauncherActivity} 自己，用户看到的就是「点工具箱没反应」。
     */
    private boolean opened(AppItem item) {
        if (item == null) {
            return false;
        }
        String activityName = item.getActivityName();
        if (activityName != null && !activityName.trim().isEmpty()) {
            return launcherManager != null
                    && launcherManager.launchApp(activity, item.getPackageName(), activityName);
        }
        if (opener != null) {
            return opener.open(item.getPackageName());
        }
        return launcherManager != null
                && launcherManager.launchApp(activity, item.getPackageName(), null);
    }

    /**
     * 未安装项的移除入口。
     *
     * <p>用系统 {@link AlertDialog}（API 1+，不引资源）：两个按钮天然可获焦，
     * 无触摸屏车机方向键 + 确认键即可完成，不依赖坐标点击。
     */
    private void promptRemove(final AppItem item) {
        if (activity.isFinishing() || source == null) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle(activity.getString(source.texts().missing(), labelOf(item)))
                .setMessage(source.texts().removePrompt())
                .setPositiveButton(R.string.dock_app_remove, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        removeItem(item);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** 把该包名从清单里挑掉并落盘（其余项顺序不变）。 */
    private void removeItem(AppItem item) {
        if (source == null) {
            return;
        }
        List<AppItem> kept = new ArrayList<AppItem>();
        for (AppItem one : source.current()) {
            if (!item.getPackageName().equals(one.getPackageName())) {
                kept.add(one);
            }
        }
        source.save(kept);
        toast(activity.getString(source.texts().removed(), labelOf(item)));
    }

    private static String labelOf(AppItem item) {
        String label = item.getLabel();
        return label == null || label.trim().isEmpty() ? item.getPackageName() : label;
    }

    private void toast(String text) {
        if (activity != null && !activity.isFinishing()) {
            Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
        }
    }
}
