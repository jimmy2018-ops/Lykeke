package com.lykeke.launcher.floatball;

import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.ui.WidgetFit;
import com.lykeke.launcher.widget.AppWidgetHostController;
import com.lykeke.launcher.widget.AppWidgetPlatform;
import com.lykeke.launcher.widget.IAppWidgetHostController;
import com.lykeke.launcher.widget.WidgetBindCode;
import com.lykeke.launcher.widget.WidgetInstance;
import com.lykeke.launcher.widget.WidgetProvider;

import java.util.List;

/**
 *
 * <hr>
 * <p><b>它补的是哪一段</b>：{@link LiveScreenPresenter} 的活画面档要平台签名 + API 21+；
 * API 19 的老车机上建不了屏，那一档原来只剩一句灰字 + 「整屏打开」，等于白占一个功能位。
 * 用户的原话是「功能都有，大家都能用，不要老是想着功能取消」——
 * 所以建不了屏时改挂第三方小部件：它就是个普通 {@code View}，任何车机都画得出来，
 * <b>而且自己会处理触摸</b>（不需要注入，这正是它「任何车机可用」的根本原因）。
 *
 * <p><b>为什么不给浮窗硬造一个 Activity</b>：{@code desktop/WidgetHost} 的装配入口吃
 * {@code Activity}，只为办三件事——Toast、{@code PageOverlay} 弹层、系统授权页。
 * 而小部件的绑定与渲染一样都不需要 Activity：{@link AppWidgetHostController} 只依赖
 * {@code ISettingsStore} 与 {@link AppWidgetPlatform}。所以本类<b>直接在控制器层用</b>
 * （派单硬要求「选后者优先」）。选择弹层复用既有 {@code desktop/WidgetPickerView}，
 * 由 {@link OverlayWidgetPicker} 承载。
 *
 * <p><b>绑定关系复用同一份真相源</b>：宿主号、绑定号、已挂载清单全在
 * {@link AppWidgetHostController} 里——它已经是「挂着哪些小部件」的唯一出处。
 * 落盘只记「浮窗挂哪个提供方」（{@link OverlayWindowWidgetStore}）。
 *
 * <p><b>只还自己申请的号</b>：桌面磁贴上的小部件也在这同一个控制器里。
 * 若浮窗拿到的是<b>桌面已经绑过的</b>那条实例，关窗时一并删掉就等于把用户桌面上的小部件摘了。
 * 所以 {@link #ownedWidgetId} 记着「这个号是不是本次浮窗申请的」，只有自己申请的才还回系统。
 *
 * <p><b>关窗必须还号</b>：绑定号是系统级资源，忘了 {@code deleteAppWidgetId} 它不会自己消失，
 * 直到进程死；反复开关浮窗会一路攒号，攒到系统拒绝分配为止。
 * 四条出口（关窗 / 换小部件 / 小部件失效 / 服务销毁）全部落到同一个 {@link #release()}。
 *
 * <p><b>宿主监听按「借」不按「抢」</b>：{@code AppWidgetHost} 的监听是全进程一份、
 * 不分调用方的（不是引用计数）。桌面在 {@code onResume} 已经听过时，浮窗<b>借光不动</b>；
 * 没人听的时候才由浮窗拉起、并在释放时收尾。停止之后桌面下次 {@code onResume} 会重新拉起，
 * 因此最坏的后果只是「桌面那块磁贴在浮窗关闭到桌面下次 resume 之间不刷新」，
 * 而不是把对方的监听永久掐掉。
 *
 * <p><b>失效如实说</b>：提供方被卸载 / 系统拒绝渲染时显示「这个小部件不可用」，
 * 保留外壳上的「选小部件」入口，<b>不崩、不留黑框</b>。
 *
 * {@code MATCH_PARENT × MATCH_PARENT} 塞进容器，2×2 的数字时钟被拉成 344×380dp，
 * 四周一大圈死黑——用户当面说的「很难看」主要就是这一条。现在：
 * <ol>
 *   <li>读 {@code AppWidgetProviderInfo#minWidth/minHeight}（单位 dp）拿到<b>自然尺寸</b>；</li>
 *   <li>通过 {@link SizeListener} 把「自然尺寸 + 外壳」报给装配层，
 *       让<b>窗按内容自适应</b>（而不是把内容拉大）；</li>
 *   <li>摆放时按自然尺寸**居中**放；容器不够大时按
 *       {@link OverlayWindowChrome#fitInside} <b>等比缩小</b>，
 *       <b>绝不横向纵向各拉一次</b>（拉变形的小部件比小一点的小部件难看得多）。</li>
 * </ol>
 */
final class OverlayWidgetPresenter {

    private static final String TAG = "OverlayWidget";

    /**
     *
     * <p>装配层据此把窗改成「内容 + 外壳」的大小，于是小部件四周只剩
     * 台面内边距（16dp），不留大片死黑边。
     *
     * <p><b>为什么是「问回来」而不是「报过去」</b>：自然尺寸可能比整块屏还大
     * （本机那个 MMS 小部件的自然尺寸是 440×440dp，而屏只有 384dp 高）。
     * 谁来缩、缩到多少，<b>只有装配层知道</b>（它手里有屏幕尺寸与窗尺寸上限）。
     * 所以这里把自然尺寸报过去、把<b>缩好之后的尺寸问回来</b>，
     * 两边用同一份算法算同一件事——不会出现「窗按 A 算、内容按 B 摆」的黑边。
     */
    interface SizeListener {

        /**
         * 小部件的自然尺寸报了，请给出它<b>实际显示</b>的尺寸。
         *
         * @param naturalWidthPx  自然宽（px）
         * @param naturalHeightPx 自然高（px）
         * @return 显示尺寸 {@code [宽, 高]}（px）；拿不到时返回 null（本类按自然尺寸摆）
         */
        int[] onContentSizeChanged(int naturalWidthPx, int naturalHeightPx);

        /**
         *
         * <p><b>为什么空态由外壳画、本类不自己画</b>：空态要跟「活画面」和「小部件」
         * 共用<b>同一块台面、同一套内边距与对齐</b>（用户要「空态像有意的空」，
         * 前提是它与正常态长得一样）。本类只管小部件这块内容，
         * 空态长什么样归外壳——不然两处各画一遍，文案与标记迟早对不上。
         *
         * @param hasContent true 表示正文里已经有小部件了
         * @param message    没有内容时给人看的那句话（可为 null）
         */
        void onContentPresenceChanged(boolean hasContent, CharSequence message);

        /**
         *
         * <p>能力门不放行时（没拿到 {@code BIND_APPWIDGET}、平台签名缺失）根本挂不上，
         * 按钮若还留着可点，用户点了只会看到一句「挂不上」——那不是「不可用」，
         * 那是「有 bug」。正确做法是按钮直接暗下去（弱文字档），一眼看出这条路不通。
         *
         * @param enabled true 表示这一档现在能用
         */
        void onTierAvailabilityChanged(boolean enabled);
    }

    private final Context context;
    private final OverlayWindowWidgetStore store;
    /** 小部件视图的落点（画面区里那块 {@code FrameLayout}）。 */
    private final FrameLayout container;
    private final ICapabilityGate gate;
    /** 尺寸回报口；null 时不回报（窗保持原尺寸）。 */
    private SizeListener sizeListener;

    private IAppWidgetHostController controller;
    private AppWidgetPlatform platform;

    /** 此刻嵌进来的系统视图；null 表示没有。 */
    private AppWidgetHostView hostView;

    /** 本类自己申请的绑定号；没有时 -1。 */
    private int ownedWidgetId = -1;

    /** 宿主监听是不是本类拉起的（是才在释放时停下，别把桌面那份一起掐掉）。 */
    private boolean ownsListening;

    /** 小部件的自然宽（px）；0 表示还没量到。 */
    private int naturalWidth;
    /** 小部件的自然高（px）；0 表示还没量到。 */
    private int naturalHeight;

    private boolean released;

    /**
     * @param context   任意 Context；内部只留应用上下文
     * @param store     浮窗挂哪个提供方的落盘
     * @param container 小部件视图的落点
     */
    OverlayWidgetPresenter(Context context, OverlayWindowWidgetStore store, FrameLayout container) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
        this.store = store;
        this.container = container;
        this.gate = EffectiveGate.get();
    }

    /** 装上「内容尺寸变了」的回报口（装配层用它把窗改成内容自适应）。 */
    void setSizeListener(SizeListener listener) {
        this.sizeListener = listener;
    }

    // ---------------- 生命周期 ----------------

    /**
     * 开始（或重来一轮）：把上一轮不该留的东西收干净，再按「选没选过」决定显示什么。
     *
     * <p>调用方是窗口视图的点击回调（本来就在主线程）；主线程是硬要求——
     * {@code AppWidgetHostView} 的创建与挂进窗口都只能在那条线程上。
     */
    void start() {
        released = false;
        releaseBound();
        if (!canHost()) {
            reportAvailability(false);
            showText(FeatureAccess.reasonOf(FeatureFlags.FEATURE_APPWIDGET_HOST, gate));
            return;
        }
        reportAvailability(true);
        WidgetProvider chosen = store == null ? null : store.current();
        if (chosen == null) {
            // 没选过是出厂态：引导语（「选小部件」那枚按钮在外壳上，本类不管）
            showText(text(R.string.overlay_window_widget_none));
            return;
        }
        show(chosen);
    }

    /**
     * 换挂一个提供方（用户在选小部件弹层里刚点了它）。
     *
     * <p>先还旧的号再绑新的：同一个提供方只允许一份 host view，留着旧号会让新建视图失败。
     *
     * @param provider 目标提供方；null 视为「清空选择」（回到引导语）
     */
    void switchTo(WidgetProvider provider) {
        released = false;
        releaseBound();
        if (provider == null) {
            reportAvailability(true);
            showText(text(R.string.overlay_window_widget_none));
            return;
        }
        if (!canHost()) {
            reportAvailability(false);
            showText(FeatureAccess.reasonOf(FeatureFlags.FEATURE_APPWIDGET_HOST, gate));
            return;
        }
        reportAvailability(true);
        show(provider);
    }

    /** 释放（关窗 / 服务销毁 / 换小部件）。幂等。 */
    void release() {
        released = true;
        releaseBound();
        stopListening();
        controller = null;
        platform = null;
    }

    /** 已经释放了吗（诊断用）。 */
    boolean isReleased() {
        return released;
    }

    /** 此刻本类申请的绑定号；没有时 -1（诊断与单测核对释放用）。 */
    int ownedWidgetId() {
        return ownedWidgetId;
    }

    /** 此刻嵌进来的系统视图；没有时 null（诊断与单测核对用）。 */
    View widgetView() {
        return hostView;
    }

    /** 小部件的自然宽（px）；0 表示还没量到（诊断用）。 */
    int naturalWidth() {
        return naturalWidth;
    }

    /** 小部件的自然高（px）；0 表示还没量到（诊断用）。 */
    int naturalHeight() {
        return naturalHeight;
    }

    // ---------------- 绑定与渲染 ----------------

    /**
     * 绑上并渲染。
     *
     * <p>四种失败面各给一句人话：平台层拿不到 → 能力说明；绑不上 → 「挂不上」；
     * 建不出视图 → 「这个小部件不可用」。<b>任何一步失败都不留半成品号</b>。
     *
     * @param provider 目标提供方
     */
    private void show(WidgetProvider provider) {
        if (!prepare()) {
            reportAvailability(false);
            showText(FeatureAccess.reasonOf(FeatureFlags.FEATURE_APPWIDGET_HOST, gate));
            return;
        }
        WidgetInstance instance = bindIfNeeded(provider);
        if (instance == null) {
            showText(text(R.string.overlay_window_widget_bind_failed, provider.displayName()));
            return;
        }
        AppWidgetHostView view = platform.createView(instance.widgetId(),
                instance.packageName(), instance.className());
        if (view == null) {
            // 提供方被卸载 / 系统拒绝渲染：如实说明并还掉自己申请的号，不留悬空绑定
            AppLog.w(TAG, "createView null, provider unusable");
            releaseBound();
            showText(text(R.string.overlay_window_widget_unavailable));
            return;
        }
        attach(view);
    }

    /**
     * 拿到这个提供方在本宿主上的实例：已挂就复用，没挂就绑一条并记成「自己申请的」。
     *
     * @param provider 目标提供方
     * @return 实例；绑不上时 null
     */
    private WidgetInstance bindIfNeeded(WidgetProvider provider) {
        WidgetInstance existing = findBound(provider);
        if (existing != null) {
            return existing;
        }
        int code = controller.bind(provider);
        if (!WidgetBindCode.isBound(code)) {
            AppLog.w(TAG, "bind failed code=" + code);
            return null;
        }
        WidgetInstance created = findBound(provider);
        ownedWidgetId = created == null ? -1 : created.widgetId();
        return created;
    }

    /** 懒建控制器与平台端口；宿主号仍由控制器落盘复用同一个。 */
    private boolean prepare() {
        if (context == null) {
            return false;
        }
        platform = AppWidgetPlatform.getInstance(context);
        if (platform == null) {
            return false;
        }
        controller = AppWidgetHostController.getInstance(SettingsStores.get(context), platform);
        if (controller == null) {
            platform = null;
            return false;
        }
        startListening();
        return true;
    }

    /**
     * 拉起宿主监听——只在<b>本进程此刻没人听</b>时才拉起。
     *
     * <p>不调它，{@code createView} 只给首帧，时钟就不会走。但它是全进程一份、
     * 不是引用计数的：桌面在 {@code onResume} 已经听过时，浮窗借光不动。
     */
    private void startListening() {
        if (controller == null || controller.isListening()) {
            ownsListening = false;
            return;
        }
        controller.startListening();
        ownsListening = controller.isListening();
    }

    /** 只停自己拉起的那份监听（幂等）。 */
    private void stopListening() {
        if (!ownsListening) {
            return;
        }
        ownsListening = false;
        if (controller != null) {
            controller.stopListening();
        }
    }

    // ---------------- 视图 ----------------

    /**
     * 把系统视图放进容器；旧视图先摘干净（换小部件时不得叠两层）。
     *
     * 原来的 {@code MATCH_PARENT × MATCH_PARENT} 会把小部件拉伸到整块正文——
     * 那是「难看」的主因。现在先按 {@code minWidth/minHeight} 量出自然尺寸，
     * 放得下就原样放，放不下就等比缩小。
     */
    private void attach(AppWidgetHostView view) {
        if (container == null) {
            return;
        }
        detachView();
        container.removeAllViews();
        // **别人的视图树不参与我们的方向键遍历**——与本工程既有的
        // `desktop/WidgetTileView#showWidget` 同一口径（那里也是这两行）。
        //
        // BACK 键，**返回键再也关不掉浮窗**（窗口只能靠右上角那个点不中的「关闭」）。
        // 小部件自己处理触摸（它是普通 View，触摸不需要焦点），所以触摸一点不受影响；
        // 方向键的落点仍然在「选小部件」+「关闭」两个我们自己的控件上。
        view.setFocusable(false);
        view.setFocusableInTouchMode(false);
        // 只关掉宿主自己还不够：小部件**内部的子视图**（列表、图标按钮）照样可获焦，
        // focused 落在 AppWidgetHostView 的子节点上）。挡住整棵子树，焦点只留在我们自己的控件上。
        if (view instanceof ViewGroup) {
            ((ViewGroup) view).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        hostView = view;
        readNaturalSize(view);
        // 先问装配层「你打算把这个内容摆在多大的地方」，再照那个尺寸摆——
        // 窗与内容因此用的是同一个数，不会出现左右两条黑边。
        int[] display = reportSize();
        container.addView(view, new FrameLayout.LayoutParams(
                display[0] > 0 ? display[0] : ViewGroup.LayoutParams.WRAP_CONTENT,
                display[1] > 0 ? display[1] : ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        reportPresence(true);
    }

    /**
     * 把自然尺寸报给装配层，并拿回「实际显示尺寸」（纯函数，可 JVM 单测）。
     *
     * @return 显示尺寸 {@code [宽, 高]}（px）；拿不到时退回自然尺寸
     */
    private int[] reportSize() {
        if (sizeListener == null || naturalWidth <= 0 || naturalHeight <= 0) {
            return new int[]{naturalWidth, naturalHeight};
        }
        int[] display = sizeListener.onContentSizeChanged(naturalWidth, naturalHeight);
        if (display == null || display.length < 2 || display[0] <= 0 || display[1] <= 0) {
            return new int[]{naturalWidth, naturalHeight};
        }
        return new int[]{display[0], display[1]};
    }

    /** 正文里有没有内容，回报给外壳（外壳据此收放空态标记与文案）。 */
    private void reportPresence(boolean hasContent) {
        reportPresence(hasContent, null);
    }

    /**
     * 正文里有没有内容，回报给外壳（外壳据此收放空态标记与文案）。
     *
     * @param hasContent true 表示正文里已经有小部件了
     * @param message    没有内容时给人看的那句话（可为 null）
     */
    private void reportPresence(boolean hasContent, CharSequence message) {
        if (sizeListener != null) {
            sizeListener.onContentPresenceChanged(hasContent, message);
        }
    }

    /**
     * 这一档现在能不能用，回报给外壳（外壳据此收放底部那枚按钮）。
     *
     * @param enabled true 表示这一档现在能用
     */
    private void reportAvailability(boolean enabled) {
        if (sizeListener != null) {
            sizeListener.onTierAvailabilityChanged(enabled);
        }
    }

    /**
     * 读小部件的自然尺寸（{@code AppWidgetProviderInfo#minWidth/minHeight}，单位 px）。
     *
     * <p><b>为什么读 minWidth/minHeight 而不是量视图</b>：这是提供方<b>声明</b>的
     * 尺寸档——它的 {@code RemoteViews} 就是按这个宽高排版的。量出来的那一帧
     * 是被容器拉过之后的尺寸，正是要避免的变形。
     *
     * {@code minWidth * density}，那是把 dp 当 px 又乘了一遍密度——
     * 但 {@code minWidth} 在运行期<b>已经是像素</b>：框架在
     * {@code AppWidgetManager#getAppWidgetInfo} 里按当前显示密度换算过
     * （设备实测：本机 API 19 的 framework dex 里 {@code getAppWidgetInfo}
     * 逐字调 {@code TypedValue#complexToDimensionPixelSize}）。
     * 在 2x 屏上这会把小部件的自然尺寸放大一倍，浮窗于是按「两倍大的小部件」
     * 去算窗尺寸，窗跟着撑大、小部件又被裁一遍。
     *
     * {@code AppWidgetHostView} 加的那圈内边距（{@code getDefaultPaddingForWidget}）
     * 是<b>额外</b>的——{@code minWidth/minHeight} 描述的是<b>内容</b>该占多大，
     * <b>框架把这圈尺寸报给提供方时会自己减掉</b>（{@code updateAppWidgetSize}
     * 内部逐字是 {@code newMinWidth = minWidth - xPaddingDips}，
     * 减法在框架里、不在提供方进程里），所以提供方拿到的是扣掉内边距之后的盒子。
     * 因此这里的「自然尺寸」取
     * <b>内容 + 内边距 = 外框</b>：窗按外框加外壳来开，小部件也按外框摆，
     * 提供方实得的正好是它声明的内容尺寸。
     * （实测：不补这圈就少给提供方 {@code paddingTop + paddingBottom} 的高度，
     * 它自己的图标被裁掉下半截。）
     *
     * <p>拿不到时（老提供方没声明）自然尺寸为 0，视图退回 {@code WRAP_CONTENT}——
     * 那时至少不会被人为拉伸。
     */
    private void readNaturalSize(AppWidgetHostView view) {
        naturalWidth = 0;
        naturalHeight = 0;
        if (view == null || view.getAppWidgetInfo() == null) {
            return;
        }
        int contentWidth = view.getAppWidgetInfo().minWidth;
        int contentHeight = view.getAppWidgetInfo().minHeight;
        int[] frame = WidgetFit.frameAround(contentWidth, contentHeight,
                view.getPaddingLeft(), view.getPaddingTop(),
                view.getPaddingRight(), view.getPaddingBottom());
        naturalWidth = frame[0];
        naturalHeight = frame[1];
    }



    /**
     * 显示一句人话（没选过 / 不可用 / 能力说明都走这里）。
     *
     * 理由是「空态要跟活画面 / 小部件共用同一块台面、同一套内边距与对齐」——
     * 本类自己画就变成第二套排版，文案与标记迟早对不上。
     *
     * @param message 人话原因
     */
    private void showText(CharSequence message) {
        if (container == null) {
            return;
        }
        detachView();
        container.removeAllViews();
        naturalWidth = 0;
        naturalHeight = 0;
        reportPresence(false, message);
    }

    /** 摘掉系统视图并清引用；没有时静默。 */
    private void detachView() {
        if (hostView == null) {
            return;
        }
        ViewGroup parent = (ViewGroup) hostView.getParent();
        if (parent != null) {
            parent.removeView(hostView);
        }
        hostView = null;
    }

    /**
     * 把<b>本类自己申请的</b>那条号还回系统，并清空容器（幂等）。
     *
     * <p>不还桌面的号：桌面磁贴上的小部件也在同一个控制器里，一并清掉等于把用户
     * 桌面上的小部件摘了。
     */
    private void releaseBound() {
        detachView();
        if (container != null) {
            container.removeAllViews();
        }
        int doomed = ownedWidgetId;
        ownedWidgetId = -1;
        naturalWidth = 0;
        naturalHeight = 0;
        if (doomed >= 0 && controller != null) {
            controller.unbind(doomed);
        }
    }

    /** 在已挂载清单里找这个提供方对应的实例；没有时 null。 */
    private WidgetInstance findBound(WidgetProvider provider) {
        if (controller == null || provider == null) {
            return null;
        }
        List<WidgetInstance> instances = controller.boundInstances();
        for (WidgetInstance instance : instances) {
            if (instance.providerKey().equals(provider.key())) {
                return instance;
            }
        }
        return null;
    }

    /** 能力门 1023（能不能挂第三方小部件）。 */
    private boolean canHost() {
        return FeatureAccess.canOpen(FeatureFlags.FEATURE_APPWIDGET_HOST, gate);
    }

    private String text(int resId) {
        return context == null ? "" : context.getString(resId);
    }

    private String text(int resId, String argument) {
        return context == null ? "" : context.getString(resId, argument);
    }
}
