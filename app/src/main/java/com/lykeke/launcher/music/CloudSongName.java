package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudMediaKind;

/**
 * 从云盘文件名推「歌名 / 歌手」（domain 层纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么要猜</b>：WebDAV 只给文件名，不给 ID3 标签（要标签就得把整个文件拉下来）。
 * 云盘里的歌通常按 {@code 歌手 - 歌名.mp3} 命名，这是唯一零成本、又能让在线歌词检索
 * 命中率显著提高的做法。
 *
 * <p><b>猜错了怎么办</b>：猜错只会导致「歌词没找到」，界面走既有的空歌词降级路径，
 * 不崩、不卡、不影响播放。所以这里可以放心用启发式规则。**绝不**因为猜错歌名去改动
 * 文件名或展示名——列表上显示的永远是文件名的原文。
 *
 * <p><b>只认一种方向</b>：{@code 歌手 - 歌名}。{@code 歌名 - 歌手} 与它无法可靠区分，
 * 硬猜会把一半文件的歌名切成半截，比不猜更糟。两侧任一为空则视作无分隔。
 */
public final class CloudSongName {

    /** 常见的前导音轨号：{@code 01. } / {@code 01 - } / {@code 1_ } / {@code 03、}。 */
    private static final String TRACK_NO_PATTERN = "^\\s*\\d{1,3}\\s*[.\\-_、)]\\s*";

    private CloudSongName() {
    }

    /**
     * 推歌名。
     *
     * @param fileName 文件名（可含扩展名）
     * @return 歌名；入参为空返回空串
     */
    public static String titleOf(String fileName) {
        String base = baseName(fileName);
        if (base.isEmpty()) {
            return "";
        }
        int split = splitAt(base);
        return split < 0 ? base : base.substring(split + 1).trim();
    }

    /**
     * 推歌手。
     *
     * @param fileName 文件名（可含扩展名）
     * @return 歌手；文件名里没有 {@code 歌手 - } 前缀时返回空串
     */
    public static String artistOf(String fileName) {
        String base = baseName(fileName);
        if (base.isEmpty()) {
            return "";
        }
        int split = splitAt(base);
        return split < 0 ? "" : base.substring(0, split).trim();
    }

    /**
     * 去扩展名与前导音轨号。
     *
     * @param fileName 文件名
     * @return 规整后的名字；空入参返回空串
     */
    static String baseName(String fileName) {
        if (fileName == null) {
            return "";
        }
        String name = fileName.trim();
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        String ext = CloudMediaKind.extensionOf(name);
        if (!ext.isEmpty()) {
            name = name.substring(0, name.length() - ext.length() - 1);
        }
        return name.replaceFirst(TRACK_NO_PATTERN, "").trim();
    }

    /**
     * 找「歌手 - 歌名」的分隔位置。
     *
     * <p>只用**第一个**有效分隔符，且要求两侧去空格后都非空：
     * {@code A - B - C} 切成 歌手={@code A}、歌名={@code B - C}——这是文件命名里最常见的形态。
     *
     * @param base 已去扩展名的名字
     * @return 分隔符所在下标；没有有效分隔返回 -1
     */
    static int splitAt(String base) {
        if (base == null || base.isEmpty()) {
            return -1;
        }
        for (int i = 1; i < base.length() - 1; i++) {
            char c = base.charAt(i);
            boolean hyphen = c == '-' || c == '－' || c == '—' || c == '–';
            if (!hyphen) {
                continue;
            }
            if (!base.substring(0, i).trim().isEmpty()
                    && !base.substring(i + 1).trim().isEmpty()) {
                return i;
            }
        }
        return -1;
    }
}
