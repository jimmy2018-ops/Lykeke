package com.lykeke.launcher.pip;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.PrivilegedEmbedder;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.desktop.AppItem;
import com.lykeke.launcher.desktop.AppIcons;
import com.lykeke.launcher.desktop.AppPickerSource;
import com.lykeke.launcher.desktop.DockAppPickerView;
import com.lykeke.launcher.desktop.ILauncherManager;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.HostEmbedCapability;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.ui.PageOverlay;

import java.util.Collections;
import java.util.List;

/**
 *
 * <p><b>它把四件事装在一起</b>：卡片视图 {@link EmbedCardView}、能力判定与启动
 * {@link EmbedWindowController}、目标包名落盘（{@code designer/EmbedTargetStore}）、
 * 以及「挑一个应用」——复用<b>既有的</b>应用选择弹层 {@link DockAppPickerView}
 * （派单明令不新建第二个弹层）。
 *
 * <p><b>为什么单独成类而不是塞进模式视图</b>：{@code VehicleModeView} 只管版式，
 * 而这张卡片「点一下会发生什么」要碰弹层、Toast、屏幕矩形、窗口启动四样东西，
 * 塞进去会让模式视图变成第二个宿主。与 {@code desktop/WidgetHost} 同一分工。
 *
 * <p><b>三种出口，都是人话</b>：不能嵌 → 轻提示给具体理由（<b>不弹按钮式弹窗</b>）；
 * 能嵌但还没选 → 打开选择弹层；已选且能嵌 → 把卡片矩形交给系统起自由窗口。
 *
 * <p><b>不落第二个键</b>：小窗目标只有 {@code embed_target_pkg} 一个键，
 * 借用底栏 / 桌面快捷方式的清单会变成「选个小窗顺手改了底栏」。
 *
 * <hr>
 * 桌面上的四个入口（应用抽屉 / 底栏应用槽位 / 桌面快捷方式 / 最近任务页）
 * 全部把包名递到 {@link #openApp}：<b>能嵌就嵌进整屏壳，嵌不进去自动整屏打开</b>。
 * 整屏那一半仍落在 {@code ILauncherManager#launchApp}（最近任务历史的唯一记录点），
 * 所以走哪条路都会记一次历史，不存在「嵌进去的那次没人记」。
 *
 * <p><b>为什么复用 {#fl_host_embed} 那一层壳</b>：虚拟屏按整屏尺寸建
 * （{@code PrivilegedEmbedder} 取 {@code getDisplayMetrics()}），目标应用在这块屏上按整屏
 * 排布；容器小于整屏就会把它裁成「只看得见左上角」。所以卡片只是「小窗磁贴」的落点，
 * 用户点图标进的是整屏壳。壳的布局在 {@code activity_launcher.xml}，显隐与退出接线在这里。
 */
public final class EmbedCardHost {

    private static final String TAG = "EmbedCardHost";

    /** 目标只有一个：弹层上限 1（选第二个自动替换第一个）。 */
    private static final int SINGLE_TARGET = 1;

    private final Activity activity;
    private final EmbedWindowController controller;
    private final ILauncherManager launcherManager;
    private final PageOverlay overlay;

    private EmbedCardView card;
    private DockAppPickerView picker;
    private int dayNightMode = DayNightHelper.MODE_DAY;

    /**
     * 整屏内嵌壳（{@code activity_launcher.xml} 的 {@code fl_host_embed}）与它的画面容器。
     *
     * <p>常态 {@code GONE}，只有真嵌进去才显示；两者要么都有、要么都没有
     * （布局里是同一次 inflation 建出来的）。为 null 时本类退化成「只做卡片」的老行为。
     */
    private View shell;
    private ViewGroup stage;

    /** 整屏打开出口；只有 {@link #attach(Activity, ILauncherManager, FullScreen)} 那条路会注入。 */
    private FullScreen fullScreen;

    private VirtualDisplayController virtualDisplay;

    /** 虚拟屏的平台宿主；与 {@link #virtualDisplay} 同生同灭。 */
    private AndroidVirtualDisplayHost host;

    /** 屏上此刻装的是哪个应用的包名；没嵌着时为空串。 */
    private String displayTarget = "";

    private EmbedCardHost(Activity activity, EmbedWindowController controller,
                          ILauncherManager launcherManager) {
        this.activity = activity;
        this.controller = controller;
        this.launcherManager = launcherManager;
        this.overlay = activity != null ? new PageOverlay(activity) : null;
    }

    /**
     *
     * @param activity   宿主桌面；null 时返回一台什么都不做的空壳
     * @param launcherManager 已安装应用清单来源，可为 null
     * @param fullScreen 整屏打开出口（生产环境是 {@code LauncherManager#launchApp}，
     *                   最近任务历史的唯一记录点）；可为 null——那时只剩内嵌这一条路
     * @return 宿主实例，永不为 null
     */
    public static EmbedCardHost attach(Activity activity, ILauncherManager launcherManager,
                                       FullScreen fullScreen) {
        EmbedCardHost launched = new EmbedCardHost(activity,
                EmbedWindowController.attach(activity), launcherManager);
        launched.fullScreen = fullScreen;
        launched.wireShell();
        return launched;
    }

    /**
     * 整屏打开一个应用（内嵌失败时的兜底）。
     *
     * @param packageName 已清洗过的包名
     * @return true 表示确实打开了
     */
    public interface FullScreen {

        /**
         * @param packageName 目标包名（非 null、非空白）
         * @return true 表示系统接受了这次启动请求
         */
        boolean launch(String packageName);
    }


    /**
     *
     * <p><b>三层顺序，第一层成立就返回</b>：
     * <ol>
     *   <li>整屏壳里真内嵌（虚拟屏把对方 Activity 摆在我们自己的显示上）；</li>
     *   <li>内嵌失败 → 整屏打开（{@link FullScreen}，也就是 {@code launchApp} 那条唯一收口）；</li>
     *   <li>连整屏都起不来 → 返回 false，由调用方去提示。</li>
     * </ol>
     * 第 2 层<b>不许省</b>：绝大多数车机拿不到平台签名，虚拟屏这一条判死，
     * 若那时什么都不做，用户点图标就会「没反应」——这是这条路线上最伤的失效形态。
     *
     * @param packageName 目标包名；null / 空白返回 false
     * @return true 表示用户已经看到那个应用（内嵌或整屏打开都算）
     */
    public boolean openApp(String packageName) {
        String pkg = clean(packageName);
        if (pkg == null) {
            return false;
        }
        if (embedInShell(pkg)) {
            return true;
        }
        return fullScreen != null && fullScreen.launch(pkg);
    }

    /** 现在是不是真有一块别人的画面挂在本应用里（BACK 层清单与返回钮显隐读这一句）。 */
    public boolean isEmbedded() {
        return virtualDisplay != null && virtualDisplay.isActive();
    }

    /**
     * 收起内嵌、回到桌面。<b>幂等</b>，也是所有退出路径的唯一落点。
     *
     * <p>收完把焦点还给桌面根：内嵌时焦点在「返回桌面」上，返回后若焦点悬空，
     * 方向键会落在「哪里都去不了」的状态里。
     */
    public void hide() {
        boolean was = isEmbedded();
        if (virtualDisplay != null) {
            virtualDisplay.release();
        }
        displayTarget = "";
        if (stage != null) {
            // 屏已在上面放掉（release 内部先 setSurface(null) 再 release），此时再摘视图不会产生死帧
            stage.removeAllViews();
        }
        if (shell != null && shell.getVisibility() != View.GONE) {
            shell.setVisibility(View.GONE);
        }
        if (was) {
            focusDesktop();
        }
    }

    /** 目标应用的名字（壳的标题行用；取不到回落包名，不显示空）。 */
    public String labelOfTarget() {
        return controller == null ? "" : labelOf(controller.targetPackage());
    }

    /** 挂壳里的「返回桌面」按钮；壳缺席时什么都不做（不抛异常）。 */
    private void wireShell() {
        if (activity == null) {
            return;
        }
        shell = activity.findViewById(R.id.fl_host_embed);
        stage = activity.findViewById(R.id.fl_host_embed_stage);
        if (shell == null) {
            return;
        }
        shell.setVisibility(View.GONE);
        View exit = shell.findViewById(R.id.btn_host_embed_exit);
        if (exit != null) {
            exit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    hide();
                }
            });
        }
    }

    /**
     * 试一次整屏内嵌。成功返回 true（画面已在壳里），任何一步失败返回 false。
     *
     * <p><b>失败不弹字</b>：调用方紧接着就会整屏打开那个应用，用户看到的是他要的东西；
     * 中间那句「嵌不进来」只会让人以为功能坏了。原因写进日志留给排查。
     */
    private boolean embedInShell(String packageName) {
        if (activity == null || activity.isFinishing() || stage == null) {
            return false;
        }
        if (isEmbedded() && packageName.equals(displayTarget)) {
            return true;                    // 已经嵌着同一个应用：不重建屏，重建会让对方回到桌面
        }
        if (!embedInto(packageName, stage, null, stageSize())) {
            return false;
        }
        displayTarget = packageName;
        showShell();
        return virtualDisplay.isActive();
    }

    /** 内嵌态：壳显示、把「能不能点」的事实说出来、焦点落到「返回桌面」。 */
    private void showShell() {
        if (shell == null) {
            return;
        }
        shell.setVisibility(View.VISIBLE);
        TextView title = (TextView) shell.findViewById(R.id.tv_host_embed_title);
        if (title != null) {
            title.setText(labelOfTarget());
        }
        View exit = shell.findViewById(R.id.btn_host_embed_exit);
        if (exit != null) {
            // 焦点先落在退出上：没有触摸屏时，用户按确认键的第一下就该是「回去」
            exit.requestFocus();
        }
        announceTouchAbility();
    }

    /**
     * 画面容器的像素尺寸（{@code [宽, 高]}）。
     *
     * <p>容器还没量出来（宽度 0，例如刚 inflate 完就点了图标）时按<b>整块屏</b>算：
     * 虚拟屏按整屏建才不会把对方裁成「只看得见左上角」，而壳本来就铺满整块屏。
     */
    private int[] stageSize() {
        int measuredWidth = stage == null ? 0 : stage.getWidth();
        int measuredHeight = stage == null ? 0 : stage.getHeight();
        if (measuredWidth > 0 && measuredHeight > 0) {
            return new int[]{measuredWidth, measuredHeight};
        }
        DisplayMetrics metrics = activity == null ? null
                : activity.getResources().getDisplayMetrics();
        return new int[]{
                metrics == null || metrics.widthPixels <= 0 ? 1280 : metrics.widthPixels,
                metrics == null || metrics.heightPixels <= 0 ? 720 : metrics.heightPixels};
    }

    /**
     * 建屏 + 挂画面的共用一半（小窗卡片 / 整屏壳两条路都走这里）。
     *
     * <p>顺序固定：先重造控制器（它按包名判「装了谁」）→ 建屏 → 装目标应用 → 挂画面。
     * 任何一步失败都<b>不留半成品</b>：{@code VirtualDisplayController#embed} 失败时
     * 自己已经把屏收了，这里只返回 false，由调用方决定回落到哪条路。
     *
     * @param packageName 目标包名
     * @param target      承载画面的容器
     * @param cardOwner   小窗卡片（退出时从卡片上摘画面）；整屏壳传 null
     * @param size        虚拟屏尺寸（像素）
     * @return true 表示屏已建、目标应用已发出启动请求、画面已挂上
     */
    private boolean embedInto(String packageName, ViewGroup target, EmbedCardView cardOwner,
                              int[] size) {
        if (isEmbedded()) {
            hide();                         // 换应用：先收干净上一块屏，再建新的
        }
        prepareVirtualDisplay(packageName);
        if (virtualDisplay == null || !virtualDisplay.canEmbed()) {
            return false;
        }
        if (!virtualDisplay.embed(size[0], size[1])) {
            AppLog.w(TAG, "embed failed: " + virtualDisplay.reasonOf());
            return false;
        }
        attachScreenTo(target, cardOwner);
        return true;
    }

    /**
     * 建一块画面视图挂进目标容器，并把它的 surface 接到虚拟屏上。
     *
     * <p>「造视图 + 接帧回调 + 接 surface / 触摸」整段在 {@link EmbedScreenAttachment}：
     * 两条路（小窗卡片 / 整屏壳）共用同一份，各写一份迟早出现
     * 「卡片那条会放屏、壳这条忘了放」。这里只把四个出口交出去。
     */
    private void attachScreenTo(ViewGroup target, final EmbedCardView cardOwner) {
        new EmbedScreenAttachment(activity, new ScreenExit(cardOwner), host, virtualDisplay,
                cardOwner).attachTo(target, cardColor());
    }

    /** 画面视图退场时的四个出口：全部落到本类既有的方法上，不另写一份。 */
    private final class ScreenExit implements EmbedScreenAttachment.Host {
        private final EmbedCardView cardOwner;

        ScreenExit(EmbedCardView cardOwner) {
            this.cardOwner = cardOwner;
        }

        @Override
        public boolean isEmbedded() {
            return EmbedCardHost.this.isEmbedded();
        }

        @Override
        public void releaseScreen() {
            if (virtualDisplay != null) {
                virtualDisplay.release();
            }
        }

        @Override
        public void detachCardEmbedded() {
            if (cardOwner != null) {
                cardOwner.detachEmbedded();
            }
        }

        @Override
        public void hideShell() {
            hide();
        }
    }

    /** 焦点归位到桌面根（退出内嵌后方向键不许悬空）。 */
    private void focusDesktop() {
        View decor = activity == null || activity.getWindow() == null
                ? null : activity.getWindow().getDecorView();
        if (decor != null) {
            decor.requestFocus();
        }
    }

    /** 包名清洗：null / 空白一律视为「调用方写错」，返回 null。 */
    private static String clean(String packageName) {
        String trimmed = packageName == null ? null : packageName.trim();
        return trimmed == null || trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 本机现在能不能真内嵌（三态）。界面状态行与本类的日志都读这一处。
     *
     * <p>判定交给 {@code data/PrivilegedEmbedder}：它是这条路上唯一认识
     * {@code MANAGE_ACTIVITY_STACKS} 与显示栈实况的实现，本类只拿它那句结论，
     * 真正建屏走 {@link VirtualDisplayController}。
     *
     * @return 判定，永不为 null
     */
    public HostEmbedCapability capability() {
        return new PrivilegedEmbedder(activity,
                com.lykeke.launcher.domain.EffectiveGate.get(), stage).capability();
    }

    /**
     * 取（必要时建）卡片视图并刷一次状态。
     *
     * <p>卡片首用才建，与胎压卡 / 车辆卡同一口径：出厂隐藏的卡片不该进构造路径。
     *
     * @param view 已由模式视图建好的卡片；为 null 时本类自己建一个
     */
    public EmbedCardView bind(EmbedCardView view) {
        if (view != null) {
            card = view;
        } else if (card == null && activity != null) {
            card = new EmbedCardView(activity);
        }
        if (card == null) {
            return null;
        }
        card.setDayNightMode(dayNightMode);
        card.setOnActivate(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onActivate();
            }
        });
        refresh();
        return card;
    }

    /** 日夜档：卡片懒建，先记下来，建出来时补上同一档。 */
    public void setDayNightMode(int mode) {
        dayNightMode = mode;
        if (card != null) {
            card.setDayNightMode(mode);
        }
    }

    /** 弹层是否开着（宿主的叠加层判定用）。 */
    public boolean isPickerOpen() {
        return overlay != null && overlay.isOpen();
    }

    /** 关闭选择弹层（返回键由弹层自己处理，这里给页内「返回」与销毁时用）。 */
    public void closePicker() {
        picker = null;
        if (overlay != null) {
            overlay.close();
        }
    }

    /** 销毁时收弹层：Dialog 挂在已销毁的 Activity 上会泄漏。 */
    public void release() {
        closePicker();
        if (card != null) {
            card.detachEmbedded();
        }
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        host = null;
    }

    /**
     * 按当前状态重画卡片：能嵌 / 不能嵌 / 还没选，三种出口各自给人话。
     *
     * <p>不能嵌时<b>仍然显示目标应用的名字</b>（如果选过）：用户看得见「选的是谁」
     * 与「为什么打不开」，比只剩一句灰色理由更接近事实。
     */
    public void refresh() {
        if (card == null || controller == null) {
            return;
        }
        if (card.hasEmbedded()) {
            // 画面正挂着：此时改标题 / 状态行会把内嵌画面盖掉，等退出内嵌再刷
            return;
        }
        String pkg = controller.targetPackage();
        String label = pkg.isEmpty() ? "" : labelOf(pkg);
        if (!controller.canEmbed()) {
            card.showDisabled(label, iconOf(pkg), reasonText());
            return;
        }
        if (pkg.isEmpty()) {
            card.showNoTarget();
            return;
        }
        card.showReady(label, iconOf(pkg), activity == null
                ? null : activity.getString(R.string.tile_embed_ready, label));
    }

    // ---------------- 点一下 ----------------

    /** 卡片确认键 / 点击的唯一出口。 */
    void onActivate() {
        if (controller == null) {
            return;
        }
        if (controller.targetPackage().isEmpty()) {
            openPicker();
            return;
        }
        // 本方法只按它的结论顺次尝试——界面不重复判版本。
        int route = routeFor();
        if (VirtualDisplayRoute.isEmbedded(route) && embedIntoCard()) {
            return;
        }
        if (route != VirtualDisplayRoute.ROUTE_FULL_SCREEN) {
            launchInCard();
            return;
        }
        // 本车机不开放多窗口、也建不了虚拟屏：不做死卡，改为全屏打开目标应用。
        // 用户选了应用放进卡片，最低要求就是「点它能打开」。
        launchFullScreen();
    }

    /**
     *
     * @return true 表示画面已挂进卡片
     */
    private boolean embedIntoCard() {
        if (card == null || activity == null || activity.isFinishing()) {
            return false;
        }
        if (!embedInto(controller.targetPackage(), card, card,
                new int[]{card.getWidth(), card.getHeight()})) {
            // 建屏失败：一句人话 + 回落。回落由调用方（onActivate）继续走老的两条路，
            // 不在这里递归调用其他路由，避免三条路互相绕成环。
            toast(activity.getString(R.string.embed_vd_reason_failed));
            return false;
        }
        announceTouchAbility();
        return true;
    }

    /**
     *
     * <p>判据两项，都从既有判定取，不在界面层重复：
     * <ul>
     *   <li>虚拟屏档位 = {@link VirtualDisplayTier#of(int)}（纯函数，只看版本）；</li>
     *   <li>自由窗口是否可用 = {@link IEmbedWindowController#canEmbed()}（既有那道判定）。</li>
     * </ul>
     */
    private int routeFor() {
        int sdkInt = com.lykeke.launcher.domain.EffectiveGate.get().sdkInt();
        return VirtualDisplayRoute.select(VirtualDisplayTier.of(sdkInt), controller.canEmbed());
    }


    /**
     * 懒建虚拟屏控制器（出厂态一行都不走）。
     *
     * <p><b>目标包名在这里定死</b>：{@code VirtualDisplayController} 在构造期就拿住包名
     * （它要按包名判「装了谁」）。换应用时必须重造一台——两条路（小窗卡片 / 整屏壳）
     * 各建各的，于是不会出现「卡片嵌 A、壳却嵌着 B」。
     *
     * @param targetPackage 这次要嵌哪个应用；空串表示还没定（判死为「还没选」）
     */
    private void prepareVirtualDisplay(String targetPackage) {
        if (virtualDisplay != null) {
            virtualDisplay.release();
        }
        DisplayManager manager = activity == null ? null
                : (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
        // 两处各留一份私有内部类就是「同样的逻辑写两遍」。
        host = new AndroidVirtualDisplayHost(manager,
                new DisplayAppLauncher(activity), new ReflectiveTouchInjector(),
                trustedDisplayAllowed());
        virtualDisplay = VirtualDisplayController.attach(host,
                com.lykeke.launcher.domain.EffectiveGate.get(), targetPackage);
    }

    /**
     *
     * <p>只决定建屏时要不要多带一个 TRUSTED 位，<b>不影响能不能建屏</b>——
     * 建屏、内嵌、触摸注入三条路一行都不变。
     *
     * <p>读能力门而不是直接查权限：判据只许有一处（{@code CapabilityGate}），
     * 界面层再查一遍就等于多出一个会漂移的真相源。
     */
    private static boolean trustedDisplayAllowed() {
        try {
            com.lykeke.launcher.domain.ICapabilityGate gate =
                    com.lykeke.launcher.domain.EffectiveGate.get();
            return gate != null
                    && gate.can(com.lykeke.launcher.domain.ICapabilityGate.FEATURE_TRUSTED_DISPLAY);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    /**
     * 把「能不能点」如实说出来。
     *
     * <p>能点：给一句 {@code embed_vd_ready}（画面在跑）。
     * 不能点：给平台层的具体原因——<b>绝不假装能点</b>。
     * 通道存在、映射与三态编排都已实现且可单测，但通道本身要签名级权限，本工程不申请。
     */
    private void announceTouchAbility() {
        if (activity == null || activity.isFinishing() || host == null) {
            return;
        }
        toast(host.canInjectTouch()
                ? activity.getString(R.string.embed_vd_ready)
                : host.injectUnavailableReason());
    }

    /** 圆角遮挡弧用的颜色：与卡片底色一致，否则圆角处会露出异色。 */
    private int cardColor() {
        return activity == null ? android.graphics.Color.TRANSPARENT
                : activity.getResources().getColor(R.color.card_bg_night_alpha);
    }


    /** 把卡片此刻的屏幕矩形交给系统，让目标应用的窗口正好压在这张卡上。 */
    private void launchInCard() {
        if (card == null || !card.isAttachedToWindow()) {
            return;
        }
        Rect bounds = boundsOf(card);
        String label = labelOf(controller.targetPackage());
        if (controller.launchInCard(bounds)) {
            toast(activity == null ? null
                    : activity.getString(R.string.tile_embed_launched, label));
            return;
        }
        toast(activity == null ? null : activity.getString(R.string.tile_embed_launch_failed));
    }

    /** 不能嵌时全屏打开目标应用；打不开才给一句人话理由，不弹按钮式弹窗。 */
    private void launchFullScreen() {
        if (controller.launchFullScreen()) {
            return;
        }
        toast(reasonText());
    }

    /** 卡片矩形夹进屏幕：系统不接受越界的自由窗口 bounds。 */
    private Rect boundsOf(View view) {
        Rect rect = EmbedWindowController.screenRectOf(view);
        if (view.getWidth() <= 0 || view.getHeight() <= 0) {
            return rect;
        }
        DisplayMetrics metrics = view.getResources().getDisplayMetrics();
        return EmbedWindowController.clampToScreen(rect, metrics.widthPixels, metrics.heightPixels);
    }

    // ---------------- 选应用弹层 ----------------

    /**
     * 打开应用选择弹层（复用既有 {@link DockAppPickerView}，<b>不新建第二个弹层</b>）。
     *
     * <p>能力门复用 {@code FEATURE_APP_DRAWER}：本弹层的动作就是「枚举并挑一个已安装应用」，
     * 与小窗能不能嵌是两件事——后者由卡片自己的置灰态负责，不在这里重复拦。
     */
    private void openPicker() {
        if (overlay == null || activity == null || activity.isFinishing() || overlay.isOpen()) {
            return;
        }
        boolean opened = overlay.open(FeatureFlags.FEATURE_APP_DRAWER,
                new PageOverlay.PageFactory() {
                    @Override
                    public View create() {
                        picker = new DockAppPickerView(activity, singleTargetSource(),
                                new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        closePicker();
                                    }
                                });
                        picker.showLoading();
                        return picker;
                    }
                }, false);
        if (opened) {
            loadInstalledApps();
        }
    }

    /** 目标只有一个：清单来源固定从这里出，不新增存储键。 */
    private AppPickerSource singleTargetSource() {
        return AppPickerSource.ofTargets(SINGLE_TARGET, R.string.tile_embed_picker_title,
                new AppPickerSource.Targets() {
                    @Override
                    public List<AppItem> current() {
                        String pkg = controller.targetPackage();
                        return pkg.isEmpty() ? Collections.<AppItem>emptyList()
                                : Collections.singletonList(new AppItem(pkg, null, labelOf(pkg)));
                    }

                    @Override
                    public List<AppItem> save(List<AppItem> items) {
                        String pkg = items == null || items.isEmpty()
                                ? "" : items.get(0).getPackageName();
                        controller.setTarget(pkg);
                        refresh();
                        return items == null ? Collections.<AppItem>emptyList() : items;
                    }
                });
    }

    /** 扫已安装应用并灌进弹层；扫码回调已在主线程（domain 层负责 post）。 */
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

    // ---------------- 文案与图标 ----------------

    /**
     *
     * <p>三种出口分别说清<b>卡在哪一步</b>：
     * <ul>
     *   <li>19~20：连虚拟屏都建不了 → {@code embed_vd_reason_low}；</li>
     *   <li>21~25：建得出屏但装不进别人的应用 → {@code embed_vd_reason_self_only}；</li>
     *   <li>26+：虚拟屏这一条通了，只是本车机没开放自由窗口 →
     *       {@code tile_embed_reason_no_freeform}（老口径，一个字没改）。</li>
     * </ul>
     * <b>刻意不懒建虚拟屏控制器</b>：这里只是「说一句话」，不该为了措辞去连一次
     * {@code DisplayManager}。档位由 {@link VirtualDisplayTier#of(int)} 这个纯函数算，
     * 与控制器判定用的是同一份判据（那个类里也是这么调的），结论不会打架。
     */
    private String reasonText() {
        if (activity == null || controller == null) {
            return "";
        }
        int tier = VirtualDisplayTier.of(com.lykeke.launcher.domain.EffectiveGate.get().sdkInt());
        if (tier == VirtualDisplayTier.TIER_UNSUPPORTED) {
            return activity.getString(R.string.embed_vd_reason_low);
        }
        if (tier == VirtualDisplayTier.TIER_SELF_CONTENT) {
            return activity.getString(R.string.embed_vd_reason_self_only);
        }
        return IEmbedWindowController.REASON_LOW_SDK.equals(controller.reasonOf())
                ? activity.getString(R.string.tile_embed_reason_low_sdk, sdkLabel())
                : activity.getString(R.string.tile_embed_reason_no_freeform);
    }

    /**
     * 版本的人话。
     *
     * <p>API 19 直接说「安卓 4.4」——车机用户认这个说法；再往上只给区间，
     * 因为我们的分档门槛是 26，把 21 / 23 分别写成 5.0 / 6.0 只会让用户以为
     * 「差一点点就能用」，其实是差一个大版本。
     */
    private String sdkLabel() {
        int sdk = android.os.Build.VERSION.SDK_INT;
        if (sdk <= 19) {
            return "安卓 4.4";
        }
        return sdk <= 22 ? "安卓 5.x" : "安卓 6~7";
    }

    /** 目标应用的名字：取不到就回落包名（不显示空）。 */
    private String labelOf(String packageName) {
        if (activity == null || packageName == null || packageName.isEmpty()) {
            return packageName == null ? "" : packageName;
        }
        PackageManager pm = activity.getPackageManager();
        try {
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0));
            return label != null && label.length() > 0 ? label.toString() : packageName;
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;             // 已卸载：如实显示包名，不显示空白
        } catch (RuntimeException e) {
            return packageName;             // 固件裁过包管理器：不崩，回落包名
        }
    }

    /** 目标应用的图标；取不到返回 null（板上画通用轮廓）。 */
    private Drawable iconOf(String packageName) {
        if (activity == null || packageName == null || packageName.isEmpty()) {
            return null;
        }
        return AppIcons.resolve(activity, packageName).icon();
    }

    private void toast(CharSequence text) {
        if (activity != null && !activity.isFinishing() && text != null && text.length() > 0) {
            Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
        }
    }
}
