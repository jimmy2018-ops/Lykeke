package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>修的是什么</b>：用户实报「桌宠外圈扩散动画不完整」。真因是一条纯算术——
 * 视图内切圆只有短边的一半（{@code 0.5}），而柔光画到核心半径的 2.60 倍。
 * 上一版 {@code CORE_SCALE = 0.34}，于是柔光半径是 {@code 0.34 × 2.60 = 0.884}，
 * <b>超过一半近一倍</b>：柔光与扩散环从第一帧起就在视图外，屏幕上只剩一颗核心圆。
 *
 * <p>修法：{@code CORE_SCALE} 从 {@link SelfDrawnPetSkin#GLOW_OUTER_RATIO} 反算，
 * 容器尺寸再从 {@code CORE_SCALE} 反算（{@code PetBubble}）。两个数不再各写一份。
 *
 * <p>本类只碰纯常量与 {@code radius()}（{@code resize} 是纯算术，不碰 Canvas），
 * 因此能在 JVM 里逐值钉死。
 */
public class PetFitTest {

    /** 640dp 档的工具球直径（{@code @dimen/float_ball_size = 20.9dp} @320dpi → 42px）。 */
    private static final int BALL_PX = 42;

    /** 桌宠核心相对工具球的放大倍数（与 {@code PetBubble.CORE_SCALE_VS_BALL} 同值）。 */
    private static final float CORE_VS_BALL = 1.7f;

    /** 核心占工具球的比例（与 {@code PetBubble.CORE_OF_BALL} 同值）。 */
    private static final float CORE_OF_BALL = 0.34f;

    // ---------------- 核心半径 ----------------

    /** 核心仍然是「正圆的一半比例」，落在视图内且留有余量。 */
    @Test
    public void coreRadiusAlwaysFitsInsideTheView() {
        SelfDrawnPetSkin skin = new SelfDrawnPetSkin(PetPalette.fallback());
        for (int size = 40; size <= 400; size += 37) {
            skin.resize(size, size);
            float r = skin.radius();
            assertTrue("边长 " + size + " 的核心半径为 0", r > 0f);
            assertTrue("边长 " + size + " 的核心越出视图（r=" + r + "）", r < size / 2f);
        }
    }

    // ---------------- 最外层图形（柔光 / 扩散环） ----------------

    /**
     * 核心乘最外层比例后必须落进内切圆——这就是「扩散动画不再被方框裁剪」。
     *
     * <p>改动前这里会失败：{@code 0.34 × 2.60 = 0.884 > 0.5}。
     */
    @Test
    public void outermostGlowStaysInsideTheInscribedCircle() {
        float reach = SelfDrawnPetSkin.CORE_SCALE * SelfDrawnPetSkin.GLOW_OUTER_RATIO;
        assertTrue("柔光半径 " + reach + " 越出内切圆 0.5", reach <= 0.5f);
        assertTrue("柔光还得露得出来（不能被缩没了）", reach > 0.4f);
    }

    /** 扩散环的终点必须落在柔光之内，否则环消失时仍在顶边。 */
    @Test
    public void pulseRingEndsInsideTheGlow() {
        assertTrue("环终点不该比柔光更外",
                SelfDrawnPetSkin.ALERT_RING_END <= SelfDrawnPetSkin.GLOW_OUTER_RATIO);
        assertTrue("环要有可见的扩散范围", SelfDrawnPetSkin.ALERT_RING_END
                > SelfDrawnPetSkin.ALERT_RING_START);
    }

    /** 环的最外一圈乘上核心半径后，也必须落进视图内切圆。 */
    @Test
    public void pulseRingNeverLeavesTheView() {
        float reach = SelfDrawnPetSkin.CORE_SCALE * SelfDrawnPetSkin.ALERT_RING_END;
        assertTrue("环的最外圈 " + reach + " 越出内切圆", reach <= 0.5f);
    }

    /** 环的描边半宽也要留进来（否则边缘那半个线宽仍会被切）。 */
    @Test
    public void pulseRingStrokeAlsoFits() {
        float strokeHalf = 0.09f / 2f;          // 见 SelfDrawnPetSkin#drawPulseRing
        float reach = SelfDrawnPetSkin.CORE_SCALE
                * (SelfDrawnPetSkin.ALERT_RING_END + strokeHalf);
        assertTrue("加上描边半宽后仍在视图内：" + reach, reach <= 0.5f);
    }

    // ---------------- 窗口尺寸反算 ----------------

    /**
     * 窗口尺寸由「核心要多大」反算：核心在屏幕上的观感不变，多出来的是原本被切掉的柔光。
     *
     * 窗口 = 24.3 / 0.1855 ≈ 131px。上一版窗口只有 42 × 1.7 ≈ 71px，连核心的柔光都装不下。
     */
    @Test
    public void petWindowIsBigEnoughForTheWholeDrawing() {
        // 与 PetBubble#baseSize 同一份算式：核心「半径」 = 工具球 × 1.7 × 0.34
        float coreRadius = BALL_PX * CORE_VS_BALL * CORE_OF_BALL;
        int window = Math.round(coreRadius / SelfDrawnPetSkin.CORE_SCALE);

        // 把窗口喂回去：核心半径应当恢复成观感值（窗口取整会带来不到 1px 的误差）
        SelfDrawnPetSkin skin = new SelfDrawnPetSkin(PetPalette.fallback());
        skin.resize(window, window);
        float tolerance = 1f / SelfDrawnPetSkin.CORE_SCALE;      // 一个像素的取整误差放大到核心半径
        assertEquals("核心观感半径必须与早期迭代一致", coreRadius, skin.radius(), tolerance + 0.5f);

        // 最外层图形必须完整落在窗口里
        float reach = skin.radius() * SelfDrawnPetSkin.GLOW_OUTER_RATIO;
        assertTrue("柔光越界：reach=" + reach + " window/2=" + window / 2f,
                reach <= window / 2f);
        float ringReach = skin.radius() * SelfDrawnPetSkin.ALERT_RING_END;
        assertTrue("扩散环越界：reach=" + ringReach, ringReach <= window / 2f);
    }

    /** 反算出来的窗口必须比旧版（1.7 倍球径）大——这正是修的东西的量级。 */
    @Test
    public void petWindowIsLargerThanTheOldFixedScale() {
        float coreRadius = BALL_PX * CORE_VS_BALL * CORE_OF_BALL;
        int window = Math.round(coreRadius / SelfDrawnPetSkin.CORE_SCALE);
        int oldWindow = Math.round(BALL_PX * CORE_VS_BALL);
        assertTrue("新窗口（" + window + "）必须比旧窗口（" + oldWindow + "）大",
                window > oldWindow);
    }

    /** 窗口装得下核心本体，且不夸张到把悬浮球变成半屏。 */
    @Test
    public void petWindowIsInAReasonableRange() {
        float coreRadius = BALL_PX * CORE_VS_BALL * CORE_OF_BALL;
        int window = Math.round(coreRadius / SelfDrawnPetSkin.CORE_SCALE);
        assertTrue("窗口不该小于工具球", window >= BALL_PX);
        assertTrue("窗口不该超过工具球的 6 倍", window <= BALL_PX * 6);
    }

    // ---------------- 常量关系 ----------------

    /** 柔光半径常量是个正数且大于核心（否则「柔光」等于没有）。 */
    @Test
    public void glowRatioIsBiggerThanTheCore() {
        assertTrue(SelfDrawnPetSkin.GLOW_OUTER_RATIO > 1f);
    }

    /** 核心比例是个合理的正数（防止有人把它改成 0 让整段除零）。 */
    @Test
    public void coreScaleIsPositive() {
        assertTrue(SelfDrawnPetSkin.CORE_SCALE > 0f);
        assertTrue(SelfDrawnPetSkin.CORE_SCALE < 0.5f);
    }
}
