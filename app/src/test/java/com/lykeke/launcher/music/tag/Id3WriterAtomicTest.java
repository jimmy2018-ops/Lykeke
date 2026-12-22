package com.lykeke.launcher.music.tag;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;

/**
 *
 * <p>这里验的是「车机熄火即断电，写一半就是坏文件」那条硬要求：写成功时音频逐字节不变，
 * 写失败时原文件一个字节都不动，且不留下半截临时文件。
 */
public class Id3WriterAtomicTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    /** 假音频：每个字节都不同，任何错位或截断都能被逐字节比较抓出来。 */
    private byte[] audio() {
        byte[] raw = new byte[4096];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = (byte) ((i * 31) & 0xFF);
        }
        return raw;
    }

    private File mp3(byte[] content) throws IOException {
        File file = folder.newFile("song.mp3");
        write(file, content);
        return file;
    }

    private static void write(File file, byte[] content) throws IOException {
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(content);
            out.flush();
        } finally {
            out.close();
        }
    }

    private static byte[] readAll(File file) throws IOException {
        byte[] raw = new byte[(int) file.length()];
        RandomAccessFile in = new RandomAccessFile(file, "r");
        try {
            in.readFully(raw);
        } finally {
            in.close();
        }
        return raw;
    }

    @Test
    public void writeKeepsAudioBytesAndUpdatesTag() throws IOException {
        File file = mp3(audio());
        Id3Tag tag = new Id3Tag("标题", "艺术家", "专辑", null);
        assertTrue("写盘要成功", Id3Writer.write(file, tag, Id3Frames.V24));
        byte[] after = readAll(file);
        int head = (int) Id3Frames.tagLength(after);
        assertArrayEquals("音频逐字节不变",
                audio(), Arrays.copyOfRange(after, head, after.length));
        assertEquals("读回标题", "标题", Id3Reader.read(file).title());
    }

    @Test
    public void rewriteReplacesPreviousTagWithoutGrowingForever() throws IOException {
        File file = mp3(audio());
        Id3Writer.write(file, new Id3Tag("一", "二", "三", null), Id3Frames.V24);
        long first = file.length();
        Id3Writer.write(file, new Id3Tag("一", "二", "三", null), Id3Frames.V24);
        assertEquals("同样的标签重写，文件长度不该变（旧头被剥掉）", first, file.length());
        Id3Writer.write(file, new Id3Tag("一二三", "二", "三", null), Id3Frames.V23);
        int head = (int) Id3Frames.tagLength(readAll(file));
        assertArrayEquals("换版本重写，音频还是原样",
                audio(), Arrays.copyOfRange(readAll(file), head, (int) file.length()));
    }

    @Test
    public void noTempFileLeftBehindOnSuccess() throws IOException {
        File file = mp3(audio());
        assertTrue(Id3Writer.write(file, new Id3Tag("t", "a", "b", null), Id3Frames.V24));
        File tmp = new File(file.getAbsolutePath() + Id3Writer.TEMP_SUFFIX);
        assertFalse("成功后不留 .id3tmp", tmp.exists());
    }

    @Test
    public void unlockedFailureLeavesOriginalUntouched() throws IOException {
        File file = mp3(audio());
        File tmp = new File(file.getAbsolutePath() + Id3Writer.TEMP_SUFFIX);
        // 让「写临时文件」这一步必定失败：占住这个名字并建成目录
        assertTrue("测试夹具：造一个同名目录占住 .id3tmp", tmp.mkdir());
        try {
            assertFalse("写临时文件失败时整个写盘必须报失败",
                    Id3Writer.write(file, new Id3Tag("x", "y", "z", jpeg()), Id3Frames.V24));
            assertArrayEquals("原文件一个字节都没动", audio(), readAll(file));
        } finally {
            tmp.delete();
        }
    }

    @Test
    public void unwritableDirectoryLeavesOriginalUntouched() throws IOException {
        File dir = folder.newFolder("readonly");
        File file = new File(dir, "song.mp3");
        write(file, audio());
        if (!dir.setWritable(false)) {
            return; // 某些宿主（容器 root）改不动权限，跳过而不是假绿
        }
        try {
            assertFalse("目标目录不可写时整个写盘必须报失败",
                    Id3Writer.write(file, new Id3Tag("x", "y", "z", null), Id3Frames.V24));
            assertArrayEquals("原文件一个字节都没动", audio(), readAll(file));
            assertFalse("失败后不留 .id3tmp",
                    new File(file.getAbsolutePath() + Id3Writer.TEMP_SUFFIX).exists());
        } finally {
            dir.setWritable(true);
        }
    }

    @Test
    public void missingFileIsRejectedWithoutCreatingAnything() {
        File ghost = new File(folder.getRoot(), "not-here.mp3");
        assertFalse("文件不存在就不写", Id3Writer.write(ghost, new Id3Tag("t", "a", "b", null),
                Id3Frames.V24));
        assertFalse("也不许凭空造出文件", ghost.exists());
        assertFalse("也不许留下临时文件",
                new File(ghost.getAbsolutePath() + Id3Writer.TEMP_SUFFIX).exists());
    }

    @Test
    public void nullFileAndBadVersionAreRejected() {
        assertFalse("null 文件", Id3Writer.write(null, Id3Tag.EMPTY, Id3Frames.V24));
        assertFalse("不支持的版本", Id3Writer.write(
                new File(folder.getRoot(), "x.mp3"), Id3Tag.EMPTY, Id3Frames.V22));
    }

    @Test
    public void oversizedCoverDropsOnlyTheCoverNotTheText() throws IOException {
        File file = mp3(audio());
        byte[] tooBig = new byte[Id3Frames.MAX_TAG_BYTES + 1];
        tooBig[0] = (byte) 0xFF;
        tooBig[1] = (byte) 0xD8;
        tooBig[2] = (byte) 0xFF;
        assertTrue("超限封面不该让整次写盘失败（否则用户连标题都存不下）",
                Id3Writer.write(file, new Id3Tag("题目", "艺人", "专辑", tooBig), Id3Frames.V24));
        Id3Tag back = Id3Reader.read(file);
        assertEquals("文字照写", "题目", back.title());
        assertFalse("封面被丢掉", back.hasCover());
        int head = (int) Id3Frames.tagLength(readAll(file));
        assertArrayEquals("音频仍然逐字节不变",
                audio(), Arrays.copyOfRange(readAll(file), head, (int) file.length()));
        assertFalse("不留临时文件",
                new File(file.getAbsolutePath() + Id3Writer.TEMP_SUFFIX).exists());
    }

    @Test
    public void audioOffsetIsZeroForBareFileAndHeadSizeAfterWrite() throws IOException {
        File file = mp3(audio());
        assertEquals("裸文件音频从 0 开始", 0L, Id3Writer.audioOffsetOf(file));
        Id3Writer.write(file, new Id3Tag("t", "a", "b", null), Id3Frames.V24);
        byte[] head = Id3Writer.buildHeader(new Id3Tag("t", "a", "b", null), Id3Frames.V24);
        assertEquals("写完音频从标签末尾开始", (long) head.length, Id3Writer.audioOffsetOf(file));
    }

    @Test
    public void emptyTagWriteStripsTagAndLeavesPureAudio() throws IOException {
        File file = mp3(audio());
        Id3Writer.write(file, new Id3Tag("旧", "旧", "旧", null), Id3Frames.V24);
        assertTrue("写空标签（= 只剥旧标签）也算成功",
                Id3Writer.write(file, Id3Tag.EMPTY, Id3Frames.V24));
        assertArrayEquals("剥掉标签就只剩音频，不留 10 字节空头", audio(), readAll(file));
        assertTrue("读回还是空标签", Id3Reader.read(file).isEmpty());
    }

    @Test
    public void writeThenReadThroughRealFileRoundTrips() throws IOException {
        File file = mp3(audio());
        Id3Tag tag = new Id3Tag("夜曲 🎶", "周杰伦", "十一月的萧邦", png());
        assertTrue(Id3Writer.write(file, tag, Id3Frames.V23));
        Id3Tag back = Id3Reader.read(file);
        assertEquals("文件级往返：标题", "夜曲 🎶", back.title());
        assertEquals("文件级往返：艺术家", "周杰伦", back.artist());
        assertEquals("文件级往返：专辑", "十一月的萧邦", back.album());
        assertArrayEquals("文件级往返：封面", png(), back.cover());
    }

    private static byte[] png() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 9, 9, 9};
    }

    private static byte[] jpeg() {
        return new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 1, 2};
    }
}
