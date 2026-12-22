package com.lykeke.launcher.music.tag;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;

/**
 * ID3v2 帧 ID、编码位与字节级编解码规则（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p><b>为什么单独一个类</b>：读与写都要用同一套「同步安全整数」「文本编码位」「C 字符串
 * 终止符」规则。这些规则写两遍必然走样——一个按 v2.4 算 size，另一个按 v2.3 算，
 * 产出的文件自己读得回来、别的播放器读不回来。所以字节口径只在这里定义一次，
 * {@link Id3Reader} 与 {@link Id3Writer} 都调这里。
 *
 * <p><b>支持的版本</b>：读 v2.2 / v2.3 / v2.4，写只写 v2.3 / v2.4（v2.2 的 3 字节帧 ID
 * 是 1998 年的历史包袱，没有任何写它的理由）。
 *
 * <p><b>unsynchronisation 一律不写</b>（写 0），但读的时候要认——老文件里带这个标记的
 * 不少，直接按原始字节解会把 {@code 0xFF 0x00} 当成有效数据，中文全变乱码。
 */
public final class Id3Frames {

    /** ID3v2.2（1998）：3 字节帧 ID，只读不写。 */
    public static final int V22 = 2;
    /** ID3v2.3（1998）：帧 size 是普通大端 32 位。 */
    public static final int V23 = 3;
    /** ID3v2.4（2000）：帧 size 是同步安全整数，文本推荐 UTF-8。 */
    public static final int V24 = 4;

    /** 标题帧。 */
    public static final String TITLE = "TIT2";
    /** 艺术家帧。 */
    public static final String ARTIST = "TPE1";
    /** 专辑帧。 */
    public static final String ALBUM = "TALB";
    /** 封面帧（PNG / JPEG）。 */
    public static final String PICTURE = "APIC";

    /** v2.2 的短帧 ID：标题 / 艺术家 / 专辑 / 封面。 */
    static final String TITLE_V22 = "TT2";
    static final String ARTIST_V22 = "TP1";
    static final String ALBUM_V22 = "TAL";
    static final String PICTURE_V22 = "PIC";

    /** 帧头编码位：ISO-8859-1。 */
    public static final int ENCODING_LATIN1 = 0;
    /** 帧头编码位：UTF-16 带 BOM。 */
    public static final int ENCODING_UTF16 = 1;
    /** 帧头编码位：UTF-16BE 无 BOM。 */
    public static final int ENCODING_UTF16BE = 2;
    /** 帧头编码位：UTF-8。 */
    public static final int ENCODING_UTF8 = 3;

    /** ID3v2 标签头固定 10 字节。 */
    public static final int HEADER_SIZE = 10;

    /** 帧头：v2.3 / v2.4 是 10 字节（4 ID + 4 size + 2 flags）。 */
    public static final int FRAME_HEADER_SIZE = 10;

    /** 帧头：v2.2 是 6 字节（3 ID + 3 size，没有 flags）。 */
    public static final int FRAME_HEADER_SIZE_V22 = 6;

    /**
     * 标签体上限 1MB（不含 10 字节头）。
     *
     * <p>防的是「有人把 10MB 封面塞进 ID3」：标签是在音频前面的一坨数据，播放器要整个
     * 读进内存才解得开，老车机 80MB 内存上限下这是硬约束。
     */
    public static final int MAX_TAG_BYTES = 1 << 20;

    /** 标签级 flag：整条标签做过 unsynchronisation（我们只读不写）。 */
    public static final int FLAG_UNSYNC = 0x80;

    /** 标签级 flag：带扩展头。 */
    public static final int FLAG_EXTENDED = 0x40;

    /** 标签级 flag：带 10 字节尾（v2.4 才有）。 */
    public static final int FLAG_FOOTER = 0x10;

    /** 帧级 flag（v2.4 第二个 flag 字节的最低位）：该帧单独做过 unsynchronisation。 */
    public static final int FRAME_FLAG_UNSYNC = 0x02;

    /** 图片类型字节：3 = 封面正面，播放器认的就是这个值。 */
    static final int PICTURE_TYPE_FRONT_COVER = 3;

    static final Charset LATIN1 = Charset.forName("ISO-8859-1");
    static final Charset UTF8 = Charset.forName("UTF-8");
    /** Java 的 "UTF-16" 编码时写大端 BOM，解码时按 BOM 判序、缺 BOM 当大端。 */
    static final Charset UTF16 = Charset.forName("UTF-16");
    static final Charset UTF16BE = Charset.forName("UTF-16BE");

    private Id3Frames() {
    }

    /** 该版本能不能写：只写 v2.3 / v2.4。 */
    public static boolean canWrite(int version) {
        return version == V23 || version == V24;
    }

    /** 写 v2.3 / v2.4 时用的标题帧 ID。 */
    static String titleOf() {
        return TITLE;
    }

    /** 写 v2.3 / v2.4 时用的艺术家帧 ID。 */
    static String artistOf() {
        return ARTIST;
    }

    /** 写 v2.3 / v2.4 时用的专辑帧 ID。 */
    static String albumOf() {
        return ALBUM;
    }

    /** 该版本能不能读：v2.2 / v2.3 / v2.4。 */
    public static boolean canRead(int version) {
        return version == V22 || version == V23 || version == V24;
    }

    /**
     * 该版本写文本帧用哪个编码位。
     *
     * <p>v2.4 用 UTF-8（{@link #ENCODING_UTF8}）：v2.4 规范推荐，且比 UTF-16 省一半字节；
     * v2.3 用 UTF-16 带 BOM（{@link #ENCODING_UTF16}）：v2.3 规范里 UTF-8 根本不存在，
     * 写 3 进去会被老播放器当成乱码。
     */
    public static int textEncoding(int version) {
        return version == V24 ? ENCODING_UTF8 : ENCODING_UTF16;
    }

    /**
     * 该版本的帧 ID → 规范帧 ID（v2.2 的 3 字节短 ID 还原成 4 字节）。
     *
     * <p>只有读侧会碰到这个问题：写侧只写 v2.3 / v2.4，帧 ID 本来就是 4 字节。
     */
    public static String canonicalOf(String id, int version) {
        if (version != V22) {
            return id;
        }
        if (TITLE_V22.equals(id)) {
            return TITLE;
        }
        if (ARTIST_V22.equals(id)) {
            return ARTIST;
        }
        if (ALBUM_V22.equals(id)) {
            return ALBUM;
        }
        if (PICTURE_V22.equals(id)) {
            return PICTURE;
        }
        return id;
    }

    /**
     * 把整数写成 4 字节同步安全整数（每字节高位置 0）。
     *
     * <p>ID3 用这种编码是为了「标签里任何地方都不可能出现 0xFF 后跟 0xE0 以上的假帧同步」。
     * 超过 28 位能表示的范围时按上限截断，不抛——标签体 1MB 上限远够不到那里。
     */
    public static byte[] syncSafe(int value) {
        int v = value < 0 ? 0 : Math.min(value, 0x0FFFFFFF);
        return new byte[]{
                (byte) ((v >>> 21) & 0x7F),
                (byte) ((v >>> 14) & 0x7F),
                (byte) ((v >>> 7) & 0x7F),
                (byte) (v & 0x7F)
        };
    }

    /** 读 4 字节同步安全整数；越界返回 0。 */
    public static int syncSafeValue(byte[] raw, int off) {
        if (raw == null || off < 0 || off + 4 > raw.length) {
            return 0;
        }
        return ((raw[off] & 0x7F) << 21)
                | ((raw[off + 1] & 0x7F) << 14)
                | ((raw[off + 2] & 0x7F) << 7)
                | (raw[off + 3] & 0x7F);
    }

    /** 帧 size 字段偏移处的值：v2.3 普通大端，v2.4 同步安全。 */
    public static int frameSize(byte[] raw, int off, int version) {
        if (raw == null || off < 0 || off + 4 > raw.length) {
            return 0;
        }
        if (version == V24) {
            return syncSafeValue(raw, off);
        }
        int v = ((raw[off] & 0xFF) << 24)
                | ((raw[off + 1] & 0xFF) << 16)
                | ((raw[off + 2] & 0xFF) << 8)
                | (raw[off + 3] & 0xFF);
        return v < 0 ? 0 : v;
    }

    /** 把 size 写成该版本的 4 字节字段。 */
    public static byte[] sizeField(int size, int version) {
        if (version == V24) {
            return syncSafe(size);
        }
        int v = size < 0 ? 0 : size;
        return new byte[]{
                (byte) ((v >>> 24) & 0xFF),
                (byte) ((v >>> 16) & 0xFF),
                (byte) ((v >>> 8) & 0xFF),
                (byte) (v & 0xFF)
        };
    }

    /**
     * 文本 → 该编码位下的字节（UTF-16 带 BOM，UTF-8 原样）。
     *
     * @param encoding 帧头编码位
     * @param text     文本；null 当空串
     */
    public static byte[] encodeText(String text, int encoding) {
        String value = text == null ? "" : text;
        if (encoding == ENCODING_UTF16) {
            return value.getBytes(UTF16);
        }
        if (encoding == ENCODING_UTF16BE) {
            return value.getBytes(UTF16BE);
        }
        if (encoding == ENCODING_UTF8) {
            return value.getBytes(UTF8);
        }
        return value.getBytes(LATIN1);
    }

    /**
     * 该编码位下的字节 → 文本。
     *
     * <p>多重值（{@code 值1\0值2}）只取第一个；尾部空白与终止符一律剥掉。
     * 越界或长度为 0 返回空串，<b>不抛</b>——读标签的整条路径都不许因为一个坏帧炸掉。
     */
    public static String decodeText(byte[] raw, int off, int len, int encoding) {
        if (raw == null || len <= 0 || off < 0 || off + len > raw.length) {
            return "";
        }
        if (encoding == ENCODING_UTF16 || encoding == ENCODING_UTF16BE) {
            int even = (len / 2) * 2;
            Charset charset = encoding == ENCODING_UTF16 ? UTF16 : UTF16BE;
            return strip(new String(raw, off, even, charset));
        }
        Charset charset = encoding == ENCODING_UTF8 ? UTF8 : LATIN1;
        return strip(new String(raw, off, len, charset));
    }

    /**
     * 找 C 字符串的终止符偏移（UTF-16 按 2 字节对齐找 {@code 00 00}，其余找单个 {@code 00}）。
     *
     * @return 终止符的起始偏移；没有终止符时返回 {@code limit}
     */
    static int cStringEnd(byte[] raw, int off, int limit, int encoding) {
        int end = Math.min(limit, raw == null ? 0 : raw.length);
        int i = off;
        if (encoding == ENCODING_UTF16 || encoding == ENCODING_UTF16BE) {
            while (i + 1 < end) {
                if (raw[i] == 0 && raw[i + 1] == 0) {
                    return i;
                }
                i += 2;
            }
            return end;
        }
        while (i < end) {
            if (raw[i] == 0) {
                return i;
            }
            i++;
        }
        return end;
    }

    /**
     * 反 unsynchronisation：把「{@code 0xFF} 后面插进去的 {@code 0x00}」去掉。
     *
     * <p>只读不写的那一半：我们出的标签一律 flags=0，但别人给的老文件里带这个标记的不少，
     * 不解一遍就会把填充字节当成正文。
     */
    public static byte[] unSync(byte[] raw, int off, int len) {
        if (raw == null || len <= 0 || off < 0 || off >= raw.length) {
            return new byte[0];
        }
        int end = Math.min(off + len, raw.length);
        ByteArrayOutputStream out = new ByteArrayOutputStream(end - off);
        int i = off;
        while (i < end) {
            byte b = raw[i++];
            out.write(b);
            if ((b & 0xFF) == 0xFF && i < end && raw[i] == 0) {
                i++;
            }
        }
        return out.toByteArray();
    }

    /**
     * 按文件头魔数判图片类型。
     *
     * @return {@code image/png} / {@code image/jpeg}；认不出返回空串
     */
    public static String mimeOf(byte[] picture) {
        if (picture == null || picture.length < 3) {
            return "";
        }
        boolean png = picture.length >= 8
                && (picture[0] & 0xFF) == 0x89 && picture[1] == 'P' && picture[2] == 'N'
                && picture[3] == 'G' && picture[4] == 0x0D && picture[5] == 0x0A
                && (picture[6] & 0xFF) == 0x1A && picture[7] == 0x0A;
        if (png) {
            return "image/png";
        }
        boolean jpeg = (picture[0] & 0xFF) == 0xFF && (picture[1] & 0xFF) == 0xD8
                && (picture[2] & 0xFF) == 0xFF;
        return jpeg ? "image/jpeg" : "";
    }

    /**
     * 从 10 字节头算出整个 ID3v2 标签的字节数（含 10 字节头）。
     *
     * <p>写盘时靠它决定「从原文件的哪个偏移开始才是音频」。认不出合法头返回 0，
     * 调用方据此把整个文件当音频拷过去。
     */
    public static long tagLength(byte[] header10) {
        if (header10 == null || header10.length < 10) {
            return 0L;
        }
        boolean magic = header10[0] == 'I' && header10[1] == 'D' && header10[2] == '3';
        if (!magic || !canRead(header10[3] & 0xFF)) {
            return 0L;
        }
        return 10L + syncSafeValue(header10, 6);
    }

    /** 拉丁一字节串（MIME 类型这类纯 ASCII 字段用）。 */
    static byte[] latin1(String text) {
        return (text == null ? "" : text).getBytes(LATIN1);
    }

    /**
     * 拼一个 v2.2 标签头（只给单测与诊断用：正式写侧不写 v2.2）。
     *
     * @param frames 帧区字节
     */
    static byte[] withHeaderV22(byte[] frames) {
        byte[] body = frames == null ? new byte[0] : frames;
        byte[] size = syncSafe(body.length);
        byte[] out = new byte[HEADER_SIZE + body.length];
        out[0] = 'I';
        out[1] = 'D';
        out[2] = '3';
        out[3] = (byte) V22;
        out[4] = 0;
        out[5] = 0;
        System.arraycopy(size, 0, out, 6, 4);
        System.arraycopy(body, 0, out, HEADER_SIZE, body.length);
        return out;
    }

    /** 剥掉第一个 0 之后的全部内容与首尾空白。 */
    private static String strip(String text) {
        int zero = text.indexOf('\u0000');
        String value = zero >= 0 ? text.substring(0, zero) : text;
        return value.trim();
    }
}
