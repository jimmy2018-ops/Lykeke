package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 通知解析逻辑的单元测试。不依赖 Android 框架。 */
public class PlayingListenerTest {

    private static final String QQ = "com.tencent.qqmusic";
    private static final String NETEASE = "com.netease.cloudmusic";
    private static final String WECHAT = "com.tencent.mm";

    // build 与测试同包，包级可见，直接调用
    private static NowPlaying invokeBuild(
            String pkg, String title, String text, String subText,
            Boolean playing, long when) {
        return PlayingListener.build(pkg, title, text, subText, playing, when);
    }

    @Test
    public void knownMusicPackagesIncludeTheBigThree() {
        assertTrue(PlayingListener.knownMusicPackages().contains(QQ));
        assertTrue(PlayingListener.knownMusicPackages().contains(NETEASE));
        assertTrue(PlayingListener.knownMusicPackages().contains("com.kugou.android"));
    }

    @Test
    public void qqMusicNotificationParses() {
        NowPlaying now =
                invokeBuild(QQ, "海阔天空", "Beyond", null, Boolean.TRUE, 1000);
        assertNotNull(now);
        assertEquals(QQ, now.pkg);
        assertEquals("海阔天空", now.title);
        assertEquals("Beyond", now.artist);
        assertTrue(now.playing);
    }

    @Test
    public void nonMusicPackageIsIgnored() {
        // 微信的通知不该被当成音乐
        assertNull(invokeBuild(WECHAT, "张三", "在吗", null, Boolean.TRUE, 1000));
    }

    @Test
    public void nullPackageIsIgnored() {
        assertNull(invokeBuild(null, "海阔天空", "Beyond", null, Boolean.TRUE, 1000));
    }

    @Test
    public void nullTitleAndArtistIsInvalid() {
        assertNull(invokeBuild(QQ, null, null, null, Boolean.TRUE, 1000));
    }

    @Test
    public void emptyTitleAndArtistIsInvalid() {
        assertNull(invokeBuild(QQ, "", "", "", Boolean.TRUE, 1000));
    }

    @Test
    public void titleOnlyIsEnough() {
        // 有的 App 只填标题，歌手留空
        NowPlaying now =
                invokeBuild(QQ, "光辉岁月", null, null, Boolean.TRUE, 1000);
        assertNotNull(now);
        assertEquals("光辉岁月", now.title);
    }

    @Test
    public void subTextIsAlbum() {
        NowPlaying now =
                invokeBuild(NETEASE, "海阔天空", "Beyond", "乐与怒", Boolean.TRUE, 1000);
        assertNotNull(now);
        assertEquals("乐与怒", now.album);
    }

    @Test
    public void playingFlagReflectsOngoingNotification() {
        NowPlaying playing =
                invokeBuild(QQ, "海阔天空", "Beyond", null, Boolean.TRUE, 1000);
        assertTrue(playing.playing);

        NowPlaying paused =
                invokeBuild(QQ, "海阔天空", "Beyond", null, null, 1000);
        assertNull(paused.playing);
        assertFalse(paused.playing != null && paused.playing);
    }

    @Test
    public void whitespaceIsTrimmed() {
        NowPlaying now =
                invokeBuild(QQ, "  海阔天空  ", "  Beyond  ", null, Boolean.TRUE, 1000);
        assertNotNull(now);
        assertEquals("海阔天空", now.title);
        assertEquals("Beyond", now.artist);
    }

    @Test
    public void unknownMusicPackageIsRejected() {
        // 一个不在名单里的包名，即使内容像音乐也不收
        assertNull(invokeBuild("com.example.music", "海阔天空", "Beyond",
                null, Boolean.TRUE, 1000));
    }

    // ---------------- 回调注册与分发 ----------------

    /** 记录回调被触发了多少次，用于验证多宿主订阅的分发语义。 */
    private static class RecordingCallback implements PlayingListener.Callback {
        int count;

        @Override
        public void onPlaying(NowPlaying now) {
            count++;
        }
    }

    private static NowPlaying sample() {
        return new NowPlaying(QQ, "海阔天空", "Beyond", null, Boolean.TRUE, 1000);
    }

    /** 回归：桌面与工具箱两个宿主同时订阅时，都必须收到，不能互相覆盖。 */
    @Test
    public void multipleCallbacksAllReceiveUpdates() {
        RecordingCallback desk = new RecordingCallback();
        RecordingCallback toolbox = new RecordingCallback();
        try {
            PlayingListener.addCallback(desk);
            PlayingListener.addCallback(toolbox);
            PlayingListener.dispatch(sample());
            assertEquals(1, desk.count);
            assertEquals(1, toolbox.count);
        } finally {
            PlayingListener.removeCallback(desk);
            PlayingListener.removeCallback(toolbox);
        }
    }

    /** 注销后的回调不再被分发，也不再被静态列表引用。 */
    @Test
    public void removedCallbackStopsReceiving() {
        RecordingCallback cb = new RecordingCallback();
        PlayingListener.addCallback(cb);
        PlayingListener.removeCallback(cb);
        PlayingListener.dispatch(sample());
        assertEquals(0, cb.count);
    }

    /** 同一个实例重复注册只保留一次，避免同一条通知回调两遍。 */
    @Test
    public void duplicateRegistrationIsIgnored() {
        RecordingCallback cb = new RecordingCallback();
        try {
            PlayingListener.addCallback(cb);
            PlayingListener.addCallback(cb);
            PlayingListener.dispatch(sample());
            assertEquals(1, cb.count);
        } finally {
            PlayingListener.removeCallback(cb);
        }
    }

    /** null 回调直接忽略，不能让空注册项混进分发列表。 */
    @Test
    public void nullCallbackIsIgnored() {
        RecordingCallback cb = new RecordingCallback();
        try {
            PlayingListener.addCallback(null);
            PlayingListener.addCallback(cb);
            PlayingListener.dispatch(sample());
            assertEquals(1, cb.count);
        } finally {
            PlayingListener.removeCallback(cb);
            PlayingListener.removeCallback(null);
        }
    }
}
