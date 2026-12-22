package com.lykeke.launcher.hud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * HUD 分辨率探测单测（纯 JVM，差距表 #83）。
 *
 * <p>钉死两条：<b>探测不到就返回 null</b>（调用方据此不画），
 * 以及<b>色带几何的比例</b>（宽度跟屏宽、高度是屏高十分之一、都夹在上下限内并取偶数）。
 * 位图本身不在这里验 —— 它要 {@code Bitmap}，在 JVM 上是空实现桩。
 */
public class HudResolutionTest {

    // ---------------------------------------------------------------- of()

    @Test
    public void typicalCarHudResolutionsAreAccepted() {
        assertNotNull(HudResolution.of(1920, 720));
        assertNotNull(HudResolution.of(800, 480));
        assertNotNull(HudResolution.of(480, 240));
    }

    @Test
    public void boundariesAreInclusive() {
        assertNotNull(HudResolution.of(HudResolution.MIN_W, HudResolution.MIN_H));
        assertNotNull(HudResolution.of(HudResolution.MAX_W, HudResolution.MAX_H));
    }

    @Test
    public void outOfRangeIsNullNotAGuess() {
        assertNull("太窄", HudResolution.of(HudResolution.MIN_W - 1, 240));
        assertNull("太宽", HudResolution.of(HudResolution.MAX_W + 1, 240));
        assertNull("太矮", HudResolution.of(480, HudResolution.MIN_H - 1));
        assertNull("太高", HudResolution.of(480, HudResolution.MAX_H + 1));
        assertNull("全零", HudResolution.of(0, 0));
        assertNull("负数", HudResolution.of(-1920, -720));
    }

    // ---------------------------------------------------------------- parse()

    @Test
    public void parsesEverySeparatorForm() {
        assertEquals(HudResolution.of(1920, 720), HudResolution.parse("HUD-3 1920x720"));
        assertEquals(HudResolution.of(800, 480), HudResolution.parse("hud 800X480"));
        assertEquals(HudResolution.of(480, 240), HudResolution.parse("480*240"));
        assertEquals("全角乘号也认", HudResolution.of(640, 320), HudResolution.parse("640×320"));
    }

    @Test
    public void takesTheLastSizeInTheText() {
        assertEquals("设备名里的数字不该被当成尺寸",
                HudResolution.of(1920, 720),
                HudResolution.parse("LYNKCO-01 2x3 HUD 1920x720"));
    }

    @Test
    public void unparsableTextGivesNull() {
        assertNull(HudResolution.parse(null));
        assertNull(HudResolution.parse(""));
        assertNull(HudResolution.parse("   "));
        assertNull("没有尺寸", HudResolution.parse("HUD-3"));
        assertNull("只有一维", HudResolution.parse("1920"));
    }

    @Test
    public void parsedButInvalidSizeGivesNull() {
        assertNull("1x1 不是 HUD 屏", HudResolution.parse("1x1"));
        assertNull("超出上限", HudResolution.parse("99999x99999"));
    }

    // ---------------------------------------------------------------- 色带几何

    @Test
    public void barWidthFollowsTheScreenAndIsEven() {
        assertEquals(800, HudResolution.of(800, 480).barWidth());
        assertEquals("1920 超过上限，夹到 1280", HudResolution.BAR_MAX_W,
                HudResolution.of(1920, 720).barWidth());
        assertEquals("太窄的屏夹到下限", HudResolution.BAR_MIN_W,
                HudResolution.of(120, 480).barWidth());
        assertEquals("奇数取偶", 480, HudResolution.of(481, 480).barWidth());
    }

    @Test
    public void barHeightIsOneTenthOfTheScreenClampedAndEven() {
        assertEquals("480 / 10 = 48，正好在上限", 48, HudResolution.of(1920, 480).barHeight());
        assertEquals("720 / 10 = 72，被夹到 48", HudResolution.BAR_MAX_H,
                HudResolution.of(1920, 720).barHeight());
        assertEquals("240 / 10 = 24", 24, HudResolution.of(480, 240).barHeight());
        assertEquals("太薄夹到下限", HudResolution.BAR_MIN_H,
                HudResolution.of(480, 40).barHeight());
        assertEquals("奇数取偶", 24, HudResolution.of(480, 245).barHeight());
    }

    @Test
    public void barGeometryIsAlwaysUsableForDrawing() {
        int[][] sizes = {{64, 32}, {480, 240}, {800, 480}, {1280, 720}, {4096, 4096}};
        for (int[] size : sizes) {
            HudResolution r = HudResolution.of(size[0], size[1]);
            assertNotNull(HudResolution.of(size[0], size[1]).toString(), r);
            assertTrue("宽必须 > 0：" + r, r.barWidth() > 0);
            assertTrue("高必须 > 0：" + r, r.barHeight() > 0);
            assertEquals("宽必须是偶数：" + r, 0, r.barWidth() % 2);
            assertEquals("高必须是偶数：" + r, 0, r.barHeight() % 2);
        }
    }

    // ---------------------------------------------------------------- 值语义

    @Test
    public void equalsAndHashCodeAreValueBased() {
        HudResolution a = HudResolution.of(800, 480);
        HudResolution b = HudResolution.of(800, 480);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertFalse(a.equals(HudResolution.of(800, 481)));
        assertFalse(a.equals(null));
        assertFalse(a.equals("800x480"));
    }

    @Test
    public void accessorsReturnTheGivenSize() {
        HudResolution r = HudResolution.of(800, 480);

        assertEquals(800, r.width());
        assertEquals(480, r.height());
        assertEquals("800x480", r.toString());
    }

    // ---------------------------------------------------------------- 与 Tmc 的接口

    @Test
    public void unknownResolutionMakesTmcRefuseToRender() {
        HudPalette palette = new HudPalette(0xFF000001, 0xFF000002, 0xFF000003,
                0xFF000004, 0xFF000005, 0xFF000006, 0xFF000007);

        assertNull("探测不到就不画：返回 null 而不是一张 480x24 的假图",
                Tmc.buildJpeg(new int[]{0, 1, 2}, palette, (HudResolution) null));
    }

    @Test
    public void layoutWorksForAnyScreenWidth() {
        int[] levels = {0, 1, 2, 3};
        for (int width : new int[]{160, 480, 800, 1280}) {
            Tmc.Segment[] segments = Tmc.layout(levels, width);
            assertEquals(levels.length, segments.length);
            int sum = 0;
            for (Tmc.Segment s : segments) {
                sum += s.width;
            }
            assertEquals("分段总和必须等于屏宽：" + width, width, sum);
            assertEquals("首段从 0 开始", 0, segments[0].x);
        }
        assertArrayEquals(new int[]{0, 1, 2, 3}, levels);
    }
}
