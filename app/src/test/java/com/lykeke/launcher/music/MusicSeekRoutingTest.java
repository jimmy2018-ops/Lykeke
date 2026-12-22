package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 *
 * <p>守两件事：
 * <ol>
 *   <li>时长与位置<b>同寿命</b>——切歌 / 会话销毁 / 停止跟踪必须一起清，
 *       否则下一首会带着上一首的时长（进度条照常显示、比例全错，比隐藏难发现）；</li>
 *   <li>时长 ≤0 一律当「没有」——0 秒的歌不存在，报 0 就是播放器没填。</li>
 * </ol>
 *
 * / {@code negativeSeekTargetIsRejected} / {@code noControllerMeansSeekIsFalse}）：
 * {@code MusicSessionTracker.seekTo} 连同它所依赖的蓝牙来源一并删除，方法不存在了，
 * 为它写的用例也一并删掉——留着就是一组测不到任何生产代码的空断言。
 */
public class MusicSeekRoutingTest {

    private static final String QQ = "com.tencent.qqmusic";

    @Before
    public void setUp() {
        clearAll();
        MusicSessionTracker.resetTrackMemory();
    }

    @After
    public void tearDown() {
        clearAll();
        MusicSessionTracker.resetTrackMemory();
    }

    private static void clearAll() {
        NowPlaying.clearRealPosition();
        NowPlaying.clearRealDuration();
        NowPlaying.setRealPlaying(false);
    }

    // ---------------- 时长写入 ----------------

    @Test
    public void positiveDurationIsStored() {
        MusicSessionTracker.applyDuration(213_000L);
        assertTrue(NowPlaying.hasRealDuration());
        assertEquals(213_000L, NowPlaying.realDurationMs());
    }

    @Test
    public void zeroAndNegativeDurationMeanNoDuration() {
        MusicSessionTracker.applyDuration(0L);
        assertFalse("0 秒的歌不存在，报 0 就是没填", NowPlaying.hasRealDuration());
        MusicSessionTracker.applyDuration(-5L);
        assertFalse(NowPlaying.hasRealDuration());
    }

    @Test
    public void laterZeroDurationClearsPreviousValue() {
        MusicSessionTracker.applyDuration(180_000L);
        MusicSessionTracker.applyDuration(0L);
        assertFalse("播放器改报「没有时长」时必须清掉旧值", NowPlaying.hasRealDuration());
    }

    // ---------------- 寿命一致 ----------------

    @Test
    public void switchingTrackDropsDurationToo() {
        MusicSessionTracker.applyPlaybackState(3, 200_000L);
        MusicSessionTracker.applyDuration(240_000L);
        MusicSessionTracker.applySessionTrack(QQ, "海阔天空", "Beyond", null, true);
        MusicSessionTracker.applySessionTrack(QQ, "光辉岁月", "Beyond", null, true);
        assertFalse("切歌必须同时清掉上一首的位置与时长", NowPlaying.hasRealPosition());
        assertFalse(NowPlaying.hasRealDuration());
    }

    @Test
    public void noneStateDropsDurationToo() {
        MusicSessionTracker.applyDuration(180_000L);
        MusicSessionTracker.applyPlaybackState(0 /* STATE_NONE */, 0L);
        assertFalse(NowPlaying.hasRealDuration());
    }

    @Test
    public void errorStateDropsDurationToo() {
        MusicSessionTracker.applyDuration(180_000L);
        MusicSessionTracker.applyPlaybackState(7 /* STATE_ERROR */, 0L);
        assertFalse(NowPlaying.hasRealDuration());
    }

    @Test
    public void pausedStateKeepsDuration() {
        // 暂停不等于没时长：进度条该继续可拖（拖了会在暂停位置跳）
        MusicSessionTracker.applyDuration(180_000L);
        MusicSessionTracker.applyPlaybackState(2 /* STATE_PAUSED */, 30_000L);
        assertTrue(NowPlaying.hasRealDuration());
    }

    // ---------------- 位置 + 时长配套 ----------------

    @Test
    public void positionAndDurationTogetherGiveTheProgressFraction() {
        MusicSessionTracker.applyDuration(200_000L);
        MusicSessionTracker.applyPlaybackState(3, 50_000L);
        float fraction = SeekMath.fractionFromMs((int) NowPlaying.realPositionMs(),
                (int) NowPlaying.realDurationMs());
        assertEquals(0.25f, fraction, 0.0001f);
    }
}
