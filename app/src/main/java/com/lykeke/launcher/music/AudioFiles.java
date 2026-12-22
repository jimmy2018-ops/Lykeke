package com.lykeke.launcher.music;

import java.util.Locale;

/**
 * 音频文件名判定与去重键换算（纯逻辑，业务领域层）。
 *
 * <p><b>为什么单拎一个类</b>：U 盘兜底扫盘要用到两件纯计算——「这文件是不是音频」
 * 与「这条路径在去重表里长什么样」。两件都不碰 Android，放进
 * {@link LocalMusicScanner} 就得为了单测去装一套 MediaStore 环境；
 * 单拎出来后它们能被 JVM 直接断言，扫盘器只负责把它们串起来。
 *
 * <p><b>扩展名口径</b>：只认 {@link #EXTENSIONS} 里列出的 6 个。
 * 车机上的 U 盘充满「.mp3.tmp」「.jpg」「.lrc」这类同名杂物，
 * 用 {@code MimeTypeMap} 猜反而会放进视频与铃声；白名单更可预测。
 */
final class AudioFiles {

    /**
     * 认作音乐文件的扩展名（全小写，不含点）。
     *
     * <p>数量 6 是本轮验收口径的一部分：mp3 / flac / wav / aac / m4a / ogg。
     * 增删条目要同步改 {@code AudioFilesTest} 与交付说明。
     */
    static final String[] EXTENSIONS = {"mp3", "flac", "wav", "aac", "m4a", "ogg"};

    private AudioFiles() {
    }

    /**
     * 路径是否以 {@link #EXTENSIONS} 里任一扩展名结尾（大小写不敏感）。
     *
     * <p>只看最后一个点之后的那一段，不看目录名：{@code /Music/mp3/cover.jpg}
     * 不是音频。没有点、点在开头（.mp3 这种隐藏文件）、点后有路径分隔符，一律不算。
     *
     * @param path 文件名或绝对路径；null / 空串返回 false
     * @return true 表示按扩展名认作音乐文件
     */
    static boolean isAudio(String path) {
        return extensionOf(path) != null;
    }

    /**
     * 取规范化扩展名（小写、不含点）。
     *
     * <p>点必须落在<b>文件名第一个字符之后</b>：{@code .mp3} 与
     * {@code /udisk/.mp3} 这种「整个文件名就是一个扩展名」的隐藏文件不算音频——
     * 它们通常是播放器的临时文件或 U 盘厂家的元数据，不会有可播内容。
     *
     * @param path 文件名或绝对路径
     * @return 命中的扩展名；不是受支持音频时返回 null
     */
    static String extensionOf(String path) {
        if (path == null) {
            return null;
        }
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        if (dot <= slash + 1 || dot == path.length() - 1) {
            return null;
        }
        String ext = path.substring(dot + 1).toLowerCase(Locale.US);
        for (String known : EXTENSIONS) {
            if (known.equals(ext)) {
                return ext;
            }
        }
        return null;
    }

    /**
     * 去重键：把同一个文件的不同写法归一成同一个字符串。
     *
     * <p><b>要解决的问题</b>：MediaStore 里存的是 {@code /storage/udisk/Music/a.mp3}，
     * U 盘直扫拿到的可能是 {@code /mnt/udisk/Music/a.mp3} 或带 {@code ./}、
     * 双斜杠、末尾空白的同一路径。车机 ROM 的挂载点各家不同，光比字符串会把同一首歌
     * 加两遍。归一化做三件事：分隔符统一成 {@code /}、折叠重复分隔符、
     * 去掉末尾分隔符与首尾空白；再做小写比较（FAT32 上的 U 盘路径本来就不区分大小写）。
     *
     * <p><b>不做的事</b>：不解析 {@code ..}、不跟软链接、不查文件系统。
     * 那些都需要 IO，而本方法在扫盘热路径上被每个文件调一次。
     *
     * @param path 原始路径；null 或空白返回空串
     * @return 去重键，永不为 null
     */
    static String dedupeKey(String path) {
        if (path == null) {
            return "";
        }
        String normalized = path.trim().replace('\\', '/');
        StringBuilder sb = new StringBuilder(normalized.length());
        char previous = 0;
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (ch == '/' && previous == '/') {
                continue;
            }
            sb.append(ch);
            previous = ch;
        }
        int end = sb.length();
        while (end > 1 && sb.charAt(end - 1) == '/') {
            end--;
        }
        return sb.substring(0, end).toLowerCase(Locale.US);
    }
}
