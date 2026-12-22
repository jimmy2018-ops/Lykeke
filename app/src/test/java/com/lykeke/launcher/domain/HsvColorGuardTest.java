package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>本轮把「不做取色器」改成「做接口」的全部依据都在这里</b>：
 * 这个顾虑的答案是三档护栏——{@link ColorPickerGuard} 的判定被下面
 * {@link #theThreeLevelsSplitAtExactlyTheExpectedRatios()} 逐格钉住：
 * 同一支色压同一个底，4.5 以上放行、3.0~4.5 警告、3.0 以下拦。
 *
 * <p>覆盖：
 * <ul>
 *   <li>{@link HsvColor} 的 RGB↔HSV 往返、色相归一、坐标换算、脏值兜底；</li>
 *   <li>{@link ColorPickerGuard} 三档边界、阈值与 {@code check_contrast.py} 同值、
 *       「改回去」的落点；</li>
 *   <li>{@link ColorPickerSettings} 默认关、三个键各存各的、回读一致。</li>
 * </ul>
 */
public class HsvColorGuardTest {

    // ---------------- HSV 往返 ----------------

    /** 四支纯色的往返：红 / 绿 / 蓝 / 白，各走一遍 RGB→HSV→RGB。 */
    @Test
    public void pureColorsSurviveARoundTrip() {
        int[] colors = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFFFF, 0xFF000000};
        for (int color : colors) {
            float[] hsv = HsvColor.fromArgb(color);
            int back = HsvColor.toArgb(hsv[0], hsv[1], hsv[2]);
            assertEquals("0x" + Integer.toHexString(color) + " 往返后必须一模一样",
                    color, back);
        }
    }

    /** 色相：红 0 / 黄 60 / 绿 120 / 青 180 / 蓝 240 / 洋红 300。 */
    @Test
    public void hueOfTheSixPrimaryColors() {
        assertEquals(0f, HsvColor.fromArgb(0xFFFF0000)[0], 0.01f);
        assertEquals(60f, HsvColor.fromArgb(0xFFFFFF00)[0], 0.01f);
        assertEquals(120f, HsvColor.fromArgb(0xFF00FF00)[0], 0.01f);
        assertEquals(180f, HsvColor.fromArgb(0xFF00FFFF)[0], 0.01f);
        assertEquals(240f, HsvColor.fromArgb(0xFF0000FF)[0], 0.01f);
        assertEquals(300f, HsvColor.fromArgb(0xFFFF00FF)[0], 0.01f);
    }

    /** 灰阶没有色相：一律 0，不许出现 NaN（NaN 会让下游的夹取全部失效）。 */
    @Test
    public void greyHasNoHueButNeverNaN() {
        for (int grey = 0x000000; grey <= 0xFFFFFF; grey += 0x111111) {
            float[] hsv = HsvColor.fromArgb(0xFF000000 | grey);
            assertEquals(0f, hsv[0], 0.0001f);
            assertEquals("灰阶的饱和度恒 0", 0f, hsv[1], 0.0001f);
            assertFalse(Float.isNaN(hsv[0]));
            assertFalse(Float.isNaN(hsv[1]));
            assertFalse(Float.isNaN(hsv[2]));
        }
    }

    /** 色相归一：负角与超过一圈的角都绕回来；NaN / 无穷落 0。 */
    @Test
    public void hueWrapsIntoOneTurn() {
        assertEquals(350f, HsvColor.normalizeHue(-10f), 0.01f);
        assertEquals(10f, HsvColor.normalizeHue(370f), 0.01f);
        assertEquals(0f, HsvColor.normalizeHue(360f), 0.01f);
        assertEquals(0f, HsvColor.normalizeHue(-720f), 0.01f);
        assertEquals(0f, HsvColor.normalizeHue(Float.NaN), 0.01f);
        assertEquals(0f, HsvColor.normalizeHue(Float.POSITIVE_INFINITY), 0.01f);
    }

    /** 饱和度 / 明度越界一律夹到 [0,1]；NaN 落 0。 */
    @Test
    public void componentsAreClamped() {
        assertEquals(0f, HsvColor.clamp01(-2f), 0.0001f);
        assertEquals(1f, HsvColor.clamp01(4f), 0.0001f);
        assertEquals(0f, HsvColor.clamp01(Float.NaN), 0.0001f);
        assertEquals(0.5f, HsvColor.clamp01(0.5f), 0.0001f);
        // 越界传入 toArgb 也不崩，且等于被人为夹过的结果
        assertEquals(HsvColor.toArgb(0f, 1f, 1f), HsvColor.toArgb(0f, 9f, 9f));
        assertEquals(HsvColor.toArgb(0f, 0f, 0f), HsvColor.toArgb(0f, -1f, -1f));
    }

    /** 坐标 ↔ 色相：两端与中点；宽度为 0 时不除以零。 */
    @Test
    public void hueCoordinatesRoundTrip() {
        assertEquals(0f, HsvColor.hueAt(0, 360), 0.01f);
        assertEquals(180f, HsvColor.hueAt(180, 360), 0.01f);
        assertEquals("最右端绕回 0：360 与 0 是同一个点",
                0f, HsvColor.hueAt(360, 360), 0.01f);
        assertEquals("宽度为 0 不许除以零", 0f, HsvColor.hueAt(10, 0), 0.0001f);
        for (float hue = 0f; hue < 360f; hue += 17f) {
            // 允许一个像素的量化误差：hueX 取整后再反解，最坏差 half-pixel × 360/500
            int x = HsvColor.hueX(hue, 500);
            float back = HsvColor.hueAt(x, 500);
            float diff = Math.abs(hue - back);
            diff = Math.min(diff, 360f - diff);     // 跨 0 点时要按绕回来比
            assertTrue("游标位置与反解必须一致（hue=" + hue + " back=" + back + "）",
                    diff <= 1.0f);
        }
    }

    /** SV 面板：左 0 右 1、上 1 下 0；脏尺寸不崩。 */
    @Test
    public void svPanelMapsTopLeftCornerCorrectly() {
        float[] topLeft = HsvColor.svAt(0, 0, 100, 100);
        assertEquals("左上角：饱和度 0、明度 1", 0f, topLeft[0], 0.0001f);
        assertEquals(1f, topLeft[1], 0.0001f);

        float[] bottomRight = HsvColor.svAt(100, 100, 100, 100);
        assertEquals("右下角：饱和度 1、明度 0", 1f, bottomRight[0], 0.0001f);
        assertEquals(0f, bottomRight[1], 0.0001f);

        float[] degenerate = HsvColor.svAt(50, 50, 0, 0);
        assertEquals(0f, degenerate[0], 0.0001f);
        assertEquals(0f, degenerate[1], 0.0001f);
    }

    // ---------------- 对比度护栏 ----------------

    /**
     * <b>三档边界必须精确落在 4.5 / 3.0 上</b>——这是本轮护栏是否成立的核心证据。
     *
     * <p>做法是拿真实的黑白底色去卡：
     * <ul>
     *   <li>纯黑字压纯白底 = 21:1，必过；</li>
     *   <li>纯黑字压纯黑底 = 1:1，必拦；</li>
     *   <li>中间那档用 {@code #767676} 压白（约 4.54:1，刚好过 4.5）；
     *       {@code #949494} 压白（约 3.03:1，落在 3.0~4.5 之间 = 警告）；</li>
     *   <li>{@code #B0B0B0} 压白（约 2.2:1，必拦）。</li>
     * </ul>
     */
    @Test
    public void theThreeLevelsSplitAtExactlyTheExpectedRatios() {
        assertEquals("阈值必须与 check_contrast.py 同值", 4.5, ColorPickerGuard.TEXT_MIN, 0.0001);
        assertEquals("派单要求的硬门槛", 3.0, ColorPickerGuard.STATE_MIN, 0.0001);

        assertEquals(ColorPickerGuard.LEVEL_PASS,
                ColorPickerGuard.levelOf(0xFF000000, 0xFFFFFFFF));
        assertEquals(ColorPickerGuard.LEVEL_BLOCK,
                ColorPickerGuard.levelOf(0xFF000000, 0xFF000000));
        assertEquals("4.54:1 该过",
                ColorPickerGuard.LEVEL_PASS, ColorPickerGuard.levelOf(0xFF767676, 0xFFFFFFFF));
        assertEquals("3.03:1 该只警告",
                ColorPickerGuard.LEVEL_WARN, ColorPickerGuard.levelOf(0xFF949494, 0xFFFFFFFF));
        assertEquals("2.2:1 该拦",
                ColorPickerGuard.LEVEL_BLOCK, ColorPickerGuard.levelOf(0xFFB0B0B0, 0xFFFFFFFF));
    }

    /** 只有「拦」那一档不许保存；「警告」仍然能存——这才是「给自由」而不是「不给选」。 */
    @Test
    public void onlyTheBlockedLevelPreventsSaving() {
        assertTrue(ColorPickerGuard.canSave(0xFF000000, 0xFFFFFFFF));
        assertTrue("3.03:1 要能存（只是警告）",
                ColorPickerGuard.canSave(0xFF949494, 0xFFFFFFFF));
        assertFalse("2.2:1 不许存",
                ColorPickerGuard.canSave(0xFFB0B0B0, 0xFFFFFFFF));
    }

    /** 每一档都有一句人话，且三句互不相同；越界值按最严那档报。 */
    @Test
    public void everyLevelHasItsOwnSentence() {
        String pass = ColorPickerGuard.messageOf(ColorPickerGuard.LEVEL_PASS);
        String warn = ColorPickerGuard.messageOf(ColorPickerGuard.LEVEL_WARN);
        String block = ColorPickerGuard.messageOf(ColorPickerGuard.LEVEL_BLOCK);
        assertNotNull(pass);
        assertFalse(pass.trim().isEmpty());
        assertFalse("三档不许共用一句", pass.equals(warn));
        assertFalse(warn.equals(block));
        assertTrue("「拦」那一句要提到「改回去」", block.contains("改回去"));
        assertEquals("算不出来时按最严的报", block, ColorPickerGuard.messageOf(99));
    }

    /** 读数格式：两位小数 + {@code :1}；NaN 给占位串，不许出现 {@code NaN}。 */
    @Test
    public void ratioFormattingIsReadable() {
        assertEquals("4.62:1", ColorPickerGuard.format(4.6189));
        assertEquals("1.00:1", ColorPickerGuard.format(1.0));
        assertEquals("--:1", ColorPickerGuard.format(Double.NaN));
        assertEquals("--:1", ColorPickerGuard.format(Double.POSITIVE_INFINITY));
    }

    /** 「改回去」的落点：记过的原色优先；没记过用兜底；绝不返回 0（那是全透明）。 */
    @Test
    public void restoreNeverReturnsTransparent() {
        assertEquals("记过就用记过的",
                0xFF123456, ColorPickerGuard.restoreOf(0xFF123456, 0xFFABCDEF));
        assertEquals("没记过就用兜底", 0xFFABCDEF, ColorPickerGuard.restoreOf(0, 0xFFABCDEF));
    }

    /** 护栏用的公式必须与既有 {@code ColorContrast} 逐值一致（不另写一份 WCAG）。 */
    @Test
    public void theGuardReusesTheExistingFormula() {
        int[][] pairs = {
                {0xFF000000, 0xFFFFFFFF},
                {0xFF767676, 0xFFFFFFFF},
                {0xFF949494, 0xFFFFFFFF},
                {0xFF22C55E, 0xFF141923},
        };
        for (int[] pair : pairs) {
            assertEquals("护栏与 theme/ColorContrast 必须算出一个数",
                    com.lykeke.launcher.theme.ColorContrast.ratio(pair[0], pair[1]),
                    ColorPickerGuard.ratio(pair[0], pair[1]), 0.000001);
        }
    }

    // ---------------- 落盘 ----------------

    /** 三个键各存各的：开关、挑过的色、改回去的落点，互不覆盖。 */
    @Test
    public void theThreeKeysPersistIndependently() {
        ColorPickerSettings settings = new ColorPickerSettings(memoryStore());
        assertFalse("出厂必须是关的（派单硬要求）", settings.isEnabled());
        assertEquals(ColorPickerSettings.DEFAULT_ENABLED, settings.isEnabled());
        assertEquals(ColorPickerSettings.NO_COLOR, settings.color());
        assertEquals(ColorPickerSettings.NO_COLOR, settings.original());

        assertTrue(settings.setEnabled(true));
        assertTrue(settings.setColor(0xFF123456));
        assertTrue(settings.setOriginal(0xFF654321));
        assertTrue(settings.isEnabled());
        assertEquals(0xFF123456, settings.color());
        assertEquals("改回去的落点不许被新颜色覆盖", 0xFF654321, settings.original());
    }

    /** 「改回去」的三条优先序：原色 → 挑过的色 → 兜底。 */
    @Test
    public void colorToRestorePrefersTheOriginal() {
        ColorPickerSettings settings = new ColorPickerSettings(memoryStore());
        assertEquals("什么都没记过时用兜底",
                0xFF0000FF, settings.colorToRestore(0xFF0000FF));

        settings.setColor(0xFF00FF00);
        assertEquals("没记原色时回到「挑过的色」",
                0xFF00FF00, settings.colorToRestore(0xFF0000FF));

        settings.setOriginal(0xFFFF0000);
        assertEquals("记过原色就用原色", 0xFFFF0000, settings.colorToRestore(0xFF0000FF));
    }

    /** 存储口为 null 时读出厂值、写静默失败，但绝不抛异常（单测 / 无 Context 场景）。 */
    @Test
    public void aMissingStoreDegradesQuietly() {
        ColorPickerSettings settings = new ColorPickerSettings(null);
        assertFalse(settings.isEnabled());
        assertFalse(settings.setEnabled(true));
        assertFalse(settings.setColor(0xFF123456));
        assertFalse(settings.setOriginal(0xFF123456));
        assertEquals(ColorPickerSettings.NO_COLOR, settings.color());
        assertEquals(ColorPickerSettings.NO_COLOR, settings.original());
        assertEquals("兜底仍然可用", 0xFF0000FF, settings.colorToRestore(0xFF0000FF));
    }

    // ---------------- 工具 ----------------

    /**
     * 内存设置存取口。
     *
     * <p>工程里早有现成的两段：{@code test/InMemorySharedPreferences} 提供真实读写的
     * {@code SharedPreferences}，{@code SettingsStores.adapt} 把它包成 {@link ISettingsStore}。
     * 用它既短（本类第一版自己写了十方法匿名实现，直接把单函数 50 行门槛撑破），
     * 又与另外一百多个测试同一条路径。
     */
    private static ISettingsStore memoryStore() {
        return SettingsStores.adapt(
                new com.lykeke.launcher.storage.StorageRepository(
                        new com.lykeke.launcher.test.InMemorySharedPreferences()));
    }
}
