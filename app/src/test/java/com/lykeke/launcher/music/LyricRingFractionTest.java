package com.lykeke.launcher.music;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 环形歌词进度的比例计算（纯函数，零 Android 实例化）。
 *
 * <p>被测对象是 {@link LyricRingPainter#fractionOf} 与 {@link LyricRingPainter#dimOf}。
 * {@code LyricRingPainter} 本身是 UI 类（持 Paint / Shader），但这两个方法只做算术，
 * 不碰任何 Android 类型，因此能在 JVM 上直接跑——这正是把它们做成 {@code static} 的原因。
 */
public class LyricRingFractionTest {

    /** 造一份歌词：每行间隔 stepMs。 */
    private static List<LyricLine> lines(int count, int stepMs) {
        List<LyricLine> list = new ArrayList<LyricLine>();
        for (int i = 0; i < count; i++) {
            list.add(new LyricLine((long) i * stepMs, "line" + i));
        }
        return list;
    }

    @Test
    public void noLinesIsZero() {
        assertEquals(0f, LyricRingPainter.fractionOf(null, 0, 180_000), 0.0001f);
        assertEquals(0f, LyricRingPainter.fractionOf(new ArrayList<LyricLine>(), 0, 180_000),
                0.0001f);
    }

    @Test
    public void negativeIndexIsZero() {
        assertEquals(0f, LyricRingPainter.fractionOf(lines(5, 10_000), -1, 180_000), 0.0001f);
    }

    @Test
    public void indexBeyondSizeIsZero() {
        assertEquals(0f, LyricRingPainter.fractionOf(lines(5, 10_000), 5, 180_000), 0.0001f);
    }

    @Test
    public void firstLineAtZeroIsZero() {
        assertEquals(0f, LyricRingPainter.fractionOf(lines(5, 10_000), 0, 100_000), 0.0001f);
    }

    @Test
    public void lastLineAtTotalDurationIsOne() {
        List<LyricLine> list = lines(5, 10_000);      // 最后一行 40000ms
        assertEquals(1f, LyricRingPainter.fractionOf(list, 4, 40_000), 0.0001f);
    }

    @Test
    public void middleValuesAreMonotonic() {
        List<LyricLine> list = lines(10, 10_000);
        float previous = -1f;
        for (int i = 0; i < list.size(); i++) {
            float current = LyricRingPainter.fractionOf(list, i, 100_000);
            assertTrue("fraction must not decrease at index " + i, current >= previous);
            previous = current;
        }
    }

    @Test
    public void positionBeyondDurationClampsToOne() {
        List<LyricLine> list = lines(5, 10_000);
        float fraction = LyricRingPainter.fractionOf(list, 4, 1_000);
        assertEquals(1f, fraction, 0.0001f);
        assertFalse("must never exceed 1", fraction > 1f);
        assertFalse("must never be NaN", Float.isNaN(fraction));
    }

    @Test
    public void zeroDurationIsZero() {
        assertEquals(0f, LyricRingPainter.fractionOf(lines(5, 10_000), 2, 0), 0.0001f);
        assertEquals(0f, LyricRingPainter.fractionOf(lines(5, 10_000), 2, -1), 0.0001f);
    }

    @Test
    public void nullLineEntryIsZero() {
        List<LyricLine> list = new ArrayList<LyricLine>();
        list.add(null);
        assertEquals(0f, LyricRingPainter.fractionOf(list, 0, 100_000), 0.0001f);
    }

    @Test
    public void dimOfScalesRgbAndKeepsAlpha() {
        // 0xFF804020 半档：128→64、64→32、32→16，全部整除，不受四舍五入影响
        int half = LyricRingPainter.dimOf(0xFF804020, 0.5f);
        assertEquals(0xFF, (half >>> 24) & 0xFF);
        assertEquals(0x40, (half >>> 16) & 0xFF);
        assertEquals(0x20, (half >>> 8) & 0xFF);
        assertEquals(0x10, half & 0xFF);
    }

    @Test
    public void dimOfClampsFactor() {
        int accent = 0xFF22C55E;
        assertEquals(accent, LyricRingPainter.dimOf(accent, 1f));
        assertEquals(0xFF000000, LyricRingPainter.dimOf(accent, -2f));
        assertEquals(accent, LyricRingPainter.dimOf(accent, 4f));
        assertEquals(0xFF000000, LyricRingPainter.dimOf(accent, Float.NaN));
    }
}
