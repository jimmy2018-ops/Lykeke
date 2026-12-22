package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.LocalSong;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 *
 * <p><b>为什么合成放在数据层、而不是让界面各画两段</b>：曲库页的分页签、搜索、A-Z 索引、
 * 分组、队列都建立在「一个曲目列表」这个前提上。界面若同时拿两份列表，每一处都要写
 * 「先画本机再画远端」，且排序会在两块之间断开（A 开头的远端曲目排不到本机 A 之后）。
 * 合成一处、接口只有一个，界面代码一行不用改——这就是「行渲染不变」的落地方式。
 *
 * <p><b>顺序规则</b>：本机在前、远端在后，各自保持传入顺序。理由不是审美：
 * <ol>
 *   <li>本机曲目<b>能播</b>，远端曲目<b>这一轮还不能播</b>（要等下一轮接流式播放）。
 *       能播的排在不能播的前面，用户第一屏就能听到东西；</li>
 *   <li>索引稳定：远端列表是网络来的，这次多一首下次少一首，若与本机混排，
 *       用户在列表里「刚看到的第三首」下一屏就跑掉了。</li>
 * </ol>
 * 需要按名称混排时由调用方再调 {@link #sortedByTitle}，不在本方法里替它决定。
 *
 * <p><b>去重</b>：同一条本机路径 / 同一个「来源 + 远端 id」只留第一次出现的那条。
 * 重复出现只可能来自上层误合并，这里挡一道，免得界面画出两行一样的歌。
 */
public final class LibraryMerge {

    private LibraryMerge() {
    }

    /**
     * 合成一个列表：本机在前，远端在后。
     *
     * @param localSongs 本机曲库，可为 {@code null}
     * @param remote     远端曲目（可为 {@code null}）
     * @return 不可变列表；两边都空时返回空列表
     */
    public static List<MergedSong> merge(List<LocalSong> localSongs, List<RemoteTrack> remote) {
        List<MergedSong> out = new ArrayList<MergedSong>();
        if (localSongs != null) {
            for (LocalSong song : localSongs) {
                if (song != null) {
                    out.add(MergedSong.ofLocal(song));
                }
            }
        }
        if (remote != null) {
            for (RemoteTrack track : remote) {
                if (track != null) {
                    out.add(MergedSong.ofRemote(track));
                }
            }
        }
        return Collections.unmodifiableList(dedupe(out));
    }

    /**
     * 合成后按曲名排序（忽略大小写与首尾空白；同名时本机在前）。
     *
     * @param songs 已合成的列表
     * @return 新列表；入参为 {@code null} 时返回空列表
     */
    public static List<MergedSong> sortedByTitle(List<MergedSong> songs) {
        List<MergedSong> out = new ArrayList<MergedSong>();
        if (songs != null) {
            out.addAll(songs);
        }
        Collections.sort(out, new Comparator<MergedSong>() {
            @Override
            public int compare(MergedSong a, MergedSong b) {
                int byTitle = norm(a.title()).compareTo(norm(b.title()));
                if (byTitle != 0) {
                    return byTitle;
                }
                if (a.isLocal() != b.isLocal()) {
                    return a.isLocal() ? -1 : 1;
                }
                return norm(a.artist()).compareTo(norm(b.artist()));
            }
        });
        return out;
    }

    /**
     * 只取本机曲目（队列 / 收藏 / 最近播放这些「按路径存」的地方用）。
     *
     * @param songs 合成列表
     * @return 本机曲目，保持原顺序
     */
    public static List<LocalSong> localOnly(List<MergedSong> songs) {
        List<LocalSong> out = new ArrayList<LocalSong>();
        if (songs != null) {
            for (MergedSong song : songs) {
                if (song != null && song.local != null) {
                    out.add(song.local);
                }
            }
        }
        return out;
    }

    /**
     * 只取远端曲目。
     *
     * @param songs 合成列表
     * @return 远端曲目，保持原顺序
     */
    public static List<RemoteTrack> remoteOnly(List<MergedSong> songs) {
        List<RemoteTrack> out = new ArrayList<RemoteTrack>();
        if (songs != null) {
            for (MergedSong song : songs) {
                if (song != null && song.remote != null) {
                    out.add(song.remote);
                }
            }
        }
        return out;
    }

    /** 按 key 去重，保留第一次出现的顺序。 */
    private static List<MergedSong> dedupe(List<MergedSong> songs) {
        List<MergedSong> out = new ArrayList<MergedSong>(songs.size());
        List<String> seen = new ArrayList<String>(songs.size());
        for (MergedSong song : songs) {
            String key = song.key();
            if (seen.contains(key)) {
                continue;
            }
            seen.add(key);
            out.add(song);
        }
        return out;
    }

    /** 排序用的归一化：去首尾空白 + 小写。 */
    private static String norm(String text) {
        return text == null ? "" : text.trim().toLowerCase(java.util.Locale.US);
    }
}
