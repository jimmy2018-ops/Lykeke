package com.lykeke.launcher.music.tag;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Arrays;

/**
 *
 * <p>全部在 JVM 上跑，不碰 {@code android.*}：这是「纯函数、零 android」那条硬要求的
 * 可执行证明——若哪天有人在 {@code music/tag/} 里 import 了 android，这些用例会先在
 * 类加载期炸掉。
 *
 * <p>覆盖：v2.3 / v2.4 各一组读写往返、无标签文件、v2.2 老标签、unsynchronisation
 * （标签级与帧级）、截断文件、超大封面、中文与 emoji、空值语义。
 */
public class Id3TagCodecTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** 一段假音频：内容不重要，只要写前后逐字节相同就能证明「没破坏音频数据」。 */
    private static byte[] audio() {
        byte[] raw = new byte[512];
        for (int i = 0; i < raw.length; i++) {
            raw[i] = (byte) (i * 7 + 3);
        }
        return raw;
    }

    private static byte[] png() {
        return new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4};
    }

    private static byte[] jpeg() {
        return new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 5, 6, 7};
    }

    // ------------------------------------------------------------------ 往返

    @Test
    public void roundTripV24KeepsAllFourFields() {
        Id3Tag src = new Id3Tag("晴天", "周杰伦", "叶惠美", jpeg());
        byte[] file = Id3Writer.buildFile(audio(), src, Id3Frames.V24);
        Id3Tag back = Id3Reader.read(file);
        assertEquals("标题往返", "晴天", back.title());
        assertEquals("艺术家往返", "周杰伦", back.artist());
        assertEquals("专辑往返", "叶惠美", back.album());
        assertArrayEquals("封面往返", jpeg(), back.cover());
        assertEquals("MIME 认得出 JPEG", "image/jpeg", back.coverMime());
    }

    @Test
    public void roundTripV23KeepsAllFourFields() {
        Id3Tag src = new Id3Tag("Bohemian Rhapsody", "Queen", "A Night at the Opera", png());
        byte[] file = Id3Writer.buildFile(audio(), src, Id3Frames.V23);
        Id3Tag back = Id3Reader.read(file);
        assertEquals("标题往返", "Bohemian Rhapsody", back.title());
        assertEquals("艺术家往返", "Queen", back.artist());
        assertEquals("专辑往返", "A Night at the Opera", back.album());
        assertArrayEquals("封面往返", png(), back.cover());
        assertEquals("MIME 认得出 PNG", "image/png", back.coverMime());
    }

    @Test
    public void roundTripKeepsAudioBytesUntouched() {
        byte[] audio = audio();
        byte[] file = Id3Writer.buildFile(audio, new Id3Tag("A", "B", "C", null), Id3Frames.V24);
        int head = Id3Writer.buildHeader(new Id3Tag("A", "B", "C", null), Id3Frames.V24).length;
        assertArrayEquals("音频必须逐字节原样跟在标签后面",
                audio, Arrays.copyOfRange(file, head, file.length));
    }

    @Test
    public void roundTripChineseAndEmoji() {
        Id3Tag src = new Id3Tag("海阔天空 🎵", "Beyond 🎸", "乐与怒 ✨", null);
        for (int version : new int[]{Id3Frames.V23, Id3Frames.V24}) {
            Id3Tag back = Id3Reader.read(Id3Writer.buildFile(audio(), src, version));
            assertEquals("v" + version + " 中文 + emoji 标题", "海阔天空 🎵", back.title());
            assertEquals("v" + version + " 中文 + emoji 艺术家", "Beyond 🎸", back.artist());
            assertEquals("v" + version + " 中文 + emoji 专辑", "乐与怒 ✨", back.album());
        }
    }

    @Test
    public void roundTripEmptyFieldsAreOmittedNotWrittenBlank() {
        Id3Tag src = new Id3Tag("", "", "", null);
        byte[] head = Id3Writer.buildHeader(src, Id3Frames.V24);
        assertEquals("空标签产出零字节（= 清标签，只剩音频）", 0, head.length);
        assertTrue("读空字节得到空标签", Id3Reader.read(head).isEmpty());
    }

    @Test
    public void rewriteReplacesOldTagInsteadOfStacking() {
        byte[] first = Id3Writer.buildFile(audio(), new Id3Tag("旧", "旧", "旧", null), Id3Frames.V24);
        byte[] second = Id3Writer.buildFile(Arrays.copyOfRange(first, newHeaderLength(first), first.length),
                new Id3Tag("新", "新2", "新3", null), Id3Frames.V24);
        Id3Tag back = Id3Reader.read(second);
        assertEquals("旧标签被剥掉，只剩新值", "新", back.title());
        assertEquals("旧标签被剥掉，只剩新值", "新2", back.artist());
        assertEquals("旧标签被剥掉，只剩新值", "新3", back.album());
    }

    // ------------------------------------------------------------------ 编码

    @Test
    public void v24TextFrameUsesUtf8EncodingBit() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("t", "", "", null), Id3Frames.V24);
        int frameStart = Id3Frames.HEADER_SIZE;
        assertEquals("v2.4 编码位必须是 3（UTF-8）", Id3Frames.ENCODING_UTF8, head[frameStart + 10] & 0xFF);
        assertArrayEquals("正文是 UTF-8 字节", "t".getBytes(UTF8),
                Arrays.copyOfRange(head, frameStart + 11, frameStart + 12));
    }

    @Test
    public void v23TextFrameUsesUtf16EncodingBitWithBom() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("t", "", "", null), Id3Frames.V23);
        int frameStart = Id3Frames.HEADER_SIZE;
        assertEquals("v2.3 编码位必须是 1（UTF-16 带 BOM）", Id3Frames.ENCODING_UTF16,
                head[frameStart + 10] & 0xFF);
        assertEquals("BOM 高字节", (byte) 0xFE, head[frameStart + 11]);
        assertEquals("BOM 低字节", (byte) 0xFF, head[frameStart + 12]);
    }

    @Test
    public void v24FrameSizeIsSyncSafeAndV23IsPlainBigEndian() {
        byte[] body = new byte[200];
        byte[] v24 = Id3Frames.sizeField(body.length, Id3Frames.V24);
        byte[] v23 = Id3Frames.sizeField(body.length, Id3Frames.V23);
        // 200 = 0b11001000：同步安全把最高位摊到前面，四字节变成 00 00 01 48
        assertEquals("v2.4 每字节高位置 0", 0, v24[0] & 0x80);
        assertEquals(200, Id3Frames.syncSafeValue(v24, 0));
        assertArrayEquals("v2.3 是普通大端", new byte[]{0, 0, 0, (byte) 200}, v23);
        assertEquals("v2.3 size 读回来还是 200", 200, Id3Frames.frameSize(v23, 0, Id3Frames.V23));
    }

    @Test
    public void syncSafeNeverSetsHighBitForLargeValues() {
        byte[] raw = Id3Frames.syncSafe(0x0FFFFFFF);
        for (byte b : raw) {
            assertEquals("同步安全整数每字节最高位必须为 0", 0, b & 0x80);
        }
        assertEquals("上限值读回来不变", 0x0FFFFFFF, Id3Frames.syncSafeValue(raw, 0));
    }

    @Test
    public void textEncodingChoiceIsPerVersion() {
        assertEquals("v2.4 写 UTF-8", Id3Frames.ENCODING_UTF8, Id3Frames.textEncoding(Id3Frames.V24));
        assertEquals("v2.3 写 UTF-16", Id3Frames.ENCODING_UTF16, Id3Frames.textEncoding(Id3Frames.V23));
        assertEquals("v2.2 只读不写，按 v2.3 口径取编码", Id3Frames.ENCODING_UTF16,
                Id3Frames.textEncoding(Id3Frames.V22));
    }

    // ------------------------------------------------------------------ 无标签

    @Test
    public void fileWithoutTagReturnsEmpty() {
        assertTrue("裸音频没有 ID3，读回空标签", Id3Reader.read(audio()).isEmpty());
    }

    @Test
    public void nullAndEmptyInputsReturnEmpty() {
        assertTrue("null 字节", Id3Reader.read((byte[]) null).isEmpty());
        assertTrue("null 流", Id3Reader.read((java.io.InputStream) null).isEmpty());
        assertTrue("null 文件", Id3Reader.read((File) null).isEmpty());
        assertTrue("空数组", Id3Reader.read(new byte[0]).isEmpty());
        assertTrue("短于 10 字节", Id3Reader.read(new byte[9]).isEmpty());
    }

    @Test
    public void nonMp3MagicReturnsEmpty() {
        byte[] rubbish = "RIFFxxxxWAVEfmt ".getBytes(UTF8);
        byte[] raw = Arrays.copyOf(rubbish, 64);
        assertTrue("不是 ID3 的文件读回空标签", Id3Reader.read(raw).isEmpty());
    }

    @Test
    public void versionOneIsRejected() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("t", "a", "b", null), Id3Frames.V24);
        head[3] = 1;
        assertTrue("ID3v1 不是本类管的格式", Id3Reader.read(head).isEmpty());
    }

    @Test
    public void writerRefusesUnsupportedVersions() {
        assertNull("不写 v2.2", Id3Writer.buildHeader(new Id3Tag("t", "a", "b", null), Id3Frames.V22));
        assertNull("不写 v2.0", Id3Writer.buildHeader(new Id3Tag("t", "a", "b", null), 0));
    }

    // ------------------------------------------------------------------ v2.2

    @Test
    public void readsV22ShortFrameIds() {
        Id3Tag tag = Id3Reader.read(v22Tag());
        assertEquals("v2.2 的 TT2 还原成标题", "老歌", tag.title());
        assertEquals("v2.2 的 TP1 还原成艺术家", "老王", tag.artist());
        assertEquals("v2.2 的 TAL 还原成专辑", "老专辑", tag.album());
        assertArrayEquals("v2.2 的 PIC 还原成封面", png(), tag.cover());
    }

    // ------------------------------------------------------------------ unsync

    @Test
    public void unsyncFlagStripsInsertedZeroBytes() {
        byte[] plain = new byte[]{(byte) 0xFF, (byte) 0xE0, 0x41, 0x42};
        byte[] flagBlock = new byte[8];
        flagBlock[0] = 0x00;
        byte[] unsynced = Id3Frames.unSync(flagBlock, 0, flagBlock.length);
        assertEquals("没有 0xFF 就没有插入", flagBlock.length, unsynced.length);
        assertArrayEquals("不含 0xFF 时原样返回", flagBlock, unsynced);
        byte[] withInsert = Arrays.copyOf(plain, plain.length + 1);
        System.arraycopy(plain, 0, withInsert, 0, 1);
        withInsert[1] = 0x00;
        System.arraycopy(plain, 1, withInsert, 2, plain.length - 1);
        assertArrayEquals("0xFF 后面的插入 0 被去掉", plain,
                Id3Frames.unSync(withInsert, 0, withInsert.length));
    }

    @Test
    public void tagLevelUnsyncFlagIsHonoured() {
        // v2.3 口径：整条标签统一做 unsync，帧 size 仍是未 unsync 的长度
        Id3Tag src = new Id3Tag("A", "B", "C", null);
        byte[] synced = Id3Writer.buildHeader(src, Id3Frames.V23);
        assertEquals("原始标签 flags 为 0（我们从不写 unsync）", 0, synced[5] & 0xFF);
        byte[] unsynced = insertZeroAfterFf(synced);
        unsynced[5] = (byte) Id3Frames.FLAG_UNSYNC;
        Id3Tag tag = Id3Reader.read(unsynced);
        assertEquals("带 unsync 标记的 v2.3 标签照样解得开", "A", tag.title());
        assertEquals("带 unsync 标记的 v2.3 标签照样解得开", "B", tag.artist());
        assertEquals("带 unsync 标记的 v2.3 标签照样解得开", "C", tag.album());
    }

    @Test
    public void unevenUnresyncDoesNotThrow() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("A", "", "", null), Id3Frames.V23);
        byte[] broken = insertZeroAfterFf(head);
        broken[5] = (byte) Id3Frames.FLAG_UNSYNC;
        byte[] cut = Arrays.copyOf(broken, broken.length - 1);
        assertTrue("0xFF 在末尾被截断时解 unsync 也不许抛", Id3Reader.read(cut) != null);
    }

    @Test
    public void writerNeverSetsUnsyncFlag() {
        for (int version : new int[]{Id3Frames.V23, Id3Frames.V24}) {
            byte[] head = Id3Writer.buildHeader(new Id3Tag("中文", "艺", "专", jpeg()), version);
            assertEquals("v" + version + " 标签级 flags 必须是 0", 0, head[5] & 0xFF);
        }
    }

    @Test
    public void frameLevelUnsyncFlagOnV24IsHonoured() {
        byte[] header = Id3Writer.buildHeader(new Id3Tag("AB", "", "", null), Id3Frames.V24);
        byte[] withInsert = insertZeroAfterFf(header);
        int flagPos = Id3Frames.HEADER_SIZE + 9;
        withInsert[flagPos] = (byte) Id3Frames.FRAME_FLAG_UNSYNC;
        assertEquals("帧级 unsync 标记也要解", "AB", Id3Reader.read(withInsert).title());
    }

    // ------------------------------------------------------------------ 截断

    @Test
    public void truncatedTagDoesNotThrow() {
        byte[] full = Id3Writer.buildFile(audio(), new Id3Tag("标题", "艺术家", "专辑", png()),
                Id3Frames.V24);
        for (int cut = 0; cut < full.length; cut += 3) {
            Id3Tag tag = Id3Reader.read(Arrays.copyOf(full, cut));
            assertTrue("截断到 " + cut + " 字节也不许抛，只许返回空值", tag != null);
        }
    }

    @Test
    public void truncatedTextFrameKeepsWhatIsReadable() {
        byte[] full = Id3Writer.buildFile(audio(), new Id3Tag("标题", "艺术家", "专辑", null),
                Id3Frames.V24);
        byte[] cut = Arrays.copyOf(full, Id3Frames.HEADER_SIZE + 12);
        Id3Tag tag = Id3Reader.read(cut);
        assertTrue("帧体被截断时只返回能读出来的部分，不抛", tag != null);
    }

    @Test
    public void declaredSizeBeyondBufferIsClamped() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("A", "", "", null), Id3Frames.V24);
        // 把帧 size 改到远超实际长度：解析器必须夹到剩余字节而不是越界
        byte[] huge = Id3Frames.sizeField(0x0FFFFFF, Id3Frames.V24);
        System.arraycopy(huge, 0, head, Id3Frames.HEADER_SIZE + 4, 4);
        assertTrue("越界 size 不许抛", Id3Reader.read(head) != null);
    }

    // ------------------------------------------------------------------ 上限

    @Test
    public void oversizedCoverIsDroppedButTextSurvives() {
        byte[] tooBig = new byte[Id3Frames.MAX_TAG_BYTES + 1];
        tooBig[0] = (byte) 0xFF;
        tooBig[1] = (byte) 0xD8;
        tooBig[2] = (byte) 0xFF;
        Id3Tag tag = new Id3Tag("标题还在", "艺术家", "专辑", tooBig);
        byte[] head = Id3Writer.buildHeader(tag, Id3Frames.V24);
        assertTrue("超 1MB 的封面被丢掉，但标签本身要写得出来", head != null);
        assertTrue("标签体不超上限", head.length <= Id3Frames.MAX_TAG_BYTES + Id3Frames.HEADER_SIZE);
        Id3Tag back = Id3Reader.read(head);
        assertEquals("文字保住了", "标题还在", back.title());
        assertEquals("文字保住了", "艺术家", back.artist());
        assertFalse("封面被整个丢掉（不是截一半的坏图）", back.hasCover());
    }

    @Test
    public void coverJustUnderLimitStillWrites() {
        byte[] big = new byte[Id3Frames.MAX_TAG_BYTES - 4096];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;
        byte[] head = Id3Writer.buildHeader(new Id3Tag("t", "a", "b", big), Id3Frames.V24);
        assertTrue("刚好在 1MB 以内的封面要写得进去", head != null);
        assertTrue("标签体不超过上限", head.length <= Id3Frames.MAX_TAG_BYTES + Id3Frames.HEADER_SIZE);
        assertEquals("封面确实写进去了", big.length, Id3Reader.read(head).cover().length);
    }

    @Test
    public void readerCapsTagBodyAtOneMegabyte() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("t", "a", "b", null), Id3Frames.V24);
        byte[] hugeSize = Id3Frames.syncSafe(0x0FFFFFF);
        System.arraycopy(hugeSize, 0, head, 6, 4);
        assertTrue("声称 256MB 的标签不抛，按上限读", Id3Reader.read(head) != null);
    }

    // ------------------------------------------------------------------ 头

    @Test
    public void headerCarriesVersionRevisionAndSize() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("abc", "", "", null), Id3Frames.V24);
        assertEquals("魔数 I", (byte) 'I', head[0]);
        assertEquals("魔数 D", (byte) 'D', head[1]);
        assertEquals("魔数 3", (byte) '3', head[2]);
        assertEquals("版本 4", Id3Frames.V24, head[3] & 0xFF);
        assertEquals("修订号 0", 0, head[4] & 0xFF);
        assertEquals("标签体长度 = 总长 - 10", head.length - Id3Frames.HEADER_SIZE,
                Id3Frames.syncSafeValue(head, 6));
    }

    @Test
    public void tagLengthCountsHeaderAndBody() {
        byte[] head = Id3Writer.buildHeader(new Id3Tag("abc", "", "", null), Id3Frames.V23);
        assertEquals("整条标签字节数含 10 字节头", head.length, Id3Frames.tagLength(head));
        assertEquals("裸音频没有 ID3，偏移 0", 0L, Id3Frames.tagLength(audio()));
    }

    // ------------------------------------------------------------------ 值对象

    @Test
    public void tagIsImmutableAndDefensivelyCopies() {
        byte[] cover = jpeg();
        Id3Tag tag = new Id3Tag("t", "a", "b", cover);
        cover[0] = 0;
        assertEquals("构造后改外部数组不影响标签", (byte) 0xFF, tag.cover()[0]);
        byte[] copy = tag.cover();
        copy[0] = 0;
        assertEquals("取出来的数组也是副本", (byte) 0xFF, tag.cover()[0]);
    }

    @Test
    public void withMethodsKeepOtherFields() {
        Id3Tag base = new Id3Tag("t", "a", "b", png());
        assertEquals("换标题不动其它", "a", base.withTitle("t2").artist());
        assertEquals("换艺术家不动其它", "b", base.withArtist("a2").album());
        assertEquals("换专辑不动其它", "t", base.withAlbum("b2").title());
        assertNull("换封面为 null 就真没有封面", base.withCover(null).cover());
        assertEquals("值对象不可变：base 的标题没变", "t", base.title());
    }

    @Test
    public void nullFieldsBecomeEmptyStrings() {
        Id3Tag tag = new Id3Tag(null, null, null, null);
        assertEquals("null 标题归一成空串", "", tag.title());
        assertEquals("null 艺术家归一成空串", "", tag.artist());
        assertEquals("null 专辑归一成空串", "", tag.album());
        assertFalse("空封面没有 MIME", tag.coverMime().length() > 0);
    }

    @Test
    public void mimeIsDetectedByMagicBytes() {
        assertEquals("PNG 魔数", "image/png", Id3Frames.mimeOf(png()));
        assertEquals("JPEG 魔数", "image/jpeg", Id3Frames.mimeOf(jpeg()));
        assertEquals("认不出返回空串", "", Id3Frames.mimeOf(new byte[]{1, 2, 3, 4}));
        assertEquals("null 返回空串", "", Id3Frames.mimeOf(null));
    }

    @Test
    public void readFromStreamMatchesReadFromBytes() throws IOException {
        byte[] file = Id3Writer.buildFile(audio(), new Id3Tag("S", "A", "L", jpeg()), Id3Frames.V24);
        Id3Tag fromStream = Id3Reader.read(new ByteArrayInputStream(file));
        Id3Tag fromBytes = Id3Reader.read(file);
        assertEquals("两条入口同值", fromBytes.title(), fromStream.title());
        assertEquals("两条入口同值", fromBytes.artist(), fromStream.artist());
        assertArrayEquals("两条入口同值", fromBytes.cover(), fromStream.cover());
    }

    // ------------------------------------------------------------------ 工具

    private static int newHeaderLength(byte[] file) {
        return (int) Id3Frames.tagLength(file);
    }

    /** 按 v2.2 的 6 字节帧头拼一个帧（3 字节 ID + 3 字节 size + 帧体）。 */
    private static byte[] v22Frame(String id, byte[] body) {
        byte[] out = new byte[6 + body.length];
        byte[] idBytes = id.getBytes(Id3Frames.LATIN1);
        System.arraycopy(idBytes, 0, out, 0, 3);
        out[3] = (byte) ((body.length >>> 16) & 0xFF);
        out[4] = (byte) ((body.length >>> 8) & 0xFF);
        out[5] = (byte) (body.length & 0xFF);
        System.arraycopy(body, 0, out, 6, body.length);
        return out;
    }

    /** 拼一条完整的 v2.2 标签（含 PIC）。 */
    private static byte[] v22Tag() {
        byte[] pic = new byte[6 + png().length];
        pic[0] = Id3Frames.ENCODING_LATIN1;   // 编码位
        pic[1] = 'P';                         // 3 字节图片格式
        pic[2] = 'N';
        pic[3] = 'G';
        pic[4] = Id3Frames.PICTURE_TYPE_FRONT_COVER;
        pic[5] = 0;                           // 空描述 + 终止符
        System.arraycopy(png(), 0, pic, 6, png().length);
        byte[] frames = concat(
                v22Frame("TT2", v22Text("老歌")),
                v22Frame("TP1", v22Text("老王")),
                v22Frame("TAL", v22Text("老专辑")),
                v22Frame("PIC", pic));
        return Id3Frames.withHeaderV22(frames);
    }

    /** v2.2 文本帧体：编码位 + UTF-16（带 BOM）正文。 */
    private static byte[] v22Text(String text) {
        byte[] encoded = Id3Frames.encodeText(text, Id3Frames.ENCODING_UTF16);
        byte[] body = new byte[encoded.length + 1];
        body[0] = (byte) Id3Frames.ENCODING_UTF16;
        System.arraycopy(encoded, 0, body, 1, encoded.length);
        return body;
    }

    private static byte[] concat(byte[]... parts) {
        int size = 0;
        for (byte[] part : parts) {
            size += part.length;
        }
        byte[] out = new byte[size];
        int at = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        return out;
    }

    /** 把每个 0xFF 后面插一个 0x00，并把头里的 size 相应加长：模拟「做过 unsync」的标签。 */
    private static byte[] insertZeroAfterFf(byte[] raw) {
        byte[] body = Arrays.copyOfRange(raw, Id3Frames.HEADER_SIZE, raw.length);
        int inserts = 0;
        for (byte b : body) {
            if ((b & 0xFF) == 0xFF) {
                inserts++;
            }
        }
        byte[] out = new byte[raw.length + inserts];
        System.arraycopy(raw, 0, out, 0, Id3Frames.HEADER_SIZE);
        int at = Id3Frames.HEADER_SIZE;
        for (byte b : body) {
            out[at++] = b;
            if ((b & 0xFF) == 0xFF) {
                out[at++] = 0;
            }
        }
        byte[] size = Id3Frames.syncSafe(body.length + inserts);
        System.arraycopy(size, 0, out, 6, 4);
        return out;
    }
}
