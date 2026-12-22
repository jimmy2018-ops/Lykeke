package com.lykeke.launcher.daynight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * 「日间壁纸一定浅」。真机实测把这个假设打穿了——日间档 + 深色壁纸，深字压深底
 * 只有 <b>2.54:1</b>；夜间档 + 浅色壁纸同样会瞎。判据改成「这块壁纸到底有多亮」。
 *
 * <p>所以这里断言的核心不是某个具体色值，而是一条结构性事实：
 * <b>同一底亮度下选出来的那个字色，对比度一定不低于另一个候选</b>。
 * 这条一旦被破坏，「选色」就等于随机挑一个，整个机制失去意义。
 *
 * <p>两个候选色取 {@code colors.xml} 里既有的 {@code text_primary_light #FF1A1A1A}
 * 与 {@code fg_night #FFE2E8F0}，与生产同值（这里直接写字面量，是为了让本类
 * 不依赖 Android 资源表、能在纯 JVM 上跑）。
 */
public class InkOnBackdropTest {

    /** colors.xml 的 text_primary_light：壁纸上的深色候选。 */
    private static final int DARK_INK = 0xFF1A1A1A;

    /** colors.xml 的 fg_night：壁纸上的浅色候选。 */
    private static final int LIGHT_INK = 0xFFE2E8F0;

    /** 底亮度的扫描步长：0.01 覆盖 0~1 全区间共 101 个点。 */
    private static final double STEP = 0.01;

    // ---------------- 1. 选出来的字色必须是对比度更高的那个 ----------------

    @Test
    public void chosenInkIsNeverTheLowerContrastOne() {
        // 这是 InkOnBackdrop 存在的理由：整条 0~1 区间逐点验，不许有任何一个点让步
        for (int i = 0; i <= 100; i++) {
            double backdrop = i * STEP;
            int ink = InkOnBackdrop.inkFor(backdrop, DARK_INK, LIGHT_INK);
            double chosen = contrastOf(colorOf(ink), backdrop);
            double other = contrastOf(otherOf(ink), backdrop);
            assertTrue("底亮度 " + backdrop + " 选出的字对比度 "
                            + chosen + " 必须 ≥ 另一候选 " + other,
                    chosen >= other - 1e-9);
        }
    }

    @Test
    public void preferDarkInkAgreesWithInkFor() {
        // 布尔形态与枚举形态必须是同一个判定，不许各写一份
        for (int i = 0; i <= 100; i++) {
            double backdrop = i * STEP;
            boolean preferDark = InkOnBackdrop.preferDarkInk(backdrop, DARK_INK, LIGHT_INK);
            int ink = InkOnBackdrop.inkFor(backdrop, DARK_INK, LIGHT_INK);
            assertEquals("两种形态在同一底亮度下必须给同一个答案",
                    preferDark, ink == InkOnBackdrop.DARK);
        }
    }

    // ---------------- 2. 极端值：纯黑与纯白 ----------------

    @Test
    public void pureBlackBackdropTakesLightInk() {
        assertEquals("纯黑底必须拿浅字", InkOnBackdrop.LIGHT,
                InkOnBackdrop.inkFor(0.0, DARK_INK, LIGHT_INK));
    }

    @Test
    public void pureWhiteBackdropTakesDarkInk() {
        assertEquals("纯白底必须拿深字", InkOnBackdrop.DARK,
                InkOnBackdrop.inkFor(1.0, DARK_INK, LIGHT_INK));
    }

    @Test
    public void bothExtremesClearTheBodyTextFloor() {
        // 两个端点都要过 WCAG 正文档 4.5:1：这是「选色有效」的最低证明
        assertTrue("纯白底拿深字必须远高于 4.5:1",
                contrastOf(colorOf(InkOnBackdrop.DARK), 1.0) >= 4.5);
        assertTrue("纯黑底拿浅字必须远高于 4.5:1",
                contrastOf(colorOf(InkOnBackdrop.LIGHT), 0.0) >= 4.5);
    }

    // ---------------- 3. 深底 / 浅底（真机踩坑的那两种壁纸） ----------------

    @Test
    public void darkWallpaperTakesLightInkEvenInDayMode() {
        double backdrop = 0.06;
        assertEquals("深壁纸必须拿浅字，与日夜档无关", InkOnBackdrop.LIGHT,
                InkOnBackdrop.inkFor(backdrop, DARK_INK, LIGHT_INK));
        assertTrue("修后必须过 4.5:1，修前实测只有 2.54:1",
                contrastOf(colorOf(InkOnBackdrop.LIGHT), backdrop) >= 4.5);
    }

    @Test
    public void lightWallpaperTakesDarkInkEvenInNightMode() {
        // 反向的同一类缺陷：夜间档 + 浅色壁纸。底亮度 0.90（亮白猫毛那一片）
        double backdrop = 0.90;
        assertEquals("浅壁纸必须拿深字，与日夜档无关", InkOnBackdrop.DARK,
                InkOnBackdrop.inkFor(backdrop, DARK_INK, LIGHT_INK));
        assertTrue("修后必须过 4.5:1",
                contrastOf(colorOf(InkOnBackdrop.DARK), backdrop) >= 4.5);
    }

    // ---------------- 4. 临界值：阈值必须由两个候选色算出来，不许拍脑袋 ----------------

    @Test
    public void crossoverIsWhereTheTwoCandidatesAreEquallyReadable() {
        double cross = InkOnBackdrop.crossoverLuminance(DARK_INK, LIGHT_INK);
        double darkAt = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(DARK_INK), cross);
        double lightAt = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(LIGHT_INK), cross);
        assertEquals("交点处两个候选的对比度必须相等（这就是阈值的定义）",
                darkAt, lightAt, 1e-6);
    }

    @Test
    public void crossoverIsNotHandPickedHalf() {
        // 两个候选色的亮度并不以 0.5 为中点，所以交点也不该是 0.5。
        // 真有谁把判据写成「亮于一半点深字」，这条会立刻红
        double cross = InkOnBackdrop.crossoverLuminance(DARK_INK, LIGHT_INK);
        double darkL = InkOnBackdrop.relativeLuminance(DARK_INK);
        double lightL = InkOnBackdrop.relativeLuminance(LIGHT_INK);
        double geometricMid = Math.sqrt((darkL + 0.05) * (lightL + 0.05)) - 0.05;
        assertEquals("交点只能等于两候选亮度的几何中点", geometricMid, cross, 1e-9);
        assertTrue("交点不该正好是 0.5——那是拍脑袋的阈值，实际 " + cross,
                Math.abs(cross - 0.5) > 0.01);
    }

    @Test
    public void inkFlipsOnEitherSideOfTheCrossover() {
        double cross = InkOnBackdrop.crossoverLuminance(DARK_INK, LIGHT_INK);
        double below = Math.max(0, cross - 0.02);
        double above = Math.min(1, cross + 0.02);
        assertEquals("交点以下（底更暗）拿浅字", InkOnBackdrop.LIGHT,
                InkOnBackdrop.inkFor(below, DARK_INK, LIGHT_INK));
        assertEquals("交点以上（底更亮）拿深字", InkOnBackdrop.DARK,
                InkOnBackdrop.inkFor(above, DARK_INK, LIGHT_INK));
    }

    @Test
    public void switchingCandidatesMovesTheCrossoverNotTheCode() {
        // 换一对候选色，交点自己跟着动——判据里没有写死的数字。
        // 生产那一对是「近黑 + 近白」，交点落在暗侧（0.18 上下）；
        // 换成「纯黑 + 中灰」这一对，交点必须明显更低
        double nearBlackNearWhite = InkOnBackdrop.crossoverLuminance(DARK_INK, LIGHT_INK);
        double blackMidGray = InkOnBackdrop.crossoverLuminance(0xFF000000, 0xFF808080);
        assertTrue("换候选色后交点必须变，否则说明阈值是写死的",
                nearBlackNearWhite - blackMidGray > 0.05);
        assertTrue("两个交点都落在 0~1 内",
                nearBlackNearWhite > 0 && nearBlackNearWhite < 1
                        && blackMidGray > 0 && blackMidGray < 1);
    }

    // ---------------- 5. 无差别候选（配置事故）与非法入参 ----------------

    @Test
    public void identicalCandidatesDoNotCrash() {
        // 两个候选同色时对比度处处相等：取深色这一支，且不许抛。
        // 交点退化到「该色自身的亮度」——那一点上两者当然一样，逻辑自洽
        assertEquals("同色候选退化为深色（笔画边缘更稳）", InkOnBackdrop.DARK,
                InkOnBackdrop.inkFor(0.5, LIGHT_INK, LIGHT_INK));
        assertEquals(InkOnBackdrop.relativeLuminance(LIGHT_INK),
                InkOnBackdrop.crossoverLuminance(LIGHT_INK, LIGHT_INK), 1e-9);
    }

    @Test
    public void nonFiniteBackdropFallsBackToNeutralGray() {
        // NaN / ±Infinity 代表「采不到底」：本类不抛，按中性灰给一个确定答案，
        // 真正的兜底（按日夜档选色）由 DayNightText 在调用本类之前就做掉
        int nan = InkOnBackdrop.inkFor(Double.NaN, DARK_INK, LIGHT_INK);
        int positive = InkOnBackdrop.inkFor(Double.POSITIVE_INFINITY, DARK_INK, LIGHT_INK);
        int negative = InkOnBackdrop.inkFor(Double.NEGATIVE_INFINITY, DARK_INK, LIGHT_INK);
        assertEquals("NaN 与 +Inf 都按 0.5 处理", nan, positive);
        assertEquals("NaN 与 -Inf 都按 0.5 处理", nan, negative);
    }

    @Test
    public void outOfRangeBackdropIsClamped() {
        assertEquals("下限外按纯黑", InkOnBackdrop.inkFor(-3, DARK_INK, LIGHT_INK),
                InkOnBackdrop.inkFor(0.0, DARK_INK, LIGHT_INK));
        assertEquals("上限外按纯白", InkOnBackdrop.inkFor(9, DARK_INK, LIGHT_INK),
                InkOnBackdrop.inkFor(1.0, DARK_INK, LIGHT_INK));
    }

    // ---------------- 6. 色值数学本身 ----------------

    @Test
    public void relativeLuminanceMatchesKnownValues() {
        assertEquals("纯黑夜 0", 0.0, InkOnBackdrop.relativeLuminance(0xFF000000), 1e-9);
        assertEquals("纯白是 1", 1.0, InkOnBackdrop.relativeLuminance(0xFFFFFFFF), 1e-9);
        // 中灰 #808080 落在 0.21 上下（sRGB 线性化，不是简单除法）
        double gray = InkOnBackdrop.relativeLuminance(0xFF808080);
        assertTrue("中灰亮度应在 0.2~0.22 之间，实际 " + gray, gray > 0.2 && gray < 0.22);
    }

    @Test
    public void alphaChannelDoesNotChangeLuminance() {
        // 壁纸文字一律不透明；即便传进半透明的 alpha，亮度也只由 RGB 决定
        assertEquals(InkOnBackdrop.relativeLuminance(0xFFE2E8F0),
                InkOnBackdrop.relativeLuminance(0x00E2E8F0), 1e-9);
    }

    @Test
    public void contrastRatioIsSymmetricAndBounded() {
        assertEquals("纯黑对纯白是 21:1", 21.0,
                InkOnBackdrop.contrastRatio(0.0, 1.0), 1e-9);
        assertEquals("同亮度是 1:1", 1.0,
                InkOnBackdrop.contrastRatio(0.4, 0.4), 1e-9);
        assertEquals("参数顺序不影响比值",
                InkOnBackdrop.contrastRatio(0.1, 0.7),
                InkOnBackdrop.contrastRatio(0.7, 0.1), 1e-9);
    }

    @Test
    public void productionTokensAreNotTheSameColor() {
        // 两个候选必须真的是深浅两端：同色的话「选色」是个空动作
        assertFalse("两个候选字色不许相同",
                InkOnBackdrop.relativeLuminance(DARK_INK)
                        == InkOnBackdrop.relativeLuminance(LIGHT_INK));
        assertTrue("深色候选要比浅色候选暗",
                InkOnBackdrop.relativeLuminance(DARK_INK)
                        < InkOnBackdrop.relativeLuminance(LIGHT_INK));
    }

    // ---------------- 工具 ----------------

    /** 某个候选字色在给定底亮度下的对比度。 */
    private static double contrastOf(int ink, double backdrop) {
        return InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(ink), backdrop);
    }

    /** 判定结果（DARK / LIGHT 标识）→ 那个候选字色的真实 ARGB。 */
    private static int colorOf(int ink) {
        return ink == InkOnBackdrop.DARK ? DARK_INK : LIGHT_INK;
    }

    /** 另一个候选（DARK ↔ LIGHT）的真实 ARGB。 */
    private static int otherOf(int ink) {
        return ink == InkOnBackdrop.DARK ? LIGHT_INK : DARK_INK;
    }
}
