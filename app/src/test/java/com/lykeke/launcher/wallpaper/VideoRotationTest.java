package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * {@link VideoRotation} 单测：清单内循环取下标。
 *
 * <p>覆盖派单要求的六类：无视频、当前不在清单里的两个方向、正常前进 / 后退、
 * 列表两端的回绕。下标算术错了在真机上表现为黑屏，这里一次性钉死。
 */
public class VideoRotationTest {

    @Test
    public void emptyLibraryReturnsMinusOne() {
        assertEquals("没有视频时调用方不该得到任何下标", -1, VideoRotation.nextIndex(0, 0, 1));
        assertEquals(-1, VideoRotation.nextIndex(-3, 2, -1));
    }

    @Test
    public void currentOutsideLibraryGoesForwardToFirst() {
        assertEquals("当前视频不在清单里：下一条取第 0 条", 0, VideoRotation.nextIndex(5, -1, 1));
    }

    @Test
    public void currentOutsideLibraryGoesBackwardToLast() {
        assertEquals("当前视频不在清单里：上一条取最后一条", 4, VideoRotation.nextIndex(5, -1, -1));
    }

    @Test
    public void nextStepsForwardInsideTheLibrary() {
        assertEquals(3, VideoRotation.nextIndex(5, 2, 1));
    }

    @Test
    public void previousStepsBackwardInsideTheLibrary() {
        assertEquals(1, VideoRotation.nextIndex(5, 2, -1));
    }

    @Test
    public void lastEntryWrapsToFirst() {
        assertEquals("最后一条再往后回到第 0 条", 0, VideoRotation.nextIndex(5, 4, 1));
    }

    @Test
    public void firstEntryWrapsToLast() {
        assertEquals("第 0 条再往前回到最后一条", 4, VideoRotation.nextIndex(5, 0, -1));
    }

    @Test
    public void singleEntryStaysOnItself() {
        assertEquals(0, VideoRotation.nextIndex(1, 0, 1));
        assertEquals(0, VideoRotation.nextIndex(1, 0, -1));
    }

    @Test
    public void oversizedStepStillStaysInRange() {
        // 手势只给 ±1，但纯函数不该因为调用方传大数就越界
        assertEquals("1 + 7 在 3 条里绕回第 2 条", 2, VideoRotation.nextIndex(3, 1, 7));
        assertEquals("1 - 7 在 3 条里绕回第 0 条", 0, VideoRotation.nextIndex(3, 1, -7));
    }

    @Test
    public void currentIndexIsClampedByModuloForOutOfRangePositive() {
        // current 越上界时按同一套取模收敛，不抛异常
        assertEquals(1, VideoRotation.nextIndex(3, 3, 1));
    }
}
