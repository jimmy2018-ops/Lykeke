package com.lykeke.launcher.floatball;

import android.app.Dialog;
import android.content.Context;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.desktop.AppPickerSource;
import com.lykeke.launcher.desktop.DockAppPickerView;
import com.lykeke.launcher.desktop.ILauncherManager;
import com.lykeke.launcher.desktop.LauncherManager;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.SettingsStores;

import java.util.Collections;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>为什么不能直接复用 {@code ui/PageOverlay}</b>：{@code PageOverlay} 是
 * {@code new Dialog(Activity)} 的全屏弹层，而浮窗是<b>从悬浮球服务</b>开的——
 * 服务里没有 Activity，用户点「选应用」时前台可能是导航、可能是别的应用，
 * 拿不到一个稳定的宿主 Activity 去挂 Dialog。
 *
 * <p><b>也不会新造第二个选择器</b>（派单硬要求）：弹层内容仍然是既有的
 * {@link DockAppPickerView}——候选清单、勾选、上限、图标、落盘全在它里面，一行都没重写。
 * 本类只补「承载」那一层：一只 {@code Dialog}（外壳与窗口参数见 {@link OverlayDialog}），
 * Context 用服务自己。
 *
 * <p><b>为什么清单来源用 {@code ofTargets}</b>：浮窗只装<b>一个</b>应用，既不是底栏四格
 * 也不是桌面快捷方式八格。{@code AppPickerSource.ofTargets} 正是为「只有一个目标」开的
 *
 * <p><b>选中即落盘、即刷新</b>：{@code save} 里先写 {@link OverlayWindowAppStore}
 * （同步 {@code commit()}，熄火即断电），再把新槽位推回所有已开的浮窗并关掉弹层——
 * 留着一层弹层只会让用户以为「点了没生效」。
 */
final class OverlayWindowAppPicker {

    /** 弹层宽度（dp）：一个应用名加图标放得下，又不铺满整屏。 */
    private static final int PANEL_WIDTH_DP = 420;

    /** 弹层高度（dp）：约能放下七行，更多靠列表本身滚。 */
    private static final int PANEL_HEIGHT_DP = 360;

    /** 回调：用户选定了某个应用。 */
    interface Listener {

        /**
         * @param slot 新选中的应用；不会是空槽位
         */
        void onPicked(OverlayWindowAppSlot slot);
    }

    private final Context context;
    private final OverlayWindowAppStore store;

    private Dialog dialog;
    private DockAppPickerView picker;
    private Listener listener;

    /**
     * @param context 任意 Context（生产环境是悬浮球服务）；null 时本类全部动作空操作
     * @param store   目标落盘；null 时选中不生效（弹层仍能画出来）
     */
    OverlayWindowAppPicker(Context context, OverlayWindowAppStore store) {
        this.context = context;
        this.store = store;
    }

    /** 装回调。 */
    void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 弹层此刻是否开着。 */
    boolean isOpen() {
        return dialog != null && dialog.isShowing();
    }

    /**
     * 打开弹层。
     *
     * <p>能力门复用 {@link FeatureFlags#FEATURE_APP_DRAWER}——本弹层做的事就是
     * 「枚举并挑一个已安装应用」，与桌面选应用同一个功能点，不新增门。
     * 门被关上时静默不开：这条路只在浮窗已经挂上之后才走得到，浮窗本身还有返回键可关。
     */
    void open() {
        if (context == null || isOpen()
                || !FeatureAccess.canOpen(FeatureFlags.FEATURE_APP_DRAWER, EffectiveGate.get())) {
            return;
        }
        picker = new DockAppPickerView(context, singleTargetSource(), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        picker.showLoading();
        // 逐字相同的那一段不该抄第二遍（类型必须改的理由只写在那一个地方）。
        dialog = OverlayDialog.create(context, picker, PANEL_WIDTH_DP, PANEL_HEIGHT_DP);
        if (dialog == null) {
            picker = null;
            return;
        }
        dialog.show();
        loadInstalledApps();
    }

    /** 关掉弹层；没开时是空操作。 */
    void close() {
        picker = null;
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    // ---------------- 内部 ----------------

    /**
     * 只有一个目标的清单来源：读写都落到 {@link OverlayWindowAppStore}。
     *
     * <p>上限传 1——浮窗只装一个应用，选第二个自动替换第一个
     */
    private AppPickerSource singleTargetSource() {
        return AppPickerSource.ofTargets(1, R.string.overlay_window_app_picker_title,
                new AppPickerSource.Targets() {
                    @Override
                    public List<AppItem> current() {
                        OverlayWindowAppSlot slot = store == null
                                ? OverlayWindowAppSlot.EMPTY : store.current();
                        return slot.isEmpty() ? Collections.<AppItem>emptyList()
                                : Collections.singletonList(
                                new AppItem(slot.packageName(), null, slot.displayName()));
                    }

                    @Override
                    public List<AppItem> save(List<AppItem> items) {
                        if (items == null || items.isEmpty()) {
                            if (store != null) {
                                store.commit(OverlayWindowAppSlot.EMPTY);
                            }
                            return Collections.emptyList();
                        }
                        AppItem chosen = items.get(0);
                        OverlayWindowAppSlot slot = OverlayWindowAppSlot.of(
                                chosen.getPackageName(), chosen.getLabel());
                        if (store != null) {
                            store.commit(slot);
                        }
                        // 选完立刻收起并刷新浮窗：多留一层弹层只会让用户以为没生效
                        close();
                        if (listener != null && !slot.isEmpty()) {
                            listener.onPicked(slot);
                        }
                        return items;
                    }
                });
    }

    /** 扫已安装应用并灌进弹层（扫包只有 {@link LauncherManager} 一处实现，不另写）。 */
    private void loadInstalledApps() {
        if (context == null) {
            return;
        }
        LauncherManager.getInstance(context).loadInstalledApps(
                new ILauncherManager.AppCallback() {
                    @Override
                    public void onLoaded(List<AppItem> apps) {
                        if (picker != null) {
                            picker.setInstalledApps(apps);
                        }
                    }
                });
    }

    /** 造一个挂在本机存储上的落盘出口；context 为 null 时返回空存储。 */
    static OverlayWindowAppStore storeOf(Context context) {
        return new OverlayWindowAppStore(context == null ? null : SettingsStores.get(context));
    }
}
