package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 曲库搜索页「方向键输入」的纯计算单测（纯 JVM，零 Android 实例化）。
 *
 * <ul>
 *   <li><b>候选条是 A–Z + #</b>（27 格，够用一屏，不必翻页）；</li>
 *   <li><b>追加 / 退格 / 清空三条动作都成立</b>，且 {@code #} 不污染查询串；</li>
 *   <li><b>候选歌名按曲名去重、有上限</b>，空查询返回空表（不把整个曲库塞进 6 格）；</li>
 *   <li><b>三态判据</b>：没输入 / 搜了没命中 / 有结果。</li>
 * </ul>
 */
public class MusicSearchInputTest {

    /** 造一首只有必要字段的曲目。 */
    private static LocalSong song(long id, String title, String artist, String path) {
        return new LocalSong(id, title, artist, "专辑", 200_000L, path, 1024L);
    }

    /** 一份四首歌的小曲库。 */
    private static List<LocalSong> library() {
        return new ArrayList<LocalSong>(Arrays.asList(
                song(1, "晴天", "周杰伦", "/storage/udisk/Music/qingtian.mp3"),
                song(2, "夜曲", "周杰伦", "/storage/udisk/Music/yequ.mp3"),
                song(3, "海阔天空", "Beyond", "/storage/udisk/Music/haikuo.mp3"),
                song(4, "Hotel California", "Eagles", "/storage/udisk/Music/hotel.mp3")));
    }

    // ---------------- 1~3：候选条与追加 ----------------

    @Test
    public void paletteIsTwentySixLettersPlusOther() {
        assertEquals(27, MusicSearchInput.PALETTE.length());
        assertEquals('A', MusicSearchInput.PALETTE.charAt(0));
        assertEquals('Z', MusicSearchInput.PALETTE.charAt(25));
        assertEquals(MusicAzIndex.OTHER_CHAR, MusicSearchInput.PALETTE.charAt(26));
    }

    @Test
    public void appendAtBuildsQueryUppercase() {
        assertEquals("A", MusicSearchInput.appendAt(null, 0));
        assertEquals("AB", MusicSearchInput.appendAt("A", 1));
        assertEquals("HOTEL", MusicSearchInput.appendAt("HOTE", 11));
    }

    @Test
    public void appendAtOutOfRangeLeavesQueryAlone() {
        assertEquals("AB", MusicSearchInput.appendAt("AB", -1));
        assertEquals("AB", MusicSearchInput.appendAt("AB", 27));
        assertEquals("", MusicSearchInput.appendAt(null, 99));
    }

    // ---------------- 4~5：# 与退格 / 清空 ----------------

    @Test
    public void otherMarkDoesNotPolluteTheQuery() {
        // '#' 是「其它」分类的占位，不是可搜索字符：按它等于不改查询（不制造「搜不到」）
        assertEquals("AB", MusicSearchInput.appendAt("AB", 26));
        assertEquals("", MusicSearchInput.appendAt(null, 26));
        assertEquals("AB", MusicSearchInput.appendLetter("AB", MusicAzIndex.OTHER_CHAR));
    }

    @Test
    public void backspaceDropsLastCharacterOnly() {
        assertEquals("HO", MusicSearchInput.backspace("HOT"));
        assertEquals("", MusicSearchInput.backspace("H"));
        assertEquals("", MusicSearchInput.backspace(""));
        assertEquals("", MusicSearchInput.backspace(null));
    }

    // ---------------- 6~8：候选歌名 ----------------

    @Test
    public void suggestionsMatchTitleArtistAndFileName() {
        List<LocalSong> byArtist = MusicSearchInput.suggestions(library(), "周杰伦", 0);
        assertEquals(2, byArtist.size());
        List<LocalSong> byFileName = MusicSearchInput.suggestions(library(), "hotel", 0);
        assertEquals(1, byFileName.size());
        assertEquals("Hotel California", byFileName.get(0).title);
    }

    @Test
    public void emptyQueryGivesNoSuggestions() {
        // 空查询 = 全部曲目；把它塞进 6 格候选里等于让用户随机按到一首
        assertTrue(MusicSearchInput.suggestions(library(), "", 0).isEmpty());
        assertTrue(MusicSearchInput.suggestions(library(), "   ", 0).isEmpty());
        assertTrue(MusicSearchInput.suggestions(library(), null, 0).isEmpty());
        assertTrue(MusicSearchInput.suggestions(null, "晴天", 0).isEmpty());
    }

    @Test
    public void suggestionsAreDedupedByTitleAndCapped() {
        List<LocalSong> songs = new ArrayList<LocalSong>();
        // 同一首歌在两块盘各一份：候选条上只该出现一次
        songs.add(song(1, "晴天", "周杰伦", "/udisk/Music/qingtian.mp3"));
        songs.add(song(2, "晴天", "周杰伦", "/sdcard/Music/qingtian.mp3"));
        for (int i = 0; i < 10; i++) {
            songs.add(song(10 + i, "情歌" + i, "张学友", "/udisk/Music/q" + i + ".mp3"));
        }
        List<LocalSong> capped = MusicSearchInput.suggestions(songs, "情", 3);
        assertEquals(3, capped.size());
        // 「晴天」没有「情」字，命中全部来自情歌系列；按上限截断
        List<LocalSong> dup = MusicSearchInput.suggestions(songs, "晴天", 0);
        assertEquals(1, dup.size());
    }

    // ---------------- 9~10：三态判据 ----------------

    @Test
    public void stateOfDistinguishesTypedFromFound() {
        assertEquals(0, MusicSearchInput.stateOf("", 0));      // 还没输入：不判空态
        assertEquals(0, MusicSearchInput.stateOf(null, 0));
        assertEquals(0, MusicSearchInput.stateOf("  ", 0));
        assertEquals(1, MusicSearchInput.stateOf("ZZZ", 0));    // 搜了但没命中
        assertEquals(2, MusicSearchInput.stateOf("HOTEL", 1));  // 有结果
    }

    @Test
    public void displayOfNeverReturnsNull() {
        assertEquals("", MusicSearchInput.displayOf(null));
        assertEquals("HOT", MusicSearchInput.displayOf("HOT"));
        assertFalse(MusicSearchInput.displayOf("HOT").isEmpty());
    }
}
