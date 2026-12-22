package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 告警带几何单测（§4A.3 三行：同宽 / 贴住 / 同高）。
 *
 * <p>为什么值得单测：带的位置由 Dock 的<b>实测矩形</b>推出来（Dock 高度有三档、
 * 用户可调），换算写错不会崩，只会表现为「带与 Dock 之间裂一条缝」或「带压住 Dock」——
 * 那种错在 1024×600 上只有几个像素，最容易沉进截图里没人发现。
 */
public class AlertBandGeometryTest {

    private static final int SCREEN_W = 1280;
    private static final int SCREEN_H = 720;
    private static final int DOCK_LEFT = 12;
    private static final int DOCK_RIGHT = SCREEN_W - 12;
    private static final int DOCK_HEIGHT = 64;
    private static final int DOCK_TOP = SCREEN_H - 16 - DOCK_HEIGHT;

    @Test
    public void bandIsSameWidthAsDock() {
        int[] rect = AlertBandGeometry.rectOf(DOCK_LEFT, DOCK_RIGHT, DOCK_TOP, DOCK_HEIGHT);

        assertEquals("左缘与 Dock 同", DOCK_LEFT, rect[0]);
        assertEquals("右缘与 Dock 同（12..1268）", DOCK_RIGHT, rect[2]);
    }

    @Test
    public void bandSitsDirectlyOnDockTopEdgeWithZeroGap() {
        int[] rect = AlertBandGeometry.rectOf(DOCK_LEFT, DOCK_RIGHT, DOCK_TOP, DOCK_HEIGHT);

        assertEquals("下沿就是 Dock 上沿（§4A.3 第 2 行）", DOCK_TOP, rect[3]);
        assertEquals("§4A.3 第 7 行：间隙 0dp", 0, AlertBandGeometry.GAP_DP);
        assertEquals("上沿 = 下沿 − 带高", DOCK_TOP - DOCK_HEIGHT, rect[1]);
    }

    @Test
    public void bandHeightEqualsDockHeight() {
        int[] rect = AlertBandGeometry.rectOf(DOCK_LEFT, DOCK_RIGHT, DOCK_TOP, DOCK_HEIGHT);

        assertEquals("§4A.3 第 3 行：与 Dock 同高", DOCK_HEIGHT, AlertBandGeometry.heightOf(rect));
    }

    @Test
    public void radiusIsHalfOfHeight() {
        assertEquals("胶囊档：32dp = 64 ÷ 2（§4A.3 第 4 行）",
                32, AlertBandGeometry.radiusOf(64));
        assertEquals("紧凑档 Dock 48dp → 圆角 24dp", 24, AlertBandGeometry.radiusOf(48));
        assertEquals("宽松档 Dock 72dp → 圆角 36dp", 36, AlertBandGeometry.radiusOf(72));
    }

    @Test
    public void screenTopEdgeClipsTheBandInsteadOfGoingNegative() {
        int[] rect = AlertBandGeometry.rectOf(DOCK_LEFT, DOCK_RIGHT, 40, DOCK_HEIGHT);

        assertEquals("被屏幕顶边裁到时上沿停在 0", 0, rect[1]);
        assertEquals("高度按实际剩余算，不画半条带", 40, AlertBandGeometry.heightOf(rect));
    }

    @Test
    public void zeroOrNegativeInputIsSafe() {
        int[] rect = AlertBandGeometry.rectOf(0, 0, 0, 0);

        for (int value : rect) {
            assertEquals("任何一项都不许是负数", Math.max(0, value), value);
        }
        assertEquals(0, AlertBandGeometry.heightOf(rect));
        assertEquals(0, AlertBandGeometry.heightOf(null));
    }

    @Test
    public void reversedEdgesAreNormalized() {
        int[] rect = AlertBandGeometry.rectOf(1268, 12, DOCK_TOP, DOCK_HEIGHT);

        assertEquals("左右写反也要给出 left ≤ right", 12, rect[0]);
        assertEquals(1268, rect[2]);
    }

    @Test
    public void touchInsideTheRectBelongsToTheBand() {
        int[] rect = AlertBandGeometry.rectOf(DOCK_LEFT, DOCK_RIGHT, DOCK_TOP, DOCK_HEIGHT);

        assertEquals("带正中属于带", true, AlertBandGeometry.contains(rect, 640f, DOCK_TOP - 32f));
        assertEquals("左缘算在内", true, AlertBandGeometry.contains(rect, 12f, DOCK_TOP - 1f));
        assertEquals("右缘不算（半开区间）", false,
                AlertBandGeometry.contains(rect, (float) DOCK_RIGHT, DOCK_TOP - 1f));
    }

    @Test
    public void touchOutsideTheRectGoesToDesktop() {
        int[] rect = AlertBandGeometry.rectOf(DOCK_LEFT, DOCK_RIGHT, DOCK_TOP, DOCK_HEIGHT);

        assertEquals("带上方的桌面照常到桌面（§4A.4 第 4 条）", false,
                AlertBandGeometry.contains(rect, 640f, DOCK_TOP - DOCK_HEIGHT - 1f));
        assertEquals("Dock 本身不属于带", false,
                AlertBandGeometry.contains(rect, 640f, DOCK_TOP + 1f));
        assertEquals("带左边之外", false, AlertBandGeometry.contains(rect, 11f, DOCK_TOP - 32f));
        assertEquals("null 矩形不拦任何触摸", false, AlertBandGeometry.contains(null, 1f, 1f));
    }
}
