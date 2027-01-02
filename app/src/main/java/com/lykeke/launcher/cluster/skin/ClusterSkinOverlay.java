package com.lykeke.launcher.cluster.skin;

import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.ContextThemeWrapper;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cluster.ClusterDisplayFinder;
import com.lykeke.launcher.cluster.ClusterDisplayHealHost;
import com.lykeke.launcher.cluster.ClusterDisplayHealer;
import com.lykeke.launcher.domain.OverlayWindowType;
import com.lykeke.launcher.log.AppLog;

/**
 * 三带新能源仪表皮肤覆盖窗：把 {@link ClusterSkinView} 挂到仪表盘副屏上。
 *
 * <p>透明、不吃触摸、不抢焦点的全屏覆盖层；关掉皮肤只撤这扇窗，原生仪表立刻露出。
 * 本窗只负责挂窗、撤窗与数据跟随生命周期，不做任何歌词层抑制或开关改写：
 * 音乐投屏时由 {@link ClusterSkinState} 的 {@code musicCasting} 隐藏右侧胎压区即可，
 * 底部歌词条窗口不受本窗影响、保持原样。
 *
 * <p><b>公开契约</b>：{@link #show(Context)} / {@link #hide()} / {@link #isShowing()} /
 * {@link #applyEnabled(Context)} / {@link #refreshTheme()} 五个签名保持不变。
 * 副屏尺寸低于 1024×600 时 {@link ClusterSkinView#isDisplaySupported} 为 false，直接不挂窗。
 * 对外方法都在主线程执行；非主线程调用自动投递回主线程。
 */
public final class ClusterSkinOverlay {

    private static final String TAG = "ClusterSkin";

    /** 数据跟随；非 null 表示皮肤正在跟随信号。 */
    private static ClusterSkinDataBinder binder;

    /** 皮肤窗；非 null 表示已经挂上副屏。 */
    private static ClusterSkinView view;

    /** 视图所在的副屏 WindowManager，撤窗要用同一份。 */
    private static WindowManager windowManager;

    /** 最近一帧待画状态：视图还没建好时先存着，建好即补画。 */
    private static ClusterSkinState pendingState;

    /** 宿主希望显示皮肤（用于丢弃「hide 之后才轮到执行」的过期 show）。 */
    private static boolean wantVisible;

    /** 副屏尺寸不达标时不挂窗：记下来，避免每次 applyEnabled 都重复记日志。 */
    private static boolean unsupportedDisplayLogged;

    private static Handler mainHandler;

    private ClusterSkinOverlay() {
    }

    // ---------------- 对外契约 ----------------

    /** 在仪表盘副屏上显示皮肤（显式入口，不看开关；幂等）。 */
    public static void show(Context context) {
        final Context app = applicationContext(context);
        if (app == null) {
            return;
        }
        wantVisible = true;
        runOnMain(new Runnable() {
            @Override
            public void run() {
                showNow(app);
            }
        });
    }

    /** 撤掉副屏皮肤（幂等）；撤窗即停数据跟随并清理待发任务。 */
    public static void hide() {
        wantVisible = false;
        runOnMain(new Runnable() {
            @Override
            public void run() {
                hideNow();
            }
        });
    }

    /** 皮肤此刻是否在副屏上。 */
    public static boolean isShowing() {
        return view != null;
    }

    /** 按落盘开关显示或撤掉；本方法不写 {@link ClusterSkinSettings}。 */
    public static void applyEnabled(Context context) {
        Context app = applicationContext(context);
        if (app == null) {
            return;
        }
        if (ClusterSkinSettings.isEnabled(app)) {
            show(app);
        } else {
            hide();
        }
    }

    /** 重读日夜档并换一帧；不重建数据跟随，不重复渲染同一帧。 */
    public static void refreshTheme() {
        runOnMain(new Runnable() {
            @Override
            public void run() {
                if (view == null) {
                    return;
                }
                ClusterSkinDataBinder current = binder;
                if (current != null) {
                    current.refreshDayNight();
                }
            }
        });
    }

    /**
     * 皮肤外部的可视状态变了（投屏起止、歌词窗出现 / 消失）：立即按当前信号重画一帧。
     *
     * <p><b>为什么要有这个入口</b>：{@code naviCasting} / {@code musicCasting} 这两项
     * 让位判据读的是「导航是否在投屏」「歌词窗是否在屏上」——它们的变化不产生任何数据事件，
     * 而数据跟随只在数据 emit 时才重画。缺这一环，投屏开始时中央车要等到下一次
     * 车速 / 胎压变化才隐退，车主看到的是「投屏了但没让位」。
     *
     * <p><b>只读不写</b>：本方法只读取外部状态并让皮肤重画，不反向回调歌词层的任何写方法，
     * 因此两侧不会互相触发。
     *
     * <p><b>未显示时彻底空操作</b>：{@code view == null} 一进来就返回，
     * 不碰 {@link Handler}、不取 Context、不取主线程 Looper——纯逻辑单测环境调它也不会出问题。
     */
    public static void refreshSignals() {
        if (view == null) {
            return;
        }
        runOnMain(new Runnable() {
            @Override
            public void run() {
                if (view == null) {
                    return;
                }
                ClusterSkinDataBinder current = binder;
                if (current != null) {
                    current.refreshNow();
                }
            }
        });
    }

    // ---------------- 显示 / 撤销 ----------------

    private static void showNow(Context app) {
        if (!wantVisible) {
            return;
        }
        if (view != null) {
            render();
            return;
        }
        Display display = ClusterDisplayFinder.findClusterDisplay(app);
        if (display == null) {
            AppLog.w(TAG, "本机无仪表盘副屏，跳过皮肤");
            startHealing(app);
            return;
        }
        ClusterDisplayHealHost.stop();
        if (!displaySupported(display)) {
            if (!unsupportedDisplayLogged) {
                unsupportedDisplayLogged = true;
                AppLog.w(TAG, "副屏分辨率不满足皮肤最低要求，不启用");
            }
            return;
        }
        Context displayContext = displayContextOf(app, display);
        if (displayContext == null) {
            return;
        }
        WindowManager manager = windowManagerOf(displayContext);
        if (manager == null) {
            AppLog.w(TAG, "副屏取不到 WindowManager，跳过皮肤");
            return;
        }
        ClusterSkinView built = new ClusterSkinView(displayContext);
        try {
            manager.addView(built, layoutParams());
        } catch (RuntimeException e) {
            AppLog.w(TAG, "副屏皮肤加窗失败", e);
            return;
        }
        view = built;
        windowManager = manager;
        if (pendingState != null) {
            built.render(pendingState);
        }
        startBinder(app);
    }

    private static void hideNow() {
        ClusterDisplayHealHost.stop();
        stopBinder();
        ClusterSkinView current = view;
        view = null;
        WindowManager manager = windowManager;
        windowManager = null;
        if (current != null && manager != null) {
            try {
                manager.removeView(current);
            } catch (RuntimeException e) {
                AppLog.w(TAG, "副屏皮肤撤窗失败", e);
            }
        }
    }

    /** 接上数据跟随：只在显示期间活着。 */
    private static void startBinder(Context app) {
        if (binder != null) {
            return;
        }
        ClusterSkinDataBinder created = new ClusterSkinDataBinder(app,
                new ClusterSkinDataBinder.Sink() {
                    @Override
                    public void render(ClusterSkinState state) {
                        pendingState = state;
                        ClusterSkinView current = view;
                        if (current != null && state != null) {
                            current.render(state);
                        }
                    }
                });
        binder = created;
        created.start();
    }

    /** 停掉数据跟随并清掉待发帧。 */
    private static void stopBinder() {
        ClusterSkinDataBinder current = binder;
        binder = null;
        if (current != null) {
            current.stop();
        }
    }

    /** 把缓存的那一帧重画一次。 */
    private static void render() {
        ClusterSkinView current = view;
        if (current != null && pendingState != null) {
            current.render(pendingState);
        }
    }

    /** 没找到副屏时启动自愈：共用 ClusterDisplayHealHost 退避重试，不另起线程。 */
    private static void startHealing(final Context app) {
        ClusterDisplayHealHost.start(app, new ClusterDisplayHealer.Listener() {
            @Override
            public void onRecovered() {
                runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        showNow(app);
                    }
                });
            }
        });
    }

    // ---------------- 窗口 ----------------

    /** 副屏窗口参数：透明覆盖层，铺满全屏，不抢焦点也不吃触摸。 */
    private static WindowManager.LayoutParams layoutParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                OverlayWindowType.ofCurrent(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        return params;
    }

    /** 副屏像素尺寸是否够画这张皮肤。 */
    private static boolean displaySupported(Display display) {
        try {
            DisplayMetrics metrics = new DisplayMetrics();
            display.getRealMetrics(metrics);
            return ClusterSkinView.isDisplaySupported(metrics.widthPixels, metrics.heightPixels);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "副屏尺寸读取失败，按不支持处理", e);
            return false;
        }
    }

    /** 副屏 Context：包一层应用主题，窗口与密度都按副屏算。 */
    private static Context displayContextOf(Context app, Display display) {
        try {
            return new ContextThemeWrapper(app.createDisplayContext(display), R.style.Theme_Lykeke);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "副屏 Context 创建失败", e);
            return null;
        }
    }

    private static WindowManager windowManagerOf(Context displayContext) {
        Object service = displayContext.getSystemService(Context.WINDOW_SERVICE);
        return service instanceof WindowManager ? (WindowManager) service : null;
    }

    private static Context applicationContext(Context context) {
        if (context == null) {
            return null;
        }
        Context app = context.getApplicationContext();
        return app != null ? app : context;
    }

    private static boolean isMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    /** 该在哪个线程跑就在哪个线程跑：主线程直接执行，其余投递到主线程。 */
    private static void runOnMain(Runnable action) {
        if (action == null) {
            return;
        }
        if (isMainThread()) {
            action.run();
            return;
        }
        mainHandler().post(action);
    }

    private static Handler mainHandler() {
        Handler handler = mainHandler;
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            mainHandler = handler;
        }
        return handler;
    }
}
