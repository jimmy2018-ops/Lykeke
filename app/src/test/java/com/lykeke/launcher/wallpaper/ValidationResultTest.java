package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link ValidationResult} 门槛判定单测：纯 Java，不需要 android 环境。
 *
 * <p>锁死口径：长边 &gt; 1920 或短边 &gt; 1080 判超，1080p 恰好等于门槛按放行；
 * 读不到宽高（0 / 负数）记未知且不打扰用户。
 */
public class ValidationResultTest {

    private static void assertOversize(int width, int height) {
        ValidationResult r = ValidationResult.of(width, height);
        assertEquals("应判超限：" + width + "×" + height, ValidationResult.LEVEL_OVERSIZE, r.level());
        assertTrue(r.shouldWarn());
        assertEquals(width, r.width());
        assertEquals(height, r.height());
    }

    private static void assertOk(int width, int height) {
        ValidationResult r = ValidationResult.of(width, height);
        assertEquals("应放行：" + width + "×" + height, ValidationResult.LEVEL_OK, r.level());
        assertFalse("放行的视频不弹提示", r.shouldWarn());
    }

    @Test
    public void thresholdSizedVideoPasses() {
        assertOk(1920, 1080);
        assertOk(1280, 720);
        assertOk(1024, 600);
        assertOk(640, 480);
    }

    @Test
    public void longEdgeOverLimitWarns() {
        assertOversize(2560, 1440);
        assertOversize(3840, 2160);
        assertOversize(1921, 1080);          // 只超一个像素也算超
    }

    @Test
    public void portraitVideoIsJudgedByItsOwnShortEdge() {
        // 竖屏 1080×1920：长边 1920 没超，短边 1080 也没超 → 放行
        assertOk(1080, 1920);
        // 竖屏 1440×2560：长边 2560 超了
        assertOversize(1440, 2560);
        // 竖屏 1080×1921：长边超
        assertOversize(1080, 1921);
    }

    @Test
    public void shortEdgeOverLimitWarnsEvenWhenLongEdgeFits() {
        // 竖屏 1081×1920 在真实素材里少见，但门槛必须按短边一致生效
        assertOversize(1081, 1920);
        assertOversize(1920, 1081);
    }

    @Test
    public void unreadableSizeIsUnknownAndSilent() {
        int[][] cases = {{0, 0}, {0, 1080}, {1920, 0}, {-1, -1}, {-1920, 1080}};
        for (int[] size : cases) {
            ValidationResult r = ValidationResult.of(size[0], size[1]);
            assertEquals("读不到宽高应记未知：" + size[0] + "×" + size[1],
                    ValidationResult.LEVEL_UNKNOWN, r.level());
            assertFalse("未知一律静默放行", r.shouldWarn());
        }
    }

    @Test
    public void unknownCarriesNoDimensions() {
        ValidationResult r = ValidationResult.unknown();

        assertEquals(ValidationResult.LEVEL_UNKNOWN, r.level());
        assertEquals(0, r.width());
        assertEquals(0, r.height());
        assertFalse(r.shouldWarn());
    }

    @Test
    public void thresholdsAreDeclaredOnce() {
        assertEquals(1920, ValidationResult.MAX_LONG_EDGE);
        assertEquals(1080, ValidationResult.MAX_SHORT_EDGE);
    }
}
