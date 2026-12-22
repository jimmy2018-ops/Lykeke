package com.lykeke.launcher.floatball;

import android.content.Context;
import android.graphics.PixelFormat;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <p><b>每类窗口一个真窗口</b>：{@link IOverlayWindowHost} 的 id 在这里对应一个
 * {@code WindowManager} 里挂着的 {@link FrameLayout}。窗口类型一律问
 * {@link OverlayLayer#windowType(int)}（最终落到 {@code domain/OverlayWindowType}），
 * （{@code OverlayWindowTypeGuardTest}）钉着这件事。
 *
 * <p><b>「点哪个哪个到前」怎么落地</b>：{@code updateViewLayout} 改不了同类型窗口的
 * 叠放顺序，只能先 {@code removeView} 再 {@code addView}。重挂会<b>丢掉原视图的父节点</b>，
 * 所以这里把每个窗口的根视图存在表里、重挂时原样再用——不重建视图，
 * 用户看到的窗口内容不会闪掉重来。
 *
 * <p><b>失败不留残骸</b>：{@code add} 里任何一步抛异常都会把已经挂上的部分摘掉，
 * 返回 false。理由与虚拟屏那边一致：调用方只会拿到一个布尔，不会回来收拾。
 */
public final class AndroidOverlayWindowHost implements IOverlayWindowHost {

    private static final String TAG = "OverlayWindowHost";

    /** 每类窗口一个根视图（重挂时复用，不重建）。 */
    private final Map<String, FrameLayout> views = new HashMap<String, FrameLayout>();
    /** 每类窗口一份窗口参数（挪动 / 重挂都要用同一份）。 */
    private final Map<String, WindowManager.LayoutParams> params = new HashMap<String, WindowManager.LayoutParams>();

    private final Context context;
    private final WindowManager windowManager;
    /** 窗口类型：由装配方按能力门算好传进来，本类不复述版本判断。 */
    private final int windowType;

    /**
     * @param context    任意 Context；内部只留应用上下文
     * @param windowType {@link OverlayLayer#windowType(int)} 的结果
     */
    public AndroidOverlayWindowHost(Context context, int windowType) {
        Context app = context != null && context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.context = app;
        this.windowType = windowType;
        this.windowManager = app == null ? null
                : (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    }

    @Override
    public boolean add(String id, String title, int[] bounds, int layer) {
        if (windowManager == null || context == null || id == null || bounds == null
                || bounds.length < 4) {
            return false;
        }
        FrameLayout view = new FrameLayout(context);
        view.setFocusable(false);
        // 标志位仍只有一处实现（desktop/DockBarWindowApplier），本类不抄那份常量。
        com.lykeke.launcher.desktop.DockBarWindowApplier.applyImmersiveTo(view);
        WindowManager.LayoutParams layoutParams = buildParams(bounds[2], bounds[3]);
        layoutParams.x = bounds[0];
        layoutParams.y = bounds[1];
        // layer 目前只用于日志与诊断：同一类型窗口的叠放由加窗顺序决定，
        // 本类靠「重挂」实现顺序，不靠任何平台字段（见类注释）。
        try {
            windowManager.addView(view, layoutParams);
        } catch (RuntimeException e) {
            Log.w(TAG, "addView failed for " + id + " (layer " + layer + ")", e);
            return false;
        }
        views.put(id, view);
        params.put(id, layoutParams);
        return true;
    }

    @Override
    public void remove(String id) {
        if (id == null) {
            return;
        }
        FrameLayout view = views.remove(id);
        params.remove(id);
        if (view == null || windowManager == null) {
            return;
        }
        try {
            windowManager.removeView(view);
        } catch (RuntimeException e) {
            // 已经被系统摘掉（权限被收 / 窗口被回收）时 removeView 会抛，这里静默收尾
            Log.w(TAG, "removeView failed for " + id, e);
        }
    }

    @Override
    public void update(String id, int[] bounds) {
        if (id == null || bounds == null || bounds.length < 4 || windowManager == null) {
            return;
        }
        FrameLayout view = views.get(id);
        WindowManager.LayoutParams layoutParams = params.get(id);
        if (view == null || layoutParams == null) {
            return;
        }
        layoutParams.x = bounds[0];
        layoutParams.y = bounds[1];
        layoutParams.width = bounds[2];
        layoutParams.height = bounds[3];
        try {
            windowManager.updateViewLayout(view, layoutParams);
        } catch (RuntimeException e) {
            Log.w(TAG, "updateViewLayout failed for " + id, e);
        }
    }

    @Override
    public boolean restack(String id, int[] bounds, int layer) {
        if (windowManager == null || id == null) {
            return false;
        }
        FrameLayout view = views.get(id);
        WindowManager.LayoutParams layoutParams = params.get(id);
        if (view == null || layoutParams == null) {
            return false;
        }
        // 重挂 = 先摘再加。视图本身复用，所以窗口内容不闪、不重建。
        try {
            windowManager.removeView(view);
        } catch (RuntimeException e) {
            Log.w(TAG, "restack detach failed for " + id, e);
            return false;
        }
        if (bounds != null && bounds.length >= 4) {
            layoutParams.x = bounds[0];
            layoutParams.y = bounds[1];
            layoutParams.width = bounds[2];
            layoutParams.height = bounds[3];
        }
        try {
            windowManager.addView(view, layoutParams);
            return true;
        } catch (RuntimeException e) {
            // 重新挂不回去：视图已从窗口管理器中摘掉，本类同步把表清掉，不留半挂状态
            Log.w(TAG, "restack attach failed for " + id + " (layer " + layer + ")", e);
            views.remove(id);
            params.remove(id);
            return false;
        }
    }

    @Override
    public boolean isAttached(String id) {
        return id != null && views.containsKey(id);
    }

    /**
     * 窗口根视图（宿主往里填内容时用）。
     *
     * @param id 稳定标识
     * @return 根视图；没这个窗口时返回 null
     */
    public View rootOf(String id) {
        return views.get(id);
    }

    /** 全部摘掉（服务销毁兜底）。 */
    public void removeAll() {
        for (String id : new HashMap<String, FrameLayout>(views).keySet()) {
            remove(id);
        }
    }

    /**
     *
     * 应用的真实画面 + 「选应用」按钮，<b>必须能用方向键走到</b>
     * （{@code 项目约定} §1：触摸与方控两套输入都要能走完）。{@code FLAG_NOT_FOCUSABLE}
     * 的窗口一个按键都收不到，画面与按钮就只剩触摸一条路。
     *
     * （含状态栏区域），于是标题栏与「关闭」按钮被压在状态栏底下——本环境 API 19 实测，
     * 窗口左上角落在 {@code y=0}，「关闭」按钮的可见区域整个在状态栏下面，
     * {@code climate/HvacPanelManager} 修的是同一个坑（那边是空调面板标题栏被盖住），
     * 结论也一样：浮窗要的是「按 gravity 摆、自动避开状态栏」，不是「硬铺满整块屏」。
     * 位置仍由 {@code x}/{@code y} 与 {@code TOP|START} 给出，落盘口径一字未改。
     *
     * <p><b>多个小窗并存会不会乱</b>：同类型窗口里只有最后加的那个持有输入焦点
     * （{@code addView} 的顺序就是叠放顺序，见类注释），所以方向键只会落在最上面那个窗上，
     * 不会在两个窗之间来回跳；{@code FLAG_NOT_TOUCH_MODAL} 保留，窗外触摸照旧交给桌面。
     *
     * <p><b>为什么不加 {@code FLAG_WATCH_OUTSIDE_TOUCH}</b>：那是菜单的「点空白收起」用的，
     * 浮窗没有这个语义；加了对每个窗外触摸都要走一次回调，纯属多余。
     */
    private WindowManager.LayoutParams buildParams(int width, int height) {
        WindowManager.LayoutParams layoutParams = new WindowManager.LayoutParams(
                width, height, windowType,
                // 0 而不是 FLAG_LAYOUT_IN_SCREEN：窗口自动避开状态栏，标题栏与关闭按钮才点得到
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        layoutParams.gravity = Gravity.TOP | Gravity.START;
        return layoutParams;
    }
}
