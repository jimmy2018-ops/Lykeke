package com.lykeke.launcher.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 封面辉光的主色平均算法（纯函数，零 Android 实例化）。
 *
 * <p>被测对象是 {@link CoverGlowPainter#averageOf(int[], int, int)}。{@code CoverGlowPainter}
 * 是 UI 类（持 Paint / Shader / 可能持 Bitmap），但取平均这一步只做整数算术，
 * 不碰任何 Android 类型，所以能在 JVM 上直接跑。{@code Bitmap} 那半段
 * （{@code sampleDominantColor}）留给设备实测，这里只钉住算法口径。
 *
 * <p><b>alpha 口径</b>：平均只算 RGB，结果 alpha 恒为不透明 {@code 0xFF}——
 * 辉光靠自己的 Paint 控透明度，把源图 alpha 平均进来会让半透明 PNG 算出一圈没颜色的光。
 */
public class CoverGlowColorTest {

    /** 回落色（与 {@code R.color.accent} 同值），纯 JVM 测试里手写常量，不读 Resources。 */
    private static final int FALLBACK = 0xFF22C55E;

    private static int[] fill(int argb, int count) {
        int[] pixels = new int[count];
        for (int i = 0; i < count; i++) {
            pixels[i] = argb;
        }
        return pixels;
    }

    @Test
    public void allRedAveragesToRed() {
        int color = CoverGlowPainter.averageOf(fill(0xFFFF0000, 64), 64, FALLBACK);
        assertEquals(0xFF, (color >>> 24) & 0xFF);
        assertEquals(0xFF, (color >>> 16) & 0xFF);
        assertEquals(0x00, (color >>> 8) & 0xFF);
        assertEquals(0x00, color & 0xFF);
    }

    @Test
    public void allBlackAveragesToBlack() {
        int color = CoverGlowPainter.averageOf(fill(0xFF000000, 64), 64, FALLBACK);
        assertEquals(0xFF000000, color);
    }

    @Test
    public void halfBlackHalfWhiteIsMidGray() {
        int[] pixels = new int[64];
        for (int i = 0; i < 64; i++) {
            pixels[i] = i % 2 == 0 ? 0xFFFFFFFF : 0xFF000000;
        }
        int color = CoverGlowPainter.averageOf(pixels, 64, FALLBACK);
        int red = (color >>> 16) & 0xFF;
        int green = (color >>> 8) & 0xFF;
        int blue = color & 0xFF;
        assertTrue("R should be mid gray, was " + red, red >= 100 && red <= 155);
        assertTrue("G should be mid gray, was " + green, green >= 100 && green <= 155);
        assertTrue("B should be mid gray, was " + blue, blue >= 100 && blue <= 155);
        assertEquals("gray has equal channels", red, green);
        assertEquals("gray has equal channels", green, blue);
    }

    @Test
    public void zeroCountFallsBack() {
        assertEquals(FALLBACK, CoverGlowPainter.averageOf(new int[0], 0, FALLBACK));
        assertEquals(FALLBACK, CoverGlowPainter.averageOf(fill(0xFFFF0000, 4), 0, FALLBACK));
    }

    @Test
    public void nullArrayFallsBack() {
        assertEquals(FALLBACK, CoverGlowPainter.averageOf(null, 64, FALLBACK));
    }

    @Test
    public void countBeyondArrayLengthDoesNotThrow() {
        int color = CoverGlowPainter.averageOf(fill(0xFF336699, 16), 64, FALLBACK);
        assertEquals(0xFF336699, color);
    }

    @Test
    public void resultIsAlwaysOpaque() {
        int color = CoverGlowPainter.averageOf(fill(0x00123456, 8), 8, FALLBACK);
        assertEquals(0xFF, (color >>> 24) & 0xFF);
    }

    @Test
    public void neverReturnsNaNishValues() {
        int color = CoverGlowPainter.averageOf(fill(0xFFFFFFFF, 1), 1, FALLBACK);
        assertEquals(0xFFFFFFFF, color);
        assertFalse("alpha must be set", ((color >>> 24) & 0xFF) == 0);
    }
}
