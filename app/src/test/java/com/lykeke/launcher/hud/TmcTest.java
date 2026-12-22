package com.lykeke.launcher.hud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 路况色带纯函数单测（纯 JVM）。
 *
 * <p>{@link Tmc#drawBar(int[])} / {@link Tmc#buildJpeg(int[])} 需要 {@code Bitmap} /
 * {@code Canvas}，android.jar 在 JVM 上会抛 not-mocked，<b>本类不碰它们</b> ——
 * 渲染由设备实测 V1~V3 的截图证明，这里只钉死归一化、配色、等分与空判这四个纯函数。
 */
public class TmcTest {

    // ---------------------------------------------------------------- normalize

    @Test
    public void normalizeKeepsKnownLevels() {
        assertArrayEquals(new int[]{0, 1, 2, 3}, Tmc.normalize(new int[]{0, 1, 2, 3}));
    }

    @Test
    public void normalizeMapsOutOfRangeToUnknown() {
        assertArrayEquals(new int[]{-1, -1, -1},
                Tmc.normalize(new int[]{4, 99, 7}));
    }

    @Test
    public void normalizeMapsNegativeToUnknown() {
        assertArrayEquals(new int[]{-1, -1, -1},
                Tmc.normalize(new int[]{-1, -2, -99}));
    }

    @Test
    public void normalizeHandlesMixedSequence() {
        assertArrayEquals("脏值与合法值混排时逐格判定，不整条丢弃",
                new int[]{-1, -1, 2, -1, 0},
                Tmc.normalize(new int[]{7, -1, 2, 99, 0}));
    }

    @Test
    public void normalizeNullIsEmptyArray() {
        assertEquals(0, Tmc.normalize(null).length);
    }

    @Test
    public void normalizeEmptyStaysEmpty() {
        assertEquals(0, Tmc.normalize(new int[0]).length);
    }

    @Test
    public void normalizeTruncatesToMaxSegments() {
        int[] raw = new int[Tmc.MAX_SEGMENTS + 36];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = i % 4;
        }

        int[] out = Tmc.normalize(raw);

        assertEquals(Tmc.MAX_SEGMENTS, out.length);
        assertEquals("截断保留前 64 段的归一化结果", 0, out[0]);
        assertEquals(3, out[Tmc.MAX_SEGMENTS - 1]);
    }

    @Test
    public void normalizeDoesNotMutateInput() {
        int[] raw = {7, -1, 2};

        Tmc.normalize(raw);

        assertArrayEquals("归一化不许改调用方的数组", new int[]{7, -1, 2}, raw);
    }

    // ---------------------------------------------------------------- isEmpty

    @Test
    public void isEmptyBoundaries() {
        assertTrue(Tmc.isEmpty(null));
        assertTrue(Tmc.isEmpty(new int[0]));
        assertFalse(Tmc.isEmpty(new int[]{-1}));
        assertFalse(Tmc.isEmpty(new int[]{0}));
    }

    // ---------------------------------------------------------------- colorOf
    //
    // 所以这一组用一套手工构造的调色板钉住「哪个等级取哪个槽」，不再断言绝对色值——
    // 绝对色值由 B 组逐字节比对脚本 + check_res_refs.py 两处守。

    /** 每个槽位给一个互不相同的哨兵值，取错槽一眼就能看出来。 */
    private static HudPalette sentinelPalette() {
        return new HudPalette(0xFF000001, 0xFF000002, 0xFF000003,
                0xFF000004, 0xFF000005, 0xFF000006, 0xFF000007);
    }

    @Test
    public void colorOfCoversFiveLevels() {
        HudPalette p = sentinelPalette();
        assertEquals(0xFF000003, Tmc.colorOf(Tmc.LEVEL_CLEAR, p));
        assertEquals(0xFF000004, Tmc.colorOf(Tmc.LEVEL_SLOW, p));
        assertEquals(0xFF000005, Tmc.colorOf(Tmc.LEVEL_JAM, p));
        assertEquals(0xFF000006, Tmc.colorOf(Tmc.LEVEL_BLOCKED, p));
        assertEquals(0xFF000007, Tmc.colorOf(Tmc.LEVEL_UNKNOWN, p));
    }

    @Test
    public void colorOfOutOfRangeIsUnknown() {
        HudPalette p = sentinelPalette();
        assertEquals(0xFF000007, Tmc.colorOf(4, p));
        assertEquals(0xFF000007, Tmc.colorOf(-2, p));
        assertEquals(0xFF000007, Tmc.colorOf(99, p));
    }

    // ---------------------------------------------------------------- segmentWidths

    @Test
    public void segmentWidthsAlwaysSumsToTotal() {
        int[][] cases = {
                {1, 480}, {3, 480}, {6, 480}, {7, 480}, {64, 480},
                {5, 481}, {13, 100}, {2, 3},
        };
        for (int[] c : cases) {
            int[] widths = Tmc.segmentWidths(c[0], c[1]);
            assertEquals("段数应与 segCount 一致：" + c[0] + "/" + c[1], c[0], widths.length);
            int sum = 0;
            for (int w : widths) {
                sum += w;
            }
            assertEquals("总和应恒等于 totalWidth：" + c[0] + "/" + c[1], c[1], sum);
        }
    }

    @Test
    public void segmentWidthsSingleSegmentTakesEverything() {
        assertArrayEquals(new int[]{480}, Tmc.segmentWidths(1, 480));
        assertArrayEquals(new int[]{0}, Tmc.segmentWidths(1, 0));
    }

    @Test
    public void segmentWidthsDividesEvenly() {
        assertArrayEquals("480 / 6 整除，每段 80", new int[]{80, 80, 80, 80, 80, 80},
                Tmc.segmentWidths(6, 480));
    }

    @Test
    public void segmentWidthsSpreadsRemainderToOnePixelEach() {
        assertArrayEquals("480 / 7 = 68 余 4：前 4 段多 1px", new int[]{69, 69, 69, 69, 68, 68, 68},
                Tmc.segmentWidths(7, 480));
    }

    @Test
    public void segmentWidthsWithZeroSegmentsIsEmpty() {
        assertEquals(0, Tmc.segmentWidths(0, 480).length);
        assertEquals(0, Tmc.segmentWidths(-3, 480).length);
    }

    @Test
    public void segmentWidthsWithNarrowTotalDoesNotThrow() {
        int[] widths = Tmc.segmentWidths(6, 4);
        int sum = 0;
        for (int w : widths) {
            assertTrue("不能出现负宽度", w >= 0);
            sum += w;
        }
        assertEquals("totalWidth < segCount 时也要把 4px 分完", 4, sum);
        assertEquals(6, widths.length);
    }

    // ---------------------------------------------------------------- 常量

    @Test
    public void constantsMatchTheContract() {
        assertEquals(0, Tmc.LEVEL_CLEAR);
        assertEquals(1, Tmc.LEVEL_SLOW);
        assertEquals(2, Tmc.LEVEL_JAM);
        assertEquals(3, Tmc.LEVEL_BLOCKED);
        assertEquals(-1, Tmc.LEVEL_UNKNOWN);
        assertEquals(64, Tmc.MAX_SEGMENTS);
        assertEquals(480, Tmc.BAR_WIDTH);
        assertEquals(24, Tmc.BAR_HEIGHT);
        assertEquals(8, Tmc.MAX_JPEG_KB);
    }

    @Test
    public void maxSegmentsMatchesTheBridgeCutoff() {
        assertEquals(com.lykeke.launcher.amap.AmapBridge.MAX_TMC_SEGMENTS, Tmc.MAX_SEGMENTS);
    }
}
