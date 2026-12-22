package com.lykeke.launcher.motion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>派单要求「用可注入的假 gate 或断言终态字段」。这里走第二条路：
 * {@code applyReveal / applyConceal} 收一个显式的 {@code animate} 布耳，
 * 生产路径传 {@link MotionGate#canAnimate()}，单测直接传 {@code false} 走降级分支。
 * 这样不必改 {@code MotionGate} 的静态实现（那是全工程共用的总开关）。
 *
 * 于是这两个方法各多一个 {@code shift}。三条硬约束的实现一行没动，
 * 既有断言全部原样保留。
 *
 * <p>转场档（{@code revealVertical / concealVertical}）同理：公有方法内部读
 * {@link MotionGate#canAnimate()}，JVM 单测里 scale 默认 1f → 走动画分支 →
 * {@code ObjectAnimator} 是桩 → NPE。所以这两个公有方法改委托到包私有钩子
 * {@code applyRevealVertical / applyConcealVertical}，单测显式传 {@code false}。
 *
 * <p>android.view.View 在 JVM 上是桩（{@code returnDefaultValues = true}）：
 * {@code getVisibility()} 恒返回 0（= VISIBLE），{@code getTag} 恒返回 null。
 * 所以断言分两层：
 * <ol>
 *   <li><b>状态机层</b>——读 {@link OverlayRevealMotion.State} 自己的 phase 字段，
 *       这条完全可测；</li>
 *   <li><b>视图层</b>——断言「降级时不建动画」（{@code animating()} 恒 false），
 *       真机的 setVisibility / 透明度行为由 API 19 模拟器截图覆盖。</li>
 * </ol>
 */
public class OverlayRevealMotionTest {

    /**
     * 位移档入参（像素）：{@code applyReveal / applyConceal} 的 shift。
     *
     * 纯逻辑用例不关心真实像素数，故取一个与 6dp 无关的值，才能证明代码没把 6dp 写回内部。
     */
    private static final float LIFT = 18f;

    private View container;
    private View scrim;
    private View panel;

    @Before
    public void setUp() {
        container = new View(null);
        scrim = new View(null);
        panel = new View(null);
    }

    // ---------------- 规格：参数全部复用 MotionSpec，不新增数字 ----------------

    @Test
    public void specReusesTheExistingMotionNumbers() {
        assertEquals("时长必须复用既有档位，不新增数字", 160, MotionSpec.DURATION_BASE_MS);
        assertEquals("上浮必须复用入场位移", 6, MotionSpec.LIFT_DP);
        assertNotNull("插值必须来自 MotionEasing", MotionEasing.standard());
    }

    // ---------------- 降级：canAnimate()==false 直接落终态 ----------------

    @Test
    public void revealWithoutAnimationLandsOnTheShownStateImmediately() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);

        OverlayRevealMotion.applyReveal(state, scrim, panel, LIFT, false);

        assertTrue("降级后必须已是展开态", state.shown());
        assertFalse("降级不许留动画在跑", state.animating());
    }

    @Test
    public void concealWithoutAnimationLandsOnTheHiddenStateImmediately() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);
        OverlayRevealMotion.applyReveal(state, scrim, panel, LIFT, false);

        OverlayRevealMotion.applyConceal(state, scrim, panel, LIFT, null, false);

        assertFalse("降级后必须已是收起态", state.shown());
        assertFalse("降级不许留动画在跑", state.animating());
    }

    @Test
    public void concealRunsTheAfterHiddenCallbackOnTheDegradedPath() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);
        OverlayRevealMotion.applyReveal(state, scrim, panel, LIFT, false);
        final boolean[] ran = {false};

        OverlayRevealMotion.applyConceal(state, scrim, panel, LIFT, new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        }, false);

        assertTrue("收口回调必须被执行，业务状态不能在降级路径上漏掉", ran[0]);
    }

    @Test
    public void concealWithoutPriorRevealStillRunsTheCallback() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);
        final boolean[] ran = {false};

        // 从没展开过就要求收起：State 初始就是 HIDDEN
        OverlayRevealMotion.applyConceal(state, scrim, panel, LIFT, new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        }, false);

        assertTrue(ran[0]);
        assertFalse(state.shown());
    }

    // ---------------- 重入：连续开合先打断 ----------------

    @Test
    public void revealTwiceDoesNotStackTwoAnimations() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);

        OverlayRevealMotion.applyReveal(state, scrim, panel, LIFT, false);
        OverlayRevealMotion.applyReveal(state, scrim, panel, LIFT, false);

        assertTrue(state.shown());
        assertFalse("同一容器连续展开只留一段", state.animating());
    }

    @Test
    public void openThenCloseThenOpenEndsShown() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);

        OverlayRevealMotion.applyReveal(state, scrim, panel, LIFT, false);
        OverlayRevealMotion.applyConceal(state, scrim, panel, LIFT, null, false);
        assertFalse(state.shown());

        OverlayRevealMotion.applyReveal(state, scrim, panel, LIFT, false);
        assertTrue("再来一次仍能正常展开", state.shown());
        assertFalse(state.animating());
    }

    // ---------------- 边界 ----------------

    @Test
    public void nullContainerIsToleratedEverywhere() {
        assertNull(OverlayRevealMotion.stateOf(null));
        OverlayRevealMotion.reveal(null, scrim, panel);      // 不抛即通过
        OverlayRevealMotion.conceal(null, scrim, panel, null);
        OverlayRevealMotion.cancel(null);
    }

    @Test
    public void cancelOnAFreshContainerIsANoOp() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);
        OverlayRevealMotion.cancel(container);
        assertFalse(state.shown());
        assertFalse(state.animating());
    }

    @Test
    public void revealAndConcealTolerateMissingScrimOrPanel() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);

        OverlayRevealMotion.applyReveal(state, null, null, LIFT, false);
        assertTrue("缺遮罩/面板时仍要落展开态", state.shown());

        OverlayRevealMotion.applyConceal(state, null, null, LIFT, null, false);
        assertFalse(state.shown());
    }

    // ---------------- 遮罩静息透明度 ----------------

    @Test
    public void scrimRestAlphaFallsBackToOpaqueWhenUnreadable() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);

        // JVM 桩 View 的 getAlpha() 返回 0；规格要求「0 → 当前值」，
        // 读到 0 时按不透明处理，否则淡入会从 0 走到 0（等于没动）
        assertEquals(1f, state.restAlpha(scrim), 0.0001f);
    }

    @Test
    public void scrimRestAlphaIsStableAcrossRepeatedReads() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);
        float first = state.restAlpha(scrim);
        assertEquals("首次读数后固定，打断时不能把中间值当终值", first,
                state.restAlpha(scrim), 0.0001f);
    }


    @Test
    public void revealVerticalWithoutAnimationLandsOnTheShownStateImmediately() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);

        // 走包私有钩子并显式注入 animate=false：JVM 单测的 scale 默认 1f，
        // 公有 revealVertical 会经 MotionGate.canAnimate() 走动画分支，
        // 而 ObjectAnimator / AnimatorSet 在 JVM 上是桩（NPE），只能测降级路径
        OverlayRevealMotion.applyRevealVertical(state, scrim, panel, false);

        assertTrue("转场档也必须落展开态", state.shown());
        assertFalse("降级不许留动画在跑", state.animating());
    }

    @Test
    public void concealVerticalWithoutAnimationRunsTheAfterHiddenCallback() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);
        OverlayRevealMotion.applyRevealVertical(state, scrim, panel, false);
        final boolean[] ran = {false};

        OverlayRevealMotion.applyConcealVertical(state, scrim, panel, new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        }, false);

        assertTrue("收口回调必须被执行，业务状态不能在转场路径上漏掉", ran[0]);
        assertFalse("收完后必须是收起态", state.shown());
    }

    @Test
    public void verticalConcealWithoutPriorRevealStillRunsTheCallback() {
        OverlayRevealMotion.State state = OverlayRevealMotion.stateOf(container);
        final boolean[] ran = {false};

        // 与浮层档同一条兜底：从没展开过就收起，回调仍要跑
        OverlayRevealMotion.applyConcealVertical(state, scrim, panel, new Runnable() {
            @Override
            public void run() {
                ran[0] = true;
            }
        }, false);

        assertTrue("转场档收起回调不能漏", ran[0]);
        assertFalse(state.shown());
        assertFalse(state.animating());
    }

    @Test
    public void transitionPathToleratesNullContainer() {
        // 不抛即通过：转场档与浮层档共用同一套 null 兜底
        OverlayRevealMotion.revealVertical(null, scrim, panel);
        OverlayRevealMotion.concealVertical(null, scrim, panel, null);
        OverlayRevealMotion.applyRevealVertical(null, scrim, panel, false);
        OverlayRevealMotion.applyConcealVertical(null, scrim, panel, null, false);
    }
}
