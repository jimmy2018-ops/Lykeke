package com.lykeke.launcher.ui;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 */
public class FramePercentilesTest {

    @Test
    public void emptySamplesReportMissingInsteadOfZero() {
        assertEquals(-1L, FramePercentiles.percentile(new long[0], 50));
        assertEquals(-1L, FramePercentiles.percentile(null, 90));
        assertEquals(-1L, FramePercentiles.max(new long[0]));
        assertEquals(-1L, FramePercentiles.average(null));
    }

    @Test
    public void nearestRankMatchesHandComputedValues() {
        long[] samples = new long[100];
        for (int i = 0; i < 100; i++) {
            samples[i] = i + 1;
        }
        assertEquals(50L, FramePercentiles.percentile(samples, 50));
        assertEquals(90L, FramePercentiles.percentile(samples, 90));
        assertEquals(99L, FramePercentiles.percentile(samples, 99));
        assertEquals(100L, FramePercentiles.percentile(samples, 100));
        assertEquals(1L, FramePercentiles.percentile(samples, 0));
    }

    @Test
    public void percentileClampsOutOfRangeInput() {
        long[] samples = {3L, 1L, 2L};
        assertEquals(1L, FramePercentiles.percentile(samples, -10));
        assertEquals(3L, FramePercentiles.percentile(samples, 150));
    }

    @Test
    public void singleSampleIsEveryPercentile() {
        long[] samples = {42L};
        assertEquals(42L, FramePercentiles.percentile(samples, 0));
        assertEquals(42L, FramePercentiles.percentile(samples, 50));
        assertEquals(42L, FramePercentiles.percentile(samples, 100));
        assertEquals(42L, FramePercentiles.max(samples));
        assertEquals(42L, FramePercentiles.average(samples));
    }

    @Test
    public void inputOrderIsNotMutated() {
        long[] samples = {9L, 1L, 5L};
        FramePercentiles.percentile(samples, 50);
        assertArrayEquals(new long[]{9L, 1L, 5L}, samples);
    }

    @Test
    public void maxAndAverageUseTheWholeSample() {
        long[] samples = {4L, 8L, 6L};
        assertEquals(8L, FramePercentiles.max(samples));
        assertEquals(6L, FramePercentiles.average(samples));
    }
}
