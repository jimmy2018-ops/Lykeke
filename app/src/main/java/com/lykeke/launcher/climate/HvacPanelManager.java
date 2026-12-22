package com.lykeke.launcher.climate;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.OverlayStack;
import com.lykeke.launcher.domain.OverlayStackRegistry;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;
import com.lykeke.launcher.ui.PageNightMode;

/**
 * 弹出式空调面板（UI 层）。
 *
 * <p>把已内嵌在 {@link ClimatePanelView} 里的完整空调面板（温度 / 风扇 / AC / 座椅通风加热）
 * 用 {@link WindowManager} 弹成<b>独立悬浮窗口</b>，不嵌入 Dock。入口来自 Dock 空调快控段
 * 的长按：{@link #toggle(Context)}。窗口出现后，用户不操作即自动消失（默认 8 秒，可配置）。
 *
 * <p>三层职责：本类只做「窗口生命周期 + 自动消失」两件事，不保存任何业务状态——
 * 空调状态仍由 {@link HvacController} / {@link ClimateModel} 扮演 Domain 层单一真相源；
 * 无车控信号时它们自动进离线 / 演示态。本类没有 Data 层，落盘都在 ClimateModel 里。
 *
 * <p>对外静态门面，进程内保证单例引擎。引擎（{@link Engine}）把 {@link WindowManager} 与
 * 时钟抽象成 {@link Engine.WindowHost} / {@link Engine.Clock} 注入，因此可被 JVM 单测
 * 用假宿主验证 show / hide / toggle / isShowing 状态机与自动消失定时，不需要真窗口。
 *
 * <p><b>日夜主题</b>：{@link #applyTheme(Context)} 取 {@link ThemeApplier} 的当前色，
 * 把面板底色与自绘控件的文字 / 刻度 / 点亮色整体切到对应档，界面不硬编码配色。
 *
 * <p><b>无触摸屏</b>：面板内的控件全都可获焦，方向键 / 旋钮即可遍历操作；
 * 本类不加 NOT_FOCUSABLE，让旋钮焦点能落进面板。
 */
public final class HvacPanelManager {

    /** 默认自动消失时长（毫秒）。 */
    public static final long DEFAULT_DISMISS_MS = 8000L;

    private static final String TAG = "HvacPanel";

    /** logcat 用的 tag：与落盘日志分开，方便 {@code adb logcat -s LykekeHvac} 单看这一路。 */
    static final String LOGCAT_TAG = "LykekeHvac";

    /** 进程内单例引擎。窗口类型分档与真窗交付都在 {@link RealWindowHost}，本处只做编排。 */
    private static volatile Engine engine = newEngine(new RealWindowHost(), 0L);

    /** 自动消失的派发器：只在生产路径用（窗口真的挂上去才排时钟），单测直接调引擎方法。 */
    private static final Handler dismissHandler = new Handler(Looper.getMainLooper());
    private static final Runnable dismissRunnable = new Runnable() {
        @Override
        public void run() {
            engine.dismissIfExpired();
        }
    };

    /** 当前悬浮面板的容器与内嵌面板，供 {@link #applyTheme(Context)} 上色。 */
    private static ViewGroup boundContainer;
    private static ClimatePanelView boundPanel;

    private HvacPanelManager() {
    }

    // ---------------- 对外静态面门 ----------------

    /** 弹出面板窗口；已显示则置顶并重置自动消失定时。 */
    public static void show(Context context) {
        engine.show(context);
        if (engine.isShowing()) {
            scheduleDismiss();
        }
    }

    /** 关闭面板窗口；未显示为空操作。 */
    public static void hide() {
        engine.hide();
        cancelDismiss();
    }

    /** 显示则隐藏，隐藏则显示。 */
    public static void toggle(Context context) {
        if (engine.isShowing()) {
            hide();
        } else {
            show(context);
        }
    }

    /** 当前是否显示。 */
    public static boolean isShowing() {
        return engine.isShowing();
    }

    /** 用户操作时重置自动消失定时：从此刻起重新计 8 秒。 */
    public static void resetDismissTimer() {
        engine.resetDismissTimer();
        scheduleDismiss();
    }

    // ---------------- 自动消失 ---------------

    /** 从引擎的当前时钟对齐出发，重排一次消失时钟。 */
    private static void scheduleDismiss() {
        cancelDismiss();
        dismissHandler.postDelayed(dismissRunnable, engine.dismissMs());
    }

    private static void cancelDismiss() {
        dismissHandler.removeCallbacks(dismissRunnable);
    }

    // ---------------- 诊断 ----------------

    /**
     *
     * <p><b>为什么</b>：用户报「点了没反应，连日志都没有」——{@link AppLog} 是<b>落盘</b>日志器
     * （{@code /sdcard/…/Lykeke/log.txt}），它<b>不写 logcat</b>，所以
     * {@code adb logcat | grep HvacPanel} 一条都搜不到。实测该分支其实走到了：
     * 设备日志里确实有 {@code W/HvacPanel: 无悬浮窗权限，空调面板不弹出}。
     * 这条诊断让「有没有走到判定」在 logcat 里也能一眼看出，不用再猜。
     */
    static void diag(String message) {
        AppLog.w(TAG, message);
        Log.w(LOGCAT_TAG, message);
    }

    // ---------------- 日夜主题 ---------------

    /**
     * 日夜主题应用：取当前主题色刷面板底色与自绘控件配色。
     *
     * {@code @color/card}（深色 {@code #FF161B26}），而 {@code ThemeApplier} 在日间档下
     * 返回的是「浅底深字」那一套（{@code textPrimary = #FF1A1A1A}）。深字压深底，
     * 标题与两个按钮的文字实测几乎看不见。
     *
     * <p>修法：<b>面板底色与文字色必须是同一档</b>。既然底色恒为深色 card，
     * 文字就一律用夜间档的浅色字（{@link ThemeColors#nightColors()}），不再跟随全局日夜——
     * 否则日间档会得到「深底深字」，夜间档反而正常，属于只在白天复现的坏手感。
     * 自绘控件（旋钮刻度 / 风量 / 座椅）的强调色仍取当前主题，因为它是亮色，
     * 在深底上读得清，不需要跟着换档。
     *
     * 改前是 {@code boundContainer.setBackgroundColor(colors.surface())}——
     * **纯色实底，一个字节的玻璃都没有**：没有模糊底、没有折射、没有发丝边、没有顶高光。
     * 而同一份 {@link ClimatePanelView} 在 {@code ui/PageOverlay} 里走的是
     * {@code applyOpaqueGlassPanel}——<b>同一个面板，两个宿主两种底</b>。
     *
     * <p>现在两个宿主统一：底走 {@link PagePanelStyle#applyOpaqueGlassPanel}
     * （不透明规范底 + 玻璃三层），字色跟着当档走。
     * 于是日间档是「白规范底 + 深字」，夜间档是「黑规范底 + 浅字」——
     * 底与字同档（§12B.1 浮层那一档的口径），不再是「日间档拿到夜间字压深底」。
     */
    private static void applyTheme(Context context) {
        boolean night = PageNightMode.isNight();
        ThemeColors colors = night ? ThemeColors.nightColors() : ThemeColors.dayColors();
        ThemeApplier applier = ThemeApplier.getInstance();
        ThemeColors live = applier != null ? applier.currentColors() : null;
        if (live != null) {
            // 只借强调色：它在深浅两档都是亮色，压在当档底上仍达标
            colors = new ThemeColors(live.accent(), colors.background(),
                    colors.surface(), live.accent(),
                    colors.textPrimary(), colors.textSecondary());
        }
        if (boundContainer != null) {
            boundContainer.setBackground(null);
            boundContainer.setTag(R.id.tag_owns_background, null);
        }
        if (boundPanel != null) {
            boundPanel.setTheme(colors);
            boundPanel.applyPanelSurface(night);
        }
    }

    // ---------------- 引擎工厂（单测注入用） ----------------

    /** 构造一个携带假宿主 / 假时钟的引擎，供单测隔离真窗口；生产走进程内默认。 */
    static Engine newEngine(Engine.WindowHost host, long dismissMs) {
        return new Engine(host, new Engine.Clock() {
            @Override
            public long now() {
                return System.currentTimeMillis();
            }
        }, dismissMs == 0L ? DEFAULT_DISMISS_MS : dismissMs);
    }

    /**
     * 窗口生命周期引擎（UI 编排核心，纯逻辑、零 Android 资源依赖、可单测）。
     *
     * <p>只维护「是否显示」与「消失定时」两份状态，真正碰 {@link WindowManager}、
     * 建面板视图的事交给 {@link WindowHost}。host 为 null 或窗口加不上去时静默失败，
     * 不让弹出面板把桌面带崩。
     */
    static final class Engine {

        /** 窗口 / 面板 / 权限的平台出口；生产为 {@link RealWindowHost}，单测为假宿主。 */
        interface WindowHost {
            /** API 23+ 是否已授予 {@code SYSTEM_ALERT_WINDOW}；低版本安装时已授权返回 true。 */
            boolean canDrawOverlays(Context context);

            /**
             * 没有悬浮窗权限、面板开不出来时，把原因和去向告诉用户。
             *
             * 用户点了温度格什么都看不到。做成宿主方法是为了能在单测里断言
             * 「无权限分支确实通知了用户」——{@link AlertDialog} / {@link android.widget.Toast}
             * 在 JVM 桩里造不出来，只有接口这层能验。
             */
            void onPermissionDenied(Context context);

            /** 构建面板视图（生产为内嵌 {@link ClimatePanelView} 的容器），可为 null。 */
            Object buildPanel(Context context);

            /** 把面板加进 WindowManager。 */
            void addWindow(Context context, Object panel);

            /** 从 WindowManager 撤下面板。 */
            void removeWindow(Object panel);

            /** 面板已在屏时置顶。 */
            void bringToFront(Context context, Object panel);
        }

        /** 时钟抽象，注入后单测可精确推进自动消失判定。 */
        interface Clock {
            long now();
        }

        private final WindowHost host;
        private final Clock clock;
        private final long dismissMs;

        private Object panel;
        private boolean showing;
        private long dismissScheduledAt;

        Engine(WindowHost host, Clock clock, long dismissMs) {
            this.host = host;
            this.clock = clock;
            this.dismissMs = dismissMs;
        }

        long dismissMs() {
            return dismissMs;
        }

        void show(Context context) {
            if (showing) {
                if (host != null) {
                    try {
                        host.bringToFront(context, panel);
                    } catch (Exception e) {
                        // 窗口被系统撤下时置顶失败不影响状态机，只记日志不崩桌面
                        AppLog.e(TAG, "置顶空调面板失败", e);
                    }
                }
                resetDismissTimer();
                return;
            }
            if (host == null || !host.canDrawOverlays(context)) {
                // 日志落在应用自己的文件里（logcat 看不到），用户看到的是「点了什么都没发生」。
                // 现在除了记日志，还必须让用户看到原因和去向。
                diag("无悬浮窗权限，空调面板不弹出；已提示用户去开启");
                if (host != null) {
                    try {
                        host.onPermissionDenied(context);
                    } catch (Exception e) {
                        // 提示本身失败不能把点温度格这一下变成崩溃
                        AppLog.e(TAG, "提示悬浮窗权限失败", e);
                    }
                }
                return;
            }
            Object built = host.buildPanel(context);
            if (built == null) {
                return;
            }
            try {
                host.addWindow(context, built);
            } catch (Exception e) {
                AppLog.e(TAG, "加空调面板窗口失败", e);
                return;
            }
            panel = built;
            showing = true;
            resetDismissTimer();
        }

        void hide() {
            if (!showing) {
                return;
            }
            if (host != null) {
                try {
                    host.removeWindow(panel);
                } catch (Exception e) {
                    AppLog.e(TAG, "撤空调面板窗口失败", e);
                }
            }
            showing = false;
            panel = null;
            // 释放静态持有的 detached 视图树与其中 Activity Context，防内存泄漏
            boundContainer = null;
            boundPanel = null;
        }

        boolean isShowing() {
            return showing;
        }

        void toggle(Context context) {
            if (showing) {
                hide();
            } else {
                show(context);
            }
        }

        void resetDismissTimer() {
            dismissScheduledAt = clock.now();
        }

        /**
         * 到点检查：确实有面板、且已超过消失时长才关闭。
         *
         * <p>由生产路径的 {@link Handler} 定时回调，也可被单测直接调用推进时钟：
         * 未到点不关，到点关掉。
         */
        void dismissIfExpired() {
            if (showing && clock.now() - dismissScheduledAt >= dismissMs) {
                hide();
            }
        }
    }

    // ---------------- 生产窗口宿主 ----------------

    /** 真 {@link WindowManager} 的实现：API 26+ 用 TYPE_APPLICATION_OVERLAY，更低用 TYPE_SYSTEM_ALERT。 */
    private static final class RealWindowHost implements Engine.WindowHost {

        @Override
        public boolean canDrawOverlays(Context context) {
            // 统一走 OverlayPermission：低版本（19~22）返回 true，API 23+ 才碰
            // Settings.canDrawOverlays。不就地写版本判断，是为了让 API 23 的方法引用
            // 关在独立类里 —— 否则 API 19 的 Dalvik 加载本类时会留下
            // 「Could not find method android.provider.Settings.canDrawOverlays」解析警告。
            return OverlayPermission.canDrawOverlays(context);
        }

        /**
         * 无权限：让用户看见「为什么」与「去哪开」。
         *
         * <p>实现在 {@link HvacOverlayHint}：宿主是 Activity 就弹带「去开启」的对话框，
         * 是 Service 就退成 Toast——两者都不静默。
         */
        @Override
        public void onPermissionDenied(Context context) {
            HvacOverlayHint.show(context);
        }

        @Override
        public Object buildPanel(Context context) {
            if (context == null) {
                return null;
            }
            FrameLayout container = new FrameLayout(context);
            ClimatePanelView panel = new ClimatePanelView(context,
                    HvacController.getInstance(context));
            // 面板内任意用户操作都会重置自动消失定时，用户不摸 8 秒才收
            panel.setOnUserInteraction(HvacPanelManager::resetDismissTimer);
            // 它是 WindowManager 独立窗口，Activity 的 BACK 键到不了这里，没有这个回调
            // 用户就只能等 8 秒自动消失。
            panel.setOnCloseRequested(HvacPanelManager::hide);
            container.addView(panel, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            boundContainer = container;
            boundPanel = panel;
            applyTheme(context);
            return container;
        }

        @Override
        public void addWindow(Context context, Object panel) {
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) {
                return;
            }
            wm.addView((View) panel, viewLayout(panel));
            // domain/OverlayStackRegistry。面板实现 Closable：同 z 的空调条还挂着时，
            // 由栈按「空调只留一层」把它按正常路径收掉；球永远压在面板之上。
            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_PANEL,
                    new PanelHook((View) panel));
        }

        @Override
        public void removeWindow(Object panel) {
            OverlayStackRegistry.detach(OverlayStack.Slot.HVAC_PANEL);
            WindowManager wm = windowManager(panel);
            if (wm != null) {
                wm.removeView((View) panel);
            }
        }

        @Override
        public void bringToFront(Context context, Object panel) {
            WindowManager wm = windowManager(panel);
            wm.updateViewLayout((View) panel, viewLayout(panel));
        }

        private static WindowManager windowManager(Object panel) {
            View view = (View) panel;
            return (WindowManager) view.getContext()
                    .getSystemService(Context.WINDOW_SERVICE);
        }

        /**
         * 面板在叠放栈里的两个动作：重挂到最前 / 被互斥顶掉时按正常路径收起。
         *
         * <p>重挂是「先摘再加、视图复用」，这是同类型窗口唯一的改次序手段
         * （{@code updateViewLayout} 只改位置尺寸，动不了叠放）。收起走
         * {@link HvacPanelManager#hide()}，自动消失定时与静态持有的视图树一起跟着清，
         * 不是硬摘窗口。
         */
        private static final class PanelHook implements OverlayStackRegistry.Closable {

            private final View panel;

            PanelHook(View panel) {
                this.panel = panel;
            }

            @Override
            public void restack() {
                WindowManager wm = windowManager(panel);
                if (wm == null) {
                    return;
                }
                try {
                    wm.removeView(panel);
                    wm.addView(panel, viewLayout(panel));
                } catch (RuntimeException e) {
                    AppLog.w(TAG, "空调面板层序重排失败", e);
                }
            }

            @Override
            public void close() {
                HvacPanelManager.hide();
            }
        }

        /**
         *
         * <p><b>① 宽度从「铺满整屏」改成「按面板自己量」</b>：原来
         * {@code WRAP_CONTENT} 配 {@code FLAG_LAYOUT_IN_SCREEN}，在 API 19 的
         * {@code TYPE_SYSTEM_ALERT} 窗口里实际被拉成整屏宽（实测 1034px），
         * 面板底色铺满半屏、标题左对齐到屏幕边缘，看着不像一块浮层面板。
         *
         * <p><b>② 去掉 {@code FLAG_LAYOUT_IN_SCREEN}</b>：它让窗口占用整块屏幕
         * （含状态栏区域），于是面板顶部的标题栏被状态栏盖住——实测标题文字完全看不见，
         * 只剩两个按钮。去掉之后窗口按 gravity 居中、自动避开状态栏，
         * 标题栏才真的「永远在屏内」。
         *
         * <p>高度仍 {@code WRAP_CONTENT}：内容区自己夹在屏高 80%。
         * gravity 用 CENTER：面板居中，四周留出壁纸，一眼能看出是浮层。
         */
        private static WindowManager.LayoutParams viewLayout(Object panel) {
            View view = (View) panel;
            // 窗口类型的唯一出处：domain/OverlayWindowType（工程里只剩这一份分档逻辑）
            int type = OverlayWindowType.of(Build.VERSION.SDK_INT);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    SizePolicy.widthOf(view),
                    SizePolicy.heightOf(view),
                    type,
                    // 0 = 不占整屏：窗口自动避开状态栏 / 导航栏，标题栏不会被盖住
                    0,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.CENTER;
            return params;
        }
    }

    /**
     *
     * 「屏宽 9/10 与 560dp 取小」，在实测机（模拟器 1280×768@320dpi，逻辑 640×384dp）上
     * 宽度取到 560dp＝<b>屏宽 87.5%</b>，高度 80%——基本铺满一屏。
     * 改后宽度比例 <b>0.64</b>、高度比例 <b>0.66</b>。
     *
     * <p><b>{@value #MAX_WIDTH_DP}dp 上限为什么保留</b>：这不是「按比例算不出来的保护」，
     * 而是保证<b>任何屏上都不会比改动前更宽</b>的硬约束。逻辑宽度大的档（1024×600@160dpi
     * ＝1024dp 宽）按 0.64 会算出 655dp，比改动前的 560dp 上限还宽——用户看到的会是
     * 「面板变大了」。加上限之后那档维持 560dp 不变（本来就只占 54.7%，已在目标以内）。
     *
     * <p><b>各档实测值</b>（改前 → 改后，占屏比）：
     * <ul>
     *   <li>1280×768@320（逻辑 640×384）：宽 560→410dp（<b>87.5%→64.0%</b>），
     *       高 307→253dp（<b>80%→66.0%</b>）；</li>
     *   <li>1080×600@240（逻辑 720×400）：宽 560→461dp（<b>77.8%→64.0%</b>），
     *       高 320→264dp（<b>80%→66.0%</b>）；</li>
     *   <li>1280×720@240（逻辑 853×480）：宽 560→546dp（<b>65.6%→64.0%</b>），
     *       高 384→317dp（<b>80%→66.0%</b>）；</li>
     *   <li>1024×600@160（逻辑 1024×600）：宽 560→560dp（54.7%，不变——本来就小），
     *       高 480→396dp（<b>80%→66.0%</b>）。</li>
     * </ul>
     *
     * <p><b>高度为什么要给确定值</b>：窗口高 {@code WRAP_CONTENT} 时，
     * {@code WindowManager} 量给视图的是 <b>UNSPECIFIED</b>，ScrollView 会按内容想要的
     * 高度量而冲出屏幕——实测窗口被压到 99px、控件全部消失。
     * 给一个确定的上限高度才能让「内容超了就滚」真正成立。收小之后内容区必然超，
     * 由 {@code MaxHeightScrollView} 按同一比例夹高并滚动，控件一个都不裁。
     *
     * <p><b>比例只有一个来源</b>：本类是 {@code MAX_HEIGHT_RATIO} 的唯一真相，
     * {@link ClimatePanelView} 的内容区上限与 {@link #heightOf(View)} 都调
     * 本轮改比例时就得同时改两个数字，漏一处就是「外框小了、内容区还按老比例」）。
     */
    static final class SizePolicy {

        /** 面板宽度上限（dp）：保证任何屏上的面板都不比改动前更宽。 */
        static final int MAX_WIDTH_DP = 560;

        /** 占屏宽的最大比例。 */
        static final float MAX_WIDTH_RATIO = 0.64f;

        /** 占屏高的最大比例。 */
        static final float MAX_HEIGHT_RATIO = 0.66f;

        private SizePolicy() {
        }

        /**
         * 面板宽度（纯函数，供单测直接验）。
         *
         * @param screenWidthPx 屏宽像素
         * @param density       屏幕密度
         * @return 宽度的像素值；入参非正时返回 {@code WRAP_CONTENT}
         */
        static int widthPx(int screenWidthPx, float density) {
            if (screenWidthPx <= 0 || density <= 0f) {
                return WindowManager.LayoutParams.WRAP_CONTENT;
            }
            int cap = Math.round(MAX_WIDTH_DP * density);
            int ratio = Math.round(screenWidthPx * MAX_WIDTH_RATIO);
            return Math.min(ratio, cap);
        }

        /**
         * 面板高度（纯函数）。
         *
         * @param screenHeightPx 屏高像素
         * @return 高度的像素值；非正时返回 {@code WRAP_CONTENT}
         */
        static int heightPx(int screenHeightPx) {
            if (screenHeightPx <= 0) {
                return WindowManager.LayoutParams.WRAP_CONTENT;
            }
            return Math.round(screenHeightPx * MAX_HEIGHT_RATIO);
        }

        /**
         * 内容区（ScrollView）的高度上限：与窗口同一条比例。
         *
         * @param screenHeightPx 屏高像素
         * @return 上限像素；非正时返回 0（表示不限制，由 {@code MaxHeightScrollView} 自己跳过）
         */
        static int contentMaxHeightPx(int screenHeightPx) {
            return screenHeightPx <= 0 ? 0 : Math.round(screenHeightPx * MAX_HEIGHT_RATIO);
        }

        /**
         * @param view 面板根视图（取 resources 的 density 与屏宽）
         * @return 宽度像素；取不到尺寸时返回 WRAP_CONTENT
         */
        static int widthOf(View view) {
            android.util.DisplayMetrics metrics = metricsOf(view);
            if (metrics == null) {
                return WindowManager.LayoutParams.WRAP_CONTENT;
            }
            return widthPx(metrics.widthPixels, metrics.density);
        }

        /**
         * @param view 面板根视图
         * @return 高度像素（屏高 × {@value #MAX_HEIGHT_RATIO}）；取不到尺寸时返回 WRAP_CONTENT
         */
        static int heightOf(View view) {
            android.util.DisplayMetrics metrics = metricsOf(view);
            if (metrics == null || metrics.heightPixels <= 0) {
                return WindowManager.LayoutParams.WRAP_CONTENT;
            }
            return heightPx(metrics.heightPixels);
        }

        private static android.util.DisplayMetrics metricsOf(View view) {
            if (view == null || view.getResources() == null) {
                return null;
            }
            android.util.DisplayMetrics metrics = view.getResources().getDisplayMetrics();
            if (metrics == null || metrics.widthPixels <= 0) {
                return null;
            }
            return metrics;
        }
    }
}