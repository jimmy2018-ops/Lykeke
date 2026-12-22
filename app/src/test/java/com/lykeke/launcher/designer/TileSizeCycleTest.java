package com.lykeke.launcher.designer;

import org.junit.Test;

import com.lykeke.launcher.desktop.DesignerSizeBadge;

import static org.junit.Assert.assertEquals;

/**
 * 磁贴大小（格数）循环与徽标文案（纯函数，零 Android 实例化）。
 *
 * 1~6 格逐格循环。用户要「想什么大小就什么大小」，三档就是不够细。
 *
 * <p>被测对象 {@link DesignerSizeBadge} 在 {@code desktop} 包（UI 表现层），
 * 但 {@link DesignerSizeBadge#nextSpan(int)} / {@link DesignerSizeBadge#labelOf(int)}
 * 不碰任何 Android 类，能在 JVM 上直接跑。
 *
 * <p><b>非法值口径</b>：非法格数一律<b>回落 1 格</b>，
 * 与 {@code TileConfig} 读坏配置时「宁小不大」一致：先让用户看见一块最小卡，
 * 再双击放大，比一上来就铺满整行更容易纠正。
 */
public class TileSizeCycleTest {

    @Test
    public void nextSpanAddsOneCell() {
        assertEquals(3, DesignerSizeBadge.nextSpan(2));
        assertEquals(4, DesignerSizeBadge.nextSpan(3));
        assertEquals(5, DesignerSizeBadge.nextSpan(4));
        assertEquals(6, DesignerSizeBadge.nextSpan(5));
    }

    @Test
    public void nextSpanFromFullRowWrapsToMin() {
        assertEquals("占满 6 格之后回到最小格数", 2, DesignerSizeBadge.nextSpan(6));
    }

    @Test
    public void nextSpanFromIllegalFallsBackToMin() {
        assertEquals(2, DesignerSizeBadge.nextSpan(0));
        assertEquals(2, DesignerSizeBadge.nextSpan(1));
        assertEquals(2, DesignerSizeBadge.nextSpan(-7));
        assertEquals(2, DesignerSizeBadge.nextSpan(99));
    }

    /** 连按走完一圈：2 → 3 → 4 → 5 → 6 → 2。 */
    @Test
    public void cycleVisitsAllFiveSpansThenRepeats() {
        int span = 2;
        for (int expected = 3; expected <= 6; expected++) {
            span = DesignerSizeBadge.nextSpan(span);
            assertEquals(expected, span);
        }
        assertEquals("走到 6 格后回到最小格数", 2, DesignerSizeBadge.nextSpan(span));
    }

    @Test
    public void labelReadsCellCount() {
        assertEquals("占 2 格", DesignerSizeBadge.labelOf(2));
        assertEquals("占 4 格", DesignerSizeBadge.labelOf(4));
        assertEquals("占 6 格", DesignerSizeBadge.labelOf(6));
    }

    @Test
    public void labelOfIllegalMatchesFallbackSpan() {
        assertEquals("占 2 格", DesignerSizeBadge.labelOf(0));
        assertEquals("占 2 格", DesignerSizeBadge.labelOf(-7));
        assertEquals("越界的高值钳到 6 格", "占 6 格", DesignerSizeBadge.labelOf(99));
    }
}
