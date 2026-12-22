package com.lykeke.launcher.music;

import com.lykeke.launcher.cloud.CloudEntry;

/**
 * 云盘条目 → 界面曲目形状（业务领域层的纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么要"披外衣"</b>：音乐页的界面只认 {@link LocalSong}（标题 / 歌手 / 时长 /
 * 路径 / 大小）。云盘条目与本地文件在这五项上语义一致，所以借同一个形状传过去，
 * 界面不必为云端再写一套渲染分支。
 *
 * <p><b>路径前缀 {@code cloud:}</b> 是唯一的区别标记：界面靠它判断「这条能不能直接取
 * 内嵌封面」（云端要整首拉下来才拿得到，代价太大，一律回落矢量占位）。
 *
 * <p>单独成类是为了可 JVM 单测：标题 / 歌手怎么从文件名里推，是纯字符串规则，
 * 不该埋在控制器里靠看日志验证。
 */
final class CloudSongAdapter {

    /** 云端条目的路径前缀（界面据此区分本地文件与远端条目）。 */
    static final String PATH_PREFIX = "cloud:";

    private CloudSongAdapter() {
    }

    /**
     * 把云盘条目转成界面曲目。
     *
     * @param entry 条目；null 返回 null
     * @return 曲目；条目为 null 时返回 null
     */
    static LocalSong toSong(CloudEntry entry) {
        if (entry == null) {
            return null;
        }
        return new LocalSong(0L,
                CloudSongName.titleOf(entry.name),
                CloudSongName.artistOf(entry.name),
                "",
                0L,
                PATH_PREFIX + entry.path,
                entry.sizeBytes);
    }

    /**
     * 路径是否指向云端条目。
     *
     * @param path 曲目路径
     * @return true 表示云端（没有内嵌封面可读）
     */
    static boolean isCloudPath(String path) {
        return path != null && path.startsWith(PATH_PREFIX);
    }
}
