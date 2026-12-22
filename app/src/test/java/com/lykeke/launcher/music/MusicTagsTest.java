package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * 曲名兜底（纯 JVM）：U 盘上没 ID3 的裸文件靠文件名出曲名。
 */
public class MusicTagsTest {

    /** 常见路径：去目录、去扩展名。 */
    @Test
    public void derivesTitleFromFileName() {
        assertEquals("晴天", MusicTags.titleOf("/storage/udisk/Music/晴天.mp3"));
        assertEquals("track01", MusicTags.titleOf("/storage/udisk/track01.flac"));
        assertEquals("a.b", MusicTags.titleOf("/storage/udisk/a.b.ogg"));
    }

    /** 没有目录时按文件名处理。 */
    @Test
    public void handlesBareName() {
        assertEquals("song", MusicTags.titleOf("song.wav"));
        assertEquals("song", MusicTags.titleOf("song"));
    }

    /** 退化输入：null / 空 / 只有目录 / 只有点。 */
    @Test
    public void fallsBackToUnknownTitle() {
        assertEquals(MusicTags.UNKNOWN_TITLE, MusicTags.titleOf(null));
        assertEquals(MusicTags.UNKNOWN_TITLE, MusicTags.titleOf(""));
        assertEquals(MusicTags.UNKNOWN_TITLE, MusicTags.titleOf("/storage/udisk/Music/"));
        assertEquals(MusicTags.UNKNOWN_TITLE, MusicTags.titleOf("/storage/udisk/.mp3"));
        assertEquals(MusicTags.UNKNOWN_TITLE, MusicTags.titleOf("   "));
    }

    /** 常量口径与扫盘器一致：未知曲目 / 未知歌手两条文案不许分叉。 */
    @Test
    public void constantsMatchScannerUi() {
        assertEquals("未知曲目", MusicTags.UNKNOWN_TITLE);
        assertEquals("未知歌手", MusicTags.UNKNOWN_ARTIST);
        assertEquals(0L, MusicTags.NO_MEDIA_ID);
        assertEquals(0L, MusicTags.UNKNOWN_DURATION);
    }
}
