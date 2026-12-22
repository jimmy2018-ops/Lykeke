package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.appwidget.AppWidgetHostView;
import android.content.Intent;
import android.view.View;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.designer.DesignerController;
import com.lykeke.launcher.designer.IDesignerController;
import com.lykeke.launcher.designer.TileConfig;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.ui.PageOverlay;
import com.lykeke.launcher.widget.AppWidgetHostController;
import com.lykeke.launcher.widget.AppWidgetPlatform;
import com.lykeke.launcher.widget.IAppWidgetHostController;
import com.lykeke.launcher.widget.WidgetBindCode;
import com.lykeke.launcher.widget.WidgetInstance;
import com.lykeke.launcher.widget.WidgetProvider;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>它把三样东西装在一起</b>：业务层 {@link IAppWidgetHostController}（绑定 / 落盘 /
 * 查询）、UI 层 {@link WidgetTileView}（磁贴）、UI 层 {@link WidgetPickerView}（选择弹层）。
 * 与 {@link AppPickerHost} / {@link DockHost} 同一分工：桌面只持有一个薄壳，
 * 装配细节不外溢到 {@link LauncherActivity}——桌面已经贴着单文件行数上限。
 *
 * <p><b>生命周期不常驻</b>：{@link #onResume()} 让控制器开始听系统变化，
 * {@link #onPause()} 立刻停。老车机省电优先，不挂常驻监听。
 *
 * <p><b>API 19 与 API 21+ 的分支只在这里和业务层各出现一次</b>：绑不上的时候，
 * 业务层按 {@code WidgetBindPolicy} 判出 {@link WidgetBindCode#NEEDS_APPROVAL}，
 * 本类才去拉起系统授权页；判成 {@link WidgetBindCode#CANNOT_BIND} 时只提示，不弹授权页。
 *
 * <p><b>空状态是主路径</b>：本机没有第三方小部件时磁贴显示
 * 「这台车机没有可挂的桌面小部件」，按确认键仍可打开选择器（里面同样是空状态）。
 * <b>不白屏、不崩</b>。
 *
 * 两块磁贴抢同一个系统视图会崩——{@code AppWidgetHost} 的规矩是<b>同一个 provider
 * 只允许一份 host view</b>。因此真身<b>固定挂在第一块可见磁贴</b>上（列表顺序即接入顺序，
 * 壁纸那块先接入），其余磁贴显示「小部件放在另一个桌面模式里了」的空态。
 *
 * <p><b>为什么真身不跟着当前模式跑</b>：试过「谁可见就给谁」，结果是切一次模式内容就搬家一次，
 * 用户切回壁纸模式时看到的是另一块卡的副本、而不是他挂的那个——而且切模式本身会重建视图，
 * 白丢一次 {@code AppWidgetHostView}。真身钉在固定的那一块上，切模式不搬内容、不重建，
 * 另一块如实说明「它在哪里」。这也是派单 §2.1.1 的口径。
 */
public final class WidgetHost implements WidgetPickerView.OnProviderPick {

    /** 系统授权页的请求码；与桌面已有的请求码不冲突（LauncherPages 用的是壁纸那一档）。 */
    private static final int REQUEST_APPROVAL = 0x26F2;

    private final Activity activity;
    private final IAppWidgetHostController controller;
    private final AppWidgetPlatform platform;

    /**
     * 设计器控制器：绑上之后要把磁贴的显隐打开。
     *
     * <p>只用来「打开这一块磁贴」，不改任何别的磁贴、不碰编辑态语义。
     */
    private final IDesignerController designer;

    /**
     *
     * 在 {@code attachTile} 里被直接覆盖，第二块磁贴接上来时第一块就永远收不到刷新。
     */
    private final List<WidgetTileView> tiles = new ArrayList<WidgetTileView>();

    /** 磁贴各自属于哪个桌面模式；与 {@link #tiles} 同长、同下标。 */
    private final List<Integer> tileModes = new ArrayList<Integer>();

    /** 选择弹层；未打开时为 null。 */
    private PageOverlay overlay;
    private WidgetPickerView picker;

    private WidgetHost(Activity activity, IAppWidgetHostController controller,
                       AppWidgetPlatform platform, IDesignerController designer) {
        this.activity = activity;
        this.controller = controller;
        this.platform = platform;
        this.designer = designer;
    }

    /**
     * 装配。
     *
     * @param activity 宿主桌面，用于 Toast / 弹层 / 授权页；为 null 时动作静默
     * @return 宿主持有的接线对象
     */
    public static WidgetHost attach(Activity activity) {
        AppWidgetPlatform platform = AppWidgetPlatform.getInstance(activity);
        IAppWidgetHostController controller = AppWidgetHostController.getInstance(
                SettingsStores.get(activity), platform);
        IDesignerController designer = activity == null
                ? null : DesignerController.getInstance(activity);
        return new WidgetHost(activity, controller, platform, designer);
    }

    /**
     * 一次接上桌面上<b>全部</b>小部件磁贴，并记下各自属于哪个模式。
     *
     * 「壁纸那块叫什么、车辆那块叫什么」，不如把两块一起交过来。传 null 的忽略。
     *
     * @param wallpaper 壁纸模式那块，可为 null
     * @param vehicle   车辆模式那块，可为 null
     */
    public void attachTiles(WidgetTileView wallpaper, WidgetTileView vehicle) {
        attachTile(wallpaper, LauncherMode.MODE_WALLPAPER);
        attachTile(vehicle, LauncherMode.MODE_VEHICLE);
    }

    /**
     * 接上一块桌面磁贴并立刻刷新一次内容。
     *
     * <p>磁贴由各模式视图建（它才知道版式），本类只负责往里灌内容。
     * <b>可重复调用</b>：同一块磁贴接两遍只保留一份，不重复灌内容。
     *
     * @param view 小部件磁贴，可为 null（布局缺件时整条路径静默）
     * @param mode 这块磁贴属于哪个桌面模式，取值见 {@link LauncherMode}；
     *             越界值按壁纸模式记
     */
    public void attachTile(WidgetTileView view, int mode) {
        if (view == null) {
            return;
        }
        if (!tiles.contains(view)) {
            tiles.add(view);
            tileModes.add(mode == LauncherMode.MODE_VEHICLE
                    ? LauncherMode.MODE_VEHICLE : LauncherMode.MODE_WALLPAPER);
        }
        view.setOnActivate(v -> openPicker());
        refreshTile();
    }

    /**
     * 桌面 {@code onResume}：开始听系统变化并重画磁贴。
     *
     * <p>重画是必需的：用户可能刚从系统设置里卸掉一个带小部件的 App。
     */
    public void onResume() {
        if (controller != null) {
            controller.startListening();
        }
        refreshTile();
    }

    /** 桌面 {@code onPause}：立刻停监听。不常驻是老车机的省电要求。 */
    public void onPause() {
        if (controller != null) {
            controller.stopListening();
        }
    }

    /**
     * 桌面 {@code onDestroy}：停监听 + 收弹层，把宿主监听彻底摘掉。
     *
     * <p>与 {@link #onPause()} 分开是因为 {@code onDestroy} 之后本对象不再被复用，
     * 弹层也必须收掉（Dialog 挂在已销毁的 Activity 上会泄漏）。
     */
    public void release() {
        onPause();
        closePicker();
    }

    /** 弹层是否开着（宿主的叠加层判定用）。 */
    public boolean isPickerOpen() {
        return overlay != null && overlay.isOpen();
    }

    /** 关闭选择弹层。 */
    public void closePicker() {
        picker = null;
        if (overlay != null) {
            overlay.close();
            overlay = null;
        }
    }

    /** 任意一块磁贴嵌着系统小部件视图即算有（宿主与单测核对用）。 */
    public boolean hasWidget() {
        for (WidgetTileView one : tiles) {
            if (one.hasWidget()) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 选择弹层 ----------------

    /**
     * 打开小部件选择器。
     *
     * <p>能力门不过时 {@link PageOverlay} 会给出说明页，不会静默失灵。
     */
    public void openPicker() {
        if (activity == null || activity.isFinishing() || isPickerOpen()) {
            return;
        }
        overlay = new PageOverlay(activity);
        boolean opened = overlay.open(FeatureFlags.FEATURE_APPWIDGET_HOST,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        picker = new WidgetPickerView(activity, v -> closePicker());
                        picker.setOnProviderPick(WidgetHost.this);
                        picker.showLoading();
                        return picker;
                    }
                }, false);
        if (opened) {
            loadProviders();
        }
    }

    /** 把可挂清单与「已挂标记」灌进选择器。 */
    private void loadProviders() {
        if (picker == null || controller == null) {
            return;
        }
        List<WidgetProvider> available = controller.availableProviders();
        List<String> mounted = new ArrayList<String>();
        for (WidgetInstance instance : controller.boundInstances()) {
            mounted.add(instance.providerKey());
        }
        picker.setProviders(available, mounted);
    }

    /**
     * 用户选中一项：已挂就解绑，没挂就绑定。
     *
     * <p>绑定失败的三条出口各给不同的人话，见 {@link #onBindResult(int, WidgetProvider)}。
     */
    @Override
    public void onPick(WidgetProvider provider, boolean mounted) {
        if (provider == null || controller == null) {
            return;
        }
        if (mounted) {
            unbindProvider(provider);
            return;
        }
        int code = controller.bind(provider);
        onBindResult(code, provider);
    }

    private void onBindResult(int code, WidgetProvider provider) {
        if (WidgetBindCode.isBound(code)) {
            onMounted();
            return;
        }
        if (code == WidgetBindCode.NEEDS_APPROVAL) {
            launchApprovalPage();
            return;
        }
        toast(activity == null ? null : activity.getString(
                R.string.widget_bind_failed, provider.displayName()));
        refreshTile();
    }

    /**
     * 挂上了：显示磁贴 + 收弹层 + 刷新。
     *
     * <p><b>为什么必须顺手把磁贴打开</b>：这块磁贴出厂隐藏（车机上一个第三方小部件都没有是常态，
     * 不能让空卡出厂就占住大卡位）。用户刚挂上却看不到任何变化，等于白挂一次——
     */
    private void onMounted() {
        revealTile(tileModes.isEmpty() ? LauncherMode.MODE_WALLPAPER : tileModes.get(0));
        closePicker();
        refreshTile();
    }

    /**
     * 把某块磁贴的显隐打开（已在设计器清单里，只是出厂隐藏）。
     *
     * <p>非编辑态下一次切换即时落盘（{@code DesignerController.toggleVisible} 的既有语义）；
     * <b>编辑态下什么都不做</b>——那时 toggleVisible 改的是用户的工作副本，
     * 悄悄动它等于改掉用户正在编辑的版式，退出时还会被当成「用户的修改」写进盘。
     * 找不到这块磁贴或已经可见时也不做，不重复写盘。
     *
     * @param mode 磁贴所属桌面模式，取值见 {@link LauncherMode}：
     *             壁纸模式打开壁纸清单里的 {@code widget} 卡，车辆模式打开车辆清单里的那张
     */
    private void revealTile(int mode) {
        if (designer == null || designer.isEditMode()) {
            return;
        }
        int editMode = mode == LauncherMode.MODE_VEHICLE
                ? IDesignerController.MODE_VEHICLE : IDesignerController.MODE_WALLPAPER;
        List<TileConfig> tiles = designer.tiles(editMode);
        for (int i = 0; i < tiles.size(); i++) {
            if (IDesignerController.TILE_WIDGET.equals(tiles.get(i).id())) {
                if (!tiles.get(i).visible()) {
                    designer.toggleVisible(i);
                }
                return;
            }
        }
    }

    /** 解绑一个已挂的提供方，并立刻重画磁贴。 */
    private void unbindProvider(WidgetProvider provider) {
        for (WidgetInstance instance : controller.boundInstances()) {
            if (instance.providerKey().equals(provider.key())) {
                controller.unbind(instance.widgetId());
                break;
            }
        }
        closePicker();
        refreshTile();
    }

    // ---------------- 系统授权页（API 21+ 白名单 / 低版本特例固件） ----------------

    /**
     * 拉起系统授权页。
     *
     * <p>{@code ACTION_APPWIDGET_BIND} 由系统设置提供，用户点允许后回调
     * {@link #onActivityResult(boolean)}。本机没有授权页时如实提示，不假装成功。
     */
    private void launchApprovalPage() {
        if (activity == null || platform == null) {
            return;
        }
        WidgetProvider pending = controller.pendingProvider();
        Intent intent = pending == null ? null : platform.approvalIntent(
                controller.pendingWidgetId(), pending.packageName(), pending.className());
        if (intent == null) {
            toast(activity.getString(R.string.widget_bind_no_approval));
            return;
        }
        activity.startActivityForResult(intent, REQUEST_APPROVAL);
    }

    /**
     * 系统授权页回来。
     *
     * @param requestCode 宿主透传的请求码
     * @param resultCode  宿主透传的结果码（{@code RESULT_OK} 表示用户点了允许）
     * @return true 表示是本模块的请求码，调用方不必再往下传
     */
    public boolean onActivityResult(int requestCode, int resultCode) {
        if (requestCode != REQUEST_APPROVAL) {
            return false;
        }
        boolean approved = resultCode == Activity.RESULT_OK;
        int code = controller == null ? WidgetBindCode.INVALID : controller.confirmBind(approved);
        if (WidgetBindCode.isBound(code)) {
            onMounted();
        } else {
            toast(activity == null ? null : activity.getString(R.string.widget_bind_no_approval));
            refreshTile();
        }
        return true;
    }

    // ---------------- 磁贴刷新 ----------------

    /**
     * 按控制器状态重画磁贴：有挂载就渲染第一个，没有就落到对应空状态。
     *
     * <p><b>空状态分两种</b>：本机一个可挂的都没有（车机常态，文案 A）与
     * 本机有但用户还没挂（文案 B）。分开写是因为这两件事对用户的可操作含义不同。
     *
     * <p><b>挂着就必须看得见</b>：磁贴出厂隐藏，若清单里已有挂载而显隐还是隐藏，
     * 这里顺手把它打开——否则用户重启后会发现「明明挂着却什么都没有」。
     * 判定与打开都走设计器的既有入口，编辑态下不改用户的草稿。
     */
    /**
     * 按控制器状态重画全部磁贴：真身只给一块，其余落空态。
     *
     * <p><b>空状态分三种</b>：本机一个可挂的都没有（车机常态，文案 A）、
     * 本机有但用户还没挂（文案 B）、以及「内容挂在另一块卡片上」（文案 C）。
     * 三种分开写是因为它们对用户的可操作含义不同。
     *
     * <p><b>真身归谁</b>：<b>第一块可见磁贴</b>——列表顺序即接入顺序，壁纸那块先接入，
     * 所以内容永远留在壁纸模式那块卡片上，切模式不搬家、不重建视图。
     *
     * <p><b>挂着就必须看得见</b>：磁贴出厂隐藏，若清单里已有挂载而显隐还是隐藏，
     * 这里顺手把它打开——否则用户重启后会发现「明明挂着却什么都没有」。
     * 判定与打开都走设计器的既有入口，编辑态下不改用户的草稿。
     */
    public void refreshTile() {
        if (tiles.isEmpty() || controller == null) {
            return;
        }
        int owner = ownerIndex();
        List<WidgetInstance> bound = controller.boundInstances();
        if (bound.isEmpty()) {
            for (WidgetTileView one : tiles) {
                showEmptyState(one);
            }
            return;
        }
        for (int i = 0; i < tiles.size(); i++) {
            WidgetTileView one = tiles.get(i);
            if (i != owner) {
                // 真身在别的卡片上：AppWidgetHost 不允许同一个 provider 两份视图，只能如实说明
                one.showMountedElsewhere();
                continue;
            }
            revealTile(tileModes.get(i));
            renderOwner(one, bound.get(0));
        }
    }

    /**
     * 真身该挂在第几块磁贴上：<b>第一块</b>。
     *
     * <p>钉死第一块而不是跟着当前模式跑：真身搬家等于切一次模式重建一次
     * {@code AppWidgetHostView}，而且用户切回来时看到的是另一份副本。另一块磁贴
     * 用空态说明「它在哪里」，用户不会被骗。
     *
     * @return 磁贴下标，恒为 0（{@link #refreshTile()} 已判过清单非空）
     */
    private int ownerIndex() {
        return 0;
    }

    /** 把已挂载实例渲染进真身磁贴；渲染失败时如实说明并摘掉这条失效实例。 */
    private void renderOwner(WidgetTileView tile, WidgetInstance first) {
        if (!FeatureAccess.canOpen(FeatureFlags.FEATURE_APPWIDGET_HOST, gate())) {
            tile.showFailed(FeatureAccess.reasonOf(FeatureFlags.FEATURE_APPWIDGET_HOST, gate()));
            return;
        }
        AppWidgetHostView view = platform == null ? null : platform.createView(
                first.widgetId(), first.packageName(), first.className());
        if (view == null) {
            // 提供方被卸载 / 系统拒绝渲染：如实说明，并把这条失效实例摘掉
            controller.unbind(first.widgetId());
            tile.showFailed(activity == null ? null
                    : activity.getString(R.string.widget_render_failed));
            return;
        }
        tile.showWidget(view);
    }

    /** 无挂载时的空状态：本机有没有可挂项分两句文案。 */
    private void showEmptyState(WidgetTileView tile) {
        List<WidgetProvider> available = controller.availableProviders();
        if (available == null || available.isEmpty()) {
            tile.showNoProvider();
            return;
        }
        tile.showUnmounted();
    }

    private ICapabilityGate gate() {
        return com.lykeke.launcher.domain.CapabilityGate.getInstance();
    }

    private void toast(String text) {
        if (activity != null && !activity.isFinishing() && text != null) {
            Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
        }
    }
}
