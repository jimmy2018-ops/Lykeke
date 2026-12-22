package com.lykeke.launcher.cloud;

/**
 * 文件名 → 条目类型的判定（domain 层纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么单独一个类</b>：判定规则要被三处共用（PROPFIND 解析、目录刷新合并、
 * 播放前的再次确认），三处各写一份必然漂移。它同时是「可播格式白名单」的唯一真相——
 * <b>白名单</b>而不是黑名单：ExoPlayer 解不开的格式列进黑名单会越列越长，
 * 而白名单只有一份明确的「我们能播的」。
 *
 * <p><b>为什么这些扩展名</b>：
 * <ul>
 *   <li>{@code mp3} / {@code m4a} / {@code aac} / {@code flac} / {@code wav} / {@code ogg} /
 *       {@code opus} —— ExoPlayer 的 extractor 模块覆盖，且 API 19 平台解码器
 *       （{@code MediaCodec}）对这些格式的解码支持在车机上实测可用；</li>
 *   <li>{@code wma} / {@code ape} / {@code dsf} / {@code dff} —— <b>不收</b>。
 *       它们在车上通常要第三方解码器，ExoPlayer 2.19.1 在 ARMv7 上没有现成软解；</li>
 *   <li>{@code m3u} / {@code m3u8} / {@code pls} / {@code cue} —— <b>不收</b>。
 *       本工程不解析播放清单（见 {@code docs/ExoPlayer集成调研.md} §8）。</li>
 * </ul>
 *
 * <p>扩展名比较**不区分大小写**：车机上 U 盘 / NAS 里 {@code .MP3} 与 {@code .mp3} 都常见。
 */
public final class CloudMediaKind {

    /** 可播音频扩展名白名单（全小写，不含点）。 */
    private static final String[] AUDIO_EXT = {
            "mp3", "m4a", "aac", "flac", "wav", "ogg", "opus"
    };

    /** 单个目录最多列多少条（防止 API 19 上一次 PROPFIND 撑爆内存）。 */
    public static final int MAX_ENTRIES = 2000;

    private CloudMediaKind() {
    }

    /**
     * 按文件名判定条目类型。
     *
     * <p>目录由调用方（XML 解析器）按 {@code <d:collection>} 判定，<b>不</b>走本方法——
     * WebDAV 里目录名完全可以叫 {@code rock.mp3.flac}，靠名字猜目录是错的。
     *
     * @param fileName 文件名（不含路径）
     * @return {@link CloudEntry#KIND_AUDIO} 或 {@link CloudEntry#KIND_OTHER}
     */
    public static int kindOfFile(String fileName) {
        String ext = extensionOf(fileName);
        if (ext.isEmpty()) {
            return CloudEntry.KIND_OTHER;
        }
        for (String allowed : AUDIO_EXT) {
            if (allowed.equals(ext)) {
                return CloudEntry.KIND_AUDIO;
            }
        }
        return CloudEntry.KIND_OTHER;
    }

    /**
     * 取小写扩展名。
     *
     * @param fileName 文件名
     * @return 扩展名（不含点，已转小写）；没有扩展名或名字以点结尾时返回空串
     */
    public static String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        // 点必须出现在最后一段之后：".hidden" 这种是隐藏文件而不是扩展名
        int slash = fileName.lastIndexOf('/');
        if (dot < slash) {
            return "";
        }
        if (dot == slash + 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 目录条目排序：目录在前，同类按名字不分大小写升序。
     *
     * <p>纯函数，抽出来是为了让「服务端返回顺序乱七八糟」这件事在 JVM 上可测。
     *
     * @param entries 原始条目（允许 null）
     * @return 新列表，永不返回 null
     */
    public static java.util.List<CloudEntry> sorted(java.util.List<CloudEntry> entries) {
        java.util.List<CloudEntry> out = new java.util.ArrayList<CloudEntry>();
        if (entries == null) {
            return out;
        }
        out.addAll(entries);
        java.util.Collections.sort(out, new java.util.Comparator<CloudEntry>() {
            @Override
            public int compare(CloudEntry a, CloudEntry b) {
                if (a.isDir() != b.isDir()) {
                    return a.isDir() ? -1 : 1;
                }
                int byName = a.name.compareToIgnoreCase(b.name);
                return byName != 0 ? byName : a.name.compareTo(b.name);
            }
        });
        return out;
    }
}
