package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>覆盖派单要求的「取色回落逻辑」。{@code CoverGlowPainter} 是 UI 类（持 Paint / Shader），
 * 但取色与回落这两步都只做整数算术，不碰 Android 实例，因此能在 JVM 上直接跑；
 * 真正需要 {@code Bitmap} 的那条路径（{@code sampleDominantColor}）由
 * {@code CoverGlowColorTest} 与设备实测覆盖。
 *
 * <p><b>本轮修的根因也在这里断言</b>：光晕必须画在封面<b>后面</b>。
 * 「顺序」这件事代码层面无法在本类里自证（{@code draw} 不知道调用方在
 * {@code super.dispatchDraw} 之前还是之后调它），因此两处调用点各自在自己的类注释里
 * 写清了顺序约束，并由 {@code GlowDrawOrderTest} 静态扫描源码钉住——
 * 那种「注释说先画、代码写成后画」的回归只能靠扫描抓。
 */
public class CoverGlowFallbackTest {

    /** 回落色：与 {@code R.color.accent} 同值，纯 JVM 测试里手写常量，不读 Resources。 */
    private static final int FALLBACK = 0xFF22C55E;

    // ---------------- 1. 取不到封面时回落主题色 ----------------

    @Test
    public void nullCoverFallsBackToAccent() {
        assertEquals("没有封面时用主题强调色，不留透明（透明等于这张卡没有光晕）",
                FALLBACK, CoverGlowPainter.resolveTint(null, FALLBACK));
    }

    @Test
    public void painterStartsOnFallbackColor() {
        CoverGlowPainter painter = new CoverGlowPainter(FALLBACK);
        assertEquals("构造起来就该是可用的主题色，不是 0",
                FALLBACK, painter.color());
        assertEquals(FALLBACK, painter.fallbackColor());
    }

    @Test
    public void changingToNullResetsToFallbackNotPreviousColor() {
        CoverGlowPainter painter = new CoverGlowPainter(FALLBACK);
        painter.onCoverChanged(null);
        assertEquals("换歌缺封面时必须回到主题色，不能留着上一首的颜色",
                FALLBACK, painter.color());
    }

    @Test
    public void fallbackColorIsConfigurable() {
        int other = 0xFF3B82F6;
        CoverGlowPainter painter = new CoverGlowPainter(other);
        painter.onCoverChanged(null);
        assertEquals(other, painter.color());
        assertEquals(other, painter.fallbackColor());
    }

    // ---------------- 2. 取色结果一定可用 ----------------

    @Test
    public void resolvedTintIsAlwaysOpaque() {
        int tint = CoverGlowPainter.resolveTint(null, FALLBACK);
        assertEquals("绘制要的色必须 alpha 满，否则光晕会淡到看不见",
                0xFF, (tint >>> 24) & 0xFF);
    }

    @Test
    public void fallbackSurvivesAnyCaller() {
        // 调用方可能传一个本来就带 alpha 的强调色；回落时原样返回，由绘制层自己控透明度
        int translucent = 0x8022C55E;
        assertEquals(translucent, CoverGlowPainter.resolveTint(null, translucent));
    }

    // ---------------- 3. 半径与脏区 ----------------

    @Test
    public void radiusOfNullAnchorIsZero() {
        assertEquals("没有封面视图时半径 0，调用方据此跳过绘制",
                0f, CoverGlowPainter.radiusPx(null), 0.0001f);
    }

    @Test
    public void drawWithNullInputsIsNoOp() {
        CoverGlowPainter painter = new CoverGlowPainter(FALLBACK);
        painter.draw(null, null, 0);       // 不抛异常就算过：这是老车机上最常见的降级路径
        painter.draw(null, null, painter.color());
        assertTrue("画不出来也不能把颜色搞坏", painter.color() == FALLBACK);
    }

    // ---------------- 4. 采样算法的降级路径 ----------------

    @Test
    public void sampleOfNullCoverIsFallback() {
        assertEquals(FALLBACK, CoverGlowPainter.sampleDominantColor(null, FALLBACK));
    }

    @Test
    public void averageOfAllTransparentPixelsIsStillOpaque() {
        int[] pixels = new int[64];
        java.util.Arrays.fill(pixels, 0x00000000);
        int color = CoverGlowPainter.averageOf(pixels, 64, FALLBACK);
        assertEquals("全透明图也要给出一个不透明色", 0xFF, (color >>> 24) & 0xFF);
        assertEquals("全透明即全黑（RGB 位都是 0）", 0xFF000000, color);
        assertFalse("但不能返回 0 这个「没有颜色」的哨兵", color == 0);
    }
}
