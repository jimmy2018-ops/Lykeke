package com.lykeke.launcher.motion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;

import org.junit.Test;

/**
 *
 * <p><b>为什么这一条必须是单测</b>：本轮修的是「卡片宽高还没量出来就置 alpha=0，
 * 结果内容列永远不重录」的坏态（API 19 / 22 冷启动实测，屏幕全空但 UI 树一切正常）。
 * 这种缺陷在真机上是<b>时序竞态</b>——同一个包有时画得好、有时全空，靠截图守不住。
 * 唯一能钉死的是那段判定本身：宽或高为 0 时不许走动画。
 *
 * <p><b>JVM 单测的做法</b>：本工程没有 Robolectric（android.jar 全是桩，
 * {@code unitTests.returnDefaultValues = true}），所以把判定抽成包私有的纯函数
 * {@link CardEnterMotion#shouldPlay(int, int, boolean)}——入参全是宽 / 高 / 开关，
 * 不读任何视图状态，因此可穷举。真机的「alpha 与 translationY 真的落到 1 / 0」
 * 由 finish() 那两行赋值保证，并由 API 22 冷启截图验收覆盖。
 */
public class CardEnterMotionTest {

    private static final int WIDTH = 496;
    private static final int HEIGHT = 460;

    // ---------------- 未量出尺寸：不播 ----------------

    /** 宽度为 0（视图还没被测量）：这是本轮坏态的起点，必须直接落终态。 */
    @Test
    public void zeroWidthNeverStartsTheAnimation() {
        assertFalse("宽度没量出来时不许置 alpha=0",
                CardEnterMotion.shouldPlay(0, HEIGHT, true));
    }

    /** 高度为 0：同一条判据的另一半，只判宽度会漏掉「只有一行高度」的容器。 */
    @Test
    public void zeroHeightNeverStartsTheAnimation() {
        assertFalse("高度没量出来时不许置 alpha=0",
                CardEnterMotion.shouldPlay(WIDTH, 0, true));
    }

    @Test
    public void bothDimensionsZeroNeverStartsTheAnimation() {
        assertFalse(CardEnterMotion.shouldPlay(0, 0, true));
    }

    /** 组装期理论上不会出现负值，但真读错了也不许把卡片置成透明。 */
    @Test
    public void negativeSizesNeverStartTheAnimation() {
        assertFalse(CardEnterMotion.shouldPlay(-1, HEIGHT, true));
        assertFalse(CardEnterMotion.shouldPlay(WIDTH, -1, true));
    }

    /** 宽高只剩 1px 也照播：判据是「> 0」，不是「够大」。 */
    @Test
    public void onePixelIsAlreadyMeasurable() {
        assertTrue(CardEnterMotion.shouldPlay(1, 1, true));
    }

    // ---------------- 动效关闭：不播（既有契约，回归） ----------------

    @Test
    public void disabledMotionNeverStartsTheAnimation() {
        assertFalse("系统关掉动画时直接落终态",
                CardEnterMotion.shouldPlay(WIDTH, HEIGHT, false));
    }

    @Test
    public void disabledMotionWinsOverMeasuredSize() {
        assertFalse(CardEnterMotion.shouldPlay(WIDTH, HEIGHT, false));
    }

    // ---------------- 正常路径 ----------------

    @Test
    public void measuredCardWithMotionOnPlays() {
        assertTrue("量出来了、动画也开着：播",
                CardEnterMotion.shouldPlay(WIDTH, HEIGHT, true));
    }

    // ---------------- null 卡片：不崩、不播 ----------------

    /**
     * {@code play(null, …)} 必须直接返回。
     *
     * <p>JVM 桩下 {@code View.setAlpha / setTranslationY} 都是空实现，
     * 唯一能观察到的是「不抛异常」；真机上若漏了这个判空就是必崩的空指针。
     */
    @Test
    public void nullCardIsTolerated() {
        CardEnterMotion.play(null, 0);
        CardEnterMotion.play(null, 3);
    }

    /**
     * 未量出尺寸的卡片走 {@code play()} 时不启动动画，只落终态。
     *
     * <p>桩 View 的 {@code getWidth() / getHeight()} 恒为 0，所以这正好是
     * 「装配期调用」的真实形状。JVM 里 {@code ObjectAnimator} 是桩（取不到实例、
     * 一用就 NPE），因此「没崩」本身就证明这条路没有走到动画分支——
     * 与 {@code OverlayRevealMotionTest} 用「降级时不建动画」作断言同一手法。
     */
    @Test
    public void unmeasuredCardLandsOnTheFinalStateWithoutAnimating() {
        CardEnterMotion.play(new View(null), 0);
        CardEnterMotion.play(new View(null), 2);
    }

    // ---------------- 参数来源：不新增数字（回归） ----------------

    @Test
    public void motionNumbersStillComeFromTheSingleSource() {
        assertEquals("入场位移仍由 MotionSpec 给", 6, MotionSpec.LIFT_DP);
        assertEquals("入场时长仍由 MotionSpec 给", 160, MotionSpec.DURATION_BASE_MS);
        assertEquals("错峰间隔仍由 MotionSpec 给", 40, MotionSpec.STAGGER_MS);
    }
}
