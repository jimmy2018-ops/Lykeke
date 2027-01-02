package com.lykeke.launcher.cluster.skin;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 三带式仪表皮肤视图（方向 A，阶段一：只画画面与状态逻辑，不挂副屏窗、不接线车信号、不碰设置页）。
 *
 * <p>宿主（二期）只需要三件事：
 * <ol>
 *   <li>{@code new ClusterSkinView(context)} 放进副屏展示容器（副屏不在 / 摘窗走既有生命周期）；</li>
 *   <li>信号快照就绪时调 {@link #render(ClusterSkinState)}（null 等价于清空快照，走降级真值）；</li>
 *   <li>日夜模式切换时调 {@link #setDayMode(boolean)}（快照里的 {@code dayMode} 也会同步本档）。</li>
 * </ol>
 *
 * <p>纪律：
 * <ul>
 *   <li>禁 {@code LAYER_TYPE_HARDWARE} / 不写 {@code setLayerType}（保持默认 NONE 软件绘制路径，
 *       副屏 Presentation 既禁 HARDWARE 又禁软件层的坑在 {@code ClusterDisplayHelper} 里有实证）；</li>
 *   <li>禁 {@code ViewPropertyAnimator} / {@code View.animate()}：动效只用 {@link ValueAnimator}
 *       + {@link LinearInterpolator}，120ms；停车态跳过；一次最多一条动效在跑；</li>
 *   <li>{@code onDraw} 与各 {@code draw*} 方法零 {@code new}：所有 Paint / RectF / Path / String
 *       都由 {@link ClusterSkinRenderer} 在构造与状态缓存里提前持有；</li>
 *   <li>光晕、阴影、薄底板与车模位图全部由 {@link ClusterSkinRenderer} 在构造时一次性预建；
 *       尺寸变化与离窗只调非破坏性 release()，不 recycle 位图、不在下一帧重建；</li>
 *   <li>{@code onMeasure} 尺寸稳定、永不请求 {@code requestLayout}（避免 wrap_content 自激重排）。</li>
 * </ul>
 */
public class ClusterSkinView extends View {

    /** 动效时长：设计 §2.5 / 提示词指定的 120ms（LinearInterpolator 线性插值）。 */
    public static final long ANIM_DURATION_MS = 120L;
    public static final int MAX_VISIBLE_LANES = ClusterSkinGeometry.MAX_VISIBLE_LANES;

    private static final int ANIM_NONE = 0;
    private static final int ANIM_ARC = 1;
    private static final int ANIM_FADE = 2;
    private static final float PROGRESS_EPSILON = 0.0005f;

    private final ClusterSkinRenderer renderer;
    private final ValueAnimator animator = new ValueAnimator();
    private final LinearInterpolator interpolator = new LinearInterpolator();

    private ClusterSkinState state = ClusterSkinState.empty();
    private boolean dayMode = true;
    private boolean attached;
    private int activeAnimKind = ANIM_NONE;
    private float animFrom;
    private float animTo;

    // 屏幕当前呈现值：打断时从这里接着动，绝不闪回
    private float displayedProgress;
    private float cardFadeAlpha = 1f;
    private int cardFadeInMask = 0;

    private final ValueAnimator.AnimatorUpdateListener updateListener =
            new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    float fraction = ClusterSkinGeometry.clamp01(animation.getAnimatedFraction());
                    float value = animFrom + (animTo - animFrom) * interpolator.getInterpolation(fraction);
                    if (activeAnimKind == ANIM_ARC) {
                        displayedProgress = ClusterSkinGeometry.clamp01(value);
                    } else if (activeAnimKind == ANIM_FADE) {
                        cardFadeAlpha = ClusterSkinGeometry.clamp01(value);
                    }
                    invalidate();
                }
            };

    private final Animator.AnimatorListener endListener =
            new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (activeAnimKind == ANIM_ARC) {
                        displayedProgress = ClusterSkinGeometry.clamp01(animTo);
                    } else if (activeAnimKind == ANIM_FADE) {
                        cardFadeAlpha = 1f;
                        cardFadeInMask = 0;
                    }
                    activeAnimKind = ANIM_NONE;
                    invalidate();
                }
            };

    public ClusterSkinView(Context context) {
        super(context);
        this.renderer = new ClusterSkinRenderer(context.getResources());
        initAnimator();
    }

    public ClusterSkinView(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.renderer = new ClusterSkinRenderer(context.getResources());
        initAnimator();
    }

    public ClusterSkinView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        this.renderer = new ClusterSkinRenderer(context.getResources());
        initAnimator();
    }

    private void initAnimator() {
        animator.setDuration(ANIM_DURATION_MS);
        animator.setInterpolator(interpolator);
        animator.setFloatValues(0f, 1f);
        // 默认背景透明（View 默认无背景），显式关掉硬件层
        setWillNotDraw(false);
    }

    /** 供二期宿主挂载前判断副屏是否达到皮肤门槛（§4.2：小于 1024×600 不启用皮肤）。 */
    public static boolean isDisplaySupported(int displayWidthPx, int displayHeightPx) {
        return ClusterSkinGeometry.isDisplaySupported(displayWidthPx, displayHeightPx);
    }

    /** 当前快照（永不为 null；未喂数据时是各项走降级真值的空快照）。 */
    public ClusterSkinState getState() {
        return state;
    }

    public boolean isDayMode() {
        return dayMode;
    }

    /** 当前屏幕呈现的弧线比例（0~1，动画中间帧也在内，便于测试与调试核对）。 */
    public float getDisplayedSpeedFraction() {
        return displayedProgress;
    }

    /** 日夜档切换：换色板与预建日夜薄底/光晕，不重排、不动画。 */
    public void setDayMode(boolean dayMode) {
        boolean changed = this.dayMode != dayMode;
        this.dayMode = dayMode;
        renderer.setDayMode(dayMode);
        if (changed) {
            state = state.toBuilder().dayMode(dayMode).build();
            renderer.render(state);
        }
        cancelRunningAnimation();
        settleToTargets();
        invalidate();
    }

    /**
     * 喂入一帧不可变快照（纯 UI 数据，非车信号对象）：
     * 速度比例、卡位出现走 120ms 线性过渡；无变化时直接落定（但第一帧永远立即重绘，不空帧）。
     * 字符串格式化、单位拆分与路名限宽截断都在 render(state) 非绘制阶段完成。
     */
    public void render(ClusterSkinState next) {
        ClusterSkinState s = next == null ? ClusterSkinState.empty() : next;
        boolean dayChanged = s.isDayMode() != dayMode;
        if (dayChanged) {
            dayMode = s.isDayMode();
            renderer.setDayMode(dayMode);
        }
        int oldMask = ClusterSkinGeometry.cardVisibilityMask(state);
        int newMask = ClusterSkinGeometry.cardVisibilityMask(s);
        float targetProgress = s.getSpeedFraction();
        state = s;
        renderer.render(s);

        if (s.isParked() || dayChanged || !attached) {
            cancelRunningAnimation();
            settleToTargets();
        } else if (newMask != oldMask) {
            applyCardChangeTransition(oldMask, newMask, targetProgress);
        } else if (Math.abs(targetProgress - displayedProgress) > PROGRESS_EPSILON) {
            startArcTransition(targetProgress);
        }
        invalidate();
    }

    // ---------------- 生命周期与尺寸 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        cancelRunningAnimation();
        settleToTargets();
        renderer.release();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw || h != oldh) {
            renderer.release();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int defW = Math.round(ClusterSkinGeometry.BASE_WIDTH);
        int defH = Math.round(ClusterSkinGeometry.BASE_HEIGHT);
        int w = resolveDimension(widthMeasureSpec, defW);
        int h = resolveDimension(heightMeasureSpec, defH);
        setMeasuredDimension(w, h);
    }

    private static int resolveDimension(int spec, int defaultPx) {
        int mode = MeasureSpec.getMode(spec);
        return ClusterSkinGeometry.stableMeasureSize(
                MeasureSpec.getSize(spec), mode == MeasureSpec.EXACTLY,
                mode == MeasureSpec.AT_MOST, defaultPx);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (canvas == null || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        // drawFrame 内部做逻辑画布 translate/scale 并成对 restore，全部复用预建对象
        renderer.drawFrame(canvas, state, displayedProgress, cardFadeInMask, cardFadeAlpha);
    }

    // ---------------- 单动效状态机（ValueAnimator + LinearInterpolator，120ms） ----------------

    /** 卡位显隐变化：消失立即撤；出现的那几张卡整体做 120ms alpha 淡入，弧直接落到目标值避免并发。 */
    private void applyCardChangeTransition(int oldMask, int newMask, float targetProgress) {
        cancelRunningAnimation();
        int appearing = newMask & ~oldMask;
        displayedProgress = targetProgress;
        cardFadeAlpha = 1f;
        cardFadeInMask = 0;
        if (appearing != 0) {
            startTransition(ANIM_FADE, 0f, 1f, appearing);
        }
    }

    private void startArcTransition(float targetProgress) {
        cancelRunningAnimation();
        startTransition(ANIM_ARC, displayedProgress, targetProgress, 0);
    }

    private void startTransition(int kind, float from, float to, int fadeMask) {
        activeAnimKind = kind;
        animFrom = ClusterSkinGeometry.clamp01(from);
        animTo = ClusterSkinGeometry.clamp01(to);
        cardFadeInMask = fadeMask;
        cardFadeAlpha = fadeMask != 0 ? 0f : 1f;
        animator.removeAllUpdateListeners();
        animator.removeAllListeners();
        animator.addUpdateListener(updateListener);
        animator.addListener(endListener);
        animator.start();
    }

    private void cancelRunningAnimation() {
        animator.removeAllUpdateListeners();
        animator.removeAllListeners();
        if (activeAnimKind != ANIM_NONE) {
            animator.cancel();
        }
        activeAnimKind = ANIM_NONE;
    }

    private void settleToTargets() {
        displayedProgress = state.getSpeedFraction();
        cardFadeAlpha = 1f;
        cardFadeInMask = 0;
    }
}
