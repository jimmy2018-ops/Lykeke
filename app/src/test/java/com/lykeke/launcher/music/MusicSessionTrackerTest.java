package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * {@link MusicSessionTracker} 与真实进度链路的单测。
 *
 * <p>开发机跑的是 JVM，没有 {@code MediaSessionManager}，所以这里不去 new 那些系统类，
 * 而是直接验版本门与「播放态 → 真实位置」的判定：这两段正是接上真实进度后
 * 最容易出错的地方（API 19 误加载、暂停后被当成在放、播放器报 -1 时被当成 0 秒）。
 *
 * <p>API 21+ 路径用 {@link MusicSessionTracker#start(android.content.Context, int)}
 * 注入版本号验证：不碰系统服务就不会抛，等于「降级 / 未授权时不崩」的回归。
 */
public class MusicSessionTrackerTest {

    private static final String QQ = "com.tencent.qqmusic";

    @Before
    public void setUp() {
        NowPlaying.clearRealPosition();
        NowPlaying.setRealPlaying(false);
        MusicSessionTracker.resetTrackMemory();
    }

    @After
    public void tearDown() {
        NowPlaying.clearRealPosition();
        NowPlaying.setRealPlaying(false);
        MusicSessionTracker.resetTrackMemory();
    }

    // ---------------- 版本门 ----------------

    @Test
    public void api19IsNotSupported() {
        assertFalse("CS11 安卓车机是 API 19，媒体会话 API 不存在", MusicSessionTracker.supported(19));
    }

    @Test
    public void api20IsNotSupported() {
        assertFalse(MusicSessionTracker.supported(20));
    }

    @Test
    public void api21IsSupported() {
        assertTrue("媒体会话 API 从 API 21 开始", MusicSessionTracker.supported(21));
    }

    @Test
    public void api34IsSupported() {
        assertTrue(MusicSessionTracker.supported(34));
    }

    /** API 19 降级路径：start 直接返回，不加载任何 android.media.session 类，也就不可能崩。 */
    @Test
    public void startOnApi19DegradesWithoutTouchingSessionApi() {
        MusicSessionTracker.start(null, 19);
        MusicSessionTracker.start(null, 20);
        assertFalse("降级路径不能写入真实进度", NowPlaying.hasRealPosition());
    }

    /** 拿不到 Context（宿主已销毁）时 start / stop 都不能崩。 */
    @Test
    public void nullContextNeverThrows() {
        MusicSessionTracker.start(null, 21);
        MusicSessionTracker.stop(null);
        assertFalse(NowPlaying.hasRealPosition());
    }

    // ---------------- 播放态 → 真实位置 ----------------

    @Test
    public void playingStateWritesRealPosition() {
        MusicSessionTracker.applyPlaybackState(3 /* STATE_PLAYING */, 42_000L);
        assertTrue(NowPlaying.hasRealPosition());
        assertEquals(42_000L, NowPlaying.realPositionMs());
        assertTrue(NowPlaying.realPlaying());
    }

    @Test
    public void pausedStateKeepsPositionButStopsTheClock() {
        MusicSessionTracker.applyPlaybackState(3, 42_000L);
        MusicSessionTracker.applyPlaybackState(2 /* STATE_PAUSED */, 42_000L);
        assertTrue(NowPlaying.hasRealPosition());
        assertFalse("暂停后不该再算在播", NowPlaying.realPlaying());

        LyricClock clock = new LyricClock();
        clock.reset(1_000L);
        assertEquals("暂停位置不随真实时间往前推", 42_000L, clock.positionMs(61_000L));
    }

    @Test
    public void bufferingIsNotPlayingButPositionSurvives() {
        MusicSessionTracker.applyPlaybackState(3, 10_000L);
        MusicSessionTracker.applyPlaybackState(6 /* STATE_BUFFERING */, 10_000L);
        assertFalse(NowPlaying.realPlaying());
        assertEquals(10_000L, NowPlaying.realPositionMs());
    }

    @Test
    public void unknownPositionKeepsLastTrustedValue() {
        MusicSessionTracker.applyPlaybackState(3, 12_000L);
        MusicSessionTracker.applyPlaybackState(3, -1L /* PLAYBACK_POSITION_UNKNOWN */);
        assertEquals("播放器报 -1 时不能把进度归零", 12_000L, NowPlaying.realPositionMs());
    }

    @Test
    public void negativePositionOnFirstReportIsIgnored() {
        MusicSessionTracker.applyPlaybackState(3, -1L);
        assertFalse("从没拿到过位置时保持「无真实进度」，走估算", NowPlaying.hasRealPosition());
    }

    @Test
    public void noneStateClearsRealPosition() {
        MusicSessionTracker.applyPlaybackState(3, 12_000L);
        MusicSessionTracker.applyPlaybackState(0 /* STATE_NONE */, 0L);
        assertFalse("会话说没就没，位置不能再代表任何曲目", NowPlaying.hasRealPosition());
        assertFalse(NowPlaying.realPlaying());
    }

    @Test
    public void errorStateClearsRealPosition() {
        MusicSessionTracker.applyPlaybackState(3, 12_000L);
        MusicSessionTracker.applyPlaybackState(7 /* STATE_ERROR */, 12_000L);
        assertFalse(NowPlaying.hasRealPosition());
    }

    @Test
    public void negativePositionFoldsToNoPosition() {
        assertEquals(NowPlaying.NO_POSITION, MusicSessionTracker.usablePosition(-1L));
        assertEquals(0L, MusicSessionTracker.usablePosition(0L));
        assertEquals(999L, MusicSessionTracker.usablePosition(999L));
    }

    // ---------------- 曲目 / 切歌 ----------------

    @Test
    public void sameTrackIsNotANewTrack() {
        assertTrue(MusicSessionTracker.applySessionTrack(QQ, "海阔天空", "Beyond", null, true));
        assertFalse(MusicSessionTracker.applySessionTrack(QQ, "海阔天空", "Beyond", null, true));
    }

    @Test
    public void differentTitleStartsANewTrack() {
        MusicSessionTracker.applySessionTrack(QQ, "海阔天空", "Beyond", null, true);
        assertTrue(MusicSessionTracker.applySessionTrack(QQ, "光辉岁月", "Beyond", null, true));
    }

    @Test
    public void switchingTrackDropsPreviousRealPosition() {
        MusicSessionTracker.applyPlaybackState(3, 200_000L);
        MusicSessionTracker.applySessionTrack(QQ, "海阔天空", "Beyond", null, true);
        MusicSessionTracker.applySessionTrack(QQ, "光辉岁月", "Beyond", null, true);
        assertFalse("切歌后必须回到估算，不能沿用上一首的 200 秒", NowPlaying.hasRealPosition());
    }

    @Test
    public void unknownPackageFromSessionIsRejected() {
        NowPlaying before = PlayingListener.current();
        MusicSessionTracker.applyPlaybackState(3, 200_000L);
        assertFalse(MusicSessionTracker.applySessionTrack(
                "com.tencent.mm", "聊天", null, null, true));
        assertSame("非音乐应用的会话不进播放态", before, PlayingListener.current());
        assertTrue("不相干的会话不能把当前曲目的真实进度作废",
                NowPlaying.hasRealPosition());
    }

    @Test
    public void sessionTrackReachesNowPlaying() {
        MusicSessionTracker.applySessionTrack(QQ, "海阔天空", "Beyond", null, true);
        NowPlaying now = PlayingListener.current();
        assertTrue(now.isValid());
        assertEquals(QQ, now.pkg);
        assertEquals("海阔天空", now.title);
        assertTrue(now.playing);
    }
}
