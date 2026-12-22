package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>测的是什么</b>：滑窗的边界、通道的合成与钳制、半径的折算。
 * 模糊的<b>视觉效果</b>（糊得够不够、纹理丢没丢）只能上车看，但「边缘会不会发黑」
 * 「纯色区域会不会被糊出色带」「半径放大回成品是不是恒定的」这三条是算术问题，
 * 全部可以在这里逐像素断言。
 */
public class BlurKernelTest {

    // ---------------- 1. 边界：clamp-to-edge ----------------

    /** 下标越界钳到最近合法值（补 0 会让图边缘变黑一圈）。 */
    @Test
    public void clampKeepsIndexInRange() {
        assertEquals(0, BlurKernel.clamp(-5, 10));
        assertEquals(0, BlurKernel.clamp(0, 10));
        assertEquals(9, BlurKernel.clamp(9, 10));
        assertEquals(9, BlurKernel.clamp(50, 10));
        assertEquals(0, BlurKernel.clamp(-1, 0));
    }

    /** 纯色图模糊后仍是同一个颜色（边缘不会因为取样越界而变暗）。 */
    @Test
    public void uniformImageStaysUniform() {
        int width = 32;
        int height = 16;
        int[] pixels = new int[width * height];
        int color = 0xFF3366CC;
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = color;
        }
        BlurKernel.blur(pixels, width, height, 6);
        for (int i = 0; i < pixels.length; i++) {
            assertEquals("纯色图第 " + i + " 个像素不该变色", color, pixels[i]);
        }
    }

    /** 四角也保持原色：这是「边缘不发黑」的直接证据。 */
    @Test
    public void cornersKeepTheirColor() {
        int width = 16;
        int height = 16;
        int[] pixels = new int[width * height];
        int color = 0xFF808080;
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = color;
        }
        BlurKernel.blur(pixels, width, height, 4);
        assertEquals(color, pixels[0]);
        assertEquals(color, pixels[width - 1]);
        assertEquals(color, pixels[(height - 1) * width]);
        assertEquals(color, pixels[pixels.length - 1]);
    }

    // ---------------- 2. 抹平 ----------------

    /** 黑白交界被抹成中间灰（模糊确实发生了）。 */
    @Test
    public void sharpEdgeGetsSmoothed() {
        int width = 32;
        int height = 8;
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = x < width / 2 ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        BlurKernel.blur(pixels, width, height, 4);
        // 交界处那几列不再是纯黑或纯白
        int border = width / 2;
        int value = pixels[border] & 0xFF;
        assertTrue("交界处应被抹成中间灰，实际 " + value, value > 0x10 && value < 0xF0);
    }

    /** 极端参数（半径大于图）不越界、不崩。 */
    @Test
    public void hugeRadiusDoesNotCrash() {
        int width = 8;
        int height = 8;
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = 0xFF123456;
        }
        BlurKernel.blur(pixels, width, height, 9999);
        assertEquals(0xFF123456, pixels[0]);
    }

    /** 半径为 0 / 尺寸非法 / 数组太短时原样不改。 */
    @Test
    public void invalidInputKeepsPixelsUntouched() {
        int[] pixels = {0xFF111111, 0xFF222222};
        BlurKernel.blur(pixels, 2, 1, 0);
        assertEquals(0xFF111111, pixels[0]);
        BlurKernel.blur(null, 2, 1, 3);
        BlurKernel.blur(pixels, 0, 1, 3);
        BlurKernel.blur(pixels, 100, 100, 3);
        assertEquals(0xFF111111, pixels[0]);
    }

    // ---------------- 3. 通道合成 ----------------

    /** 四个通道各自独立合成，不串位。 */
    @Test
    public void packKeepsChannelOrder() {
        int packed = BlurKernel.pack(0x40, 0x11, 0x22, 0x33);
        assertEquals(0x40, (packed >>> 24) & 0xFF);
        assertEquals(0x11, (packed >> 16) & 0xFF);
        assertEquals(0x22, (packed >> 8) & 0xFF);
        assertEquals(0x33, packed & 0xFF);
        assertEquals(0x00102030, BlurKernel.pack(0, 0x10, 0x20, 0x30));
        assertEquals(-1, BlurKernel.pack(0xFF, 0xFF, 0xFF, 0xFF));
    }

    /** 越界通道值被钳到 0~255，不会画出花屏。 */
    @Test
    public void packClampsChannels() {
        assertEquals(-1, BlurKernel.pack(999, 999, 999, 999));
        assertEquals(0x00000000, BlurKernel.pack(-5, -5, -5, -5));
    }

    /** 单通道钳制。 */
    @Test
    public void clampChannelBounds() {
        assertEquals(0, BlurKernel.clampChannel(-1));
        assertEquals(0, BlurKernel.clampChannel(0));
        assertEquals(255, BlurKernel.clampChannel(255));
        assertEquals(255, BlurKernel.clampChannel(256));
    }

    /** 透明通道也被模糊（否则玻璃边缘会出现硬边）。 */
    @Test
    public void alphaIsSmoothedToo() {
        int width = 16;
        int height = 4;
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                pixels[y * width + x] = x < width / 2 ? 0x00000000 : 0xFF000000;
            }
        }
        BlurKernel.blur(pixels, width, height, 3);
        int border = width / 2;
        int alpha = (pixels[border] >>> 24) & 0xFF;
        assertTrue("交界处 alpha 应为中间值，实际 " + alpha, alpha > 0 && alpha < 255);
    }

    // ---------------- 4. 常量 ----------------

    /** 三次盒式滤波：再多只是白花算力，再少不像高斯。 */
    @Test
    public void passCountIsThree() {
        assertEquals(3, BlurKernel.PASSES);
    }

    /** 半径上限存在且合理（防止恶意 / 算错的大半径把图糊成纯色）。 */
    @Test
    public void maxRadiusIsBounded() {
        assertTrue(BlurKernel.MAX_RADIUS > 0 && BlurKernel.MAX_RADIUS <= 64);
    }
}
