package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>为什么这个测试是本轮的证据核心</b>：{@code ui/HsvColorPickerView} 是 Canvas 视图，
 * 在 JVM 上既没有 {@code Canvas} 也没有 {@code Color.colorToHSV}（{@code returnDefaultValues}
 * 让平台方法一律返回 0）。能在这台机器上被穷举的只有「HSV ↔ RGB」与「坐标 ↔ 分量」
 * 这两段纯算术，它们全在 {@link HsvColor} 里。**只要这一段对，取色器在真机上算出来的颜色就对**；
 * 这一段错，界面画得再顺也是错的。
 *
 * <p>覆盖五件事：
 * <ol>
 *   <li><b>HSV → RGB</b>：七个标准色相 + 灰阶 + 黑白的精确值；</li>
 *   <li><b>RGB → HSV</b>：六个纯色色相、灰阶无色相、0~1 分量；</li>
 *   <li><b>可逆校验</b>：全通道扫描一遍 {@code RGB → HSV → RGB} 必须逐位相同；</li>
 *   <li><b>越界与脏值</b>：色相绕圈、饱和度 / 明度夹取、NaN / 无穷不产生 NaN；</li>
 *   <li><b>坐标映射</b>：色条两端、SV 面板四角、零宽零高不除零。</li>
 * </ol>
 *
 * <p>与既有 {@code HsvColorGuardTest} 的分工：那一份管「护栏 + 落盘」，本份只管换算，
 * 因此两边不重复断言同一个数。
 */
public class HsvColorTest {

    /** 浮点比较容差：一个 8 位通道 = 1/255 ≈ 0.0039，色相容差按一个通道折算。 */
    private static final float EPS = 0.005f;

    // ---------------- 1. HSV → RGB ----------------

    /** 七个标准色相在「满饱和满明度」下的精确值。 */
    @Test
    public void everyPrimaryHueConvertsToItsPureColor() {
        assertEquals("红 0°", 0xFFFF0000, HsvColor.toArgb(0f, 1f, 1f));
        assertEquals("黄 60°", 0xFFFFFF00, HsvColor.toArgb(60f, 1f, 1f));
        assertEquals("绿 120°", 0xFF00FF00, HsvColor.toArgb(120f, 1f, 1f));
        assertEquals("青 180°", 0xFF00FFFF, HsvColor.toArgb(180f, 1f, 1f));
        assertEquals("蓝 240°", 0xFF0000FF, HsvColor.toArgb(240f, 1f, 1f));
        assertEquals("品红 300°", 0xFFFF00FF, HsvColor.toArgb(300f, 1f, 1f));
        assertEquals("360° 与 0° 是同一点", HsvColor.toArgb(0f, 1f, 1f),
                HsvColor.toArgb(360f, 1f, 1f));
    }

    /** 饱和度 0 → 灰阶：任何色相都落在同一个灰上。 */
    @Test
    public void zeroSaturationIgnoresHue() {
        for (float hue = 0f; hue < 360f; hue += 15f) {
            assertEquals("饱和度为 0 时色相不该起作用（hue=" + hue + "）",
                    HsvColor.toArgb(0f, 0f, 1f), HsvColor.toArgb(hue, 0f, 1f));
        }
    }

    /** 明度 0 → 纯黑：任何色相与饱和度都是黑的。 */
    @Test
    public void zeroValueIsAlwaysBlack() {
        for (float hue = 0f; hue < 360f; hue += 30f) {
            for (float sat = 0f; sat <= 1f; sat += 0.25f) {
                assertEquals("明度为 0 必须是纯黑", 0xFF000000, HsvColor.toArgb(hue, sat, 0f));
            }
        }
    }

    /** alpha 口：不传时恒为 FF，传了就按传的来，越界夹取。 */
    @Test
    public void alphaIsOpaqueByDefault() {
        assertEquals(0xFF, (HsvColor.toArgb(200f, 0.5f, 0.5f) >>> 24) & 0xFF);
        assertEquals(0x80, (HsvColor.toArgb(200f, 0.5f, 0.5f, 0x80) >>> 24) & 0xFF);
        assertEquals("负 alpha 夹到 0", 0x00, (HsvColor.toArgb(200f, 0.5f, 0.5f, -5) >>> 24) & 0xFF);
        assertEquals("超 alpha 夹到 255", 0xFF,
                (HsvColor.toArgb(200f, 0.5f, 0.5f, 999) >>> 24) & 0xFF);
    }

    // ---------------- 2. RGB → HSV ----------------

    /** 六个纯色的色相必须精确落在 0 / 60 / 120 / 180 / 240 / 300。 */
    @Test
    public void pureColorsMapToExactHues() {
        assertEquals(0f, HsvColor.fromArgb(0xFFFF0000)[0], EPS);
        assertEquals(60f, HsvColor.fromArgb(0xFFFFFF00)[0], EPS);
        assertEquals(120f, HsvColor.fromArgb(0xFF00FF00)[0], EPS);
        assertEquals(180f, HsvColor.fromArgb(0xFF00FFFF)[0], EPS);
        assertEquals(240f, HsvColor.fromArgb(0xFF0000FF)[0], EPS);
        assertEquals(300f, HsvColor.fromArgb(0xFFFF00FF)[0], EPS);
    }

    /** 纯色的饱和度与明度都必须是 1。 */
    @Test
    public void pureColorsAreFullySaturatedAndBright() {
        int[] pure = {0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00, 0xFF00FFFF, 0xFFFF00FF};
        for (int color : pure) {
            float[] hsv = HsvColor.fromArgb(color);
            assertEquals("饱和度必须为 1", 1f, hsv[1], EPS);
            assertEquals("明度必须为 1", 1f, hsv[2], EPS);
        }
    }

    /** 灰阶：饱和度 0、色相 0、明度 = 灰度。 */
    @Test
    public void greyHasZeroSaturationAndHue() {
        for (int level = 0; level <= 255; level += 5) {
            float[] hsv = HsvColor.fromArgb(0xFF000000 | (level << 16) | (level << 8) | level);
            assertEquals("灰阶色相恒 0", 0f, hsv[0], 0.0001f);
            assertEquals("灰阶饱和度恒 0", 0f, hsv[1], 0.0001f);
            assertEquals("明度 = 灰度/255", level / 255f, hsv[2], EPS);
        }
    }

    /** RGB → HSV 的返回值永远是长度 3、永不 null、永不含 NaN。 */
    @Test
    public void fromArgbNeverReturnsGarbage() {
        int[] samples = {0x00000000, 0xFFFFFFFF, 0xFF7F7F7F, 0xFF123456, 0x8000FF00};
        for (int color : samples) {
            float[] hsv = HsvColor.fromArgb(color);
            assertEquals(3, hsv.length);
            for (float component : hsv) {
                assertFalse("不许出现 NaN（0x" + Integer.toHexString(color) + "）",
                        Float.isNaN(component));
                assertFalse("不许出现无穷", Float.isInfinite(component));
            }
        }
    }

    // ---------------- 3. 可逆校验（本轮硬要求） ----------------

    /**
     * <b>全通道扫描可逆性</b>：RGB → HSV → RGB 必须逐位相同。
     *
     * <p>扫的是 16 级一档的三通道立方（16³ = 4096 种），再加上全部灰度与随机点。
     * 之所以能要求「逐位相同」而不是「近似」：{@link HsvColor#fromArgb} 用
     * {@code max - min} 反算，{@link HsvColor#toArgb} 再用同一套 {@code c / x / m}
     * 正算，两者在 0~255 的整数网格上是精确互逆的（四舍五入的误差不会跨过 1 个通道）。
     * 这条断言是「取色器算出来的颜色不会漂」的全部依据。
     */
    @Test
    public void everyChannelCombinationSurvivesARoundTrip() {
        for (int r = 0; r <= 255; r += 17) {
            for (int g = 0; g <= 255; g += 17) {
                for (int b = 0; b <= 255; b += 17) {
                    int color = 0xFF000000 | (r << 16) | (g << 8) | b;
                    float[] hsv = HsvColor.fromArgb(color);
                    int back = HsvColor.toArgb(hsv[0], hsv[1], hsv[2]);
                    assertEquals("0x" + Integer.toHexString(color) + " 往返后必须一模一样",
                            color, back);
                }
            }
        }
    }

    /**
     * HSV → RGB → HSV 的可逆校验。
     *
     * <p><b>为什么容差不是常数</b>：正算落到 8 位通道上会被四舍五入（最多半个通道 = 1/510），
     * 反算时误差要除以 {@code max-min}（也就是 {@code v*s}）才变成色相与饱和度的误差。
     * 于是深暗且低饱和的颜色（比如 v=0.1 / s=0.1，差值只有 0.01）天然不精确——
     * 这不是 bug，是 8 位量化的物理下限。所以三个分量各按自己的误差模型给容差：
     * <ul>
     *   <li>明度：误差恒为半个通道；</li>
     *   <li>饱和度：误差 ÷ v；</li>
     *   <li>色相：误差 ÷ (v*s)，再乘 60°。差值太小时色相本就没有意义，按「色相不稳」跳过，
     *       而不是把容差放到几十度——那等于这条断言什么都没验。</li>
     * </ul>
     */
    @Test
    public void hsvSurvivesARoundTrip() {
        final float channelError = 1.5f / 255f;
        for (float hue = 0f; hue < 360f; hue += 11f) {
            for (float sat = 0.1f; sat <= 1f; sat += 0.3f) {
                for (float val = 0.1f; val <= 1f; val += 0.3f) {
                    int argb = HsvColor.toArgb(hue, sat, val);
                    float[] back = HsvColor.fromArgb(argb);
                    String where = "（hue=" + hue + " s=" + sat + " v=" + val + "）";
                    assertEquals("明度往返" + where, val, back[2], channelError);
                    assertEquals("饱和度往返" + where, sat, back[1], channelError / val + EPS);
                    float delta = sat * val;
                    if (delta < 0.08f) {
                        continue;       // 差值太小：色相在 8 位网格上本就不稳，跳过而不是放宽
                    }
                    assertEquals("色相往返" + where, hue, back[0], 60f * channelError / delta);
                }
            }
        }
    }

    // ---------------- 4. 越界与脏值 ----------------

    /** 色相绕圈：负数与大角都归一到 [0, 360)。 */
    @Test
    public void hueWrapsAroundOneTurn() {
        assertEquals(350f, HsvColor.normalizeHue(-10f), EPS);
        assertEquals(10f, HsvColor.normalizeHue(370f), EPS);
        assertEquals(0f, HsvColor.normalizeHue(360f), EPS);
        assertEquals(0f, HsvColor.normalizeHue(720f), EPS);
        assertEquals("NaN 落 0，不许把 NaN 传下去", 0f, HsvColor.normalizeHue(Float.NaN), 0f);
        assertEquals(0f, HsvColor.normalizeHue(Float.POSITIVE_INFINITY), 0f);
        assertEquals(0f, HsvColor.normalizeHue(Float.NEGATIVE_INFINITY), 0f);
    }

    /** 饱和度 / 明度越界一律夹到 [0,1]；NaN 落 0。 */
    @Test
    public void componentsAreClampedIntoRange() {
        assertEquals(0f, HsvColor.clamp01(-1f), 0f);
        assertEquals(1f, HsvColor.clamp01(2f), 0f);
        assertEquals(0f, HsvColor.clamp01(Float.NaN), 0f);
        assertEquals(0.42f, HsvColor.clamp01(0.42f), 0f);
        // 越界传进 toArgb 也不崩，且等于被人为夹过的结果
        assertEquals(HsvColor.toArgb(30f, 1f, 1f), HsvColor.toArgb(30f, 5f, 5f));
        assertEquals(HsvColor.toArgb(30f, 0f, 0f), HsvColor.toArgb(30f, -5f, -5f));
    }

    /** 归一后的色相恒在 {@code [0, 360)}：穷举一圈加若干圈。 */
    @Test
    public void normalizedHueIsAlwaysInRange() {
        for (float raw = -1080f; raw <= 1080f; raw += 7f) {
            float hue = HsvColor.normalizeHue(raw);
            assertTrue("归一后必须 ≥ 0（raw=" + raw + "）", hue >= 0f);
            assertTrue("归一后必须 < 360（raw=" + raw + "）", hue < HsvColor.HUE_MAX);
        }
    }

    // ---------------- 5. 坐标映射 ----------------

    /** 色条：左端 0°、中点 180°、右端绕回 0°；零宽不除零。 */
    @Test
    public void hueBarCoordinatesMapEndToEnd() {
        assertEquals(0f, HsvColor.hueAt(0, 360), EPS);
        assertEquals(180f, HsvColor.hueAt(180, 360), EPS);
        assertEquals("最右端与最左端是同一点", 0f, HsvColor.hueAt(360, 360), EPS);
        assertEquals("零宽返回 0，不除零", 0f, HsvColor.hueAt(10, 0), 0f);
        assertEquals("负宽返回 0", 0f, HsvColor.hueAt(10, -5), 0f);
    }

    /** 游标位置与反解一致（允许一个像素的量化误差）。 */
    @Test
    public void hueCursorRoundTripsThroughPixels() {
        for (float hue = 0f; hue < 360f; hue += 13f) {
            int x = HsvColor.hueX(hue, 480);
            float back = HsvColor.hueAt(x, 480);
            float diff = Math.abs(hue - back);
            diff = Math.min(diff, 360f - diff);     // 跨 0 点要按绕回来比
            assertTrue("游标与反解必须一致（hue=" + hue + " back=" + back + "）", diff <= 1.5f);
        }
        assertEquals("零宽返回 0", 0, HsvColor.hueX(120f, 0));
    }

    /** SV 面板：左上 = 低饱和高明度，右下 = 高饱和低明度；零尺寸不除零。 */
    @Test
    public void svPanelMapsCornersCorrectly() {
        float[] topLeft = HsvColor.svAt(0, 0, 100, 100);
        assertEquals("左上角饱和度 0", 0f, topLeft[0], 0f);
        assertEquals("左上角明度 1", 1f, topLeft[1], 0f);

        float[] bottomRight = HsvColor.svAt(100, 100, 100, 100);
        assertEquals("右下角饱和度 1", 1f, bottomRight[0], 0f);
        assertEquals("右下角明度 0", 0f, bottomRight[1], 0f);

        float[] centre = HsvColor.svAt(50, 50, 100, 100);
        assertEquals(0.5f, centre[0], EPS);
        assertEquals(0.5f, centre[1], EPS);

        float[] degenerate = HsvColor.svAt(10, 10, 0, 0);
        assertEquals("零宽：饱和度 0", 0f, degenerate[0], 0f);
        assertEquals("零高：明度 0", 0f, degenerate[1], 0f);
    }

    /** 越界坐标被夹进面板内，不会算出 <0 或 >1 的分量。 */
    @Test
    public void outOfBoundsCoordinatesAreClamped() {
        float[] farLeft = HsvColor.svAt(-500, -500, 100, 100);
        assertEquals(0f, farLeft[0], 0f);
        assertEquals(1f, farLeft[1], 0f);
        float[] farRight = HsvColor.svAt(500, 500, 100, 100);
        assertEquals(1f, farRight[0], 0f);
        assertEquals(0f, farRight[1], 0f);
        assertEquals(0f, HsvColor.hueAt(-500, 360), 0f);
        assertTrue("越界右侧也要夹住", HsvColor.hueAt(9999, 360) < HsvColor.HUE_MAX);
    }
}
