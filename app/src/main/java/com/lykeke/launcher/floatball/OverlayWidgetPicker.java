package com.lykeke.launcher.floatball;

import android.app.Dialog;
import android.content.Context;
import android.view.View;

import com.lykeke.launcher.desktop.WidgetPickerView;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.widget.AppWidgetHostController;
import com.lykeke.launcher.widget.AppWidgetPlatform;
import com.lykeke.launcher.widget.IAppWidgetHostController;
import com.lykeke.launcher.widget.WidgetInstance;
import com.lykeke.launcher.widget.WidgetProvider;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>为什么不复用 {@code desktop/WidgetHost#openPicker}</b>：那个入口是
 * {@code new PageOverlay(Activity)} 的全屏弹层，而浮窗是<b>从悬浮球服务</b>开的——
 * 服务里没有 Activity，用户点「选小部件」时前台可能是导航、可能是别的应用，
 * {@link OverlayWindowAppPicker} 上。
 *
 * <p><b>也不会新造第二个选择器</b>（派单硬要求）：弹层内容仍然是既有的
 * {@link WidgetPickerView}——候选清单、「已挂」标记、空状态、方向键遍历全在它里面。
 * 本类只补「承载 + 绑定」两层：外壳由 {@link OverlayDialog} 给，
 * 绑定 / 落盘由 {@link AppWidgetHostController} 给。
 *
 * <p><b>一次只挂一个同类条目</b>：浮窗里只有一个位置，选中即替换。
 * 所以清单里已有「已挂」的条目点下去<b>不再解绑</b>（桌面那边是「点一下摘掉」，
 * 两个语义不同）：浮窗要的是「换一个」，取消由关窗负责。
 *
 * <p><b>系统授权页走不到</b>：{@code ACTION_APPWIDGET_BIND} 那个授权页要
 * {@code Activity.startActivityForResult}，服务里发不了。所以本类只处理
 * 「系统当场放行」这一档；需要用户授权的机器（API 21+ 没给 BIND_APPWIDGET）会
 * 如实显示「挂不上」，<b>不假装成功</b>。这也是本档主打 API 19 老车机的原因：
 * 那边以桌面身份运行时 {@code bindAppWidgetIdIfAllowed} 通常直接放行。
 */
final class OverlayWidgetPicker implements WidgetPickerView.OnProviderPick {

    /** 弹层宽度（dp）：一个应用名加一行包名放得下，又不铺满整屏。 */
    private static final int PANEL_WIDTH_DP = 420;

    /** 弹层高度（dp）：约能放下七行，更多靠列表本身滚。 */
    private static final int PANEL_HEIGHT_DP = 360;

    /** 回调：用户选定了某个提供方。 */
    interface Listener {

        /**
         * @param provider 新选中的提供方；不会是 null
         */
        void onPicked(WidgetProvider provider);
    }

    private final Context context;
    private final OverlayWindowWidgetStore store;

    private Dialog dialog;
    private WidgetPickerView picker;
    private Listener listener;

    /**
     * @param context 任意 Context（生产环境是悬浮球服务）；null 时本类全部动作空操作
     * @param store   浮窗挂哪个提供方的落盘；null 时选中不落盘（弹层仍能画出来）
     */
    OverlayWidgetPicker(Context context, OverlayWindowWidgetStore store) {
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
     * <p>能力门复用 {@link FeatureFlags#FEATURE_APPWIDGET_HOST}（与桌面挂小部件同一个功能点，
     * 不新增门）。门关着时静默不开：这条路只在浮窗已经挂上之后才走得到，浮窗本身还有返回键可关。
     */
    void open() {
        if (context == null || isOpen()
                || !FeatureAccess.canOpen(FeatureFlags.FEATURE_APPWIDGET_HOST, EffectiveGate.get())) {
            return;
        }
        picker = new WidgetPickerView(context, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                close();
            }
        });
        picker.setOnProviderPick(this);
        picker.showLoading();
        dialog = OverlayDialog.create(context, picker, PANEL_WIDTH_DP, PANEL_HEIGHT_DP);
        if (dialog == null) {
            picker = null;
            return;
        }
        dialog.show();
        loadProviders();
    }

    /** 关掉弹层；没开时是空操作。 */
    void close() {
        picker = null;
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
    }

    /**
     * 用户点了清单里的一项：落盘 + 收起弹层 + 交给外壳去换挂。
     *
     * <p>{@code mounted} 参数刻意不用：浮窗里只有一个位置，点到什么就换什么
     * （桌面那边「点一下挂 / 再点一下摘」的语义在浮窗里会把用户正在看的那个小部件摘掉，
     * 而他要的是换一个）。
     */
    @Override
    public void onPick(WidgetProvider provider, boolean mounted) {
        if (provider == null) {
            return;
        }
        if (store != null) {
            store.commit(provider);              // 同步 commit()：熄火即断电
        }
        close();
        if (listener != null) {
            listener.onPicked(provider);
        }
    }

    // ---------------- 内部 ----------------

    /** 把可挂清单与「已挂标记」灌进选择器。 */
    private void loadProviders() {
        if (picker == null || context == null) {
            return;
        }
        IAppWidgetHostController controller = controller();
        if (controller == null) {
            picker.setProviders(new ArrayList<WidgetProvider>(), new ArrayList<String>());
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
     * 进程内那台控制器（桌面与浮窗共用同一份清单）。
     *
     * <p>不复用桌面那台对象的引用：{@code getInstance} 就是单例入口，
     * 传同一份存储与平台端口拿到的必然是同一台，这里不需要第二个身份。
     */
    private IAppWidgetHostController controller() {
        AppWidgetPlatform platform = AppWidgetPlatform.getInstance(context);
        if (platform == null) {
            return null;
        }
        return AppWidgetHostController.getInstance(SettingsStores.get(context), platform);
    }
}
