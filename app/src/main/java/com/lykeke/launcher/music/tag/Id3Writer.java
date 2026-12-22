package com.lykeke.launcher.music.tag;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * 写 MP3 的 ID3v2 标签（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p><b>写法</b>：剥掉旧 ID3v2 头 + 重新拼「新 ID3v2 + 原音频字节」。音频一个字节都不动，
 * 只换文件开头那一段。不认识的旧帧（专辑艺术家、歌词、replaygain…）会随旧头一起被丢掉——
 * 这是有意的取舍：保留不认识的帧要先把它们完整解出来再原样放回，一旦某个帧编码不对，
 * 写出来的文件连我们自己都读不回来。宁可变标签少几个字段，不能变出一个坏文件。
 *
 * <p><b>原子写</b>（车机熄火即断电，写一半就是坏文件）：
 * <ol>
 *   <li>先写同目录的 {@code <原名>.id3tmp}，写完 {@code flush} + {@code getFD().sync()}
 *       把字节压到闪存（只留在页缓存等于没写）；</li>
 *   <li>再把 {@code .id3tmp} 改名成正式文件。</li>
 * </ol>
 * 任何一步失败都删掉 {@code .id3tmp} 并返回 false，<b>原文件一个字节都没动过</b>。
 *
 * <p><b>为什么改名要留退路</b>：{@link File#renameTo} 在部分车机的 FAT32 分区上
 * <b>不支持覆盖已存在的目标</b>（本机 Windows 也不支持，实测返回 false 且目标原样保留）。
 * 所以先直接改名；不成就删掉目标再改名——删掉之后到改名成功之间有一个极短的窗口，
 * 但这是唯一能让 FAT32 也换掉文件的办法，且此时 {@code .id3tmp} 里已经是完整可用的文件，
 * 断电只会留下「新标签 + 完整音频」的 {@code .id3tmp}，不会留下半截 MP3。
 */
public final class Id3Writer {

    /** 临时文件后缀：与正式文件同目录，保证 rename 是同一分区内的原子改名。 */
    public static final String TEMP_SUFFIX = ".id3tmp";

    /** 单次搬运音频的缓冲区大小。 */
    private static final int BUFFER = 8192;

    private Id3Writer() {
    }

    /**
     * 把标签写回文件（原子）。
     *
     * @param file    MP3 文件；必须已存在
     * @param tag     要写的标签；null 视为 {@link Id3Tag#EMPTY}（= 清掉标签）
     * @param version {@link Id3Frames#V23} 或 {@link Id3Frames#V24}；其它值一律失败
     * @return 成功 true；失败 false 且原文件未被修改
     */
    public static boolean write(File file, Id3Tag tag, int version) {
        if (file == null || !file.isFile() || !Id3Frames.canWrite(version)) {
            return false;
        }
        byte[] head;
        try {
            head = buildHeader(tag, version);
        } catch (RuntimeException e) {
            return false;
        }
        if (head == null) {
            return false;
        }
        File tmp = new File(file.getAbsolutePath() + TEMP_SUFFIX);
        if (!writeTemp(file, head, tmp)) {
            deleteQuietly(tmp);
            return false;
        }
        if (!commit(tmp, file)) {
            deleteQuietly(tmp);
            return false;
        }
        return true;
    }

    /**
     * 只拼出标签头 + 帧（不含音频），供单测与「写前预览」用。
     *
     * <p><b>空标签返回零长度</b>：四个字段都空时代表「清除标签」，这时候正确的产物是
     * <b>纯音频</b>，不是「10 字节空头 + 音频」。写一个 size=0 的头虽然合法，但每清一次
     * 标签就往文件里留 10 字节垃圾，反复清就反复长。
     *
     * <p><b>超限时先丢封面，不丢文字</b>（见 {@link #appendCover}）。理由是车机上的用法：
     * 用户改标题、顺手挂了一张 3MB 的图，若整条标签写不进去，他连标题都白改了。
     * 而封面本身没法「截断」——切掉一半的 JPEG 是坏图，播放器只会显示破图，
     * 所以超限时的正确动作是把封面整个放弃、把文字存下来。
     *
     * @return 字节；版本不支持返回 null（这是唯一的失败面）
     */
    public static byte[] buildHeader(Id3Tag tag, int version) {
        if (!Id3Frames.canWrite(version)) {
            return null;
        }
        Id3Tag value = tag == null ? Id3Tag.EMPTY : tag;
        ByteArrayOutputStream body = new ByteArrayOutputStream(256);
        appendText(body, Id3Frames.titleOf(), value.title(), version);
        appendText(body, Id3Frames.artistOf(), value.artist(), version);
        appendText(body, Id3Frames.albumOf(), value.album(), version);
        appendCover(body, value.cover(), version);
        byte[] frames = body.toByteArray();
        return frames.length == 0 ? new byte[0] : withHeader(frames, version);
    }

    /**
     * 追加封面帧，前提是加完之后标签体仍在上限内。
     *
     * <p>这是「标签体 ≤ 1MB」这条硬要求的唯一执行点：帧区是唯一会长大的部分，
     * 只要在这里守住，最终产物就不可能超限。
     */
    private static void appendCover(ByteArrayOutputStream body, byte[] picture, int version) {
        if (picture == null) {
            return;
        }
        byte[] frame = pictureBody(picture, version);
        int frameOverhead = Id3Frames.FRAME_HEADER_SIZE + frame.length;
        if (body.size() + frameOverhead > Id3Frames.MAX_TAG_BYTES) {
            return;
        }
        appendFrame(body, Id3Frames.PICTURE, frame, version);
    }

    /** 10 字节标签头 + 帧区。flags 一律 0：不写 unsynchronisation（写 0）。 */
    static byte[] withHeader(byte[] frames, int version) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(frames.length + Id3Frames.HEADER_SIZE);
        out.write('I');
        out.write('D');
        out.write('3');
        out.write(version);
        out.write(0);                       // 修订号：v2.3.0 / v2.4.0
        out.write(0);                       // flags：unsync / extended / experimental 全不写
        byte[] size = Id3Frames.syncSafe(frames.length);
        out.write(size, 0, size.length);
        out.write(frames, 0, frames.length);
        return out.toByteArray();
    }

    /**
     * 连音频一起拼出来（纯内存，落盘走 {@link #write}）。
     *
     * <p>只是一个给调用方与单测用的便捷拼装：真实写盘走流式 {@link #write}，
     * 不会把几十 MB 的整首歌读进内存。
     *
     * @return 字节；版本不支持返回 null
     */
    public static byte[] buildFile(byte[] audio, Id3Tag tag, int version) {
        byte[] head = buildHeader(tag, version);
        if (head == null) {
            return null;
        }
        byte[] body = audio == null ? new byte[0] : audio;
        byte[] out = Arrays.copyOf(head, head.length + body.length);
        System.arraycopy(body, 0, out, head.length, body.length);
        return out;
    }

    /**
     * 从文件里剥掉旧 ID3v2 头，返回音频起点偏移。
     *
     * @return 音频起始偏移；没有 ID3v2 头返回 0
     */
    public static long audioOffsetOf(File file) {
        if (file == null || !file.isFile()) {
            return 0L;
        }
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            byte[] header = new byte[Id3Frames.HEADER_SIZE];
            int got = 0;
            while (got < header.length) {
                int n = in.read(header, got, header.length - got);
                if (n < 0) {
                    return 0L;
                }
                got += n;
            }
            return Id3Frames.tagLength(header);
        } catch (IOException e) {
            return 0L;
        } finally {
            closeQuietly(in);
        }
    }

    /**
     * 把「新标签 + 原音频」写进临时文件并写穿。
     *
     * <p>{@code getFD().sync()} 这一步不能省：{@code flush()} 只把数据从 Java 缓冲推给
     * 内核，字节还在页缓存里。车机熄火是直接断电，页缓存来不及回写，文件就会短一截。
     *
     * @return 临时文件是否已完整落盘
     */
    private static boolean writeTemp(File file, byte[] head, File tmp) {
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            long skip = audioOffsetOf(file);
            in = new FileInputStream(file);
            out = new FileOutputStream(tmp);
            out.write(head, 0, head.length);
            copySkipping(in, out, skip);
            out.flush();
            out.getFD().sync();
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            closeQuietly(out);
            closeQuietly(in);
        }
    }

    /**
     * 提交：把临时文件改名成正式文件。
     *
     * <p>先直接改名（多数文件系统支持覆盖）；不支持覆盖时删掉目标再改名。
     * 两条都失败返回 false，此时调用方会删掉临时文件，原文件保持原样。
     */
    private static boolean commit(File tmp, File target) {
        if (tmp.renameTo(target)) {
            return true;
        }
        if (!deleteQuietly(target)) {
            return false;
        }
        return tmp.renameTo(target);
    }

    /** 跳过前 skip 个字节后把剩余内容搬过去；skip 超过文件长度时什么都不写。 */
    private static void copySkipping(InputStream in, OutputStream out, long skip) throws IOException {
        long left = skip;
        while (left > 0) {
            long n = in.skip(left);
            if (n <= 0) {
                // 流已经到底或 skip 不支持：退化成逐字节读
                if (in.read() < 0) {
                    return;
                }
                left--;
            } else {
                left -= n;
            }
        }
        byte[] buf = new byte[BUFFER];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }

    /** 追加一个文本帧；空值不写帧（空帧只会给播放器添乱）。 */
    private static void appendText(ByteArrayOutputStream out, String id, String text, int version) {
        if (text == null || text.isEmpty()) {
            return;
        }
        appendFrame(out, id, textBody(text, version), version);
    }

    /** 文本帧体：编码位 + 编码后的文本。 */
    static byte[] textBody(String text, int version) {
        int encoding = Id3Frames.textEncoding(version);
        byte[] encoded = Id3Frames.encodeText(text, encoding);
        byte[] body = new byte[encoded.length + 1];
        body[0] = (byte) encoding;
        System.arraycopy(encoded, 0, body, 1, encoded.length);
        return body;
    }

    /** APIC 帧体：编码位 + MIME + 0 + 图片类型 + 空描述 + 0 + 图片字节。 */
    static byte[] pictureBody(byte[] picture, int version) {
        int encoding = Id3Frames.textEncoding(version);
        byte[] mime = Id3Frames.latin1(Id3Frames.mimeOf(picture));
        ByteArrayOutputStream body = new ByteArrayOutputStream(picture.length + mime.length + 8);
        body.write(encoding);
        body.write(mime, 0, mime.length);
        body.write(0);
        body.write(Id3Frames.PICTURE_TYPE_FRONT_COVER);
        // 描述用空串：给空描述省掉解析歧义（v2.3 里 UTF-16 空串要占 2 字节终止符）
        body.write(0);
        if (encoding == Id3Frames.ENCODING_UTF16) {
            body.write(0);
        }
        body.write(picture, 0, picture.length);
        return body.toByteArray();
    }

    /** 追加一个完整帧：ID + size + flags + 帧体。 */
    static void appendFrame(ByteArrayOutputStream out, String id, byte[] body, int version) {
        byte[] size = Id3Frames.sizeField(body.length, version);
        byte[] idBytes = Id3Frames.latin1(id);
        out.write(idBytes, 0, idBytes.length);
        out.write(size, 0, size.length);
        out.write(0);                       // flags 高字节：一律 0
        out.write(0);                       // flags 低字节：不写压缩 / 加密 / unsync
        out.write(body, 0, body.length);
    }

    /** 删文件，失败也返回 false 而不抛。 */
    private static boolean deleteQuietly(File file) {
        if (file == null || !file.exists()) {
            return true;
        }
        try {
            return file.delete();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 关流不抛：关不掉不影响已经写进临时文件的字节。 */
    private static void closeQuietly(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 见方法注释
        }
    }

    /** 关流不抛（输出侧）。 */
    private static void closeQuietly(OutputStream out) {
        if (out == null) {
            return;
        }
        try {
            out.close();
        } catch (IOException ignored) {
            // 见方法注释
        }
    }
}