package com.lykeke.launcher.music.tag;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/**
 * 读 MP3 的 ID3v2 标签（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p>只认 4 个帧：{@code TIT2} / {@code TPE1} / {@code TALB} / {@code APIC}，以及它们的
 * v2.2 短名（{@code TT2} / {@code TP1} / {@code TAL} / {@code PIC}）。其余帧一律跳过，
 * 不解、不存——本类不是 ID3 全解器，功能就是这四项。
 *
 * <p><b>读不到不是错误</b>：文件不存在、不是 MP3、没有 ID3、标签被写坏、帧被截断，
 * 全部返回 {@link Id3Tag#EMPTY}，<b>一个异常都不抛给调用方</b>。理由是这行代码在扫盘路径上，
 * 一个坏文件不该让整张 U 盘的歌都读不出来。
 *
 * <p><b>unsynchronisation</b>：标签级（头 flags 的 {@code 0x80}）与帧级（v2.4 帧 flags）
 * 两种都得解——我们自己的 {@link Id3Writer} 从不写这个标记，但别人产的老文件里很多。
 * 直接按原始字节解码会把 {@code 0xFF 0x00} 里的填充字节当成正文，中文全乱。
 */
public final class Id3Reader {

    private Id3Reader() {
    }

    /**
     * 读一个文件。
     *
     * @param file MP3 文件；null 或缺文件返回 {@link Id3Tag#EMPTY}
     */
    public static Id3Tag read(File file) {
        if (file == null || !file.isFile()) {
            return Id3Tag.EMPTY;
        }
        InputStream in = null;
        try {
            in = new FileInputStream(file);
            return read(in);
        } catch (IOException e) {
            return Id3Tag.EMPTY;
        } catch (RuntimeException e) {
            return Id3Tag.EMPTY;
        } finally {
            closeQuietly(in);
        }
    }

    /**
     * 从流里读标签。
     *
     * <p>只消费标签那一段字节（文件的前 10 + size 字节），读完就停，不碰音频。
     *
     * @param in 文件流；null 或没有 ID3v2 头返回 {@link Id3Tag#EMPTY}
     */
    public static Id3Tag read(InputStream in) {
        if (in == null) {
            return Id3Tag.EMPTY;
        }
        try {
            byte[] header = new byte[Id3Frames.HEADER_SIZE];
            if (readPartially(in, header) < header.length || !isTagHeader(header)) {
                return Id3Tag.EMPTY;
            }
            int limit = Math.min(Id3Frames.syncSafeValue(header, 6), Id3Frames.MAX_TAG_BYTES);
            if (limit <= 0) {
                return Id3Tag.EMPTY;
            }
            byte[] body = new byte[limit];
            int got = readPartially(in, body);
            // 截断文件：已读到的部分照样解，能解出几个帧算几个
            return parseBody(header, got < limit ? Arrays.copyOf(body, got) : body);
        } catch (IOException e) {
            return Id3Tag.EMPTY;
        } catch (RuntimeException e) {
            return Id3Tag.EMPTY;
        }
    }

    /**
     * 从内存字节里读标签（写盘后不复读磁盘就能校验，单测也走这条）。
     *
     * <p>只做一层套壳：把数组包成流交给 {@link #read(InputStream)}，解析逻辑只有一份。
     *
     * @param raw 整个文件的字节；null、太短、无头都返回 {@link Id3Tag#EMPTY}
     */
    public static Id3Tag read(byte[] raw) {
        if (raw == null || raw.length < Id3Frames.HEADER_SIZE) {
            return Id3Tag.EMPTY;
        }
        return read(new ByteArrayInputStream(raw));
    }

    /**
     * 解帧区。
     *
     * <p><b>标签级 unsync 的两种口径必须分开处理</b>（这是最容易写错的一处）：
     * <ul>
     *   <li>v2.2 / v2.3：整条标签是「帧拼好之后」再统一做 unsync 的，帧头里的 size 仍是
     *       <b>未 unsync</b> 的原始长度。所以必须先把整个帧区解 unsync，再按 size 走帧。</li>
     *   <li>v2.4：unsync 下放到帧级，帧头里的 size 是<b>已 unsync</b> 的长度。所以不能对
     *       整段解 unsync（会白缩一截、把帧边界算歪），只能逐帧解。</li>
     * </ul>
     * 两者搞反的结果一样：中文全乱、封面解不出来，但程序不报错。
     *
     * @param header 10 字节标签头（取版本与 flags）
     * @param body   标签体（可能已被截断，按实际长度解）
     */
    static Id3Tag parseBody(byte[] header, byte[] body) {
        int version = header[3] & 0xFF;
        int flags = header[5] & 0xFF;
        if (!Id3Frames.canRead(version)) {
            return Id3Tag.EMPTY;
        }
        byte[] raw = body == null ? new byte[0] : body;
        boolean tagUnsync = (flags & Id3Frames.FLAG_UNSYNC) != 0;
        boolean v24 = version == Id3Frames.V24;
        byte[] data = tagUnsync && !v24 ? Id3Frames.unSync(raw, 0, raw.length) : raw;
        // v2.4 的标签级标记等于「每帧都带帧级标记」，帧体仍需逐帧解 unsync
        FrameCursor cursor = new FrameCursor(data, version, tagUnsync && v24);
        cursor.skipExtended(version, (flags & Id3Frames.FLAG_EXTENDED) != 0);
        Collector collector = new Collector(version);
        while (cursor.hasNext()) {
            collector.accept(cursor.next());
            if (collector.complete()) {
                break;
            }
        }
        return collector.build();
    }

    /** 标签头够不够格：{@code ID3} + 版本 2~4 + 修订号不为 0xFF。 */
    static boolean isTagHeader(byte[] raw) {
        if (raw == null || raw.length < Id3Frames.HEADER_SIZE) {
            return false;
        }
        return raw[0] == 'I' && raw[1] == 'D' && raw[2] == '3'
                && Id3Frames.canRead(raw[3] & 0xFF)
                && (raw[4] & 0xFF) != 0xFF;
    }

    /** 尽量填满 buf，返回实际读到的字节数。 */
    private static int readPartially(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }

    private static void closeQuietly(InputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (IOException ignored) {
            // 关不掉也不影响已读到的字节
        }
    }

    /** 一帧解出来的三个值：规范帧 ID、帧体（已解 unsync）、帧体长度。 */
    static final class RawFrame {

        final String id;
        final byte[] body;

        RawFrame(String id, byte[] body) {
            this.id = id;
            this.body = body == null ? new byte[0] : body;
        }
    }

    /**
     * 逐个走帧的游标：负责解帧头、解 unsync、把 v2.2 的 6 字节帧头与 v2.3/2.4 的
     * 10 字节帧头统一成同一套口径。到填充区（帧 ID 不再是字母数字）就停。
     */
    static final class FrameCursor {

        private final byte[] data;
        private final int version;
        private final boolean wholeUnsync;
        private int offset;

        FrameCursor(byte[] data, int version, boolean wholeUnsync) {
            this.data = data;
            this.version = version;
            this.wholeUnsync = wholeUnsync;
            this.offset = 0;
        }

        /**
         * 跳过扩展头（老文件里有）。
         *
         * <p>v2.3 的扩展头是「4 字节 size（不含 size 字段本身）+ 内容」；
         * v2.4 是「4 字节同步安全 size（含自身）+ 内容」。两者差 4 字节，
         * 判错就从一个不是帧边界的地方开始解帧。
         */
        void skipExtended(int ver, boolean present) {
            if (!present) {
                return;
            }
            int ext = ver == Id3Frames.V24
                    ? Id3Frames.syncSafeValue(data, 0)
                    : Id3Frames.frameSize(data, 0, ver) + 4;
            if (ext > 0 && ext <= data.length) {
                offset = ext;
            }
        }

        /** 还有没有下一帧。 */
        boolean hasNext() {
            int at = offset;
            int n = idSize();
            if (at + headSize() > data.length) {
                return false;
            }
            for (int i = 0; i < n; i++) {
                int c = data[at + i] & 0xFF;
                boolean ok = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
                if (!ok) {
                    return false;
                }
            }
            return true;
        }

        /** 前进一帧；帧头坏掉时返回空帧并结束（调用方看 ID 是否为空）。 */
        RawFrame next() {
            String rawId = new String(data, offset, idSize(), Id3Frames.LATIN1);
            int headerSize = headSize();
            int declared = declaredSize();
            if (declared < 0 || offset + headerSize + declared > data.length) {
                // 帧越过标签体末尾（截断）：能读多少读多少
                declared = Math.max(0, data.length - offset - headerSize);
            }
            int rawStart = offset + headerSize;
            boolean frameUnsync = version == Id3Frames.V24
                    && (frameFlags() & Id3Frames.FRAME_FLAG_UNSYNC) != 0;
            byte[] body = wholeUnsync || frameUnsync
                    ? Id3Frames.unSync(data, rawStart, declared)
                    : Arrays.copyOfRange(data, rawStart, Math.min(rawStart + declared, data.length));
            offset = rawStart + declared;
            return new RawFrame(Id3Frames.canonicalOf(rawId, version), body);
        }

        private int idSize() {
            return version == Id3Frames.V22 ? 3 : 4;
        }

        private int headSize() {
            return version == Id3Frames.V22
                    ? Id3Frames.FRAME_HEADER_SIZE_V22 : Id3Frames.FRAME_HEADER_SIZE;
        }

        private int declaredSize() {
            if (version == Id3Frames.V22) {
                int p = offset + 3;
                return ((data[p] & 0xFF) << 16) | ((data[p + 1] & 0xFF) << 8) | (data[p + 2] & 0xFF);
            }
            return Id3Frames.frameSize(data, offset + 4, version);
        }

        private int frameFlags() {
            int p = offset + 8;
            return ((data[p] & 0xFF) << 8) | (data[p + 1] & 0xFF);
        }
    }

    /** 收集四个想要的帧，其余丢掉。 */
    static final class Collector {

        private final int version;
        private String title = "";
        private String artist = "";
        private String album = "";
        private byte[] cover;

        Collector(int version) {
            this.version = version;
        }

        void accept(RawFrame frame) {
            if (frame == null || frame.id == null || frame.body.length == 0) {
                return;
            }
            if (Id3Frames.PICTURE.equals(frame.id)) {
                if (cover == null) {
                    cover = picture(frame.body);
                }
            } else if (Id3Frames.TITLE.equals(frame.id)) {
                title = firstText(title, frame.body);
            } else if (Id3Frames.ARTIST.equals(frame.id)) {
                artist = firstText(artist, frame.body);
            } else if (Id3Frames.ALBUM.equals(frame.id)) {
                album = firstText(album, frame.body);
            }
        }

        boolean complete() {
            return !title.isEmpty() && !artist.isEmpty() && !album.isEmpty() && cover != null;
        }

        Id3Tag build() {
            return new Id3Tag(title, artist, album, cover);
        }

        /** 已有值就不覆盖：ID3 允许多个同名帧，第一个才是权威的那个。 */
        private static String firstText(String current, byte[] body) {
            if (!current.isEmpty()) {
                return current;
            }
            return Id3Frames.decodeText(body, 1, body.length - 1, body[0] & 0xFF);
        }

        /**
         * APIC（v2.3/2.4）：编码位 + MIME + 0 + 图片类型 + 描述 + 0 + 图片字节。
         * PIC（v2.2）：编码位 + 3 字节图片格式 + 图片类型 + 描述 + 0 + 图片字节。
         */
        private byte[] picture(byte[] body) {
            if (body.length < 4) {
                return null;
            }
            int encoding = body[0] & 0xFF;
            int p = version == Id3Frames.V22
                    ? 4
                    : Id3Frames.cStringEnd(body, 1, body.length, Id3Frames.ENCODING_LATIN1) + 1;
            p += 1; // 图片类型字节
            if (p >= body.length) {
                return null;
            }
            p = Id3Frames.cStringEnd(body, p, body.length, encoding);
            p += encoding == Id3Frames.ENCODING_UTF16 || encoding == Id3Frames.ENCODING_UTF16BE ? 2 : 1;
            return p >= body.length ? null : Arrays.copyOfRange(body, p, body.length);
        }
    }
}
