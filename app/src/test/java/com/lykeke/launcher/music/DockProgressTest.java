package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>派单点名要覆盖四条：进度格式化、时长未知、负数位置、门控关闭。
 * 这四条全是 {@link DockProgress} 的纯函数，不碰 Android 框架，JVM 直接跑。
 *
 * <p>另外钉住「绝不拿估算值凑」这条既定口径：任一维度不可信就返回
 * {@link DockProgress#UNKNOWN}，由界面画静态占位。
 */
public class DockProgressTest {

    private static final long SECOND = 1_000L;
    private static final long MINUTE = 60L * SECOND;

    // ---------------- 1. 正常路径 ----------------

    @Test
    public void halfwayThroughTheSongIsOneHalf() {
        assertEquals(0.5f, DockProgress.fractionOf(true, 2 * MINUTE, 4 * MINUTE), 0.0001f);
    }

    @Test
    public void atTheStartIsZero() {
        assertEquals(0f, DockProgress.fractionOf(true, 0L, 3 * MINUTE), 0.0001f);
    }

    @Test
    public void atTheEndIsOne() {
        assertEquals(1f, DockProgress.fractionOf(true, 3 * MINUTE, 3 * MINUTE), 0.0001f);
    }

    /** 位置超过时长（个别播放器 seek 后报越界值）：收敛到 1.0，不画到格子外面。 */
    @Test
    public void positionBeyondDurationClampsToOne() {
        assertEquals(1f, DockProgress.fractionOf(true, 5 * MINUTE, 3 * MINUTE), 0.0001f);
    }

    // ---------------- 2. 门控关闭 ----------------

    /** API 19 或车型档收窄：一律「不知道」，界面走静态占位。 */
    @Test
    public void closedGateAlwaysReportsUnknown() {
        assertEquals(DockProgress.UNKNOWN,
                DockProgress.fractionOf(false, 2 * MINUTE, 4 * MINUTE), 0.0001f);
    }

    @Test
    public void openGateWithGoodDataReportsRealProgress() {
        assertTrue(DockProgress.fractionOf(true, 2 * MINUTE, 4 * MINUTE) >= 0f);
    }

    // ---------------- 3. 负数位置 / 时长未知 ----------------

    /** 播放器报 {@code PLAYBACK_POSITION_UNKNOWN}（-1）时不许当成 0 秒画。 */
    @Test
    public void negativePositionIsUnknownNotZero() {
        assertEquals(DockProgress.UNKNOWN,
                DockProgress.fractionOf(true, -1L, 4 * MINUTE), 0.0001f);
        assertEquals(DockProgress.UNKNOWN,
                DockProgress.fractionOf(true, -99_999L, 4 * MINUTE), 0.0001f);
    }

    /** 时长没填（0 或负数）：不知道就是不知道，不拿「1 秒的歌」凑。 */
    @Test
    public void unknownDurationIsUnknown() {
        assertEquals(DockProgress.UNKNOWN, DockProgress.fractionOf(true, MINUTE, 0L), 0.0001f);
        assertEquals(DockProgress.UNKNOWN, DockProgress.fractionOf(true, MINUTE, -1L), 0.0001f);
    }

    /** 结果恒落在 [0, 1]，调用方不必再判一次。 */
    @Test
    public void fractionIsAlwaysWithinUnitInterval() {
        long[] positions = {-1L, 0L, 1L, SECOND, MINUTE, 99 * MINUTE};
        long[] durations = {-1L, 0L, 1L, SECOND, MINUTE};
        for (long position : positions) {
            for (long duration : durations) {
                float fraction = DockProgress.fractionOf(true, position, duration);
                if (fraction != DockProgress.UNKNOWN) {
                    assertTrue("比例必须 ≥ 0：" + fraction, fraction >= 0f);
                    assertTrue("比例必须 ≤ 1：" + fraction, fraction <= 1f);
                }
            }
        }
    }

    // ---------------- 4. 进度文本 ----------------

    @Test
    public void clockTextPadsSecondsToTwoDigits() {
        assertEquals("0:00", DockProgress.clockText(0L));
        assertEquals("0:05", DockProgress.clockText(5 * SECOND));
        assertEquals("1:23", DockProgress.clockText(MINUTE + 23 * SECOND));
        assertEquals("10:00", DockProgress.clockText(10 * MINUTE));
    }

    /** 位置不可信时写「不知道」，不写 0:00（那会让人以为播放器卡住了）。 */
    @Test
    public void clockTextShowsPlaceholderForUnknownPosition() {
        assertEquals("--", DockProgress.clockText(-1L));
        assertEquals("--", DockProgress.clockText(-99_999L));
    }

    /** 超过一小时的曲目仍用「分:秒」，不引入小时段把一行截成两截。 */
    @Test
    public void clockTextStaysMinutesAndSecondsPastAnHour() {
        assertEquals("61:05", DockProgress.clockText(61 * MINUTE + 5 * SECOND));
    }

    /** 不足半秒的余数向下取整，不四舍五入成一个还没播到的秒数。 */
    @Test
    public void clockTextTruncatesSubSecondRemainder() {
        assertEquals("0:01", DockProgress.clockText(SECOND + 999L));
    }
}
