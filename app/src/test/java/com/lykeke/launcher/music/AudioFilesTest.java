package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;


import org.junit.Test;

/**
 * 音频扩展名判定与去重键（纯 JVM）。
 *
 * <p>口径来自派单第 4、5 条：只扫 mp3 / flac / wav / aac / m4a / ogg 六种；
 * 媒体库已索引的歌不许按另一条路径再加一遍。
 */
public class AudioFilesTest {

    /** 六种扩展名必须一个不落地认。 */
    @Test
    public void acceptsAllSixSupportedExtensions() {
        String[] paths = {
                "/storage/udisk/Music/a.mp3",
                "/storage/udisk/Music/b.flac",
                "/storage/udisk/Music/c.wav",
                "/storage/udisk/Music/d.aac",
                "/storage/udisk/Music/e.m4a",
                "/storage/udisk/Music/f.ogg",
        };
        for (String path : paths) {
            assertTrue(path, AudioFiles.isAudio(path));
        }
        assertEquals(6, AudioFiles.EXTENSIONS.length);
    }

    /** 大小写不敏感：U 盘上 .MP3 / .Flac 很常见。 */
    @Test
    public void extensionMatchIsCaseInsensitive() {
        assertTrue(AudioFiles.isAudio("/udisk/A.MP3"));
        assertTrue(AudioFiles.isAudio("/udisk/B.FLAC"));
        assertTrue(AudioFiles.isAudio("/udisk/C.Ogg"));
        assertEquals("mp3", AudioFiles.extensionOf("/udisk/A.Mp3"));
    }

    /** 非音频扩展名一律不认。 */
    @Test
    public void rejectsNonAudioExtensions() {
        String[] paths = {
                "/udisk/Music/cover.jpg",
                "/udisk/Music/a.mp3.tmp",
                "/udisk/Music/lyric.lrc",
                "/udisk/Music/movie.mp4",
                "/udisk/Music/notes.txt",
                "/udisk/Music/noext",
        };
        for (String path : paths) {
            assertFalse(path, AudioFiles.isAudio(path));
        }
    }

    /** 目录名里的 mp3 不算扩展名；点号出现在最后一个分隔符之前也不算。 */
    @Test
    public void directoryNameDoesNotCountAsExtension() {
        assertFalse(AudioFiles.isAudio("/udisk/mp3/cover.jpg"));
        assertFalse(AudioFiles.isAudio("/udisk/a.mp3/readme"));
        assertTrue(AudioFiles.isAudio("/udisk/a.mp3/real.ogg"));
    }

    /** 边界：null / 空串 / 只有点 / 点在后缀位置。 */
    @Test
    public void handlesDegenerateInput() {
        assertFalse(AudioFiles.isAudio(null));
        assertFalse(AudioFiles.isAudio(""));
        assertFalse(AudioFiles.isAudio(".mp3"));
        assertFalse(AudioFiles.isAudio("/udisk/Music/"));
        assertFalse(AudioFiles.isAudio("/udisk/Music/a."));
        assertNull(AudioFiles.extensionOf(null));
        assertNull(AudioFiles.extensionOf(".flac"));
    }

    /** 去重键：分隔符、重复斜杠、末尾斜杠、大小写都归一。 */
    @Test
    public void dedupeKeyNormalizesPathSpelling() {
        String key = AudioFiles.dedupeKey("/storage/udisk/Music/a.mp3");
        assertEquals(key, AudioFiles.dedupeKey("/storage/udisk/Music/a.mp3"));
        assertEquals(key, AudioFiles.dedupeKey("/storage/udisk/Music/A.MP3"));
        assertEquals(key, AudioFiles.dedupeKey("/storage//udisk/Music/a.mp3"));
        assertEquals(key, AudioFiles.dedupeKey("  /storage/udisk/Music/a.mp3  "));
        assertEquals(key, AudioFiles.dedupeKey("/storage\\udisk\\Music\\a.mp3"));
        assertEquals(key, AudioFiles.dedupeKey("/storage/udisk/Music/a.mp3/"));
    }

    /** 不同卷 / 不同文件必须区分开，否则真歌会被误删。 */
    @Test
    public void dedupeKeyKeepsDistinctFilesDistinct() {
        String a = AudioFiles.dedupeKey("/storage/udisk/Music/a.mp3");
        String b = AudioFiles.dedupeKey("/storage/udisk2/Music/a.mp3");
        String c = AudioFiles.dedupeKey("/storage/udisk/Music/b.mp3");
        assertFalse(a.equals(b));
        assertFalse(a.equals(c));
        assertFalse(b.equals(c));
    }

    /** 空值兜底：null 与空串都归成空键，永不返回 null。 */
    @Test
    public void dedupeKeyNeverNull() {
        assertEquals("", AudioFiles.dedupeKey(null));
        assertEquals("", AudioFiles.dedupeKey(""));
        assertEquals("", AudioFiles.dedupeKey("   "));
        assertEquals("/", AudioFiles.dedupeKey("/"));
        assertEquals("/", AudioFiles.dedupeKey("///"));
    }
}
