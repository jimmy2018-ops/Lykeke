package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.Match;

import org.junit.Test;

/** 匹配打分测试。 */
public class MatchTest {

    @Test
    public void cleansVersionNoiseFromTitle() {
        assertEquals("海阔天空", Match.clean("海阔天空 (Live)"));
        assertEquals("海阔天空", Match.clean("海阔天空【高清】"));
        assertEquals("海阔天空", Match.clean("海阔天空 - Remastered 2011"));
        assertEquals("海阔天空", Match.clean("海阔天空.mp3"));
    }

    @Test
    public void keepsRealTitleIntact() {
        // "夜曲" 中的 "曲" 不能被误当作噪声
        assertEquals("夜曲", Match.clean("夜曲"));
        assertEquals("千里之外", Match.clean("千里之外"));
    }

    @Test
    public void cleansArtistPrefix() {
        assertEquals("BEYOND", Match.cleanArtist("BEYOND feat. Someone"));
    }

    @Test
    public void normalizeStripsPunctuationAndCase() {
        assertEquals("海阔天空beyond", Match.normalize("海阔天空 Beyond!"));
        assertEquals("abc123", Match.normalize("ABC-123"));
    }

    @Test
    public void exactMatchScoresHigh() {
        int s = Match.score("海阔天空", "BEYOND", 324,
                "海阔天空", "BEYOND", 324);
        assertEquals(100, s);
        assertTrue(s >= Match.MIN_SCORE);
    }

    @Test
    public void durationMismatchLowersScore() {
        int exact = Match.score("海阔天空", "BEYOND", 324, "海阔天空", "BEYOND", 324);
        int wrong = Match.score("海阔天空", "BEYOND", 324, "海阔天空", "BEYOND", 400);
        assertTrue(wrong < exact);
    }

    @Test
    public void unrelatedSongScoresLow() {
        int s = Match.score("海阔天空", "BEYOND", 324, "小苹果", "筷子兄弟", 180);
        assertTrue("不相关歌曲应低于阈值, 实际 " + s, s < Match.MIN_SCORE);
    }
}
