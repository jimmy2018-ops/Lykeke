package com.lykeke.launcher.music;

import java.util.List;

/**
 * 在线歌词源统一契约（domain 层）。
 *
 * <p>一个源只干一件事：按「标题 + 歌手 + 时长」去自己的曲库找歌词，找到就返回
 * 时间轴，找不到返回 null。源不碰界面、不落盘、不做缓存——调度、校验与缓存
 * 都归 {@link LyricFetcher}。
 *
 * <p>API 19 车机常年断网：源必须自己收口超时并返回 null，不要把网络异常抛给
 * 调度器；也不要在构造或静态初始化阶段联网（车机熄火即断电，启动路径必须干净）。
 *
 * <p>生产实现是 {@link OnlineLyricProvider}（走已登记的公开曲库接口）；
 * {@link NoOnlineProvider} 是永远取不到词的占位源，留给单测固定「没有在线源」这条路径。
 */
public interface ILyricProvider {

    /**
     * 取词。
     *
     * @param title       歌名，非空
     * @param artist      歌手，未知时为空串
     * @param durationSec 时长（秒），0 表示未知
     * @return 按时间升序的歌词行；没找到返回 null（返回空列表同样按没找到处理）
     */
    List<LyricLine> fetch(String title, String artist, int durationSec);

    /** 源名，用于日志与界面标注歌词来源。 */
    String name();

    /**
     * 取词并报出「这次实际命中哪首歌」，供 {@link LyricFetcher} 用
     * {@link Match#score} 校验，避免把同名翻唱 / 伴奏当成目标曲目缓存下来。
     *
     * <p>默认实现把查询本身当作命中曲目，适用于「按歌名直取」的源；
     * 带检索环节的源（酷狗 / QQ / 网易）应覆写本方法，报出真实命中的候选曲目。
     *
     * @return 命中结果；没找到返回 null
     */
    default Hit fetchHit(String title, String artist, int durationSec) {
        List<LyricLine> lines = fetch(title, artist, durationSec);
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        return new Hit(lines, title, artist, durationSec);
    }

    /** 一次命中：歌词行 + 候选曲目元信息（元信息参与打分，可为空）。 */
    final class Hit {
        public final List<LyricLine> lines;
        public final String title;
        public final String artist;
        public final int durationSec;

        public Hit(List<LyricLine> lines, String title, String artist, int durationSec) {
            this.lines = lines;
            this.title = title;
            this.artist = artist;
            this.durationSec = durationSec;
        }
    }
}
