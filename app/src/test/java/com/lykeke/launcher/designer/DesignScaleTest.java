package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>三档车机屏钉死</b>：1280×720（基准档）/ 1080×600 / 1024×600。
 * 这三档是 {@code 项目约定.md} §1 写明的目标屏，换算口径一旦漂移，
 * 设计器摆位就会在某一档上整体偏一截。
 *
 * <p><b>取整口径写死成「四舍五入」</b>：{@code (base × W + 640) / 1280}。
 * 截断与四舍五入在单值上只差半像素，但一条贴边的提示条横向累加十几段之后
 * 会整体偏移几像素——那正是「换个分辨率摆位就乱」的成因之一。
 */
public class DesignScaleTest {

    /** 基准档屏宽。 */
    private static final int W1280 = 1280;

    /** 1080×600 车机屏宽。 */
    private static final int W1080 = 1080;

    /** 1024×600 车机屏宽。 */
    private static final int W1024 = 1024;

    // ---------------- 1. 三档换算 ----------------

    @Test
    public void scaledMatchesHandComputedValuesOnThreeScreens() {
        // 基准档：一个像素都不变
        assertEquals(100, DesignScale.scaled(100, W1280));
        assertEquals(1280, DesignScale.scaled(1280, W1280));
        // 1080 / 1280 = 0.84375：100 → 84.375 → 84；1280 → 1080
        assertEquals(84, DesignScale.scaled(100, W1080));
        assertEquals(1080, DesignScale.scaled(1280, W1080));
        // 1024 / 1280 = 0.8：100 → 80；1280 → 1024
        assertEquals(80, DesignScale.scaled(100, W1024));
        assertEquals(1024, DesignScale.scaled(1280, W1024));
    }

    @Test
    public void roundingIsHalfUpNotTruncation() {
        // 64 × 0.84375 = 54.0 精确；65 × 0.84375 = 54.84 → 55（截断会得 54）
        assertEquals(54, DesignScale.scaled(64, W1080));
        assertEquals(55, DesignScale.scaled(65, W1080));
        // 3 × 0.8 = 2.4 → 2；4 × 0.8 = 3.2 → 3
        assertEquals(2, DesignScale.scaled(3, W1024));
        assertEquals(3, DesignScale.scaled(4, W1024));
        // 半档：2 × 0.8 = 1.6 → 2；1 × 0.8 = 0.8 → 1（截断会得 0）
        assertEquals(2, DesignScale.scaled(2, W1024));
        assertEquals(1, DesignScale.scaled(1, W1024));
    }

    @Test
    public void scaledKeepsRelativeOrderAcrossScreens() {
        // 摆位关系一致：A 在 B 左边，三档屏上都成立；间距也保持同向收缩
        int[] bases = {0, 120, 300, 640, 1280};
        int[] widths = {W1280, W1080, W1024};
        for (int width : widths) {
            int previous = -1;
            for (int base : bases) {
                int px = DesignScale.scaled(base, width);
                assertTrue("屏宽 " + width + " 上 base " + base + " 应单调不减", px >= previous);
                previous = px;
            }
        }
    }

    // ---------------- 2. 缩放比千分数 ----------------

    @Test
    public void scalePermilleIsExactForThreeScreens() {
        assertEquals(1000, DesignScale.scalePermille(W1280));
        // 1080 / 1280 = 0.84375 → 843.75‰ → 844‰
        assertEquals(844, DesignScale.scalePermille(W1080));
        assertEquals(800, DesignScale.scalePermille(W1024));
    }

    // ---------------- 3. 极端输入 ----------------

    @Test
    public void extremeInputsNeverDivideByZero() {
        int[] badWidths = {0, -1, -1280, Integer.MIN_VALUE};
        for (int width : badWidths) {
            assertEquals("屏宽 " + width + " 必须返回 0", 0, DesignScale.scaled(100, width));
            assertEquals(0, DesignScale.scalePermille(width));
            assertFalse(DesignScale.isValidWidth(width));
        }
    }

    @Test
    public void nonPositiveBaseValuesReturnZero() {
        assertEquals(0, DesignScale.scaled(0, W1280));
        assertEquals(0, DesignScale.scaled(-5, W1280));
        assertEquals(0, DesignScale.scaled(Integer.MIN_VALUE, W1280));
    }

    @Test
    public void extremeButLegalWidthDoesNotOverflow() {
        // 极小屏宽：1px 屏上任何基准值都只会落到 0 或 1，不溢出、不抛
        for (int base : new int[]{1, 100, 1280, 1_000_000}) {
            int px = DesignScale.scaled(base, 1);
            assertTrue("1px 屏上 base " + base + " 不能是负数", px >= 0);
            assertTrue("1px 屏上 base " + base + " 不能超过 1000", px <= 1000);
        }
        assertTrue(DesignScale.isValidWidth(1));
    }

    @Test
    public void wideScreenScalesUpProportionally() {
        // 2560 宽（两倍基准）：512 基准 → 1024，仍在 int 范围内
        assertEquals(1024, DesignScale.scaled(512, 2560));
        assertEquals(2000, DesignScale.scalePermille(2560));
    }
}
