package com.lykeke.launcher.climate;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.OverlayStack;
import com.lykeke.launcher.domain.OverlayStackRegistry;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p>把 {@link HvacBarView} 用 {@link WindowManager} 浮在 Dock 正上方：窗口宽度取条子自己量出来的
 * 内容宽，高度一格，gravity 落底居中，y 偏移 = Dock 高 + Dock 下边距 + 一条缝。
 * <b>不是整屏面板</b>——面板仍由 {@link HvacPanelManager} 提供，作为「详细设置」入口。
 *
 * <p><b>三层职责</b>：本类只做「窗口生命周期 + 自动消失 + 出口切换」，不保存任何业务状态；
 * 温度 / 风量 / AC / 吹风仍由 {@link HvacController} / {@link ClimateModel} 扮演单一真相源。
 *
 * <p><b>与整屏面板共用同一套平台门</b>：悬浮窗权限走
 * {@link OverlayPermission#canDrawOverlays(Context)}，窗口类型走 {@link OverlayWindowType}，
 * 缺权限时用 {@link HvacOverlayHint} 告诉用户去哪开——不静默失灵。
 *
 * <p><b>自动消失</b>：与面板同一档（{@link #DEFAULT_DISMISS_MS}）。条子浮在桌面上会挡住卡片，
 * 用户不摸就收，重新点 Dock 空调格即可再叫出来。
 *
 * <p><b>可单测</b>：{@link WindowManager} 与时钟分别抽象成 {@link Engine.WindowHost} /
 * {@link Engine.Clock}，JVM 单测用假宿主验证 show / hide / toggle / 自动消失，
 * 不需要真窗口。
 */
public final class HvacBarManager {

    /** 默认自动消失时长（毫秒），与整屏面板同一档。 */
    public static final long DEFAULT_DISMISS_MS = 8000L;

    private static final String TAG = "HvacBar";

    /** logcat 用的 tag，与 {@link HvacPanelManager} 同一路。 */
    static final String LOGCAT_TAG = HvacPanelManager.LOGCAT_TAG;

    /** 进程内单例引擎。 */
    private static volatile Engine engine = newEngine(new RealWindowHost(), 0L);

    private static final Handler dismissHandler = new Handler(Looper.getMainLooper());
    private static final Runnable dismissRunnable = new Runnable() {
        @Override
        public void run() {
            engine.dismissIfExpired();
        }
    };

    private HvacBarManager() {
    }

    // ---------------- 对外静态门面 ----------------

    /** 弹出横向快控条；已显示则置顶并重置自动消失定时。 */
    public static void show(Context context) {
        engine.show(context);
        if (engine.isShowing()) {
            scheduleDismiss();
        }
    }

    /** 关闭快控条；未显示为空操作。 */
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

    /**
     * 打开整屏「详细设置」：先收条子，再弹面板。
     *
     * <p>两个窗口同时存在会互相压住，也会让「当前在操作哪一层」变得含糊，
     * 因此这里固定先收后开，一个时刻只有一层空调 UI。
     */
    public static void openDetail(Context context) {
        hide();
        HvacPanelManager.show(context);
    }

    // ---------------- 自动消失 ----------------

    private static void scheduleDismiss() {
        cancelDismiss();
        dismissHandler.postDelayed(dismissRunnable, engine.dismissMs());
    }

    private static void cancelDismiss() {
        dismissHandler.removeCallbacks(dismissRunnable);
    }

    // ---------------- 诊断 ----------------

    static void diag(String message) {
        AppLog.w(TAG, message);
        Log.w(LOGCAT_TAG, message);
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
     * 窗口生命周期引擎（纯逻辑、零 Android 资源依赖、可单测）。
     *
     * <p>只维护「是否显示」与「消失定时」两份状态，真正碰 {@link WindowManager}、
     * 建条子的事交给 {@link WindowHost}。host 为 null 或窗口加不上去时静默失败，
     * 不让一条快控条把桌面带崩。
     */
    static final class Engine {

        /** 窗口 / 权限 / 视图的平台出口；生产为 {@link RealWindowHost}，单测为假宿主。 */
        interface WindowHost {
            /** API 23+ 是否已授予 {@code SYSTEM_ALERT_WINDOW}；低版本安装时已授权返回 true。 */
            boolean canDrawOverlays(Context context);

            /** 没有悬浮窗权限时把原因和去向告诉用户。 */
            void onPermissionDenied(Context context);

            /** 构建条子视图，可为 null。 */
            Object buildPanel(Context context);

            /** 把条子加进 WindowManager。 */
            void addWindow(Context context, Object panel);

            /** 从 WindowManager 撤下条子。 */
            void removeWindow(Object panel);

            /** 条子已在屏时置顶。 */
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
                        AppLog.e(TAG, "置顶空调快控条失败", e);
                    }
                }
                resetDismissTimer();
                return;
            }
            if (host == null || !host.canDrawOverlays(context)) {
                diag("无悬浮窗权限，空调快控条不弹出；已提示用户去开启");
                if (host != null) {
                    try {
                        host.onPermissionDenied(context);
                    } catch (Exception e) {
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
                AppLog.e(TAG, "加空调快控条窗口失败", e);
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
                    AppLog.e(TAG, "撤空调快控条窗口失败", e);
                }
            }
            showing = false;
            panel = null;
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

        /** 到点检查：确实在显示、且已超过消失时长才关闭。 */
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
            // Settings.canDrawOverlays（详见 domain/OverlayPermission 的 API 19 说明）
            return OverlayPermission.canDrawOverlays(context);
        }

        @Override
        public void onPermissionDenied(Context context) {
            HvacOverlayHint.show(context);
        }

        @Override
        public Object buildPanel(Context context) {
            if (context == null) {
                return null;
            }
            HvacBarView bar = new HvacBarView(context, HvacController.getInstance(context));
            // 与桌面卡片 / Dock 同一套视觉路线，不留「卡片是新的、空调条是旧的」。
            bar.setSoftGlassLook(PageNightMode.mode());
            // 条内任意操作都重置自动消失定时，用户不摸 8 秒才收
            bar.setOnUserInteraction(HvacBarManager::resetDismissTimer);
            // 长按整条 → 整屏「详细设置」
            bar.setOnDetailRequested(() -> openDetail(context));
            bar.refresh();
            return bar;
        }

        @Override
        public void addWindow(Context context, Object panel) {
            WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) {
                return;
            }
            wm.addView((View) panel, viewLayout(panel));
            // domain/OverlayStackRegistry。窗口<b>先挂上</b>再登记——登记里那句
            // 「新加的本来就在最上」正是从这次 addView 来的。
            OverlayStackRegistry.attach(OverlayStack.Slot.HVAC_BAR,
                    new RestackHook((View) panel));
        }

        @Override
        public void removeWindow(Object panel) {
            OverlayStackRegistry.detach(OverlayStack.Slot.HVAC_BAR);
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
         * 重挂：先摘再加（视图复用，不重建），这是同类型窗口唯一的改次序手段。
         *
         * <p>只在 {@link OverlayStack} 判到「有别的高窗压着它」时才会被调到——
         * 例如球已经挂上、这时才打开空调条。异常一律吞掉：窗口可能已被系统摘走
         * （权限被收 / 副屏拔掉），层序只是可视效果，不该连累桌面。
         */
        private static final class RestackHook implements OverlayStackRegistry.Window {

            private final View panel;

            RestackHook(View panel) {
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
                    AppLog.w(TAG, "空调快控条层序重排失败", e);
                }
            }
        }

        /**
         * 条子窗口参数。
         *
         * <p><b>宽度 / 高度给确定像素值</b>：API 19 的 {@code TYPE_SYSTEM_ALERT} 窗口用
         * 而条子必须「宽度贴合内容居中」。所以先按内容量一次，再把量出来的尺寸写成确定值。
         *
         * <p><b>不写 {@code FLAG_LAYOUT_IN_SCREEN}</b>：写它会让窗口占满整块屏（含状态栏），
         *
         * <p><b>y 偏移把条子托到 Dock 正上方</b>：Dock 高 + Dock 下边距 + 一条缝，
         * 三档屏各自从 dimens 取，不在这里写死。
         */
        private static WindowManager.LayoutParams viewLayout(Object panel) {
            View view = (View) panel;
            int type = OverlayWindowType.ofCurrent();
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    SizePolicy.widthOf(view),
                    SizePolicy.heightOf(view),
                    type,
                    0,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            params.y = SizePolicy.dockOffsetPx(view.getResources());
            return params;
        }
    }

    /**
     * 条子尺寸口径（纯函数，供单测直接验）。
     *
     * <p>条子是「贴合内容」的：宽度 = 六格 + 五条缝 + 两侧内边距，高度 = 一格 + 上下内边距，
     * 全部来自 dimens，三档屏各有一份。
     */
    static final class SizePolicy {

        private SizePolicy() {
        }

        /**
         * 条子底边的抬升量：Dock 高 + Dock 下边距 + 条与 Dock 的缝。
         *
         * @param res 资源，取不到时按 0 处理（窗口贴底，不至于消失）
         */
        static int dockOffsetPx(Resources res) {
            if (res == null) {
                return 0;
            }
            return res.getDimensionPixelSize(R.dimen.nav_bar_height)
                    + res.getDimensionPixelSize(R.dimen.nav_bar_margin)
                    + res.getDimensionPixelSize(R.dimen.hvac_bar_dock_gap);
        }

        /**
         * 按内容量一次宽度。
         *
         * @return 量出来的像素宽；量不到时退回 {@code WRAP_CONTENT}
         */
        static int widthOf(View view) {
            return measureOf(view, true);
        }

        /**
         * 按内容量一次高度。
         *
         * @return 量出来的像素高；量不到时退回 {@code WRAP_CONTENT}
         */
        static int heightOf(View view) {
            return measureOf(view, false);
        }

        private static int measureOf(View view, boolean horizontal) {
            int fallback = WindowManager.LayoutParams.WRAP_CONTENT;
            if (view == null) {
                return fallback;
            }
            try {
                view.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            } catch (Exception e) {
                return fallback;
            }
            int size = horizontal ? view.getMeasuredWidth() : view.getMeasuredHeight();
            return size > 0 ? size : fallback;
        }
    }
}