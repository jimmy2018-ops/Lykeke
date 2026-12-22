package com.lykeke.launcher.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>{@link Tmc#drawBar} 要 {@code Bitmap}，android.jar 在 JVM 上是空实现桩，
 * <b>本类不碰它</b>。这里只钉死几何：{@link Tmc#layout} 的输出必须
 * 「首尾相接、总和等于总宽度、越界值按未知处理、截断到 64 段」。
 */
public class TmcLayoutTest {

    private static final HudPalette PALETTE = new HudPalette(0xFF000001, 0xFF000002, 0xFF000003,
            0xFF000004, 0xFF000005, 0xFF000006, 0xFF000007);

    // ---------------------------------------------------------------- layout

    @Test
    public void segmentsAreContiguousAndFillTheWholeWidth() {
        Tmc.Segment[] segments = Tmc.layout(new int[]{0, 1, 2, 3}, 480);

        assertEquals(4, segments.length);
        assertEquals(0, segments[0].x);
        assertEquals(120, segments[0].width);
        int expectedX = 0;
        for (Tmc.Segment s : segments) {
            assertEquals("每段必须紧接上一段", expectedX, s.x);
            expectedX += s.width;
        }
        assertEquals("最后一段的右边界必须等于总宽度", 480, expectedX);
    }

    @Test
    public void levelsAreClampedInTheLayout() {
        Tmc.Segment[] segments = Tmc.layout(new int[]{7, -1, 2, 99, 0}, 500);

        assertEquals(Tmc.LEVEL_UNKNOWN, segments[0].level);
        assertEquals(Tmc.LEVEL_UNKNOWN, segments[1].level);
        assertEquals(Tmc.LEVEL_JAM, segments[2].level);
        assertEquals(Tmc.LEVEL_UNKNOWN, segments[3].level);
        assertEquals(Tmc.LEVEL_CLEAR, segments[4].level);
    }

    @Test
    public void emptyInputGivesEmptyLayoutNotNull() {
        assertEquals(0, Tmc.layout(null, 480).length);
        assertEquals(0, Tmc.layout(new int[0], 480).length);
    }

    @Test
    public void overlongSequenceIsTruncatedToMaxSegments() {
        int[] raw = new int[Tmc.MAX_SEGMENTS + 20];
        Tmc.Segment[] segments = Tmc.layout(raw, 640);

        assertEquals(Tmc.MAX_SEGMENTS, segments.length);
    }

    @Test
    public void narrowWidthStillLaysOutEverySegment() {
        Tmc.Segment[] segments = Tmc.layout(new int[]{0, 1, 2, 3, 0, 1}, 4);

        assertEquals(6, segments.length);
        int sum = 0;
        for (Tmc.Segment s : segments) {
            assertTrue("不能出现负宽度", s.width >= 0);
            sum += s.width;
        }
        assertEquals("4px 也要分完", 4, sum);
    }

    @Test
    public void negativeWidthIsTreatedAsZero() {
        Tmc.Segment[] segments = Tmc.layout(new int[]{0, 1, 2}, -100);

        assertEquals(3, segments.length);
        for (Tmc.Segment s : segments) {
            assertEquals(0, s.width);
        }
    }

    @Test
    public void layoutDoesNotMutateInput() {
        int[] raw = {7, -1, 2};

        Tmc.layout(raw, 300);

        assertEquals(7, raw[0]);
        assertEquals(-1, raw[1]);
        assertEquals(2, raw[2]);
    }

    // ---------------------------------------------------------------- Segment 值语义

    @Test
    public void segmentHasValueSemantics() {
        Tmc.Segment[] a = Tmc.layout(new int[]{0, 1}, 200);
        Tmc.Segment[] b = Tmc.layout(new int[]{0, 1}, 200);

        assertEquals(a[0], b[0]);
        assertEquals(a[0].hashCode(), b[0].hashCode());
        assertFalse(a[0].equals(a[1]));
        assertFalse(a[0].equals(null));
        assertTrue(a[0].toString().contains("level="));
    }

    // ---------------------------------------------------------------- clampLevel

    @Test
    public void clampLevelBoundaries() {
        assertEquals(0, Tmc.clampLevel(0));
        assertEquals(3, Tmc.clampLevel(3));
        assertEquals(Tmc.LEVEL_UNKNOWN, Tmc.clampLevel(4));
        assertEquals(Tmc.LEVEL_UNKNOWN, Tmc.clampLevel(-1));
        assertEquals(Tmc.LEVEL_UNKNOWN, Tmc.clampLevel(Integer.MIN_VALUE));
        assertEquals(Tmc.LEVEL_UNKNOWN, Tmc.clampLevel(Integer.MAX_VALUE));
    }

    // ---------------------------------------------------------------- 尺寸重载

    @Test
    public void nullResolutionRefusesToRender() {
        assertNull("探测不到分辨率就不画", Tmc.buildJpeg(new int[]{0, 1}, PALETTE,
                (HudResolution) null));
    }

    @Test
    public void rendererOverrideStillWorks() {
        final int[] seen = new int[1];
        Tmc.Renderer renderer = new Tmc.Renderer() {
            @Override
            public byte[] render(int[] levels) {
                seen[0] = levels.length;
                return new byte[]{1};
            }
        };

        assertEquals(1, renderer.render(new int[]{0, 1, 2}).length);
        assertEquals(3, seen[0]);
    }

    @Test
    public void canvasRendererIsNotNullButNeedsBitmap() {
        // 只验构造：真正渲染要 Bitmap，属于设备实测范围
        assertNotNull(Tmc.canvasRenderer(PALETTE));
    }

    @Test
    public void defaultSizeConstantsAreStillTheDocumentedOnes() {
        assertEquals("历史默认宽度只用于预览页与既有单测", 480, Tmc.BAR_WIDTH);
        assertEquals(24, Tmc.BAR_HEIGHT);
        assertEquals(Tmc.LEVEL_UNKNOWN, Tmc.clampLevel(-5));
    }
}
