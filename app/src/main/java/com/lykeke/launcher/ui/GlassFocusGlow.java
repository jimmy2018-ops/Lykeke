package com.lykeke.launcher.ui;

import android.view.View;
import android.view.ViewTreeObserver;

/**
 *
 * 查出来的根因之一是<b>高光是画死的</b>：
 * {@link GlassSpecularDrawable} 那道左上高光是一个<b>固定坐标</b>的渐变，
 * 焦点移到别处去它一动不动——于是那块玻璃「有一块固定的白斑」，
 * 读作贴纸而不是玻璃。真实玻璃的反光<b>跟着视线走</b>：
 * 车机上没有鼠标，但<b>焦点就是视线</b>（方控移动焦点 = 驾驶员在看那一块）。
 *
 * 随焦点的移动光斑是这块玻璃<b>唯一</b>会动的反光——
 * 它更该跟着焦点走。
 *
 * <p><b>为什么由本类接</b>：焦点框画在<b>控件的 overlay</b>上
 * （{@code motion/FocusBreathMotion}），高光斑要画在<b>它背后那块玻璃</b>上——
 * 两者不在同一个视图里，各画各的就没有「跟着走」这回事。
 * 本类负责：找到当前焦点 → 算出它的<b>屏幕坐标</b> →
 * 交给那一层的 {@link GlassSpecularDrawable#setFocusSpot}。
 *
 * <p><b>怎么知道焦点变了</b>：用 {@link ViewTreeObserver.OnGlobalFocusChangeListener}
 * ——它是 API 1 就有的、在<b>整棵视图树</b>上生效的焦点回调。
 * 不用它就得给每个控件各挂一个 {@code setOnFocusChangeListener}，
 * 那既漏得掉（新增控件忘了挂）又会覆盖控件自己的回调。
 *
 * <p><b>怎么知道焦点现在在屏幕哪儿</b>：{@code View#getLocationOnScreen}。
 * <b>不用 {@code getLocationInWindow}</b>——API 19 上 Dialog 窗口被摆在状态栏下方
 *
 * <p><b>分层</b>：只 import {@code android.view.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}，不读存储、不判系统版本。
 */
public final class GlassFocusGlow {

    private static final java.util.List<java.lang.ref.WeakReference<GlassSpecularDrawable>> LAYERS =
            new java.util.ArrayList<java.lang.ref.WeakReference<GlassSpecularDrawable>>();

    /** 已经装过全局焦点回调的根视图（弱引用；同一棵树只装一次）。 */
    private static java.lang.ref.WeakReference<View> watched;

    private GlassFocusGlow() {
    }

    /**
     * 登记一层材质（{@link GlassSpecularDrawable} 构造后调一次）。
     *
     * @param layer 材质层；null 时忽略
     */
    public static void register(GlassSpecularDrawable layer) {
        if (layer == null) {
            return;
        }
        synchronized (LAYERS) {
            LAYERS.add(new java.lang.ref.WeakReference<GlassSpecularDrawable>(layer));
        }
    }

    /**
     *
     * <p>幂等：同一棵树重复调只装一次。树换了（切页面）就再装一次。
     *
     * @param root 视图树根；null 时忽略
     */
    public static void watch(View root) {
        if (root == null) {
            return;
        }
        synchronized (GlassFocusGlow.class) {
            View previous = watched == null ? null : watched.get();
            if (previous == root) {
                return;
            }
            watched = new java.lang.ref.WeakReference<View>(root);
        }
        ViewTreeObserver observer = root.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            return;
        }
        observer.addOnGlobalFocusChangeListener(new ViewTreeObserver.OnGlobalFocusChangeListener() {
            @Override
            public void onGlobalFocusChanged(View oldFocus, View newFocus) {
                refresh(root);
            }
        });
    }

    /**
     * 按当前焦点刷新所有材质层的高光斑位置。
     *
     * <p><b>没有焦点时</b>：把斑心清掉（那些层于是不画移动高光）——
     * 满屏到处是光斑比没有光斑更难看。
     *
     * @param root 视图树根（一般取窗口的 {@code DecorView}）；null 时忽略
     */
    public static void refresh(View root) {
        if (root == null) {
            return;
        }
        View focused = root.findFocus();
        java.util.List<GlassSpecularDrawable> alive = aliveLayers();
        if (focused == null) {
            for (GlassSpecularDrawable layer : alive) {
                layer.setFocusSpot(Float.NaN, Float.NaN);
            }
            return;
        }
        int[] origin = new int[2];
        focused.getLocationOnScreen(origin);
        float x = origin[0] + focused.getWidth() / 2f;
        float y = origin[1] + focused.getHeight() / 2f;
        for (GlassSpecularDrawable layer : alive) {
            layer.setFocusSpot(x, y);
        }
    }

    /**
     * 从窗口的根视图刷新一次（调用方最常用的一支）。
     *
     * @param window 窗口；null 时忽略
     */
    public static void refresh(android.view.Window window) {
        if (window == null) {
            return;
        }
        View decor = window.getDecorView();
        if (decor != null) {
            refresh(decor);
        }
    }

    /**
     * 把一块面的<b>屏幕矩形</b>告诉它（焦点屏幕坐标 → 局部坐标的换算要用）。
     *
     * @param layer  材质层
     * @param anchor 这块面所在的视图（用它自己的屏幕矩形）
     */
    public static void bindScreenBox(GlassSpecularDrawable layer, View anchor) {
        if (layer == null || anchor == null) {
            return;
        }
        int[] origin = new int[2];
        anchor.getLocationOnScreen(origin);
        layer.setScreenBox(origin[0], origin[1],
                origin[0] + anchor.getWidth(), origin[1] + anchor.getHeight());
    }

    /**
     * 活着的材质层（拷贝）。
     *
     * @return 还指得到对象的那些层
     */
    private static java.util.List<GlassSpecularDrawable> aliveLayers() {
        java.util.List<GlassSpecularDrawable> alive =
                new java.util.ArrayList<GlassSpecularDrawable>();
        synchronized (LAYERS) {
            for (java.lang.ref.WeakReference<GlassSpecularDrawable> ref : LAYERS) {
                GlassSpecularDrawable layer = ref.get();
                if (layer != null) {
                    alive.add(layer);
                }
            }
        }
        return alive;
    }

    /**
     *
     * @return 层数
     */
    public static int liveCount() {
        return aliveLayers().size();
    }

    /**
     * 视图树里当前拿到焦点的那个视图（取证与单测用）。
     *
     * @param root 视图树根；null 时返回 null
     * @return 当前焦点视图；没有焦点时返回 null
     */
    public static View focusedView(View root) {
        return root == null ? null : root.findFocus();
    }
}
