package com.lykeke.launcher.music;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.view.View;

/**
 * 歌词行切换回弹动画（UI 表现层）。
 *
 * <p>切到新歌词行时用 {@link ValueAnimator} 给歌词行做一个 360ms 的
 * scaleX/scaleY 回弹（1→1→0.97→1 的「扑通落下再坐定」），并配合 amplitude
 * 做一段竖向回落（翻译行从抬高处随动画归位），让歌词切换更有层次。
 *
 * <p>缓动走 cubic-out（1-(1-t)³），用 {@link TimeInterpolator} 纯 Java 实现，
 * 不依赖 API 21+ 的 PathInterpolator。整体 API 11+，API 19 完全可用。
 *
 * <p>本类为歌词切换动画的<b>独立实现</b>：只对外暴露 360ms / cubic-out / 32dp
 * 这些行为参数，插值与驱动全部自研。
 */
public final class LyricSettleAnimator {

    /** 动画时长（毫秒）。 */
    public static final int DEFAULT_DURATION_MS = 360;
    /** 名义振幅（dp），作为回弹幅度的标度来源。 */
    public static final float DEFAULT_AMPLITUDE_DP = 32f;
    /** 回弹最低缩放（坐定前的「扑通」）。 */
    public static final float MIN_SCALE = 0.97f;

    /** 工厂接口，仅用于单测注入假动画对象，产品路径保持原生 {@link ValueAnimator}。 */
    interface ValueAnimatorFactory {
        ValueAnimator ofFloat(float... values);
    }

    private LyricSettleAnimator() {
    }

    /** 给 {@code view} 做歌词行回弹动画；view 为 null 时返回 null（不崩溃）。 */
    public static ValueAnimator play(View view) {
        return play(view, new ValueAnimatorFactory() {
            @Override
            public ValueAnimator ofFloat(float... values) {
                return ValueAnimator.ofFloat(values);
            }
        });
    }

    /** {@link #play(View)} 的注入版：spec 用假工厂验证装配，产品路径走默认工厂。 */
    static ValueAnimator play(View view, ValueAnimatorFactory factory) {
        if (view == null || factory == null) {
            return null;
        }
        float amplitudePx = amplitudePx(densityOf(view));
        ValueAnimator anim = factory.ofFloat(settleFrames());
        if (anim == null) {
            return null;
        }
        anim.setDuration(DEFAULT_DURATION_MS);
        anim.setInterpolator(new CubicOutInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                final float scale = (Float) a.getAnimatedValue();
                view.setScaleX(scale);
                view.setScaleY(scale);
                float settled = 1f - a.getAnimatedFraction();
                view.setTranslationY(-amplitudePx * settled * settled);
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator a) {
                view.setScaleX(1f);
                view.setScaleY(1f);
                view.setTranslationY(0f);
                view.invalidate();
            }
        });
        anim.start();
        return anim;
    }

    /** 「坐定」回弹关键帧：抬平→微抬→扑通→归位。 */
    public static float[] settleFrames() {
        return new float[]{1f, 1f, MIN_SCALE, 1f};
    }

    /** 名义振幅按 density 换算成像素。 */
    public static float amplitudePx(float density) {
        return density * DEFAULT_AMPLITUDE_DP;
    }

    /** cubic-out 缓动：1-(1-t)³。 */
    public static float cubicOut(float t) {
        float x = 1f - t;
        return 1f - x * x * x;
    }

    private static float densityOf(View view) {
        if (view == null) {
            return 1f;
        }
        android.content.res.Resources resources = view.getResources();
        if (resources == null) {
            return 1f;
        }
        android.util.DisplayMetrics metrics = resources.getDisplayMetrics();
        if (metrics == null) {
            return 1f;
        }
        return metrics.density;
    }

    /** cubic-out 插值器（纯 Java，API 1 可用）。 */
    static final class CubicOutInterpolator implements TimeInterpolator {
        @Override
        public float getInterpolation(float input) {
            return cubicOut(input);
        }
    }
}