package com.lykeke.launcher.floatball;

import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;

import com.lykeke.launcher.domain.IWindowController;
import com.lykeke.launcher.domain.OverlayPermission;
import com.lykeke.launcher.domain.SystemWindowProbe;
import com.lykeke.launcher.domain.WindowLayerPolicy;
import com.lykeke.launcher.log.AppLog;

import java.util.HashMap;
import java.util.Map;

/**
 *
 * <hr>
 * <p><b>「能做的那半」真做</b>：置顶 / 隐藏 / 透明度三件事，全部落在本应用自己窗口的
 * {@link WindowManager.LayoutParams} 上——
 * <ul>
 *   <li><b>置顶</b>：同一类型窗口的叠放由<b>加窗顺序</b>决定（{@code updateViewLayout} 改不了），
 *       所以走 {@code removeView} + {@code addView} 重挂一次，视图本身复用不重建；</li>
 *   <li><b>隐藏</b>：把视图 {@code setVisibility(GONE)} 并把宽高置 0——
 *       <b>不</b>用 alpha 0 冒充隐藏（那样窗口还在吃触摸，用户点屏幕像点在看不见的玻璃上）；</li>
 *   <li><b>透明度</b>：{@code LayoutParams.alpha}，取值先经
 *       {@link WindowLayerPolicy#clampAlpha(float)} 夹到 {@code [0.2, 1.0]}。</li>
 * </ul>
 *
 * <p><b>「做不到的那半」做探测器</b>：{@link #probeSystemWindows()} 只做两件只读的事——
 * 查本应用有没有悬浮窗授权、查能否用 {@code TYPE_APPLICATION_OVERLAY} 建窗。
 * 「能拿到覆盖层以外的系统窗口类型」这个结论<b>本工程在目标车机上从未观测到</b>，
 * 所以它如实返回 {@link SystemWindowProbe#overlayOnly(String)}，
 * 并把原因（要平台签名 + ROM 放行）写进 detail。
 *
 * <p><b>本类不认识「哪个窗口是什么」</b>：id 由调用方给（与
 * {@code floatball/OverlayWindowController} 的 id 同一套），本类只按 id 找视图。
 * 窗口视图由调用方注入（{@link #register(String, View, WindowManager.LayoutParams)}），
 * 因为「窗口内容长什么样」是 UI 层的事。
 */
public final class AndroidWindowController implements IWindowController {

    private static final String TAG = "WindowLayer";

    /** 批量改系统窗口为什么做不到（本工程恒为这一句）。 */
    public static final String REASON_NO_SYSTEM_WINDOW =
            "批量改系统窗口（状态栏 / 导航栏 / 别的应用的窗口）需要平台签名与 ROM 放行，"
                    + "本工程只能改自己挂出去的窗口";

    /** 没有悬浮窗授权时的探测说明。 */
    public static final String REASON_NO_OVERLAY_PERMISSION =
            "本机还没给悬浮窗权限，连自己的窗口都加不上去";

    /** 已注册的窗口：id → 视图。 */
    private final Map<String, View> views = new HashMap<String, View>();
    /** 已注册的窗口：id → 窗口参数（改 flags / alpha / 尺寸都改这一份）。 */
    private final Map<String, WindowManager.LayoutParams> params =
            new HashMap<String, WindowManager.LayoutParams>();
    /** 记录被隐藏前的宽高，恢复时要还回去（不能一律还原成 MATCH_PARENT）。 */
    private final Map<String, int[]> hiddenSize = new HashMap<String, int[]>();
    /** 被隐藏的窗口 id 集合（键在即隐藏）。 */
    private final Map<String, Boolean> hidden = new HashMap<String, Boolean>();

    private final Context context;
    private final WindowManager windowManager;

    /**
     * @param context 任意 Context；内部只留应用上下文
     */
    public AndroidWindowController(Context context) {
        Context app = context != null && context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        this.context = app;
        this.windowManager = app == null ? null
                : (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
    }

    // ---------------- 注册 ----------------

    /**
     * 把一个已经挂到窗口管理器上的窗口登记进来。
     *
     * <p>本类<b>不负责加窗</b>：加窗已由 {@code AndroidOverlayWindowHost} /
     * {@code DockOverlayWindow} 各做一次，再来一份就是两套窗口生命周期。
     * 本类只接管「加完之后还能怎么改」。
     *
     * @param windowId 稳定标识
     * @param view     窗口根视图
     * @param layoutParams 当前生效的窗口参数（本类会就地改它）
     */
    public void register(String windowId, View view, WindowManager.LayoutParams layoutParams) {
        if (windowId == null || view == null || layoutParams == null) {
            return;
        }
        views.put(windowId, view);
        params.put(windowId, layoutParams);
        hidden.remove(windowId);
        hiddenSize.remove(windowId);
    }

    /**
     * 撤销登记（窗口被摘掉时调，避免本类钉住一个已经不在屏上的视图）。
     *
     * @param windowId 稳定标识
     */
    public void unregister(String windowId) {
        if (windowId == null) {
            return;
        }
        views.remove(windowId);
        params.remove(windowId);
        hidden.remove(windowId);
        hiddenSize.remove(windowId);
    }

    // ---------------- 能做的那半 ----------------

    @Override
    public boolean canRaiseOwnWindow() {
        return windowManager != null && !views.isEmpty();
    }

    @Override
    public boolean raiseOwnWindow(String windowId) {
        if (windowManager == null || windowId == null) {
            return false;
        }
        View view = views.get(windowId);
        WindowManager.LayoutParams layoutParams = params.get(windowId);
        if (view == null || layoutParams == null) {
            return false;
        }
        // 重挂 = 先摘再加。视图复用，窗口内容不闪、不重建（与 AndroidOverlayWindowHost 同一手法）
        try {
            windowManager.removeView(view);
        } catch (RuntimeException e) {
            AppLog.w(TAG, "raise detach failed for " + windowId);
            return false;
        }
        try {
            windowManager.addView(view, layoutParams);
            return true;
        } catch (RuntimeException e) {
            // 重新挂不回去：视图已从窗口管理器摘掉，本类同步清表，不留半挂状态
            AppLog.w(TAG, "raise attach failed for " + windowId);
            views.remove(windowId);
            params.remove(windowId);
            return false;
        }
    }

    @Override
    public boolean setOwnWindowHidden(String windowId, boolean shouldHide) {
        if (windowId == null) {
            return false;
        }
        View view = views.get(windowId);
        WindowManager.LayoutParams layoutParams = params.get(windowId);
        if (view == null || layoutParams == null) {
            return false;
        }
        if (shouldHide) {
            if (hidden.containsKey(windowId)) {
                return true;                    // 已经藏着：幂等
            }
            hiddenSize.put(windowId, new int[]{layoutParams.width, layoutParams.height});
            hidden.put(windowId, Boolean.TRUE);
            // 视图收起 + 尺寸归零：两条一起做，窗口才真的不占屏、不吃触摸
            view.setVisibility(View.GONE);
            layoutParams.width = 0;
            layoutParams.height = 0;
        } else {
            if (!hidden.containsKey(windowId)) {
                return true;                    // 本来就在屏上：幂等
            }
            int[] size = hiddenSize.remove(windowId);
            hidden.remove(windowId);
            view.setVisibility(View.VISIBLE);
            layoutParams.width = size != null && size.length >= 2
                    ? size[0] : WindowManager.LayoutParams.WRAP_CONTENT;
            layoutParams.height = size != null && size.length >= 2
                    ? size[1] : WindowManager.LayoutParams.WRAP_CONTENT;
        }
        return applyLayout(windowId, view, layoutParams);
    }

    @Override
    public boolean setOwnWindowAlpha(String windowId, float alpha) {
        View view = views.get(windowId);
        WindowManager.LayoutParams layoutParams = params.get(windowId);
        if (view == null || layoutParams == null) {
            return false;
        }
        // 夹取只有一处（domain/WindowLayerPolicy），本类不自己写 if (alpha < 0.2f)
        layoutParams.alpha = WindowLayerPolicy.clampAlpha(alpha);
        return applyLayout(windowId, view, layoutParams);
    }

    @Override
    public float alphaOf(String windowId) {
        WindowManager.LayoutParams layoutParams = windowId == null ? null : params.get(windowId);
        return layoutParams == null ? 1f : WindowLayerPolicy.clampAlpha(layoutParams.alpha);
    }

    @Override
    public boolean isHidden(String windowId) {
        return windowId != null && hidden.containsKey(windowId);
    }

    // ---------------- 做不到的那半：探测器 ----------------

    @Override
    public SystemWindowProbe probeSystemWindows() {
        if (windowManager == null || context == null) {
            return SystemWindowProbe.none("本机拿不到窗口管理器，浮窗功能不可用");
        }
        if (!canOverlay()) {
            return SystemWindowProbe.none(REASON_NO_OVERLAY_PERMISSION);
        }
        // 覆盖层能加 = 本工程在目标车机上的正常档。
        // 「拿到覆盖层以外的系统窗口类型」要平台签名 + ROM 放行，本工程从未观测到，
        // 所以如实报第二档并把缺什么写进 detail——不写一句「系统支持」让用户白高兴。
        return SystemWindowProbe.overlayOnly(REASON_NO_SYSTEM_WINDOW);
    }

    @Override
    public String systemWindowReason() {
        return REASON_NO_SYSTEM_WINDOW;
    }

    // ---------------- 内部 ----------------

    /**
     * 本应用此刻有没有悬浮窗授权。
     *
     * <p>API 23 起才需要单独授权；更低版本装上即有（{@code SYSTEM_ALERT_WINDOW} 是安装时权限）。
     * 这个版本判定放在平台适配层是允许的（{@code 项目约定.md} §4），只读一次 {@code SDK_INT}。
     */
    private boolean canOverlay() {
        // 走 OverlayPermission：API 23 的方法引用关在独立类里，API 19 的 Dalvik
        // 语义与原来一致：null → false，19~22 → true，23+ 问系统。
        return OverlayPermission.canDrawOverlays(context);
    }

    /** 把参数改动推到窗口管理器；失败只记一行，不抛给调用方。 */
    private boolean applyLayout(String windowId, View view, WindowManager.LayoutParams layoutParams) {
        if (windowManager == null) {
            return false;
        }
        try {
            windowManager.updateViewLayout(view, layoutParams);
            return true;
        } catch (RuntimeException e) {
            // 窗口已被系统摘掉（权限被收回 / 被回收）：状态照样记着，下一次变化会重新挂
            AppLog.w(TAG, "update failed for " + windowId);
            return false;
        }
    }
}
