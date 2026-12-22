package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.InkOnBackdrop;

import android.view.Gravity;

import org.junit.Test;

/**
 *
 * <p><b>本类守的是哪两件事</b>：
 * <ol>
 *   <li><b>采样矩形按 gravity 对齐到字形</b>（根因 B）。
 *       原来 {@code ui/GlassTextInk#textRectOf} 从<b>视图左边缘</b>起算文字宽度，
 *       而分类片是 {@code Gravity.CENTER}——字在中间，采样却落在左边。
 *       实测专辑片：片 389..648，字实际在 502..535，采样落在 389..422，
 *       左边缘亮度 0.204、中央只有 0.072，差 2.84 倍——
 *       于是拿亮底挑出黑字，黑字压在暗底上（实测 2.61:1）。</li>
 *   <li><b>选中片与未选中片走同一条自适应链</b>（根因 A）。
 *       选中片原来直接取「按档定色」的主文字档，日档就是纯黑，
 *       压在 12% 强调墨色 + 夜景壁纸上只有 1.16:1。
 *       现在两者都按<b>各自压着的那张面</b>挑墨色。</li>
 * </ol>
 *
 * <p><b>为什么能纯 JVM 跑</b>：采样矩形的关键一步（{@code textSpan}）
 * 是<b>纯函数</b>——只吃「视图宽 / 内边距 / gravity / 实测字宽」，
 * 不碰 View。真机上没法造一个 {@code Gravity.CENTER} 的 TextView 来量，
 * 而这条性质恰恰是本轮修掉的那个缺陷。
 *
 * <p><b>分层</b>：纯 JVM 单测，只 import {@code org.junit} 与
 * {@code android.view.Gravity}（常量，不需要 Android 运行时）。
 */
public class GlassTextInkTest {

    /** WCAG 2.x AA 正文门槛（界面规范 §10.1 第 3 条的那条线）。 */
    private static final double AA = 4.5;

    /** 日间档主文字档：纯黑（{@code sg_text_primary_day}）。 */
    private static final int DARK = 0xFF000000;

    /** 夜间档主文字档：纯白（{@code sg_text_primary_night}）。 */
    private static final int LIGHT = 0xFFFFFFFF;

    /** 次文字档 · 日间（{@code sg_text_secondary_day} = #333333）。 */
    private static final int SECONDARY_DARK = 0xFF333333;

    /** 次文字档 · 夜间（{@code sg_text_secondary_night} = #D8D8D8）。 */
    private static final int SECONDARY_LIGHT = 0xFFD8D8D8;

    // ------------------------------------------------------------ 1. 采样矩形按 gravity 对齐

    /**
     * <b>居中</b>的字必须落在视图<b>中间</b>（根因 B 的核心）。
     *
     * 字实际在 502..535（宽 33）。
     * 按视图左边缘起算会落在 389..422 —— 差 113px，落在整片最亮的那一截上。
     */
    @Test
    public void centredTextIsSampledInTheMiddleOfTheView() {
        int viewWidth = 259;
        int textWidth = 33;
        int[] span = GlassTextInk.textSpan(viewWidth, 0, 0,
                Gravity.CENTER_HORIZONTAL, textWidth);
        assertNotNull("居中的字必须量得出采样区间", span);
        // 居中：左右各余 (259 − 33) / 2 = 113
        assertEquals("居中的字起点必须落在视图中间（而不是左边缘）",
                113, span[0]);
        assertEquals("居中的字终点", 146, span[1]);
        // 这正是实测的那一段：502..535（片起点 389 + 113 = 502）
        assertEquals("按视图左边缘起算会落在 389..422 —— 那是错的落点",
                502, 389 + span[0]);
        assertEquals("字形实际所在的那一段终点", 535, 389 + span[1]);
    }

    /**
     * <b>左对齐</b>的字贴在左内边距上。
     *
     * <p>这是<b>改前</b>的行为——左对齐时「从左边缘起算」本来就是对的。
     * 本条守住的是：<b>修成按 gravity 算之后，左对齐不能被改坏</b>。
     */
    @Test
    public void leftAlignedTextIsSampledFromTheLeftPadding() {
        int[] span = GlassTextInk.textSpan(259, 8, 8, Gravity.LEFT, 33);
        assertNotNull(span);
        assertEquals("左对齐的字贴在左内边距上", 8, span[0]);
        assertEquals("左对齐的字终点", 41, span[1]);
    }

    /**
     * <b>右对齐</b>的字贴在右内边距上。
     *
     * <p>本条与左对齐、居中合起来构成<b>三种 gravity 各一条</b>的覆盖。
     */
    @Test
    public void rightAlignedTextIsSampledAtTheRightPadding() {
        int[] span = GlassTextInk.textSpan(259, 8, 8, Gravity.RIGHT, 33);
        assertNotNull(span);
        assertEquals("右对齐的字终点贴在右内边距上", 251, span[1]);
        assertEquals("右对齐的字起点", 218, span[0]);
    }

    /**
     * 采样区间<b>不许越出视图</b>：字比视图还宽时钳进视图内。
     *
     * <p><b>为什么这条必要</b>：字宽是实测值，字号被系统字号放大时
     * 单行文字可能比视图宽（原版那套会截断成省略号）。
     * 采样矩形越出视图就会采到<b>相邻控件</b>的底——
     * 那与「这块压着什么」毫无关系。
     */
    @Test
    public void theSpanIsClampedInsideTheView() {
        int[] span = GlassTextInk.textSpan(100, 0, 0, Gravity.CENTER_HORIZONTAL, 400);
        assertNotNull(span);
        assertTrue("采样起点不许小于 0", span[0] >= 0);
        assertTrue("采样终点不许越出视图", span[1] <= 100);
    }

    /**
     * 量不出时返回 null（<b>不编一个数</b>）。
     *
     * <p>本工程的一条硬规矩：采不到就返回 null，由调用方按档兜底，
     * 绝不编一个亮度（编出来的亮度会让字色选错，比不选更糟）。
     */
    @Test
    public void anUnmeasurableSpanIsNull() {
        assertNull("视图没宽度", GlassTextInk.textSpan(0, 0, 0, Gravity.LEFT, 33));
        assertNull("字宽为零", GlassTextInk.textSpan(259, 0, 0, Gravity.LEFT, 0));
        assertNull("字宽为负", GlassTextInk.textSpan(259, 0, 0, Gravity.LEFT, -5));
    }

    // ------------------------------------------------------------ 2. 墨色链：任何面亮度都够 4.5:1

    /**
     * <b>主文字档</b>：任何面亮度上挑出来的那支，与该面亮度的对比度都 ≥ 4.5:1。
     *
     * <p>这就是根因 A 的判据形式：选中片走的就是这条链，
     * 无论它压着的是浅底还是深底，挑出来的那支都读得清。
     */
    @Test
    public void thePrimaryInkAlwaysReachesAaOnEveryPossibleSurface() {
        for (int step = 0; step <= 100; step++) {
            double surface = step / 100.0;
            int ink = GlassTextInk.inkForSurface(surface, DARK, LIGHT);
            double ratio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(ink), surface);
            assertTrue("面亮度 " + surface + " 上挑出来的字色只有 "
                    + String.format("%.2f", ratio) + ":1，必须 ≥ " + AA, ratio >= AA);
        }
    }

    /**
     * <b>次文字档</b>：本色够不着就升级到主文字那一档，升级后仍然 ≥ 4.5:1。
     *
     * <p>与 {@code desktop/CardBackdropHost#applySecondaryFallback}、
     * {@code ui/EmptyStateInk#secondaryOnGlass} 同一口径。
     */
    @Test
    public void theSecondaryInkIsUpgradedUntilItReachesAa() {
        for (int step = 0; step <= 100; step++) {
            double surface = step / 100.0;
            int ink = GlassTextInk.mutedInkForSurface(surface,
                    SECONDARY_DARK, SECONDARY_LIGHT, DARK, LIGHT);
            double ratio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(ink), surface);
            assertTrue("面亮度 " + surface + " 上次文字只有 "
                    + String.format("%.2f", ratio) + ":1，必须 ≥ " + AA, ratio >= AA);
        }
    }

    /**
     * <b>面亮度 0.02 这一档</b>（根因 A 的实测值：日档选中片压着的那张面）。
     *
     * <p>实测日档选中片底相对亮度 0.018 —— 极暗。
     * 旧口径「按档定色」在日档挑纯黑，压上去只有 <b>1.16:1</b>。
     * 新口径按实测面亮度挑，纯黑 1.16:1 不够，
     * 于是必须挑<b>纯白</b>——白字压暗底是 21:1 上限那一头，够得着。
     */
    @Test
    public void aVeryDarkSurfaceMakesTheInkLightEnough() {
        double surface = 0.02;
        int ink = GlassTextInk.inkForSurface(surface, DARK, LIGHT);
        assertEquals("极暗的面上必须挑纯白", LIGHT, ink);
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(ink), surface);
        assertTrue("极暗面上挑出来的字色必须 ≥ 4.5:1（实测 " + ratio + ":1）", ratio >= AA);
    }

    /**
     * <b>面亮度 0.20 这一档</b>（根因 B 的实测值：专辑片中央那一段）。
     *
     * <p>实测专辑片字形那一段的底相对亮度约 0.072~0.20。
     * 旧口径按视图左边缘采（那里是 0.204），挑出<b>黑字</b>；
     * 新口径按字形落点采（0.072），挑出<b>白字</b>——
     * 这正是「差 2.84 倍」那个缺陷的直接后果。
     *
     * <p><b>0.20 这一档挑黑字</b>：黑字 5.00:1、白字 4.20:1，黑字更清楚。
     * 两支的等对比度交点在 0.179（{@code InkOnBackdrop#crossoverLuminance}），
     * 面上比它亮就该挑深字。
     */
    @Test
    public void aMidDarkSurfaceMakesTheInkLightEnough() {
        double surface = 0.20;
        int ink = GlassTextInk.inkForSurface(surface, DARK, LIGHT);
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(ink), surface);
        assertTrue("面亮度 0.20 上挑出来的字色必须 ≥ 4.5:1（实测 " + ratio + ":1）", ratio >= AA);
        assertEquals("面亮度 0.20 上应当挑纯黑（黑字 5.00:1、白字 4.20:1）",
                DARK, ink);
    }

    /**
     * <b>次文字在暗面上够用时不许被升级</b>。
     *
     * <p>否则每次切档都把次文字提成主文字，层级就塌了——
     * 「次文字够不着就升级」的前提是「够不着」。
     */
    @Test
    public void theSecondaryToneIsKeptWhenItIsAlreadyReadable() {
        double surface = 0.08;
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(SECONDARY_LIGHT), surface);
        assertTrue("夜间次文字在深面上本来就够用", ratio >= AA);
        assertEquals("够用就不升级",
                SECONDARY_LIGHT,
                GlassTextInk.mutedInkForSurface(surface,
                        SECONDARY_DARK, SECONDARY_LIGHT, DARK, LIGHT));
    }

    // ------------------------------------------------------------ 3. 门槛与别处同一个数

    /**
     * 「次文字够不着就升级」这条规矩在<b>四处</b>必须是同一个门槛，
     * 否则四处会各自漂移。
     */
    @Test
    public void theUpgradeThresholdMatchesTheOtherThreePlaces() {
        assertEquals("与 ui/EmptyStateInk 的门槛同一个数",
                EmptyStateInk.SECONDARY_MIN_RATIO, GlassTextInk.SECONDARY_MIN_RATIO, 1e-9);
        assertEquals("与 ui/BackdropLuminance 的门槛同一个数",
                BackdropLuminance.SECONDARY_MIN_RATIO, GlassTextInk.SECONDARY_MIN_RATIO, 1e-9);
        assertEquals("门槛就是 WCAG AA 正文的 4.5",
                4.5, GlassTextInk.SECONDARY_MIN_RATIO, 1e-9);
    }

    // ------------------------------------------------------------ 4. 层序合成

    /**
     * <b>多叠一层只会让面更暗或更亮，不会让它跳变</b>。
     *
     * <p>合成公式只有一份（{@code DayNightSurface#surfaceLuminanceOver}），
     * 本条钉住「叠一层之后面对比度仍然够 4.5:1」这个性质——
     * 也就是「层序写错不会把字挑成读不清的那一支」。
     */
    @Test
    public void stackingOneMoreLayerStillLeavesAReadableSurface() {
        for (int step = 0; step <= 100; step++) {
            double wallpaper = step / 100.0;
            // 12% 的黑墨（日间强调底那一层）
            double surface = DayNightSurface.surfaceLuminanceOver(wallpaper, 0xFF000000, 0x1F);
            int ink = GlassTextInk.inkForSurface(surface, DARK, LIGHT);
            double ratio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(ink), surface);
            assertTrue("壁纸亮度 " + wallpaper + " 叠一层 12% 黑墨后，挑出来的字色只有 "
                    + String.format("%.2f", ratio) + ":1，必须 ≥ " + AA, ratio >= AA);
        }
    }

    /**
     * 叠上去的那一层<b>极性与玻璃相反</b>时，面确实变暗——
     * 这是「选中片压着的那张面与未选中片不是同一张」的可执行形式。
     *
     * <p>日间档：玻璃是<b>白</b>（面抬亮），强调墨色是<b>黑</b>（面压暗）。
     */
    @Test
    public void theInkLayerHasTheOppositePolarityOfGlass() {
        double wallpaper = 0.10;
        double withGlass = DayNightSurface.surfaceLuminanceOver(wallpaper, 0xFFFFFFFF, 0x26);
        double withInk = DayNightSurface.surfaceLuminanceOver(wallpaper, 0xFF000000, 0x1F);
        assertTrue("白玻璃这一层应当把面抬亮", withGlass > wallpaper);
        assertTrue("黑墨这一层应当把面压暗", withInk < wallpaper);
    }
}
