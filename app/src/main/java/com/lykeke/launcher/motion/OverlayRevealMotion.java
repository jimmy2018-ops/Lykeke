package com.lykeke.launcher.motion;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.view.View;

import com.lykeke.launcher.R;

import java.util.ArrayList;
import java.util.List;

/**
 * 浮层开合（motion 层）：遮罩淡入淡出 + 面板上浮，规格见 {@code docs/动效层架构.md} §2.1。
 *
 * <p>应用抽屉、Dock「更多」菜单、设计器覆盖层三处同构（遮罩 + 面板），故收口成一个类，
 * 不写三份。参数全部取自 {@link MotionSpec}：时长 {@code DURATION_BASE_MS}、
 * 上浮 {@code LIFT_DP}、插值 {@link MotionEasing#standard()}，本类不新增任何数字。</p>
 *
 * <p><b>三条硬约束</b>（规格原文，违反即打回）：</p>
 * <ol>
 *   <li><b>焦点不等动画</b>：{@link #reveal} 先置 VISIBLE 并 {@code requestFocus()}，
 *       再起动画——无触摸屏车机在 160ms 内按方向键必须立刻有反应。</li>
 *   <li><b>收起等动画完</b>：{@link #conceal} 只在动画结束后才 {@code setVisibility(GONE)}，
 *       否则面板瞬间消失、只剩遮罩在淡，看着像闪一下。</li>
 *   <li><b>重入先打断</b>：同一容器连续开合，先收口上一段再起下一段，不留半透明遮罩。</li>
 * </ol>
 *
 * <p><b>无状态</b>：类本身不持字段；一段动画的记录挂在容器的
 * {@code tag_motion_overlay} 上（与 {@link TurnArrowMotion} / {@link NumberRollMotion}
 * 同一惯例），随视图一起销毁，不跨页面留存。</p>
 *
 * <p><b>降级</b>：{@link MotionGate#canAnimate()} 为 false 时直接落终态，
 * 不做过渡（与其余动效口径一致）。</p>
 */
public final class OverlayRevealMotion {

    /** 静止且不可见。 */
    static final int PHASE_HIDDEN = 0;

    /** 可见（可能是动画中）。 */
    static final int PHASE_SHOWN = 1;

    /** 遮罩读不到透明度时的回落档：按「完全不透明」处理，不让淡入从 0 走到 0。 */
    private static final float DEFAULT_SCRIM_ALPHA = 1f;

    private OverlayRevealMotion() {
    }

    /**
     * 展开浮层：遮罩淡入 + 面板从下方 6dp 浮到位。
     *
     * @param container 浮层容器，开合状态记在它的 tag 上
     * @param scrim     遮罩；为 null 时跳过淡入（如设计器覆盖层自己画遮罩）
     * @param panel     面板；为 null 时跳过上浮
     */
    public static void reveal(View container, View scrim, View panel) {
        applyReveal(stateOf(container), scrim, panel, liftPx(container), MotionGate.canAnimate());
    }

    /**
     * 收起浮层：遮罩淡出 + 面板下沉，<b>动画结束后</b>才置 GONE。
     *
     * @param container   浮层容器
     * @param scrim       遮罩；为 null 时跳过淡出
     * @param panel       面板；为 null 时跳过下沉
     * @param afterHidden 收口回调，在置 GONE 之后执行；可为 null
     */
    public static void conceal(View container, View scrim, View panel, Runnable afterHidden) {
        applyConceal(stateOf(container), scrim, panel, liftPx(container), afterHidden,
                MotionGate.canAnimate());
    }

    /**
     * 转场展开：遮罩淡入 + 面板自下方整屏滑入（距离 = 面板高度）。仅应用抽屉用。
     *
     * <p>与 {@link #reveal} 的唯一区别是位移档：全屏面板压到 6dp 看不出方向、只会觉得「闪了一下」，
     * 故按 {@code docs/动效层架构.md} §2.1.1 / §4 的转场档走整屏位移，时长与插值不变，
     * 三条硬约束（焦点先置位、收起等动画完、重入先打断）一处不少。</p>
     */
    public static void revealVertical(View container, View scrim, View panel) {
        applyRevealVertical(stateOf(container), scrim, panel, MotionGate.canAnimate());
    }

    /** 转场收起：遮罩淡出 + 面板向下整屏滑出，动画结束后才置 GONE。仅应用抽屉用。 */
    public static void concealVertical(View container, View scrim, View panel, Runnable afterHidden) {
        applyConcealVertical(stateOf(container), scrim, panel, afterHidden, MotionGate.canAnimate());
    }

    /** 立即打断该容器上的动画并落终态；重复调用安全。 */
    public static void cancel(View container) {
        State state = stateOf(container);
        if (state != null) {
            state.stop();
        }
    }

    // ---------------- 内部：两条路径（动画 / 降级） ----------------

    /**
     * 展开的实现。
     *
     * @param shift   面板起手的纵向位移（像素）：浮层入场档传 6dp，转场档传面板高度
     * @param animate {@link MotionGate#canAnimate()} 的结果；单测可注入 false 走降级分支
     */
    static void applyReveal(State state, View scrim, View panel, float shift, boolean animate) {
        if (state == null) {
            return;
        }
        state.stop();                       // 约束 3：上一段先收口
        state.scrim = scrim;
        state.panel = panel;
        state.phase = PHASE_SHOWN;
        state.afterHidden = null;
        state.container.setVisibility(View.VISIBLE);
        show(scrim);
        show(panel);
        // 约束 1：动画开始前就把焦点交出去
        state.container.requestFocus();
        float rest = state.restAlpha(scrim);
        if (!animate) {
            landShown(state, rest);         // 降级：直接落终态，不留半截
            return;
        }
        Animator animator = combine(revealParts(scrim, panel, rest, shift));
        if (animator == null) {
            landShown(state, rest);
            return;
        }
        state.start(animator);
    }

    /**
     * 转场展开的实现：转场档只是把位移换成面板高度，其余与 {@link #applyReveal} 逐条一致。
     *
     * <p>存在的理由与 {@code applyReveal} 相同：JVM 单测无 Robolectric，只能显式传
     * {@code animate=false} 走降级分支。公有 {@link #revealVertical} 委托到这里，
     * 位移只算一处（{@link #slidePx}），不复制 {@code applyReveal} 的体。</p>
     *
     * @param animate {@link MotionGate#canAnimate()} 的结果；单测可注入 false 走降级分支
     */
    static void applyRevealVertical(State state, View scrim, View panel, boolean animate) {
        View container = state == null ? null : state.container;
        applyReveal(state, scrim, panel, slidePx(container, panel), animate);
    }

    /** 收起的实现；{@code animate} 为 false 时立刻置 GONE 并执行收口。 */
    static void applyConceal(State state, View scrim, View panel, float shift, Runnable afterHidden,
                             boolean animate) {
        if (state == null) {
            if (afterHidden != null) {
                afterHidden.run();
            }
            return;
        }
        state.scrim = scrim;
        state.panel = panel;
        if (state.phase == PHASE_HIDDEN && state.running == null) {
            landHidden(state, afterHidden); // 已经是收起态：不重播，只收口
            return;
        }
        state.stop();                       // 约束 3：正在展开也要先打断
        state.phase = PHASE_HIDDEN;
        state.afterHidden = afterHidden;
        if (!animate || state.container.getVisibility() != View.VISIBLE) {
            landHidden(state, afterHidden); // 降级 / 已经不在屏上：直接落终态
            return;
        }
        Animator animator = combine(concealParts(scrim, panel, state.restAlpha(scrim), shift));
        if (animator == null) {
            landHidden(state, afterHidden);
            return;
        }
        state.start(animator);
    }

    /**
     * 转场收起的实现：转场档只是把位移换成面板高度，其余与 {@link #applyConceal} 逐条一致。
     *
     * <p>公有 {@link #concealVertical} 委托到这里；单测传 {@code animate=false} 走降级分支，
     * 断言「回调必执行 / 收起态落位」两条，与浮层档共用同一套终态逻辑。</p>
     *
     * @param animate {@link MotionGate#canAnimate()} 的结果；单测可注入 false 走降级分支
     */
    static void applyConcealVertical(State state, View scrim, View panel, Runnable afterHidden,
                                     boolean animate) {
        View container = state == null ? null : state.container;
        applyConceal(state, scrim, panel, slidePx(container, panel), afterHidden, animate);
    }

    // ---------------- 内部：终态 ----------------

    /** 展开终态：面板块在位、遮罩到当前档、容器可见。 */
    static void landShown(State state, float rest) {
        state.container.setVisibility(View.VISIBLE);
        if (state.scrim != null) {
            state.scrim.setAlpha(rest);
        }
        if (state.panel != null) {
            state.panel.setTranslationY(0f);
        }
    }

    /** 收起终态：<b>这里才</b>置 GONE，然后跑业务收口。 */
    static void landHidden(State state, Runnable afterHidden) {
        if (state.scrim != null) {
            state.scrim.setAlpha(state.restAlpha(state.scrim));
        }
        if (state.panel != null) {
            state.panel.setTranslationY(0f);
        }
        state.container.setVisibility(View.GONE);
        state.afterHidden = null;
        if (afterHidden != null) {
            afterHidden.run();
        }
    }

    // ---------------- 内部：动画装配 ----------------

    /** 展开动画：遮罩 0 → 当前档，面板 6dp → 0。 */
    private static List<Animator> revealParts(View scrim, View panel, float rest, float lift) {
        List<Animator> parts = new ArrayList<Animator>(2);
        if (scrim != null) {
            scrim.setAlpha(0f);
            parts.add(ObjectAnimator.ofFloat(scrim, View.ALPHA, 0f, rest));
        }
        if (panel != null) {
            panel.setTranslationY(lift);
            parts.add(ObjectAnimator.ofFloat(panel, View.TRANSLATION_Y, lift, 0f));
        }
        return parts;
    }

    /** 收起动画：遮罩当前档 → 0，面板 0 → 6dp。 */
    private static List<Animator> concealParts(View scrim, View panel, float rest, float lift) {
        List<Animator> parts = new ArrayList<Animator>(2);
        if (scrim != null) {
            parts.add(ObjectAnimator.ofFloat(scrim, View.ALPHA, rest, 0f));
        }
        if (panel != null) {
            parts.add(ObjectAnimator.ofFloat(panel, View.TRANSLATION_Y, 0f, lift));
        }
        return parts;
    }

    /**
     * 把两块拼成一段：时长与插值逐块下发（{@code AnimatorSet} 的时长不会顶替子动画的，
     * 只设外层会变成「外层 160ms、子动画各跑 300ms」）。没有可动目标时返回 null。
     */
    private static Animator combine(List<Animator> parts) {
        if (parts.isEmpty()) {
            return null;
        }
        long duration = MotionGate.scaleDuration(MotionSpec.DURATION_BASE_MS);
        for (Animator part : parts) {
            part.setDuration(duration);
            part.setInterpolator(MotionEasing.standard());
        }
        if (parts.size() == 1) {
            return parts.get(0);
        }
        AnimatorSet set = new AnimatorSet();
        set.playTogether(parts);
        return set;
    }

    private static void show(View view) {
        if (view != null) {
            view.setVisibility(View.VISIBLE);
        }
    }

    /** 6dp 换算成像素；视图没有 resources 时按 0 处理（只在动画路径调用）。 */
    private static float liftPx(View container) {
        if (container == null || container.getResources() == null) {
            return 0f;
        }
        return MotionSpec.LIFT_DP * container.getResources().getDisplayMetrics().density;
    }

    /**
     * 转场滑入距离：优先面板自身高度；面板还没量过（叠加层 GONE、首次打开）时逐级回落
     * 到容器高度、根视图高度；全为 0 时按 0 处理（照常跑 160ms 遮罩淡入，不做半截动画）。
     */
    private static float slidePx(View container, View panel) {
        int height = heightOf(panel);
        if (height <= 0) {
            height = heightOf(container);
        }
        if (height <= 0) {
            height = heightOf(container == null ? null : container.getRootView());
        }
        return Math.max(height, 0);
    }

    /** 视图当前高度；null 或还没量过时为 0。 */
    private static int heightOf(View view) {
        return view == null ? 0 : view.getHeight();
    }

    // ---------------- 内部：每个容器一段记录 ----------------

    /** 取（必要时建）容器的开合记录；container 为 null 时返回 null。 */
    static State stateOf(View container) {
        if (container == null) {
            return null;
        }
        Object tag = container.getTag(R.id.tag_motion_overlay);
        if (tag instanceof State) {
            return (State) tag;
        }
        State state = new State(container);
        container.setTag(R.id.tag_motion_overlay, state);
        return state;
    }

    /**
     * 一个容器上的开合记录。
     *
     * <p>存在的唯一理由是「连续开合要能打断上一段」（约束 3），顺带让单测能断言终态；
     * 随容器 tag 一起回收，不驻留进程。</p>
     */
    static final class State {

        final View container;

        View scrim;
        View panel;
        int phase = PHASE_HIDDEN;
        Animator running;
        Runnable afterHidden;

        /** 遮罩的静息透明度；0 表示还没量过。 */
        private float restAlpha;

        State(View container) {
            this.container = container;
        }

        /** 打断正在跑的一段并落终态；没有在跑的则什么都不做。 */
        void stop() {
            Animator animator = running;
            running = null;
            if (animator != null) {
                animator.cancel();          // cancel 会回调 onAnimationEnd，靠 running==null 防重入
            }
            if (phase == PHASE_SHOWN) {
                landShown(this, restAlpha(scrim));
            } else {
                landHidden(this, afterHidden);
            }
        }

        /** 起一段动画，结束后落 phase 对应的终态。 */
        void start(final Animator animator) {
            running = animator;
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (running != animation) {
                        return;             // 已被 stop()/下一段顶掉，不再落终态
                    }
                    running = null;
                    if (phase == PHASE_SHOWN) {
                        landShown(State.this, restAlpha(scrim));
                    } else {
                        landHidden(State.this, afterHidden);
                    }
                }
            });
            animator.start();
        }

        /** 遮罩的静息透明度：首次读数后固定，避免打断时把中间值当成终值。 */
        float restAlpha(View target) {
            if (restAlpha <= 0f) {
                float current = target == null ? DEFAULT_SCRIM_ALPHA : target.getAlpha();
                restAlpha = current > 0f ? current : DEFAULT_SCRIM_ALPHA;
            }
            return restAlpha;
        }

        /** 当前是否可见（供调用方与单测读终态）。 */
        boolean shown() {
            return phase == PHASE_SHOWN;
        }

        /** 当前是否有动画在跑。 */
        boolean animating() {
            return running != null;
        }
    }
}
