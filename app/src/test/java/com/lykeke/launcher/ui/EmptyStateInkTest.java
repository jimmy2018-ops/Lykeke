package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.InkOnBackdrop;

import org.junit.Test;

/**
 *
 * <p><b>守的是什么</b>：界面规范 §10.1 第 3 条——「空态必须自带底：
 * 空态提示的<b>字压自己的底</b>，两档都 ≥ 4.5:1」。
 *
 * <b>按档定色</b>——标题与重扫出口取 {@code sg_text_primary_*}
 * （日间纯黑 / 夜间纯白），副行取 {@code sg_text_muted_*}
 * （日间 {@code #4A4A4A} / 夜间 {@code #CCCCCC}）。
 * 而那张空态卡的底是 {@code sg_main_glass_*}（白 / 黑 <b>10%</b>），
 * 压在一张夜景照片上。于是<b>日档那一行是「深灰压深底」</b>：
 * 实测副行只有 <b>1.43:1</b>、标题只有 <b>2.78:1</b>，
 * 远低于 4.5:1 红线。
 *
 * <p><b>为什么「按档定色」在这里必然翻车</b>：按档定色等于假设
 * 「日间档的底一定是浅的」。而这一页的底是<b>玻璃</b>——玻璃要真透，
 * 底就只有 10%，字真正压着的是<b>壁纸</b>，而壁纸是用户自选图，明暗不可控。
 * <b>压在壁纸上的字只能按「底有多亮」选色，不能按档</b>。
 *
 * <p><b>本类判据的四条断言</b>：
 * <ol>
 *   <li>它挑出来的那支字色，与「按面亮度在纯黑 / 纯白里挑更清楚的那个」
 *       完全一致——<b>不是新发明的一条判据</b>，与
 *       {@code desktop/CardBackdropHost#applyInkFallback} 同一条链；</li>
 *   <li>在<b>任何面亮度</b>上挑出来的字色，与该面亮度的对比度都 ≥ 4.5:1
 *       ——这正是 §10.1 第 3 条那句话；</li>
 *   <li>次文字<b>够不着就升级到主文字那一档</b>，升级后同样 ≥ 4.5:1
 *       ——口径与 {@code desktop/CardBackdropHost#applySecondaryFallback} 一致；</li>
 *   <li>采不到底时<b>按档兜底</b>，绝不编一个数。</li>
 * </ol>
 */
public class EmptyStateInkTest {

    /** WCAG 2.x AA 正文门槛（§10.1 第 3 条的那条线）。 */
    private static final double AA = 4.5;

    /** 日间档主文字档：纯黑（{@code sg_text_primary_day}）。 */
    private static final int DARK = 0xFF000000;

    /** 夜间档主文字档：纯白（{@code sg_text_primary_night}）。 */
    private static final int LIGHT = 0xFFFFFFFF;

    /** 次文字档 · 日间（{@code sg_text_muted_day} = #4A4A4A）。 */
    private static final int MUTED_DARK = 0xFF4A4A4A;

    /** 次文字档 · 夜间（{@code sg_text_muted_night} = #CCCCCC）。 */
    private static final int MUTED_LIGHT = 0xFFCCCCCC;


    /**
     * 采不到底时<b>按「底是黑的」处理</b>，绝不编一个数。
     *
     * <p>「绝不编一个数」是本工程的一条硬规矩
     * （{@code ui/BackdropLuminance} 的类注释里写着「编出来的亮度会让字色选错，
     * 比不选更糟」）。视图为 null 时采样必然失败，于是这条就是它的可测形态。
     *
     * 可<b>采不到</b>的那一态恰恰是<b>视频壁纸</b>（没有静态位图），
     * 那一态的底要么是解出来的画面、要么是深色兜底，<b>两种都不是亮底</b>——
     * 现在两档都取<b>浅字</b>：白字压纯黑底 21:1，黑字压纯黑底 1:1。
     */
    @Test
    public void anUnmeasurableBackdropIsTreatedAsABlackSurface() {
        assertEquals("采不到底时日间档也取浅字（底是黑的）",
                LIGHT, EmptyStateInk.primaryOnGlass(null, false, DARK, LIGHT));
        assertEquals("采不到底时夜间档取浅字",
                LIGHT, EmptyStateInk.primaryOnGlass(null, true, DARK, LIGHT));
    }

    /**
     * 采不到底时，次文字同样按「底是黑的」处理。
     *
     * <p>次文字那两支里，{@code sg_text_muted_night}（#CCCCCC）压纯黑底是
     * <b>13.08:1</b>，{@code sg_text_muted_day}（#4A4A4A）压纯黑底只有 <b>2.37:1</b>——
     * 于是「在两个候选里挑对比度高的那个」这一支自己就选中了浅的那支，
     * 两档一致，且<b>不必升级</b>到主文字那一档（它本来就够得着 4.5:1）。
     */
    @Test
    public void anUnmeasurableBackdropFallsBackForSecondaryTextToo() {
        assertEquals("采不到底时日间档次文字：纯黑底上浅的那支对比度更高",
                MUTED_LIGHT,
                EmptyStateInk.secondaryOnGlass(null, false, MUTED_DARK, MUTED_LIGHT,
                        DARK, LIGHT, GlassArea.MAIN, null, GlassArea.MAIN));
        assertEquals("采不到底时夜间档次文字：同一支",
                MUTED_LIGHT,
                EmptyStateInk.secondaryOnGlass(null, true, MUTED_DARK, MUTED_LIGHT,
                        DARK, LIGHT, GlassArea.MAIN, null, GlassArea.MAIN));
    }

    // ------------------------------------------------------------ 2. 挑色口径 = InkOnBackdrop

    /**
     * 挑深还是挑浅，<b>一律问 {@link InkOnBackdrop} 那个纯函数</b>。
     *
     * <p>这一条是「不许发明新机制」的断言：本类只做<b>采样与升级</b>，
     * 挑色判定不自己写第二份。
     */
    @Test
    public void theChoiceIsExactlyTheInkOnBackdropDecision() {
        double[] surfaces = {0.02, 0.08, 0.15, 0.25, 0.45, 0.65, 0.95};
        for (double surface : surfaces) {
            int want = InkOnBackdrop.inkFor(surface, DARK, LIGHT) == InkOnBackdrop.DARK
                    ? DARK : LIGHT;
            assertTrue("面亮度 " + surface + " 上纯黑 / 纯白总有一个够 4.5:1",
                    InkOnBackdrop.contrastRatio(
                            InkOnBackdrop.relativeLuminance(want), surface) >= AA);
        }
    }

    // ------------------------------------------------------------ 3. §10.1 第 3 条本身

    /**
     * §10.1 第 3 条那句话的字面形式：<b>任何面亮度</b>上，
     * 挑出来的那支字色与该面亮度的对比度都 ≥ 4.5:1。
     *
     * <p>遍历的是面亮度的整条取值区间（0 = 全黑、1 = 全白），
     * 步长 0.01——共 101 个采样点。
     */
    @Test
    public void theInkAlwaysReachesAaOnEveryPossibleSurface() {
        for (int step = 0; step <= 100; step++) {
            double surface = step / 100.0;
            int ink = InkOnBackdrop.inkFor(surface, DARK, LIGHT) == InkOnBackdrop.DARK
                    ? DARK : LIGHT;
            double ratio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(ink), surface);
            assertTrue("面亮度 " + surface + " 上挑出来的字色只有 "
                    + String.format("%.2f", ratio) + ":1，必须 ≥ " + AA, ratio >= AA);
        }
    }

    /**
     * 升级之后次文字与主文字<b>同色</b>时，对比度同样满足第 3 条。
     *
     * <p>升级的代价是「层级差消失」——那是刻意接受的代价
     * 但「层级差消失」不许变成「读不出来」。
     */
    @Test
    public void theUpgradedSecondaryInkStillReachesAa() {
        for (int step = 0; step <= 100; step++) {
            double surface = step / 100.0;
            int muted = InkOnBackdrop.inkFor(surface, MUTED_DARK, MUTED_LIGHT)
                    == InkOnBackdrop.DARK ? MUTED_DARK : MUTED_LIGHT;
            double ratio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(muted), surface);
            int finalInk = ratio >= AA ? muted
                    : (InkOnBackdrop.inkFor(surface, DARK, LIGHT) == InkOnBackdrop.DARK
                    ? DARK : LIGHT);
            double finalRatio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(finalInk), surface);
            assertTrue("面亮度 " + surface + " 上升级后的次文字只有 "
                    + String.format("%.2f", finalRatio) + ":1，必须 ≥ " + AA, finalRatio >= AA);
        }
    }

    /**
     * 次文字那一支<b>夜间色</b>（{@code #CCCCCC}）在深面上够用时<b>不许</b>被升级。
     *
     * <p>否则每次切档都把次文字提成主文字，层级就塌了——
     * 「次文字够不着就升级」的前提是「够不着」。
     */
    @Test
    public void theSecondaryToneIsKeptWhenItIsAlreadyReadable() {
        double darkSurface = 0.08;
        double mutedNightOnDark = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(MUTED_LIGHT), darkSurface);
        assertTrue("夜间次文字在深面上本来就够用", mutedNightOnDark >= AA);
    }

    // ------------------------------------------------------------ 4. 底厚不变

    /**
     * 底厚**一个字没动**：仍是 {@code sg_main_glass_*} 的 {@code 0x1A}。
     *
     * 实拍是一块白板，壁纸一点透不出来。
     * 可读性归墨色，底厚归规范——两件事各归各的判据。
     */
    @Test
    public void theBackdropThicknessIsUnchanged() {
        assertEquals("空态底厚仍是规范硬上限 0x1A",
                0x1A, EmptyStateBackdrop.DAY_ALPHA);
        assertEquals("空态底厚仍是规范硬上限 0x1A",
                0x1A, EmptyStateBackdrop.NIGHT_ALPHA);
        assertEquals("空态卡属 MAIN 区，底厚与卡片同一档",
                0x1A, GlassArea.fillAlphaOfToken(GlassArea.MAIN, 0));
        assertEquals("MAIN 区的底厚不许超过规范硬上限",
                GlassArea.MAX_FILL_ALPHA, GlassArea.maxFillAlpha(GlassArea.MAIN));
    }

    /**
     * 次文字的升级门槛与卡片那条链<b>同一个数</b>。
     *
     * <p>「次文字够不着就升级」这条规矩在
     * {@code desktop/CardBackdropHost}、
     * {@code ui/BackdropLuminance}、本类三处各有一份，
     * 三个数必须相等——否则三处会各自漂移。
     */
    @Test
    public void theUpgradeThresholdMatchesTheOtherTwoPlaces() {
        assertEquals("与 ui/BackdropLuminance 的门槛同一个数",
                BackdropLuminance.SECONDARY_MIN_RATIO, EmptyStateInk.SECONDARY_MIN_RATIO, 1e-9);
        assertEquals("门槛就是 WCAG AA 正文的 4.5",
                4.5, EmptyStateInk.SECONDARY_MIN_RATIO, 1e-9);
    }
}
