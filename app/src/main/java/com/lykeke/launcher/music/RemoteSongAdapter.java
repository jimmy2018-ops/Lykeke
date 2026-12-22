package com.lykeke.launcher.music;

import com.lykeke.launcher.music.source.MergedSong;

/**
 * 远端曲目 → 界面曲目形状（业务领域层的纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么要有它</b>：曲库页的回调契约是 {@code onTrack(LocalSong, playing)}，
 * 而远端曲目没有本机文件。硬塞一个假路径进去，播放器会 {@code new File(path)}
 * 判断存在性然后失败——那正是本工程反复禁止的「画出来按了没反应」。
 *
 * <p><b>路径前缀 {@code remote:} 是唯一的区别标记</b>：
 * <ul>
 *   <li>界面靠它判断「这一首不是本机文件，取不到内嵌封面」；</li>
 *   <li>{@link MusicRecentRecorder} 靠它**不把远端歌记进最近播放**
 *       （最近播放按本机路径存，远端歌没有那个路径）。</li>
 * </ul>
 *
 * <p>与 {@link CloudSongAdapter}（云盘）是同一套办法但**前缀不同**：
 * 云盘条目已经落成本机缓存文件，封面能取；远端曲目是流，封面取不到。
 */
final class RemoteSongAdapter {

    /** 远端曲目的路径前缀。 */
    static final String PATH_PREFIX = "remote:";

    private RemoteSongAdapter() {
    }

    /**
     * 把一条远端曲目转成界面曲目。
     *
     * @param song 合流后的一行
     * @return 界面曲目；{@code null} 或本机行时返回 {@code null}
     */
    static LocalSong toSong(MergedSong song) {
        if (song == null || song.isLocal() || song.remote == null) {
            return null;
        }
        String id = song.remote.sourceLabel + "|" + song.remote.id;
        return new LocalSong(0L, song.title(), song.artist(), song.album(),
                song.durationMs(), PATH_PREFIX + id, 0L);
    }

    /**
     * 路径是否指向远端曲目。
     *
     * @param path 曲目路径
     * @return true 表示远端（取不到内嵌封面、也不进最近播放）
     */
    static boolean isRemotePath(String path) {
        return path != null && path.startsWith(PATH_PREFIX);
    }
}
