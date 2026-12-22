package com.lykeke.launcher.floatball;

import android.view.View;
import android.view.WindowManager;

import com.lykeke.launcher.motion.MotionGate;
import com.lykeke.launcher.motion.MotionSpec;

/**
 *
 * <p><b>为什么单独一个类</b>：{@code FloatBallService} 已经 497 行、贴着 500 行门槛，
 * 而「淡入淡出 + 标志位 + 窗口重挂」是一段自带时序的完整逻辑。抽出来之后服务那边
 * 只剩一句 {@code autoHide.apply(...)}，与 {@code FloatBallLocator} / {@code FloatBallSwitch}
 * 同一套拆法。
 *
 * <p><b>三件事必须一起做</b>（少任何一件都会出问题）：
 * <ol>
 *   <li>改 {@code LayoutParams.alpha}——<b>窗口</b>的不透明度，隐藏后画面上真的看不到球；</li>
 *   <li>改 {@code FLAG_NOT_TOUCHABLE}——<b>隐藏后不吃触摸</b>靠它，
 *       只把 alpha 调 0 会留下一个仍然吃掉桌面点击的透明窗口；</li>
 *   <li>{@code updateViewLayout}——上面两项写进 {@code WindowManager.LayoutParams}
 *       之后必须重挂一次才生效，不重挂等于没改。</li>
 * </ol>
 *
 * 原实现只对窗口根视图调 {@code setAlpha} / {@code animate().alpha()}，
 * 以为「视图透明 = 窗口看不见」。在 API 19 上<b>不成立</b>——实测工具箱弹层开着、
 * 球窗已带 {@code FLAG_NOT_TOUCHABLE}（{@code fl=#138}）时，
 * {@code dumpsys window windows} 里那个窗口仍是 {@code Surface: alpha=1.0}，
 * 屏幕像素上那颗灰圆照旧完整画着（中位灰 120.5，与弹层未开时逐像素同值）。
 * 视图 alpha 只乘进<b>本窗口自己的绘制</b>；窗口表面参不参与合成由
 * {@code LayoutParams.alpha} 决定。于是「让位」只让了触摸、没让视觉。
 *
 * <p><b>为什么两半走同一个出口</b>：不透明度与触摸标志都从
 * {@link FloatBallAutoHide#windowStateOf} 算出来，由
 * {@link #applyWindow} 写进参数并<b>只重挂一次</b>。分成两处各改一次，
 * 迟早有一处写漏——表现就是「球藏起来了但点桌面没反应」或反过来。
 *
 * <p><b>为什么视图 alpha 也落同一个值</b>：窗口 alpha 是<b>整块表面</b>的乘子，
 * 视图 alpha 是<b>块内每个像素</b>的乘子，两者相乘。只改窗口那一个，
 * 视图上若留着上一态的残值，就会「窗口 alpha=1 但画面还是半透明」。
 * 所以两处都落成同一个终态值，一个来源
 * （{@link FloatBallAutoHide.WindowState#targetAlpha()}）出去两次。
 *
 * <p><b>尊重 MotionGate</b>：系统关掉动画（或车机固件把动画缩放锁 0）时直接落终态，
 * 不做过渡。过渡时长取 {@code MotionSpec} 的唯一来源，不在这里写死一个数。
 *
 * <p><b>过渡只作用在视图 alpha 上，窗口 alpha 一步到位</b>：淡出时窗口 alpha
 * 直接落 0 会把过渡整个遮掉（等于硬闪），所以窗口 alpha 在过渡期间留在
 * {@link FloatBallAutoHide#ALPHA_SHOWN}，由视图 alpha 走动画，动画结束再落 0；
 * 淡入时窗口 alpha 先抬到 1，视图 alpha 再走 0 → 1，那一段才是「渐显」。
 * 这样也不必每帧重挂窗口（{@code updateViewLayout} 每帧一次在车机上代价太高）。
 */
final class FloatBallAutoHideController {

    /**
     * 窗口重挂的接缝：生产实现真的调 {@code WindowManager.updateViewLayout}，
     * 单测注入一个只记调用的实现，于是「标志位在隐藏时加上、显示时撤掉」可以在 JVM 上验。
     */
    interface WindowHost {

        /**
         * 把当前窗口参数重新应用到屏幕上。
         *
         * @return true 表示系统接受了新参数
         */
        boolean reapply();
    }

    private final View root;
    private final WindowManager.LayoutParams params;
    private final WindowHost host;

    /** 当前实际是不是显示态，避免重复挂载。 */
    private boolean shown = true;

    /**
     * @param root   窗口根视图（气泡那一层），可为 null（此时只改参数、不碰动画）
     * @param params 窗口参数对象，可为 null（此时只改动画）
     * @param host   窗口重挂出口，可为 null（此时不改标志位）
     */
    FloatBallAutoHideController(View root, WindowManager.LayoutParams params, WindowHost host) {
        this.root = root;
        this.params = params;
        this.host = host;
    }

    /** 当前是否显示态。 */
    boolean isShown() {
        return shown;
    }

    /**
     * 应用目标显隐。
     *
     * <p>两项窗口属性从<b>同一处</b>算出来、由<b>同一个</b>方法落进参数并<b>一次</b>重挂；
     * 分开各改一次就会出现「球看不见但仍吃触摸」或「不吃触摸但还画着」。
     *
     * @param target 目标是否显示
     */
    void apply(boolean target) {
        if (target == shown) {
            return;                     // 幂等：前台节拍会重复报同一个值
        }
        shown = target;
        FloatBallAutoHide.WindowState state = FloatBallAutoHide.windowStateOf(target);
        boolean animating = root != null && FloatBallAutoHide.shouldAnimate(MotionGate.canAnimate());
        // 过渡期间窗口 alpha 留在显示端（否则过渡被整块遮掉，等于硬闪）；
        // 不播过渡时直接落终值。
        applyWindow(state, animating ? FloatBallAutoHide.ALPHA_SHOWN : state.targetAlpha());
        animateView(target, animating);
    }

    /** 初始化到指定态（不加动画：刚挂上窗口时不该先闪一下）。 */
    void settle(boolean target) {
        shown = target;
        FloatBallAutoHide.WindowState state = FloatBallAutoHide.windowStateOf(target);
        applyWindow(state, state.targetAlpha());
        animateView(target, false);
    }

    // ---------------- 内部 ----------------

    /**
     * 把一项显隐目标落进窗口参数——<b>不透明度与触摸标志的唯一出口</b>。
     *
     * <p>两个属性都在这里写、写完只重挂<b>一次</b>。原实现把触摸标志单独抽了一个方法，
     * 而不透明度那条支去碰视图 alpha；两者各写各的，于是 API 19 上
     * 触摸让了、视觉没让（见类注释里那段实测）。
     *
     * @param state       目标显示态（决定触摸标志）
     * @param windowAlpha 目标窗口不透明度（写进 {@code LayoutParams.alpha}）
     */
    private void applyWindow(FloatBallAutoHide.WindowState state, float windowAlpha) {
        if (params == null) {
            return;
        }
        boolean changed = false;
        int flags = params.flags;
        if (state.touchable) {
            flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        if (flags != params.flags) {
            params.flags = flags;
            changed = true;
        }
        if (params.alpha != windowAlpha) {
            params.alpha = windowAlpha;
            changed = true;
        }
        if (changed && host != null) {
            host.reapply();
        }
    }

    /**
     * 过渡结束那一刻把窗口不透明度落到终值。
     *
     * <p><b>为什么必须落</b>：淡出时窗口 alpha 留在 1 是为了让过渡看得见，
     * 过渡一结束就必须压到 0——不落的话球<b>永远</b>留在屏上，
     *
     * @param target 目标是否显示
     */
    private void landWindow(boolean target) {
        if (params == null) {
            return;
        }
        float landed = FloatBallAutoHide.windowStateOf(target).targetAlpha();
        if (params.alpha == landed) {
            return;
        }
        params.alpha = landed;
        if (host != null) {
            host.reapply();
        }
    }

    /**
     * 视图那一半：能播动画就淡，不能播就一步落终态。
     *
     * <p>视图 alpha 与窗口 alpha 是<b>相乘</b>关系，所以这里落的值与
     * {@link FloatBallAutoHide.WindowState#targetAlpha()} 同一个来源，不另算一份。
     * 时长走 {@link MotionGate#scaleDuration(long)}（它已经把系统动画缩放乘进来），
     * 基础时长取 {@link MotionSpec} 的快速档——这是「球显隐」这种小状态变化的合适量级。
     *
     * @param target    目标是否显示
     * @param animating 是否播过渡
     */
    private void animateView(final boolean target, boolean animating) {
        if (root == null) {
            return;
        }
        float alpha = FloatBallAutoHide.windowStateOf(target).targetAlpha();
        if (!animating) {
            root.animate().cancel();
            root.setAlpha(alpha);
            landWindow(target);
            return;
        }
        root.animate()
                .alpha(alpha)
                .setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_FAST_MS))
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        landWindow(target);   // 过渡结束：窗口 alpha 落终值，球才真的让开
                    }
                })
                .start();
    }
}
