package com.lykeke.launcher.floatball;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.ViewTreeObserver;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.pip.AndroidVirtualDisplayHost;
import com.lykeke.launcher.pip.DisplayAppLauncher;
import com.lykeke.launcher.pip.IVirtualDisplayController;
import com.lykeke.launcher.pip.ReflectiveTouchInjector;
import com.lykeke.launcher.pip.VirtualDisplayController;
import com.lykeke.launcher.pip.VirtualDisplayTier;

/**
 *
 * <hr>
 * <p><b>它只做编排，不做建屏</b>：建屏 / 装目标应用 / 注触摸 / 释放四件事
 * <b>全部复用既有的 {@code pip/VirtualDisplayController}</b>（配 {@code AndroidVirtualDisplayHost}
 * 与生产注入实现 {@code ReflectiveTouchInjector}）——本轮派单的硬要求是「不许新写建屏 / 注入逻辑」。
 * 本类的全部价值在三条只有宿主知道的事：
 * <ol>
 *   <li><b>线程</b>：{@code WindowManager} 里的窗口与 {@code SurfaceView} 的生命周期都在主线程，
 *       建虚拟屏 / 注入触摸也必须落在那条线程上；</li>
 *   <li><b>顺序</b>：画面视图<b>既要有 surface 也要量出宽高</b>才建屏。缺任一条就建，
 *       会得到「绑到空 surface」或「尺寸 0 被拒」两种静默失败——用户看到的是浮窗一直空着；</li>
 *   <li><b>释放</b>：虚拟屏是系统级资源，忘了 {@link #release()} 它不会自己消失，直到进程死。
 *       本类把「关窗 / 换应用 / surface 没了 / 服务销毁」四条出口全部落到同一个 {@code release()}。</li>
 * </ol>
 *
 * <p><b>为什么每个窗口一台控制器</b>：{@code VirtualDisplayController} 在构造期就按包名
 * 判「装了谁」。多窗口各自装不同的应用，共用一台就会出现「A 窗换了应用，B 窗的画面跟着变」。
 * 每窗一台之后，换应用＝先收旧的再建新的。
 *
 * <p><b>三档降级在这里落地</b>：{@link LiveScreenTier#of} 给出档位，
 * 再叠上「有没有选应用 / 这一轮是不是已经失败过」两条运行期事实，
 * 最后用 {@link R.string} 的现成文案 + {@link VirtualDisplayController#reasonOf()} /
 * {@link AndroidVirtualDisplayHost#lastFailureReason()} 的平台原因组合成一句人话。
 * <b>绝不假装能看</b>。
 *
 * 「系统版本太低，建不了屏」+「整屏打开」，API 19 老车机上等于白占一个功能位。
 * 用户的原话是「改成悬浮窗挂第三方小部件，不就行了吗，功能都有，大家都能用」。
 * 现在建不了屏时先问一句 {@link WidgetFallback}：它接手了（窗里换成第三方小部件、
 * 活的）就到此为止；它说接不了（能力门关着 / 本机一个小部件都没有）才落回原来的文案。
 * <b>两条路都留着</b>，没有任何一档被删掉。
 */
final class LiveScreenPresenter {

    private static final String TAG = "LiveScreen";

    /**
     *
     * <p>为什么做成接口而不是直接在这里 new 一台 {@code OverlayWidgetPresenter}：
     * 建屏与本类绑在一起的是「虚拟屏」，而挂小部件绑的是「窗口视图里那块容器」——
     * 容器由装配层在切档那一刻才拿到。接口只有一句，装配层实现它即可，
     * 本类不认识 {@code AppWidgetHostController}（不跨层）。
     */
    interface WidgetFallback {

        /**
         * 建不了屏：请改挂第三方小部件。
         *
         * @param reason 建屏失败的原始原因（供日志与诊断，界面不必显示）
         * @return true 表示已接手（窗里已经是小部件档）；false 表示本机挂不了，调用方退回原本文案
         */
        boolean onLiveScreenUnavailable(String reason);
    }

    private final Context context;
    private final String packageName;
    private final OverlayWindowView view;
    private final Handler main;
    /** 能力门：本工程「能不能建屏 / 有没有平台签名」的唯一判据。 */
    private final ICapabilityGate gate;

    private VirtualDisplayController controller;
    private AndroidVirtualDisplayHost host;
    private Surface surface;
    private WidgetFallback widgetFallback;
    /** 画面视图量出来的尺寸（0 表示还没量出来）。 */
    private int viewWidth;
    private int viewHeight;
    /** 起屏失败时的人话原因（成功后清空）；null 表示还没失败过。 */
    private String failureReason;
    /** 这一轮的动作序号：换应用 / 关窗时递增，用来丢掉过期的异步回调。 */
    private int generation;
    private boolean released;
    /** 已经排上「等布局」的一次性监听（避免重复注册）。 */
    private boolean awaitingLayout;
    private ViewTreeObserver.OnGlobalLayoutListener layoutListener;

    /**
     * @param context     任意 Context；内部只留应用上下文
     * @param packageName 窗里要显示的应用包名
     * @param view        承载画面的窗口视图
     */
    LiveScreenPresenter(Context context, String packageName, OverlayWindowView view) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
        this.packageName = packageName == null ? "" : packageName.trim();
        this.view = view;
        this.main = new Handler(Looper.getMainLooper());
        this.gate = EffectiveGate.get();
    }

    // ---------------- 生命周期 ----------------

    /**
     *
     * （降级只给文案 + 整屏打开），因此老单测与老调用点零影响。
     *
     * @param fallback 出路；null 表示不挂小部件
     */
    void setWidgetFallback(WidgetFallback fallback) {
        this.widgetFallback = fallback;
    }

    /**
     * 开始（或重来一轮）：先把上一轮不该留的东西收干净，再按档位决定建屏还是显示降级文案。
     *
     * <p>调用方是服务的点击回调（本来就在主线程）；不在主线程时自动 post 过去——
     * 建屏与加窗都必须在主线程，跨线程调会直接崩。
     */
    void start() {
        if (!onMain()) {
            return;
        }
        released = false;
        generation++;
        failureReason = null;
        releaseScreen();
        // 三档先定下来。**先判档再判空态**：建不了屏时小部件档与「选没选应用」无关
        // （小部件是另一条清单），先把「这台机器能不能活画面」判完，才不会让
        // 「还没选应用」把一个本来可用的档位挡掉。
        int tier = tierNow();
        if (!LiveScreenTier.isLive(tier)) {
            if (!fallBackToWidget(tierText(tier))) {
                view.showUnavailable(tierText(tier), hasTarget());
            }
            return;
        }
        if (!hasTarget()) {
            view.showUnavailable(text(R.string.overlay_window_empty_hint), false);
            return;
        }
        view.showLoading();
        // 画面视图刚 addView 上来时还没有 surface、也还没量尺寸：等这两条都齐了再建屏
        whenReady(this.generation);
    }

    /**
     *
     * <p>它说接手了就到此为止（窗里已经是活的小部件）；说接不了才让调用方落回原来的
     * 文案 +「整屏打开」。<b>不吞掉原因</b>：不管接不接手都写一条脱敏日志，
     * 事后能分清「是这台车建不了屏」还是「是小部件也挂不上」。
     *
     * @param reason 给用户看的那句档位文案
     * @return true 表示小部件档已接手
     */
    private boolean fallBackToWidget(String reason) {
        if (widgetFallback == null) {
            return false;
        }
        AppLog.w(TAG, "live screen unavailable, trying widget: " + LiveScreenTier.nameOf(tierNow()));
        try {
            return widgetFallback.onLiveScreenUnavailable(reason);
        } catch (RuntimeException broken) {
            // 挂小部件这条新路出错不许把浮窗一起带走：退回原本文案，窗仍然可用
            AppLog.w(TAG, "widget fallback failed " + broken.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * Surface 就绪：记下它；两条前提齐了就把屏建起来。
     *
     * @param holder 画面控件的 SurfaceHolder
     */
    void onSurfaceReady(SurfaceHolder holder) {
        if (holder == null) {
            return;
        }
        Surface raw = holder.getSurface();
        if (raw == null || !raw.isValid()) {
            return;
        }
        surface = raw;
        whenReady(generation);
    }

    /** Surface 没了：屏必须跟着放，否则它会一直往一块死 surface 上合成。 */
    void onSurfaceGone() {
        surface = null;
        releaseScreen();
    }

    /**
     * 画面上的触摸：尺寸同步与坐标换算 / 注入都交给 {@code VirtualDisplayController}
     * （它内部已带 {@code pip/TouchMapping}）。
     *
     * @param action 三档动作
     * @param localX 画面内 x
     * @param localY 画面内 y
     */
    void onTouch(int action, float localX, float localY) {
        VirtualDisplayController current = controller;
        if (current == null) {
            return;
        }
        current.setViewSize(viewWidth, viewHeight);
        current.injectTouch(action, localX, localY);
    }

    /** 释放（关窗 / 服务销毁 / 换应用）。幂等。 */
    void release() {
        released = true;
        generation++;
        releaseScreen();
        clearLayoutListener();
    }

    /** 目标应用包名（诊断用）。 */
    String packageName() {
        return packageName;
    }

    /** 已经释放了吗（诊断用）。 */
    boolean isReleased() {
        return released;
    }

    // ---------------- 建屏 ----------------

    /**
     * 两条前提（surface + 量出的尺寸）齐了就建屏，缺哪条就等哪条。
     *
     * @param startedAt 发起时的轮次序号；与当前不一致说明已经过期（换了应用 / 窗口关了），直接放弃
     */
    private void whenReady(int startedAt) {
        if (!onMain() || startedAt != generation || released) {
            return;
        }
        measure();
        if (surface == null || viewWidth <= 0 || viewHeight <= 0) {
            awaitLayout();
            return;
        }
        clearLayoutListener();
        if (!embed()) {
            return;
        }
        announceLive();
    }

    /** 从窗口视图上读画面区的实际像素尺寸。 */
    private void measure() {
        if (view == null) {
            return;
        }
        // 画面区是窗里「标题栏之下、选应用之上」那块，View 自己量出来的宽高就是它
        int width = view.paneWidth();
        int height = view.paneHeight();
        if (width > 0 && height > 0) {
            viewWidth = width;
            viewHeight = height;
        }
    }

    /** 尺寸还没量出来时挂一次性布局监听（挂过就复用，不重复注册）。 */
    private void awaitLayout() {
        if (awaitingLayout || view == null) {
            return;
        }
        awaitingLayout = true;
        layoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                clearLayoutListener();
                whenReady(generation);
            }
        };
        ViewTreeObserver observer = view.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            awaitingLayout = false;
            return;
        }
        try {
            observer.addOnGlobalLayoutListener(layoutListener);
        } catch (RuntimeException e) {
            awaitingLayout = false;
            layoutListener = null;
        }
    }

    /** 摘掉布局监听（幂等）。 */
    private void clearLayoutListener() {
        ViewTreeObserver.OnGlobalLayoutListener doomed = layoutListener;
        layoutListener = null;
        awaitingLayout = false;
        if (doomed == null || view == null) {
            return;
        }
        ViewTreeObserver observer = view.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            return;
        }
        try {
            observer.removeOnGlobalLayoutListener(doomed);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "remove layout listener failed " + e.getClass().getSimpleName());
        }
    }

    /**
     * 建屏 + 起应用。
     *
     * <p>三处失败面各自不同，所以一行一句地判：拿不到显示服务 → 平台原因；
     * 门/档位不放行 → 档位文案；建屏或起应用失败 → 平台层给的具体原因。
     * 任何一步失败时 {@code VirtualDisplayController} 自己已经把屏收干净（它的契约），
     * 本类只显示文案，不留半成品。
     *
     * @return true 表示屏已建、目标应用已发出启动请求
     */
    private boolean embed() {
        VirtualDisplayController current = prepare();
        if (current == null) {
            fail(text(R.string.overlay_window_live_no_privilege));
            return false;
        }
        if (!current.canEmbed()) {
            fail(tierReasonText());
            return false;
        }
        if (!current.embed(viewWidth, viewHeight)) {
            fail(failureText(current));
            return false;
        }
        failureReason = null;
        return true;
    }

    /**
     * 懒建一台控制器（每轮一轮新的）。
     *
     * @return 控制器；平台层拿不到显示服务 / 没有目标时返回 null
     */
    private VirtualDisplayController prepare() {
        if (context == null || packageName.isEmpty()) {
            return null;
        }
        DisplayManager manager;
        try {
            manager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "display service unavailable " + e.getClass().getSimpleName());
            return null;
        }
        if (manager == null) {
            return null;
        }
        host = new AndroidVirtualDisplayHost(manager, new DisplayAppLauncher(context),
                new ReflectiveTouchInjector(), holdsPlatformKey());
        // 建屏这一刻 surface 若已就绪，先交给平台层；之后由 setSurface 续上
        host.attachSurface(surface);
        controller = VirtualDisplayController.attach(host, gate, packageName);
        return controller;
    }

    /**
     * 本轮失败：写原因并把它显示出来（不假装能看）。
     *
     * 「这台机器理论上行不行」；平台层还可能在建屏 / 起应用那一刻才失败
     * （显示服务没给出、目标应用起不来）。那种情况下窗里同样该有一件真东西在跑，
     * 所以这里先问小部件能不能接手，接不了才显示这句原因。
     *
     * @param reason 人话原因
     */
    private void fail(String reason) {
        failureReason = reason;
        releaseScreen();
        if (fallBackToWidget(reason)) {
            return;
        }
        view.showUnavailable(reason, hasTarget());
    }

    /** 屏起来了：按注入通道到底通不通，决定「能点」还是「只能看」。 */
    private void announceLive() {
        boolean touchable = host != null && host.canInjectTouch();
        view.showLive(touchable);
        if (!touchable) {
            AppLog.w(TAG, "touch unavailable: "
                    + (host == null ? "no host" : host.injectUnavailableReason()));
        }
    }

    /**
     * 建屏 / 起应用失败时的人话。
     *
     * <p><b>绝不让原因码露到界面上</b>：{@code VirtualDisplayController#reasonOf()} 返回的是
     * {@code "no_virtual_display"} 这类<b>给代码看的稳定标识</b>，直接把它的返回值丢到
     * {@code TextView} 上，用户看到的就是一行英文下划线单词（本环境实测就是这样）。
     * 所以这里把三档原因码映射回人话；只有平台层给的
     * {@link AndroidVirtualDisplayHost#lastFailureReason()} 本来就是中文、才原样采用。
     *
     * @param current 刚失败的控制器
     * @return 非空的人话原因
     */
    private String failureText(VirtualDisplayController current) {
        String code = current == null ? null : current.reasonOf();
        if (IVirtualDisplayController.REASON_NO_VIRTUAL_DISPLAY.equals(code)) {
            return text(R.string.overlay_window_live_too_old);
        }
        if (IVirtualDisplayController.REASON_CANNOT_EMBED_APP.equals(code)
                || IVirtualDisplayController.REASON_NO_TARGET.equals(code)) {
            return text(R.string.overlay_window_live_no_privilege);
        }
        if (host != null) {
            String platform = host.lastFailureReason();
            // 平台层给的是人话（中文）；但真机上失败面常常是「屏建出来了、应用起不来」，
            // 那时 lastFailureReason 为 null，落到下面那句
            if (platform != null && !platform.isEmpty()) {
                return platform;
            }
        }
        return text(R.string.overlay_window_live_failed);
    }

    /** 按档位给现成文案（三档一一对应，没有「其它」出口）。 */
    private String tierReasonText() {
        return tierText(tierNow());
    }

    /**
     * 某一档对应的人话（档位 → 文案，只有这一处映射）。
     *
     * <p>拆出来是因为 {@link #start()} 与 {@link #fail(String)} 两条路都要这句，
     * 两处各写一遍迟早出现「同一个档位两种说法」。
     *
     * @param tier 档位
     * @return 非空的人话
     */
    private String tierText(int tier) {
        if (tier == LiveScreenTier.TIER_TOO_OLD) {
            return text(R.string.overlay_window_live_too_old);
        }
        if (tier == LiveScreenTier.TIER_NO_PRIVILEGE) {
            return text(R.string.overlay_window_live_no_privilege);
        }
        return text(R.string.overlay_window_live_failed);
    }

    /** 此刻的档位（三个判据只有一处组合，避免两个调用点各拼一次）。 */
    private int tierNow() {
        return LiveScreenTier.of(VirtualDisplayTier.of(sdkInt()), gateAllows(),
                holdsPlatformKey());
    }

    // ---------------- 内部 ----------------

    /** 放屏并把控制器丢掉（幂等：没建过时是空操作）。 */
    private void releaseScreen() {
        VirtualDisplayController doomed = controller;
        controller = null;
        host = null;
        if (doomed != null) {
            doomed.release();
        }
    }

    /**
     * 本包是否带平台签名。
     *
     * <p>判据是能力门 107（{@code FEATURE_HOST_EMBED}，走平台探针查
     * {@code MANAGE_ACTIVITY_STACKS} 的<b>实际授予</b>）——只有平台签名会被授予它。
     * 不自己查权限：那等于在工程里开第二个真相源。
     */
    private boolean holdsPlatformKey() {
        try {
            return gate != null && gate.can(ICapabilityGate.FEATURE_HOST_EMBED);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    /** 能力门 105（能不能建虚拟屏）是否放行。 */
    private boolean gateAllows() {
        return gate != null
                && FeatureAccess.canOpen(FeatureFlags.FEATURE_VIRTUAL_DISPLAY_EMBED, gate);
    }

    /** 有没有选目标应用（空态由外壳显示引导语，「整屏打开」不给）。 */
    private boolean hasTarget() {
        return !packageName.isEmpty();
    }

    private int sdkInt() {
        return gate == null ? 0 : gate.sdkInt();
    }

    private String text(int resId) {
        return context == null ? "" : context.getString(resId);
    }

    /**
     * 保证在主线程上跑。
     *
     * @return true 表示当前已在主线程（调用方可以继续）；false 表示已 post 过去，本次直接返回
     */
    private boolean onMain() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return true;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                whenReady(generation);
            }
        });
        return false;
    }

    /** 本轮动作序号（诊断与单测核对用；换应用 / 释放时递增）。 */
    int generation() {
        return generation;
    }

    /** 画面视图此刻量出来的尺寸（诊断用）。 */
    int[] viewSize() {
        return new int[]{viewWidth, viewHeight};
    }

    /** 触摸动作常量转发：装配层与窗口视图只认这一份，不必 import {@code pip}。 */
    static final int ACTION_DOWN = IVirtualDisplayController.ACTION_DOWN;
    static final int ACTION_MOVE = IVirtualDisplayController.ACTION_MOVE;
    static final int ACTION_UP = IVirtualDisplayController.ACTION_UP;
}
