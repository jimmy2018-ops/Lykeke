package com.lykeke.launcher.motion;

import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;

/**
 * 插值器工厂（motion 层）：克制档只用<b>无回弹</b>的减速曲线。
 *
 * <p>不做 {@code OvershootInterpolator} / {@code AnticipateInterpolator} 这类带回弹的曲线：
 * 老车机掉帧时回弹看起来就像卡顿，用户已明确否决。</p>
 */
public final class MotionEasing {

    private MotionEasing() {
    }

    /** 常规减速：按压、卡片入场这类短促动作。 */
    public static Interpolator standard() {
        return new DecelerateInterpolator(1.5f);
    }

    /** 长尾减速：模式切换这类大位移动作，收口更软。 */
    public static Interpolator softOut() {
        return new DecelerateInterpolator(2.0f);
    }
}
