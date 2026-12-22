package com.lykeke.launcher.music;

import android.os.Handler;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 歌词取词的调度器（业务领域层）：把「跑哪一路取词」与「什么时候落地」分开。
 *
 * <i>清列表 → 递增序号 → 丢进线程池 → 回主线程判序号 → 落地</i> 代码
 * （本地边车取词、云盘在线取词，各两处调用点）。四份一样的代码就是四处漏水点：
 * 少写一次序号判断，快切歌时就会把上一首的歌词贴到下一首上。
 *
 * <p><b>过期丢弃</b>：每次取词递增 {@link #request}，回主线程时序号对不上就整包丢掉。
 * 序号是<b>单增</b>的，所以"更早发出的结果"永远不会覆盖"更晚发出的结果"。
 *
 * <p><b>关页安全</b>：线程池已关闭（页面关了）时不抛异常，直接按空歌词落地；
 * 晚到的结果在 {@link #close()} 之后一律丢弃。
 */
final class LyricRequestQueue {

    /** 结果出口（主线程回调）。 */
    interface Sink {
        /**
         * 歌词就绪（可能为空表）。
         *
         * @param lines 歌词行；永不为 null
         */
        void onLyric(List<LyricLine> lines);
    }

    /** 一次取词作业：跑在 IO 线程上，返回值即歌词。 */
    private interface Job {
        List<LyricLine> run();
    }

    private final ExecutorService io;
    private final Handler main;
    private final Sink sink;
    private int request;
    private boolean closed;

    /**
     * @param io   单线程池（由控制器拥有，本类只提交不关闭）
     * @param main 主线程 Handler
     * @param sink 结果出口
     */
    LyricRequestQueue(ExecutorService io, Handler main, Sink sink) {
        this.io = io;
        this.main = main;
        this.sink = sink;
    }

    /**
     * 清掉当前歌词并作废在途请求（换歌 / 换源时调）。
     *
     * <p>为什么先清再取：清空是同步的，界面立刻变空；取词回来才填上。
     * 不先清的话，慢网络下会看着新歌名配着上一首的歌词。
     */
    void clear() {
        request++;
        sink.onLyric(Collections.<LyricLine>emptyList());
    }

    /**
     * 提交一次取词。
     *
     * @param job 取词作业
     */
    void submit(final Job job) {
        if (closed) {
            return;
        }
        final int ticket = ++request;
        try {
            io.execute(new Runnable() {
                @Override
                public void run() {
                    final List<LyricLine> read = job.run();
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            deliver(ticket, read);
                        }
                    });
                }
            });
        } catch (RuntimeException closedExecutor) {
            deliver(ticket, Collections.<LyricLine>emptyList());
        }
    }

    /**
     * 提交本地文件的取词作业（走「边车 → 缓存 → 在线」三级）。
     *
     * @param fetcher 取词器
     * @param song    本地曲目
     */
    void submitLocal(final LyricFetcher fetcher, final LocalSong song) {
        submit(new Job() {
            @Override
            public List<LyricLine> run() {
                return fetchQuietly(fetcher, song);
            }
        });
    }

    /**
     * 提交云盘条目的取词作业（只有在线检索一条路：云端文件没有本地边车）。
     *
     * @param fetcher 取词器
     * @param entry   云盘条目
     */
    void submitCloud(final LyricFetcher fetcher, final com.lykeke.launcher.cloud.CloudEntry entry) {
        submit(new Job() {
            @Override
            public List<LyricLine> run() {
                return fetchOnlineQuietly(fetcher,
                        CloudSongName.titleOf(entry.name),
                        CloudSongName.artistOf(entry.name));
            }
        });
    }

    /** 关闭：作废在途请求，之后的结果一律丢弃。可重复调用。 */
    void close() {
        closed = true;
        request++;
    }

    // ---------------- 内部 ----------------

    /** 落地一次取词结果；过期（切歌 / 切源 / 关页）直接丢弃。 */
    private void deliver(int ticket, List<LyricLine> read) {
        if (closed || ticket != request) {
            return;
        }
        sink.onLyric(read == null ? Collections.<LyricLine>emptyList() : read);
    }

    /** 三级取词；任何意外都退化成空列表（界面走「无歌词」降级路径）。 */
    private static List<LyricLine> fetchQuietly(LyricFetcher fetcher, LocalSong song) {
        try {
            return fetcher.load(song.path, song.title, song.artist, song.durationSec()).lines;
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    /** 在线检索；任何意外都退化成空列表。 */
    private static List<LyricLine> fetchOnlineQuietly(LyricFetcher fetcher,
                                                      String title, String artist) {
        try {
            return fetcher.loadOnline(title, artist, 0).lines;
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }
}
