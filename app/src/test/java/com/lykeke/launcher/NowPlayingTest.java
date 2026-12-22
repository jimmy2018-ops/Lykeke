package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.NowPlaying;

import org.junit.Test;

/** 当前播放信息的解析与比较逻辑。 */
public class NowPlayingTest {

    private static NowPlaying n(String pkg, String title, String artist) {
        return new NowPlaying(pkg, title, artist, null, Boolean.TRUE, 1000);
    }

    @Test
    public void emptyIsInvalid() {
        NowPlaying e = NowPlaying.empty();
        assertFalse(e.isValid());
        assertEquals(null, e.title);
        assertEquals(null, e.pkg);
    }

    @Test
    public void onlyTitleIsValid() {
        assertTrue(n("com.tencent.qqmusic", "海阔天空", null).isValid());
    }

    @Test
    public void onlyArtistIsValid() {
        assertTrue(n("com.netease.cloudmusic", null, "Beyond").isValid());
    }

    @Test
    public void noTitleAndNoArtistIsInvalid() {
        assertFalse(n("com.netease.cloudmusic", "", "").isValid());
    }

    @Test
    public void sameContentCountsAsSameSong() {
        NowPlaying a = n("com.tencent.qqmusic", "海阔天空", "Beyond");
        // 时间戳不同（进度更新），内容相同 → 同一首歌
        NowPlaying b = new NowPlaying("com.tencent.qqmusic", "海阔天空", "Beyond",
                null, Boolean.TRUE, 9999);
        assertTrue("内容相同应当判定为同一首歌，避免进度更新被误判成切歌", a.sameAs(b));
    }

    @Test
    public void differentTitleIsDifferentSong() {
        NowPlaying a = n("com.tencent.qqmusic", "海阔天空", "Beyond");
        NowPlaying b = n("com.tencent.qqmusic", "光辉岁月", "Beyond");
        assertFalse(a.sameAs(b));
        assertNotEquals(a, b);
    }

    @Test
    public void differentPackageIsDifferentSong() {
        NowPlaying a = n("com.tencent.qqmusic", "海阔天空", "Beyond");
        NowPlaying b = n("com.netease.cloudmusic", "海阔天空", "Beyond");
        assertFalse(a.sameAs(b));
    }

    @Test
    public void nullIsNeverSame() {
        assertFalse(n("com.tencent.qqmusic", "海阔天空", null).sameAs(null));
    }

    @Test
    public void emptyAndNullFieldsAreEquivalent() {
        // 空串和 null 在比较时应当等价
        NowPlaying a = n("com.tencent.qqmusic", "海阔天空", "");
        NowPlaying b = n("com.tencent.qqmusic", "海阔天空", null);
        assertTrue(a.sameAs(b));
    }

    @Test
    public void toStringContainsTitleAndArtist() {
        String s = n("com.tencent.qqmusic", "海阔天空", "Beyond").toString();
        assertTrue(s.contains("海阔天空"));
        assertTrue(s.contains("Beyond"));
    }

    @Test
    public void toStringHandlesNulls() {
        String s = NowPlaying.empty().toString();
        assertEquals("?", s);
    }
}
