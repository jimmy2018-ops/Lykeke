package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link GestureZones} 单测：下部手势带的边界判定。
 *
 * <p>带内上滑开抽屉、带外上滑切视频，两种行为只差在起手位置。这里把
 * 「正好落在带上沿」「带宽非法」「高度还没量出来」几种边界全部钉死。
 */
public class GestureZonesTest {

    /** 600px 高的模式区 + 160px 手势带：带上沿在 y = 440。 */
    private static final int HEIGHT = 600;
    private static final int BAND = 160;

    @Test
    public void insideTheBandIsRecognized() {
        assertTrue("带正中起手算带内", GestureZones.isBottomBand(HEIGHT - BAND / 2, HEIGHT, BAND));
        assertTrue("贴底边起手算带内", GestureZones.isBottomBand(HEIGHT - 1, HEIGHT, BAND));
    }

    @Test
    public void startExactlyOnTheBandEdgeCountsAsInside() {
        assertTrue("起手点恰好等于 height - bandPx 时算带内",
                GestureZones.isBottomBand(HEIGHT - BAND, HEIGHT, BAND));
    }

    @Test
    public void justAboveTheBandIsOutside() {
        assertFalse(GestureZones.isBottomBand(HEIGHT - BAND - 1, HEIGHT, BAND));
        assertFalse("屏幕上半部明显在带外", GestureZones.isBottomBand(0, HEIGHT, BAND));
    }

    @Test
    public void nonPositiveBandIsNeverInside() {
        assertFalse(GestureZones.isBottomBand(HEIGHT - 1, HEIGHT, 0));
        assertFalse(GestureZones.isBottomBand(HEIGHT - 1, HEIGHT, -BAND));
    }

    @Test
    public void degenerateHeightIsNeverInside() {
        assertFalse("容器高度还没量出来（0）时一律不在带内", GestureZones.isBottomBand(0, 0, BAND));
    }

    @Test
    public void negativeStartYIsRejected() {
        assertFalse("起手点为负不属于任何可视区", GestureZones.isBottomBand(-1, HEIGHT, BAND));
        assertFalse(GestureZones.isBottomBand(-1000, HEIGHT, BAND));
    }
}
