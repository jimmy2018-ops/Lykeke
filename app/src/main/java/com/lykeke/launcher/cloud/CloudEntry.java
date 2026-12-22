package com.lykeke.launcher.cloud;

/**
 * 云盘里的一条音频文件（domain 层，纯数据，零 {@code android.*} import）。
 *
 * <p><b>为什么单独一个类型，不复用 {@code music/LocalSong}</b>：{@code LocalSong} 的
 * {@code path} 语义是「本机文件绝对路径」，而云盘条目的身份是「服务端路径 + 服务器身份」，
 * 它<b>没有</b>本机路径（要用时得先下载到缓存）。把两者塞进同一个类会出现「path 有时是
 * /storage/…、有时是 https://…」的二义性，后续任何按 path 前缀分支的代码都是隐患。
 *
 * <p><b>为什么 {@code sizeBytes} 允许为 0</b>：WebDAV 的 PROPFIND 响应里
 * {@code getcontentlength} 是可选属性（RFC 4918 §15.4 明确说是 MAY），AList / rclone
 * 在目录条目上通常会给，但有些服务端不给。拿不到就是 0，界面显示「大小未知」，
 * <b>不许估</b>。
 */
public final class CloudEntry {

    /** 条目类型：目录（可进）。 */
    public static final int KIND_DIR = 0;
    /** 条目类型：音频文件（可播）。 */
    public static final int KIND_AUDIO = 1;
    /** 条目类型：其他文件（列出来但不可播，置灰）。 */
    public static final int KIND_OTHER = 2;

    /** 条目在服务器上的绝对路径，以 {@code /} 开头；目录也<strong>不带</strong>结尾斜杠。 */
    public final String path;
    /** 显示名（最后一段）；服务端给了 displayname 就用它，否则取 path 的最后一段。 */
    public final String name;
    /** {@link #KIND_DIR} / {@link #KIND_AUDIO} / {@link #KIND_OTHER}。 */
    public final int kind;
    /** 字节数；服务端没给 {@code getcontentlength} 时为 0（表示未知，不是 0 字节）。 */
    public final long sizeBytes;
    /** 服务端报告的最后修改时间（毫秒）；没给时为 0。 */
    public final long modifiedMs;

    public CloudEntry(String path, String name, int kind, long sizeBytes, long modifiedMs) {
        this.path = path == null ? "" : path;
        this.name = name == null ? "" : name;
        this.kind = kind;
        this.sizeBytes = sizeBytes < 0L ? 0L : sizeBytes;
        this.modifiedMs = modifiedMs < 0L ? 0L : modifiedMs;
    }

    /** 是否目录。 */
    public boolean isDir() {
        return kind == KIND_DIR;
    }

    /** 是否可播放的音频。 */
    public boolean isAudio() {
        return kind == KIND_AUDIO;
    }

    /**
     * 大小文本：{@code 3.4 MB} 这样的两档；未知大小返回 {@code "--"}。
     *
     * <p>纯函数，JVM 可测。为什么只做 MB 与 KB 两档：车机上超过 1 GB 的单个音频不存在，
     * 多一档 GB 只会让 {@code "--"} 与 {@code "0 B"} 的边界更容易写错。
     */
    public String sizeText() {
        if (sizeBytes <= 0L) {
            return "--";
        }
        if (sizeBytes < 1024L * 1024L) {
            return (sizeBytes / 1024L) + " KB";
        }
        long tenths = sizeBytes * 10L / (1024L * 1024L);
        return (tenths / 10L) + "." + (tenths % 10L) + " MB";
    }

    /** 音频条目在 {@link CloudSource} 曲库里的稳定键：服务器路径本身。 */
    public String key() {
        return path;
    }

    @Override
    public String toString() {
        return name + " [" + (isDir() ? "DIR" : isAudio() ? "AUDIO" : "OTHER") + "] " + path;
    }
}
