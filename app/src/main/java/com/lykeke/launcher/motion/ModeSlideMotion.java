package com.lykeke.launcher.motion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.Interpolator;
import android.widget.OverScroller;

/**
 * 三模式横向位移 + 淡入（motion 层）：跟手拖动、松手吸附、快甩惯性。
 *
 * <p><b>三条路径</b>：手指拖动走 {@link #follow}（逐帧设进度）；松手后位移够就走
 * {@link #settle}（动画把进度推到目标页）；松手后位移不够但末速度够就走
 * {@link #flingTo}（{@link OverScroller} 按物理减速把进度推到落点页）。
 * 旋钮 / 方向键切模式由调用方直接调 {@link #settle}。三条都只改滚动位置与透明度。</p>
 *
 * <p><b>为什么惯性单独一段而不是把 settle 的时长改短</b>：{@code settle} 走的是定长
 * {@link ValueAnimator} + 缓出曲线，无论甩得多快都是同一段时长——那不是惯性，是「按一下
 * 就自己翻页」。{@code OverScroller} 的减速曲线是从初速度推出来的，快甩与轻推因此
 * 自然不同，也与平台列表的 fling 同一手感来源。</p>
 *
 * <p><b>惯性是有界的</b>：{@code OverScroller.fling} 的区间就取「当前滚动位置 → 落点页」，
 * 撞到区间两端由 {@code OverScroller} 自己停住，本类不做回弹——三页是并排的真实视图，
 * 越界一帧就会露出旁边那一页。落点页本身由 {@link FlingKinematics} 的纯算术给出。</p>
 *
 * <p><b>每帧靠 {@code computeScroll} 推</b>：{@code Invalidator} 画一帧 → framework 调
 * {@code View#computeScroll}（android-34 {@code View#updateDisplayListIfDirty} 里就有这一句）
 * → 本类从 {@code OverScroller} 取当前位置并 {@code scrollTo}。因此宿主必须在自己的
 * {@code computeScroll()} 里转调 {@link #computeScroll()}，否则惯性一帧就走完。</p>
 *
 * <p><b>必须释放</b>：调用方在 {@code onDetachedFromWindow} 调 {@link #cancel()}，
 * 否则动画回调与 {@code OverScroller} 会攥着已销毁的 View。</p>
 */
public final class ModeSlideMotion {

    /** 页间过渡时的最淡透明度：非 0 是为了让位移方向在暗壁纸上也看得见。 */
    private static final float MIN_ALPHA = 0.35f;

    /** 进度差小于它就认为已经在目标页，不必再起动画。 */
    private static final float EPSILON = 0.001f;

    private final View target;
    private final int pageCount;
    private final Interpolator easing = MotionEasing.softOut();

    private ValueAnimator animator;
    /** 惯性减速器；懒建（绝大多数会话一次甩都没有，不该在构造期就分配）。 */
    private OverScroller scroller;
    /** 惯性目标页：{@link #scroller} 收口时把进度落到这一页。 */
    private int flingTarget;
    /** 已吸附的页下标：跟手位移一律相对它换算，避免逐帧累加漂移。 */
    private int basePage;
    /** 当前进度（0 = 第 0 页，1 = 第 1 页，依次类推），跟手与动画共用。 */
    private float progress;
    private Runnable settledListener;
    /** 惯性落点出口：只在本类自己算出落点时才需要（理由见 {@link LandingListener}）。 */
    private LandingListener landingListener;

    /**
     * @param target    要被滚动的容器（通常是 {@code ModeSwipeContainer}）
     * @param pageCount 页数，小于 1 时按 1 处理
     */
    public ModeSlideMotion(View target, int pageCount) {
        this.target = target;
        this.pageCount = Math.max(1, pageCount);
    }

    /**
     * 吸附收口的回调，用于把「过渡期的临时可见」收回到只有当前页。
     * 降级直跳、{@link #jumpTo} 与「本来就在目标页」都不会触发它。
     *
     * @param listener 收口回调，可为 null
     */
    public void setOnSettledListener(Runnable listener) {
        this.settledListener = listener;
    }

    /**
     * 嵌在 {@link #setOnSettledListener} 之前的那一步：惯性收口时先通知「落到了哪一页」，
     * 再走收口回调。
     *
     * <p><b>为什么惯性需要多这一道而 {@code settle} 不需要</b>：{@code settle} 的目标页
     * 是宿主<b>给了的</b>（例如 {@code setMode} 已经在落盘之后调过来），本类只负责把画面
     * 推过去；而惯性是<b>本类自己</b>从速度算出的落点（{@link FlingKinematics}），
     * 宿主此刻还不知道模式变了。没有这一道，画面会滑到下一页，而 {@code mode} 仍停在上一页
     * ——显隐、焦点、下一次吸附全部错一整页。
     *
     * <p>接线方（{@code ModeSwipeContainer}）在回调里做「落盘 + {@code setMode}」，
     * 与滑动翻页走同一个出口，因此触摸手势只有一条落盘路径。
     *
     * @param listener 落点回调，可为 null；只在惯性真正收口时调一次
     */
    public void setOnFlingLandingListener(LandingListener listener) {
        this.landingListener = listener;
    }

    /** 惯性落点出口：{@link #flingTo(long, int)} 收口时把落点页报上来。 */
    public interface LandingListener {
        /**
         * @param landedPage 惯性最终落到的那一页（已经在合法区间内）
         */
        void onFlingLanded(int landedPage);
    }

    /**
     * 跟手拖动：把相对当前页的像素位移折算成进度并立即重绘。
     *
     * <p>偏移量相对 {@link #settle} 落定的那一页，不是相对上一帧——
     * 调用方直接传「目标滚动位置减当前页起点」即可，不需要自己累加。</p>
     *
     * @param offsetPx 相对当前页的横向偏移（像素，可负）
     */
    public void follow(float offsetPx) {
        int width = target.getWidth();
        if (width <= 0) {
            return;
        }
        stopAnimator();
        abortFling();                       // 手指又按下来了：惯性立刻交出滚动权
        progress = clampPage(basePage + offsetPx / width);
        apply(progress);
    }

    /**
     * 松手吸附：从当前进度动画到目标页。手指拖动与旋钮 / 方向键共用这一条出口。
     *
     * @param page 目标页下标，越界会被钳到合法区间
     */
    public void settle(int page) {
        int dest = clampIndex(page);
        abortFling();                       // 吸附与惯性不能同时改滚动位置：后到的那个说了算
        basePage = dest;
        if (!MotionGate.canAnimate() || target.getWidth() <= 0) {
            jumpTo(dest);                       // 降级：立刻落终态，不留半截动画
            return;
        }
        if (Math.abs(dest - progress) < EPSILON) {
            progress = dest;
            apply(dest);
            notifySettled();                    // 本来就在目标页：直接收口
            return;
        }
        startTo(dest);
    }

    /** 无动画直接到位：降级路径与首帧布局补齐共用。 */
    public void jumpTo(int page) {
        int dest = clampIndex(page);
        stopAnimator();
        abortFling();
        basePage = dest;
        progress = dest;
        apply(dest);
    }

    /**
     * 松手后的惯性：按末速度把进度滑到落点页。
     *
     * <p><b>什么时候不该调它</b>：调用方先问 {@link FlingKinematics#landingPage(long, int, int)}
     * 拿到落点，落点等于当前页就说明这次甩到边了或速度不够——那种情况走
     * {@link #settle(int)} 即可，别在这里再判一遍。
     *
     * <p><b>降级</b>：系统关掉动画（{@link MotionGate#canAnimate()} 为 false）时直接
     * {@link #jumpTo} 落终态。惯性本身也是动画，用户在系统里关掉它就该立刻到位。
     *
     * @param velocityPxPerS 末速度（像素 / 秒，方向与「进度前进」一致，可负）
     * @param landingPage    落点页；落在当前页时等价于 {@link #settle(int)}
     */
    public void flingTo(long velocityPxPerS, int landingPage) {
        int dest = clampIndex(landingPage);
        int width = target.getWidth();
        int bounded = FlingKinematics.boundVelocity(velocityPxPerS);
        if (width <= 0 || bounded == 0 || !MotionGate.canAnimate() || dest == basePage) {
            // 量不出页宽 / 速度不够 / 关掉动画 / 原地甩：一律回到定长吸附那条路。
            // 落点等于当前页时 settle 自己会立即收口，不会多播一段空动画。
            settle(dest);
            return;
        }
        stopAnimator();
        abortFling();
        flingTarget = dest;
        basePage = dest;
        OverScroller runner = scroller();
        // 区间就是「当前滚动位置 → 落点页左边缘」：撞到两端由 OverScroller 自己停下，
        // 本类因此不需要回弹逻辑，也画不出越界的内容（理由见类注释）。
        runner.fling(target.getScrollX(), 0, bounded, 0,
                Math.min(target.getScrollX(), dest * width),
                Math.max(target.getScrollX(), dest * width),
                0, 0);
        target.invalidate();
    }

    /**
     * 惯性逐帧推进：由宿主的 {@code computeScroll()} 转调。
     *
     * <p><b>为什么必须由宿主转调</b>：framework 在每次绘制前调 {@code View#computeScroll()}
     * 而不是直接读 {@link OverScroller}（android-34 {@code View#updateDisplayListIfDirty}）。
     * 宿主不转调，这里就永远不会被调到——惯性一帧不动，看起来像「补了却没用」。
     *
     * @return true 表示这一帧还有惯性在跑（宿主一般直接用这个返回值决定要不要重绘）
     */
    public boolean computeScroll() {
        if (scroller == null || scroller.isFinished()) {
            return false;
        }
        scroller.computeScrollOffset();
        int width = target.getWidth();
        if (width <= 0) {
            abortFling();                    // 布局没了：不拿 0 页宽去除
            return false;
        }
        float value = scroller.getCurrX() / (float) width;
        progress = clampPage(value);
        apply(progress);
        if (scroller.isFinished()) {
            progress = flingTarget;          // 收口到整页，不留半像素的错位
            apply(progress);
            scroller.abortAnimation();       // 用完了就明确收尾，不靠「下次看 isFinished」
            int landed = flingTarget;
            flingTarget = clampIndex(basePage);
            if (landingListener != null) {
                landingListener.onFlingLanded(landed);   // 宿主先落盘 + setMode
            }
            notifySettled();
            return false;
        }
        return true;
    }

    /** 惯性是否正在跑（宿主诊断用）。 */
    public boolean isFlinging() {
        return scroller != null && !scroller.isFinished();
    }

    /** 释放：调用方 {@code onDetachedFromWindow} 必须调。 */
    public void cancel() {
        stopAnimator();
        abortFling();
        progress = basePage;
        target.setAlpha(1f);
    }

    // ---------------- 内部 ----------------

    /** 惯性减速器（懒建：绝大多数会话一次甩都没有）。 */
    private OverScroller scroller() {
        if (scroller == null) {
            scroller = new OverScroller(target.getContext());
        }
        return scroller;
    }

    /**
     * 掐掉惯性并明确调用 {@code abortAnimation()}。
     *
     * <p><b>为什么不靠「读到一个新位置就以为它还活着」</b>：{@code OverScroller} 内部存着
     * 上一段的起止时间，被顶掉之后若只把引用置空，那个对象仍在算旧的一段；
     * 同一个实例被下一次 {@code fling} 复用时，收到的是被污染的曲线。
     * 显式 {@code abortAnimation()} 才能把它彻底收干净。
     */
    private void abortFling() {
        if (scroller != null) {
            scroller.abortAnimation();       // 与 settle / jumpTo / cancel 抢跑时唯一的收尾口
        }
    }

    private void startTo(int dest) {
        stopAnimator();
        final ValueAnimator a = ValueAnimator.ofFloat(progress, dest);
        a.setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_SLOW_MS));
        a.setInterpolator(easing);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (!MotionGate.canAnimate()) {
                    finishEarly(dest);      // 动画中途被系统关掉：立刻收口，不留半截
                    return;
                }
                progress = (Float) animation.getAnimatedValue();
                apply(progress);
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (animator != a) {
                    return;                 // 被 follow / settle 顶掉的旧动画，不算收口
                }
                animator = null;
                notifySettled();
            }
        });
        animator = a;
        a.start();
    }

    /** 中途关闭动画：停掉动画器并直接落到目标页。 */
    private void finishEarly(int dest) {
        stopAnimator();
        progress = dest;
        apply(dest);
        notifySettled();
    }

    /** 把进度落成实际的滚动位置与透明度。 */
    private void apply(float value) {
        int width = target.getWidth();
        if (width <= 0) {
            return;
        }
        target.scrollTo(Math.round(value * width), 0);
        target.setAlpha(alphaAt(value));
    }

    /** 进度越接近整页越不透明，页间过渡时压到 {@link #MIN_ALPHA}。 */
    private static float alphaAt(float value) {
        float fraction = Math.abs(value - Math.round(value));
        float fade = Math.min(1f, fraction * 2f);
        return 1f - (1f - MIN_ALPHA) * fade;
    }

    private void notifySettled() {
        if (settledListener != null) {
            settledListener.run();
        }
    }

    private float clampPage(float value) {
        return Math.max(0f, Math.min(pageCount - 1f, value));
    }

    private int clampIndex(int page) {
        return Math.max(0, Math.min(pageCount - 1, page));
    }

    /** 先摘引用再 cancel：让旧动画的 onAnimationEnd 看到「自己已被顶掉」，不误报收口。 */
    private void stopAnimator() {
        ValueAnimator running = animator;
        animator = null;
        if (running != null) {
            running.cancel();
        }
    }
}
