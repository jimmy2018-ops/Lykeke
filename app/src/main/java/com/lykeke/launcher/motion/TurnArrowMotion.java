package com.lykeke.launcher.motion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 转向箭头旋转（motion 层）：换向时取<b>最短路径</b>转到目标角度，不整圈绕回。
 *
 * <p><b>为什么记「已显示角度」而不是直接用 {@link View#getRotation}</b>：旋转角会被
 * 归一化到 -180~180，直行（0°）→ 掉头（180°）这种跨半圈的情况，
 * 按归一化后的值算差值会走成半圈、再往回转时又会绕远。本类把「箭头当前指向」
 * 记成一份单调累加的累计角度，差值始终落在 -180~180 之间，因此永远是最短路径。</p>
 *
 * <p><b>同一动作重复下发不重播</b>：目标角度与已显示角度一致时直接返回，
 * 高德 1 秒 1 包的重复引导不会让箭头反复抽动。</p>
 *
 * <p><b>降级</b>：{@link MotionGate#canAnimate()} 为 false 时直接
 * {@code setRotation(targetDegrees)}，不做过渡。</p>
 *
 * <p><b>不驻留</b>：动画结束或被打断即清掉标记，视图摘挂时收口到目标角度。</p>
 */
public final class TurnArrowMotion {

    /** 一整圈的角度。 */
    private static final float FULL_TURN = 360f;

    /** 半圈：超过它就走另一侧。 */
    private static final float HALF_TURN = 180f;

    private TurnArrowMotion() {
    }

    /**
     * 把箭头转到目标角度（最短路径）。
     *
     * @param arrow         箭头视图；为 null 时忽略
     * @param targetDegrees 目标角度（0 = 直行，正数顺时针）；超出 0~360 会先归一化
     */
    public static void turnTo(View arrow, float targetDegrees) {
        if (arrow == null) {
            return;
        }
        float target = normalize(targetDegrees);
        Turn running = turnOf(arrow);
        if (running != null) {
            if (Math.abs(running.target - target) < 0.01f) {
                return;                       // 同一个动作重复下发：不重播
            }
            running.finish();                 // 换动作：先落定上一段，不叠第二段
        } else if (Math.abs(normalize(arrow.getRotation()) - target) < 0.01f) {
            return;                           // 已经指着目标方向
        }
        if (!MotionGate.canAnimate()) {
            arrow.setRotation(target);        // 降级：直接落终态
            return;
        }
        new Turn(arrow, target).start();
    }

    /** 停掉该箭头上的旋转并落定到目标角度；重复调用安全。 */
    public static void cancel(View arrow) {
        Turn running = arrow == null ? null : turnOf(arrow);
        if (running != null) {
            running.finish();
        }
    }

    private static Turn turnOf(View arrow) {
        Object tag = arrow.getTag(R.id.tag_motion_turn);
        return tag instanceof Turn ? (Turn) tag : null;
    }

    /** 归一到 0~360，负数绕回正区间。 */
    private static float normalize(float degrees) {
        float value = degrees % FULL_TURN;
        return value < 0f ? value + FULL_TURN : value;
    }

    /** 从 from 到 to 的最短路径增量，落在 -180~180（含 180 走正向）。 */
    static float shortestDelta(float from, float to) {
        float delta = normalize(to - from);
        return delta > HALF_TURN ? delta - FULL_TURN : delta;
    }

    /** 一次旋转：从当前显示角度沿最短路径走到目标角度。 */
    private static final class Turn implements View.OnAttachStateChangeListener {

        private final View host;
        private final float target;
        private ObjectAnimator animator;
        private boolean finished;

        Turn(View host, float target) {
            this.host = host;
            this.target = target;
        }

        void start() {
            float from = host.getRotation();
            float end = from + shortestDelta(from, target);
            host.setTag(R.id.tag_motion_turn, this);
            host.addOnAttachStateChangeListener(this);
            ObjectAnimator a = ObjectAnimator.ofFloat(host, View.ROTATION, from, end);
            a.setDuration(MotionGate.scaleDuration(MotionSpec.DURATION_BASE_MS));
            a.setInterpolator(MotionEasing.standard());
            a.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    finish();
                }
            });
            animator = a;
            a.start();
        }

        /** 收尾：停动画、落到目标角度、清标记。重复调用无副作用。 */
        void finish() {
            if (finished) {
                return;                       // cancel 会回调 onAnimationEnd，防重入
            }
            finished = true;
            ObjectAnimator a = animator;
            animator = null;
            if (a != null) {
                a.cancel();
            }
            host.setRotation(target);         // 落定到归一化后的角度，方向不变
            host.removeOnAttachStateChangeListener(this);
            host.setTag(R.id.tag_motion_turn, null);
        }

        @Override
        public void onViewAttachedToWindow(View v) {
            // 无需处理：旋转只在 start 时起一次，重新挂载不续播
        }

        @Override
        public void onViewDetachedFromWindow(View v) {
            finish();                         // 页面销毁：落定角度，不留半截旋转
        }
    }
}
