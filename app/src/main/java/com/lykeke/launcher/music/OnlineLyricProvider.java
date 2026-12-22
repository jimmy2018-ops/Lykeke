package com.lykeke.launcher.music;

import java.io.IOException;
import java.util.List;

/**
 * 在线歌词源：按「歌名 + 歌手」检索公开曲库后取词（domain 层）。
 *
 * <p>只用 {@link Music} 里已登记的公开检索与取词接口（QQ 音乐 / 网易云 / 酷狗），
 * 不涉及账号登录与用户数据。命中判定复用 {@link Match} 打分，与
 * {@link LyricFetcher} 的复核口径一致，避免同名翻唱 / 伴奏被当成目标曲目缓存下来。
 *
 * <p><b>离线优先由调度器保证</b>：{@link LyricFetcher} 先读音频边车、再读本地缓存，
 * 两级都没有才会走到本类。本类不缓存、不落盘、不重试，任何异常都返回 null，
 * 让上层继续走「没有歌词」的降级路径。
 *
 * <p><b>线程</b>：会发起网络请求，必须在后台线程调用。串行只取最优的一条候选，
 * 不像全屏页那样并发多源——桌面磁贴只显示一行，不值得为它开一堆线程。
 */
public final class OnlineLyricProvider implements ILyricProvider {

    /** 源名，日志与界面标注用。 */
    public static final String NAME = "online";

    /** 每个源最多取几条候选参与打分。 */
    private static final int CANDIDATES_PER_SOURCE = 3;

    @Override
    public List<LyricLine> fetch(String title, String artist, int durationSec) {
        Hit hit = fetchHit(title, artist, durationSec);
        return hit == null ? null : hit.lines;
    }

    @Override
    public Hit fetchHit(String title, String artist, int durationSec) {
        String safeTitle = title == null ? "" : title.trim();
        if (safeTitle.isEmpty()) {
            return null;
        }
        String safeArtist = artist == null ? "" : artist.trim();
        Song best = bestCandidate(safeTitle, safeArtist);
        if (best == null) {
            return null;
        }
        try {
            List<LyricLine> lines = Music.lyric(best.provider, best.id);
            if (!Lrc.isUsable(lines)) {
                return null;
            }
            // 歌手未知时回报空歌手：调度器会退化成「只比歌名」，与这里的命中口径一致
            String reportedArtist = safeArtist.isEmpty() ? "" : best.artist;
            return new Hit(lines, best.title, reportedArtist, best.durationSec);
        } catch (IOException | RuntimeException e) {
            return null;      // 断网 / 接口改版：当作没取到，不打断整条链路
        }
    }

    @Override
    public String name() {
        return NAME;
    }

    /** 检索候选并按匹配度取最优；歌手未知时只认歌名一致或互相包含。 */
    private static Song bestCandidate(String title, String artist) {
        List<Song> candidates;
        try {
            candidates = Music.searchBest(title, artist, CANDIDATES_PER_SOURCE);
        } catch (RuntimeException e) {
            return null;
        }
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        Song best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Song song : candidates) {
            if (song == null || song.provider == null || song.id == null || song.id.isEmpty()) {
                continue;
            }
            int score = Match.score(title, artist, 0, song.title, song.artist, song.durationSec);
            if (score > bestScore) {
                bestScore = score;
                best = song;
            }
        }
        if (best == null) {
            return null;
        }
        if (artist.isEmpty()) {
            return titleMatched(title, best.title) ? best : null;
        }
        return bestScore >= Match.MIN_SCORE ? best : null;
    }

    /** 归一化后歌名是否一致或互相包含（歌手未知时的命中判定）。 */
    private static boolean titleMatched(String title, String candTitle) {
        String a = Match.normalize(Match.clean(title));
        String b = Match.normalize(Match.clean(candTitle));
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        return a.equals(b) || a.contains(b) || b.contains(a);
    }
}
