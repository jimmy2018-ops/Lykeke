package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/**
 * {@link LyricClock} 单测：桌面磁贴的歌词进度。
 *
 * <p>验两套规则：①拿得到系统媒体会话的真实进度时以真实值为准；
 * ②拿不到（API 19 车机、播放器不报位置）时按真实时间估算——走时累计、暂停冻结、
 * 继续接着走、切歌归零。
 */
public class LyricClockTest {

    private static final long START = 1_000_000L;

    @Test
    public void startsAtZeroAndDoesNotMoveWhilePaused() {
        LyricClock clock = new LyricClock();
        clock.reset(START);
        assertEquals(0L, clock.positionMs(START + 5000));
        assertFalse(clock.isRunning());
    }

    @Test
    public void runningAccumulatesRealTime() {
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        assertEquals(3000L, clock.positionMs(START + 3000));
        assertTrue(clock.isRunning());
    }

    @Test
    public void pauseFreezesAndResumeContinuesFromThere() {
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        clock.setRunning(false, START + 4000);
        assertEquals("暂停后不再走", 4000L, clock.positionMs(START + 60_000));

        clock.setRunning(true, START + 60_000);
        assertEquals(4000L + 2000L, clock.positionMs(START + 62_000));
    }

    @Test
    public void repeatedSameStateDoesNotResetTheAnchor() {
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        clock.setRunning(true, START + 5000);      // 通知重复上报播放中，不能把锚点往后挪
        assertEquals(6000L, clock.positionMs(START + 6000));
    }

    @Test
    public void resetGoesBackToZero() {
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        clock.reset(START + 5000);
        assertEquals(0L, clock.positionMs(START + 9000));
    }

    @Test
    public void timeGoingBackwardsNeverYieldsNegativePosition() {
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START + 1000);
        assertEquals("时间口径回退时钳到 0，不吐负值", 0L, clock.positionMs(START));
    }

    // ---------------- 真实进度优先 ----------------

    @After
    public void tearDown() {
        NowPlaying.clearRealPosition();
        NowPlaying.setRealPlaying(false);
    }

    @Test
    public void realPositionWinsOverEstimate() {
        NowPlaying.setRealPlaying(true);
        NowPlaying.setRealPosition(120_000L);
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        // 估算此刻只有 3 秒，真实进度是 120 秒 —— 歌词必须按真实的走
        assertEquals(120_000L, clock.positionMs(START + 3000));
        assertTrue(clock.usingRealPosition());
    }

    @Test
    public void realPositionAdvancesWhilePlaying() {
        NowPlaying.setRealPlaying(true);
        NowPlaying.setRealPosition(60_000L);
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        assertEquals(60_000L, clock.positionMs(START));          // 首次读到，锚点落在这一刻
        assertEquals(62_000L, clock.positionMs(START + 2000));   // 播放器不再上报，自己补间隔
    }

    @Test
    public void realPositionFreezesWhenPaused() {
        NowPlaying.setRealPlaying(false);
        NowPlaying.setRealPosition(60_000L);
        LyricClock clock = new LyricClock();
        clock.reset(START);
        assertEquals(60_000L, clock.positionMs(START));
        assertEquals("暂停时真实位置不往前推", 60_000L, clock.positionMs(START + 30_000));
    }

    @Test
    public void newRealPositionRebasesTheAnchor() {
        NowPlaying.setRealPlaying(true);
        NowPlaying.setRealPosition(60_000L);
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        assertEquals(60_000L, clock.positionMs(START));

        // 用户拖动进度条：播放器报来新位置，锚点必须跟着换，不能继续从旧值累加
        NowPlaying.setRealPosition(10_000L);
        assertEquals(10_000L, clock.positionMs(START + 5000));
        assertEquals(11_000L, clock.positionMs(START + 6000));
    }

    @Test
    public void clearingRealPositionFallsBackToEstimate() {
        NowPlaying.setRealPlaying(true);
        NowPlaying.setRealPosition(90_000L);
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        assertEquals(90_000L, clock.positionMs(START));

        NowPlaying.clearRealPosition();
        assertFalse(clock.usingRealPosition());
        assertEquals("会话没了就回到估算，不卡在 90 秒", 2_000L, clock.positionMs(START + 2000));
    }

    @Test
    public void resetDropsTheRealPositionAnchor() {
        NowPlaying.setRealPlaying(true);
        NowPlaying.setRealPosition(90_000L);
        LyricClock clock = new LyricClock();
        clock.reset(START);
        clock.setRunning(true, START);
        assertEquals(90_000L, clock.positionMs(START));

        clock.reset(START + 1000);
        // 同一个真实位置值再次到达时必须重新立锚点，不能沿用切歌前的
        assertEquals(90_000L, clock.positionMs(START + 5000));
        assertEquals(91_000L, clock.positionMs(START + 6000));
    }

    @Test
    public void resumeAfterPauseRebasesEvenWhenPositionIsUnchanged() {
        NowPlaying.setRealPlaying(true);
        NowPlaying.setRealPosition(30_000L);
        LyricClock clock = new LyricClock();
        clock.reset(START);
        assertEquals(30_000L, clock.positionMs(START));

        NowPlaying.setRealPlaying(false);
        assertEquals("暂停期间不动", 30_000L, clock.positionMs(START + 60_000));

        // 继续播放：播放器报的还是 30 秒，但锚点必须重置到这一刻，否则会把暂停的 60 秒算进去
        NowPlaying.setRealPlaying(true);
        assertEquals(30_000L, clock.positionMs(START + 60_000));
        assertEquals(31_000L, clock.positionMs(START + 61_000));
    }
}
