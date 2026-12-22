package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>逐条钉住判据：全黑 / 全灰判盲，有画面不判盲；两个阈值在边界上不误判；
 * 采样在各种尺寸下不越界；<b>冷启动第一帧黑不许判该动手</b>，
 * 连续数满 {@link BlackFrameDetector#BLIND_FRAME_LIMIT} 帧才判，遇到画面或 {@code reset()} 都从零重数。
 *
 * <p><b>构造「有画面」帧的口径</b>：判定是<b>采样</b>的（每 {@link BlackFrameDetector#SAMPLE_STEP}
 * 像素抽一个），所以画面帧必须让<b>被抽到的那些格子</b>有明暗结构。
 * 用「逐像素黑白棋盘」会与采样网格同频，抽到的全是同一种颜色，反而被误判成盲帧——
 * 这里直接在采样格上交替打亮 / 打暗，其余格子铺中灰。
 */
public class BlackFrameDetectorTest {

    // ---------------- 判据：三类帧 ----------------

    /** 全黑：均值 0、方差 0 → 盲帧。 */
    @Test
    public void allBlackIsBlind() {
        BlackFrameDetector detector = new BlackFrameDetector();

        assertTrue(detector.isBlindFrame(frame(64, 64, 0x00000000), 64, 64, 0L));
    }

    /** 全灰（均匀的暗灰）：均值低、方差 0 → 盲帧。 */
    @Test
    public void allDarkGrayIsBlind() {
        BlackFrameDetector detector = new BlackFrameDetector();

        // 灰度 10（R=G=B=10）→ BT.601 亮度 10，低于亮度阈值 16；方差 0。
        assertTrue(detector.isBlindFrame(frame(64, 64, 0x000A0A0A), 64, 64, 0L));
    }

    /** 有画面：采样格上有明暗结构，均值高、方差大 → 不是盲帧。 */
    @Test
    public void pictureIsNotBlind() {
        BlackFrameDetector detector = new BlackFrameDetector();

        assertFalse(detector.isBlindFrame(picture(64, 64), 64, 64, 0L));
    }

    /** 暗场但有内容：均值低、方差高 → 不是盲帧（只看均值会误判）。 */
    @Test
    public void darkButTexturedIsNotBlind() {
        BlackFrameDetector detector = new BlackFrameDetector();
        int[] frame = frame(64, 64, 0x00000000);
        // 采样格里只把 (0,0) 打亮到灰 192：均值仍低（≈12），方差被抬起来。
        frame[0] = 0x00C0C0C0;

        assertFalse(detector.isBlindFrame(frame, 64, 64, 0L));
    }

    // ---------------- 边界阈值 ----------------

    /** 亮度均值正好等于阈值：严格小于才判盲，所以不是盲帧。 */
    @Test
    public void brightnessBoundaryIsNotBlind() {
        BlackFrameDetector detector = new BlackFrameDetector();

        assertFalse("均值 = 阈值 不该判盲",
                detector.isBlindFrame(frame(32, 32, 0x00101010), 32, 32, 0L));
        assertTrue("均值 = 阈值 - 1 该判盲",
                detector.isBlindFrame(frame(32, 32, 0x000F0F0F), 32, 32, 0L));
    }

    /** 方差正好等于阈值：严格小于才判盲，所以不是盲帧。 */
    @Test
    public void varianceBoundaryIsNotBlind() {
        BlackFrameDetector detector = new BlackFrameDetector();
        // 16×32 的采样点是 (0,0) 与 (0,16)。一个取 0、一个取灰 8：
        // 均值 4（低于阈值），方差 16（等于阈值）→ 不判盲。
        int[] frame = frame(16, 32, 0x00000000);
        frame[16 * 16] = 0x00080808;

        assertFalse(detector.isBlindFrame(frame, 16, 32, 0L));
    }

    // ---------------- 采样不越界 ----------------

    /** 各种尺寸（含比步长小、正好等于步长、比步长大）都不越界、不误判。 */
    @Test
    public void samplingStaysInBounds() {
        int[] sizes = {1, 3, 15, 16, 17, 31, 32, 33, 1080};
        for (int side : sizes) {
            BlackFrameDetector black = new BlackFrameDetector();
            assertTrue("黑帧 size=" + side,
                    black.isBlindFrame(frame(side, side, 0x00000000), side, side, 0L));
            BlackFrameDetector picture = new BlackFrameDetector();
            assertFalse("画面 size=" + side,
                    picture.isBlindFrame(picture(side, side), side, side, 0L));
        }
    }

    /** 宽高不等的矩形也按同样口径判定。 */
    @Test
    public void nonSquareFrameIsHandled() {
        BlackFrameDetector detector = new BlackFrameDetector();

        assertTrue(detector.isBlindFrame(frame(1080, 600, 0x00000000), 1080, 600, 0L));
        assertFalse(detector.isBlindFrame(picture(1080, 600), 1080, 600, 0L));
    }

    /** 空输入与非法尺寸：不判盲、不崩。 */
    @Test
    public void nullOrBadSizeIsNotBlind() {
        BlackFrameDetector detector = new BlackFrameDetector();

        assertFalse(detector.isBlindFrame((int[]) null, 16, 16, 0L));
        assertFalse(detector.isBlindFrame(frame(16, 16, 0), 0, 16, 0L));
        assertFalse(detector.isBlindFrame(frame(16, 16, 0), 16, -1, 0L));
    }

    // ---------------- 连续计数：唯一的出手判据 ----------------

    @Test
    public void firstBlindFrameDoesNotHeal() {
        BlackFrameDetector detector = new BlackFrameDetector();

        assertTrue("首帧全黑该判成盲帧",
                detector.isBlindFrame(frame(32, 32, 0), 32, 32, 0L));
        assertFalse("只黑一帧不许判该动手", detector.shouldHeal());
        assertEquals(1, detector.blindStreak());
    }

    /** 连续 5 帧才判：第 4 帧仍 false，第 5 帧 true。 */
    @Test
    public void consecutiveBlindFramesTriggerHealAtFifth() {
        BlackFrameDetector detector = new BlackFrameDetector();
        long now = 0L;

        for (int i = 1; i < BlackFrameDetector.BLIND_FRAME_LIMIT; i++) {
            detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);
            now += 500L;
            assertFalse("第 " + i + " 帧盲还不够，不该判该动手", detector.shouldHeal());
        }

        detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);

        assertTrue("连续 " + BlackFrameDetector.BLIND_FRAME_LIMIT + " 帧盲该判该动手",
                detector.shouldHeal());
    }

    /** 画面帧把连续计数清零，之后要重新数满 5 帧才判。 */
    @Test
    public void pictureResetsStreakAndRecounts() {
        BlackFrameDetector detector = new BlackFrameDetector();
        long now = 0L;

        for (int i = 0; i < BlackFrameDetector.BLIND_FRAME_LIMIT - 1; i++) {
            detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);
            now += 500L;
        }
        assertEquals(BlackFrameDetector.BLIND_FRAME_LIMIT - 1, detector.blindStreak());

        detector.isBlindFrame(picture(32, 32), 32, 32, now);
        now += 500L;

        assertEquals("画面一帧就该把连续计数清零", 0, detector.blindStreak());
        assertFalse("清零之后不该还判该动手", detector.shouldHeal());

        for (int i = 1; i < BlackFrameDetector.BLIND_FRAME_LIMIT; i++) {
            detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);
            now += 500L;
            assertFalse("重新数到第 " + i + " 帧仍不该动手", detector.shouldHeal());
        }
        detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);

        assertTrue("重新数满 5 帧才该动手", detector.shouldHeal());
    }

    /** reset 清零后要重新数满 5 帧。 */
    @Test
    public void resetClearsStreak() {
        BlackFrameDetector detector = new BlackFrameDetector();
        long now = 0L;
        for (int i = 0; i < BlackFrameDetector.BLIND_FRAME_LIMIT; i++) {
            detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);
            now += 500L;
        }
        assertTrue(detector.shouldHeal());

        detector.reset();

        assertEquals(0, detector.blindStreak());
        assertFalse(detector.shouldHeal());

        for (int i = 1; i < BlackFrameDetector.BLIND_FRAME_LIMIT; i++) {
            detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);
            now += 500L;
            assertFalse("reset 之后第 " + i + " 帧仍不该动手", detector.shouldHeal());
        }
        detector.isBlindFrame(frame(32, 32, 0), 32, 32, now);

        assertTrue("reset 之后重新数满 5 帧才该动手", detector.shouldHeal());
    }

    /**
     * 交替 1 盲 1 画面：连续计数永远到不了上限，因此永远不判该动手。
     *
     * 由动作级冷却与一级重拉兜住，不再靠第二条判据出手。
     */
    @Test
    public void alternatingFramesNeverHeal() {
        BlackFrameDetector detector = new BlackFrameDetector();
        long now = 0L;

        for (int i = 0; i < 20; i++) {
            detector.isBlindFrame(i % 2 == 0 ? frame(32, 32, 0) : picture(32, 32),
                    32, 32, now);
            now += 500L;
            assertFalse("盲 / 画面交替不该判该动手（第 " + i + " 帧）", detector.shouldHeal());
        }
    }

    // ---------------- byte[] 版本 ----------------

    /** byte[]（每像素 3 字节 RGB）与 int[] 同判据。 */
    @Test
    public void byteFrameUsesSameCriteria() {
        BlackFrameDetector detector = new BlackFrameDetector();

        assertTrue(detector.isBlindFrame(rgb(32, 32, 0, 0, 0), 32, 32, 0L));
        assertFalse(detector.isBlindFrame(rgbPicture(32, 32), 32, 32, 0L));
    }

    /** byte[] 版本也计进同一条连续计数（两个重载共用一份状态）。 */
    @Test
    public void byteFramesShareTheStreak() {
        BlackFrameDetector detector = new BlackFrameDetector();
        long now = 0L;

        for (int i = 1; i < BlackFrameDetector.BLIND_FRAME_LIMIT; i++) {
            detector.isBlindFrame(rgb(32, 32, 0, 0, 0), 32, 32, now);
            now += 500L;
            assertFalse(detector.shouldHeal());
        }
        detector.isBlindFrame(rgb(32, 32, 0, 0, 0), 32, 32, now);

        assertTrue(detector.shouldHeal());
    }

    // ---------------- 工具 ----------------

    /** 整帧填同一个 ARGB 色。 */
    private static int[] frame(int width, int height, int color) {
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = color;
        }
        return pixels;
    }

    /**
     * 有画面帧：其余格子铺中灰（亮度 128），<b>采样格</b>上交替打黑 / 打白。
     *
     * <p>必须让被抽到的格子有明暗结构，否则会被采样判成盲帧（棋盘会与采样网格同频）。
     */
    private static int[] picture(int width, int height) {
        int[] pixels = frame(width, height, 0x00808080);
        int cell = 0;
        for (int y = 0; y < height; y += BlackFrameDetector.SAMPLE_STEP) {
            for (int x = 0; x < width; x += BlackFrameDetector.SAMPLE_STEP) {
                // 第一格打白：小尺寸（只有一格）时才不会被误判成盲帧。
                pixels[y * width + x] = (cell++ & 1) == 0 ? 0x00FFFFFF : 0x00000000;
            }
        }
        return pixels;
    }

    /** 整帧填同一个 RGB 色（每像素 3 字节）。 */
    private static byte[] rgb(int width, int height, int r, int g, int b) {
        byte[] pixels = new byte[width * height * 3];
        for (int i = 0; i < pixels.length; i += 3) {
            pixels[i] = (byte) r;
            pixels[i + 1] = (byte) g;
            pixels[i + 2] = (byte) b;
        }
        return pixels;
    }

    /** 有画面帧（每像素 3 字节 RGB）：与 {@link #picture} 同结构。 */
    private static byte[] rgbPicture(int width, int height) {
        byte[] pixels = rgb(width, height, 0x80, 0x80, 0x80);
        int cell = 0;
        for (int y = 0; y < height; y += BlackFrameDetector.SAMPLE_STEP) {
            for (int x = 0; x < width; x += BlackFrameDetector.SAMPLE_STEP) {
                int index = (y * width + x) * 3;
                if ((cell++ & 1) == 0) {
                    pixels[index] = (byte) 0xFF;
                    pixels[index + 1] = (byte) 0xFF;
                    pixels[index + 2] = (byte) 0xFF;
                } else {
                    pixels[index] = 0;
                    pixels[index + 1] = 0;
                    pixels[index + 2] = 0;
                }
            }
        }
        return pixels;
    }
}
