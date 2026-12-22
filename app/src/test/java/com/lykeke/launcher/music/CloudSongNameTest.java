package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 *
 * <p>这块只影响「在线歌词检索能不能命中」：猜错不会崩、不影响播放。
 * 但猜错会让一半的歌显示"暂无歌词"，所以规则还是要钉死。
 */
public class CloudSongNameTest {

    @Test
    public void artistDashTitleIsSplit() {
        assertEquals("稻香", CloudSongName.titleOf("周杰伦 - 稻香.mp3"));
        assertEquals("周杰伦", CloudSongName.artistOf("周杰伦 - 稻香.mp3"));
    }

    @Test
    public void splitWorksWithoutSpaces() {
        assertEquals("稻香", CloudSongName.titleOf("周杰伦-稻香.flac"));
        assertEquals("周杰伦", CloudSongName.artistOf("周杰伦-稻香.flac"));
    }

    @Test
    public void fullwidthHyphenIsAccepted() {
        assertEquals("稻香", CloudSongName.titleOf("周杰伦 － 稻香.mp3"));
        assertEquals("周杰伦", CloudSongName.artistOf("周杰伦 － 稻香.mp3"));
    }

    @Test
    public void emDashIsAccepted() {
        assertEquals("稻香", CloudSongName.titleOf("周杰伦 — 稻香.mp3"));
    }

    @Test
    public void plainNameStaysWhole() {
        assertEquals("稻香", CloudSongName.titleOf("稻香.mp3"));
        assertEquals("", CloudSongName.artistOf("稻香.mp3"));
    }

    @Test
    public void onlyFirstHyphenSplits() {
        // A - B - C 切成 歌手=A、歌名=B - C（文件命名里最常见的形态）
        assertEquals("B - C", CloudSongName.titleOf("A - B - C.mp3"));
        assertEquals("A", CloudSongName.artistOf("A - B - C.mp3"));
    }

    @Test
    public void leadingTrackNumberIsStripped() {
        assertEquals("稻香", CloudSongName.titleOf("01. 周杰伦 - 稻香.mp3"));
        assertEquals("周杰伦", CloudSongName.artistOf("01. 周杰伦 - 稻香.mp3"));
        assertEquals("稻香", CloudSongName.titleOf("03、稻香.mp3"));
        assertEquals("稻香", CloudSongName.titleOf("1_稻香.mp3"));
    }

    @Test
    public void emptySidesDoNotSplit() {
        // "-开头" / "结尾-" 两侧有一侧是空的：不切，整体当歌名
        assertEquals("-稻香", CloudSongName.titleOf("-稻香.mp3"));
        assertEquals("", CloudSongName.artistOf("-稻香.mp3"));
        assertEquals("稻香-", CloudSongName.titleOf("稻香-.mp3"));
    }

    @Test
    public void extensionIsRemovedBeforeSplitting() {
        // 扩展名里的点不能被当成歌名的一部分
        assertEquals("Song", CloudSongName.titleOf("Artist - Song.FLAC"));
        assertEquals("Artist", CloudSongName.artistOf("Artist - Song.FLAC"));
    }

    @Test
    public void pathIsReducedToFileName() {
        assertEquals("稻香", CloudSongName.titleOf("/music/rock/周杰伦 - 稻香.mp3"));
        assertEquals("周杰伦", CloudSongName.artistOf("/music/rock/周杰伦 - 稻香.mp3"));
    }

    @Test
    public void nullAndEmptyAreSafe() {
        assertEquals("", CloudSongName.titleOf(null));
        assertEquals("", CloudSongName.titleOf(""));
        assertEquals("", CloudSongName.artistOf(null));
        assertEquals("", CloudSongName.artistOf(""));
    }

    @Test
    public void noExtensionFileWorks() {
        assertEquals("稻香", CloudSongName.titleOf("稻香"));
        assertEquals("稻香", CloudSongName.titleOf("周杰伦 - 稻香"));
        assertEquals("周杰伦", CloudSongName.artistOf("周杰伦 - 稻香"));
    }
}
