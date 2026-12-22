package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>本轮验收的核心断言在这里</b>：同一份设计数据在 1280×720 / 1080×600 /
 * 1024×600 三档下摆位关系一致。三档的屏比分别是 1.78 / 1.8 / 1.71，
 * 与基准比 1.78 都不完全相同（1080×600 与 1024×600 都是一样），
 * 因此「留边还是拉伸」的策略在这里被逐条钉住。
 */
public class DesignerViewportTest {

    /** 1280×720（基准档，与基准比完全一致）。 */
    private static final DesignerViewport BASE = DesignerViewport.of(1280, 720);

    /** 1080×600 车机屏。 */
    private static final DesignerViewport NARROW = DesignerViewport.of(1080, 600);

    /** 1024×600 车机屏。 */
    private static final DesignerViewport SMALL = DesignerViewport.of(1024, 600);

    // ---------------- 1. 画布尺寸 ----------------

    @Test
    public void canvasWidthAlwaysFillsScreen() {
        assertEquals(1280, BASE.canvasWidth());
        assertEquals(1080, NARROW.canvasWidth());
        assertEquals(1024, SMALL.canvasWidth());
    }

    @Test
    public void canvasHeightIsScaledBaseHeightClampedToScreen() {
        // 基准档：720 × 100% = 720，正好等于屏高
        assertEquals(720, BASE.canvasHeight());
        // 1080：720 × 1080/1280 = 607.5 → 608，高于屏高 600，钳到 600
        assertEquals(600, NARROW.canvasHeight());
        // 1024：720 × 0.8 = 576，低于屏高 600，保留 576（上下各留 12px）
        assertEquals(576, SMALL.canvasHeight());
    }

    // ---------------- 2. 留边策略 ----------------

    @Test
    public void verticalOffsetIsHalfOfSpareHeight() {
        // 基准档与 1080 档都没有多余高度（画布已钳到屏高），偏移为 0
        assertEquals(0, BASE.offsetY());
        assertEquals(0, NARROW.offsetY());
        // 1024：600 - 576 = 24，上下各 12
        assertEquals(12, SMALL.offsetY());
    }

    @Test
    public void tallerScreenKeepsCanvasCentered() {
        // 1024×720：画布高 576，剩余 144，上下各 72
        DesignerViewport square = DesignerViewport.of(1024, 720);
        assertEquals(576, square.canvasHeight());
        assertEquals(72, square.offsetY());
        // 画布底边不超出屏底
        assertTrue(square.offsetY() + square.canvasHeight() <= square.screenHeight());
    }

    @Test
    public void screenYAddsOffset() {
        // 1024 档：基准 0 → 屏幕 12；基准 576 → 屏幕 588
        assertEquals(12, SMALL.screenY(0));
        assertEquals(588, SMALL.screenY(DesignScale.BASE_HEIGHT));
        // 基准档：偏移 0，一一对应
        assertEquals(0, BASE.screenY(0));
        assertEquals(720, BASE.screenY(DesignScale.BASE_HEIGHT));
    }

    // ---------------- 3. 触摸格号：三档一致 ----------------

    @Test
    public void samePhysicalRatioMapsToSameCellOnThreeScreens() {
        int cells = CardGrid.CELLS;
        // 屏宽正中（3.0 格处）：三档都是第 3 格
        assertEquals(3, BASE.cellAt(640, cells));
        assertEquals(3, NARROW.cellAt(540, cells));
        assertEquals(3, SMALL.cellAt(512, cells));
        // 屏宽 1/4（1.5 格处）：三档都是第 1 格
        assertEquals(1, BASE.cellAt(320, cells));
        assertEquals(1, NARROW.cellAt(270, cells));
        assertEquals(1, SMALL.cellAt(256, cells));
        // 屏宽 3/4（4.5 格处）：三档都是第 4 格
        assertEquals(4, BASE.cellAt(960, cells));
        assertEquals(4, NARROW.cellAt(810, cells));
        assertEquals(4, SMALL.cellAt(768, cells));
        // 落在最右侧一格内：三档都是最后一格（下标 5）
        assertEquals(5, BASE.cellAt(1279, cells));
        assertEquals(5, NARROW.cellAt(1079, cells));
        assertEquals(5, SMALL.cellAt(1023, cells));
        // 紧贴左边：三档都是第 0 格
        assertEquals(0, BASE.cellAt(1, cells));
        assertEquals(0, NARROW.cellAt(1, cells));
        assertEquals(0, SMALL.cellAt(1, cells));
    }

    @Test
    public void cellAtClampsOutOfRangeInput() {
        int cells = CardGrid.CELLS;
        assertEquals(0, BASE.cellAt(-100, cells));
        assertEquals(0, BASE.cellAt(0, cells));
        assertEquals(5, BASE.cellAt(99999, cells));
        // 格数非法时不除零
        assertEquals(0, BASE.cellAt(640, 0));
        assertEquals(0, BASE.cellAt(640, -6));
    }

    @Test
    public void baseXIsInverseOfScaled() {
        // 1280 档：恒等
        assertEquals(0, BASE.baseX(0));
        assertEquals(640, BASE.baseX(640));
        // 1080 档：屏幕 1080 → 基准 1280；屏幕 0 → 基准 0
        assertEquals(0, NARROW.baseX(0));
        assertEquals(1280, NARROW.baseX(1080));
        // 超出屏宽钳到基准右边界
        assertEquals(1280, NARROW.baseX(99999));
        // 负数钳到 0
        assertEquals(0, NARROW.baseX(-5));
    }

    // ---------------- 4. 极端输入 ----------------

    @Test
    public void emptyViewportNeverCrashes() {
        int[] badWidths = {0, -1, Integer.MIN_VALUE};
        for (int width : badWidths) {
            DesignerViewport viewport = DesignerViewport.of(width, 600);
            assertFalse("屏宽 " + width + " 应判定不可用", viewport.isUsable());
            assertEquals(0, viewport.screenWidth());
            assertEquals(0, viewport.canvasHeight());
            assertEquals(0, viewport.offsetY());
            assertEquals(0, viewport.scalePermille());
            assertEquals(0, viewport.cellAt(100, CardGrid.CELLS));
            assertEquals(0, viewport.baseX(100));
            assertEquals("画布未就绪", viewport.label());
        }
        // 屏高非法同样退回空视口
        assertFalse(DesignerViewport.of(1280, 0).isUsable());
        assertFalse(DesignerViewport.of(1280, -720).isUsable());
    }

    @Test
    public void labelShowsScreenAndPercentage() {
        assertEquals("1280×720 · 100%", BASE.label());
        assertEquals("1080×600 · 84%", NARROW.label());
        assertEquals("1024×600 · 80%", SMALL.label());
    }

    @Test
    public void scalePermilleIsReportedPerScreen() {
        assertEquals(1000, BASE.scalePermille());
        assertEquals(844, NARROW.scalePermille());
        assertEquals(800, SMALL.scalePermille());
    }
}
