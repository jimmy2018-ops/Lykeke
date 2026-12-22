package com.lykeke.launcher.music;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 音乐搜索与歌词的统一入口。
 *
 * <p>各源接口稳定性不同（QQ 会被风控、酷狗 v3 时常不可用），因此除了按源搜索，
 * 还提供多源并行择优：并发请求各源，按标题/歌手/时长打分排序，取最高分。
 */
public final class Music {

    private Music() {
    }

    /** 按指定源搜索。 */
    public static List<Song> search(Source src, String keyword, int limit) throws IOException {
        switch (src) {
            case QQ:
                return QqMusic.search(keyword, limit);
            case NETEASE:
                return NeteaseMusic.search(keyword, limit);
            case KUGOU:
                return KugouMusic.search(keyword, limit);
            default:
                throw new IOException("未知音乐源: " + src);
        }
    }

    /** 按指定源取歌词。 */
    public static List<LyricLine> lyric(Source src, String id) throws IOException {
        switch (src) {
            case QQ:
                return QqMusic.lyric(id);
            case NETEASE:
                return NeteaseMusic.lyric(id);
            case KUGOU:
                return KugouMusic.lyricByHash(id);
            default:
                throw new IOException("未知音乐源: " + src);
        }
    }

    /**
     * 多源搜索并按匹配度择优排序。
     *
     * <p>各源内部先按匹配度排好，再轮流取（round-robin）合并，而不是把三源拍平重排。
     * 拍平的话，只要某一源的标题打分普遍更高，整个列表就会被它占满，另外两源永远
     * 露不出来，用户也就失去了"换个源再试一次"的退路。
     *
     * @param artist 期望歌手，可为空（为空时只按标题打分）
     */
    public static List<Song> searchBest(final String keyword, final String artist, int limitPerSource) {
        List<List<Song>> perSource = new ArrayList<List<Song>>();
        int total = 0;
        for (Source src : Source.values()) {
            List<Song> hits;
            try {
                hits = search(src, keyword, limitPerSource);
            } catch (IOException | RuntimeException ignored) {
                // 单源失败不影响整体
                continue;
            }
            Collections.sort(hits, new Comparator<Song>() {
                @Override
                public int compare(Song a, Song b) {
                    return Integer.compare(
                            Match.score(keyword, artist, 0, b.title, b.artist, b.durationSec),
                            Match.score(keyword, artist, 0, a.title, a.artist, a.durationSec));
                }
            });
            perSource.add(hits);
            total += hits.size();
        }

        List<Song> out = new ArrayList<Song>(total);
        for (int round = 0; out.size() < total; round++) {
            for (List<Song> hits : perSource) {
                if (round < hits.size()) {
                    out.add(hits.get(round));
                }
            }
        }
        return out;
    }
}
