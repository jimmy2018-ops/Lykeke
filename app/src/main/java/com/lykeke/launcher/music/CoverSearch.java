package com.lykeke.launcher.music;

import android.os.Handler;
import android.os.Looper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 按「歌名 + 歌手」查封面地址（domain 层，{@link CoverLoader} 的前置一步）。
 *
 * <p>为什么需要这一步：桌面卡片与音乐全屏页拿到的是外部音乐应用的
 * {@link NowPlaying}，里面只有歌名 / 歌手，没有 {@link Song#coverUrl}。
 * 三源搜索里 coverUrl 本来就已填值，这里只是把它按需取回来。
 *
 * <p>三条约束：
 * <ol>
 *   <li><b>只查一次</b>：命中与未命中都进 32 条的记忆表，同一首歌不会反复联网；
 *       断网车机上失败一次后不再重试，避免每次切歌都等三个源超时。</li>
 *   <li><b>不抛异常</b>：源接口挂掉、无网络、解析异常一律回落空串，
 *       调用方据此显示占位图。</li>
 *   <li><b>不碰界面</b>：只回调一个 URL 字符串，主线程由调用方自己切。</li>
 * </ol>
 *
 * <p>分层：本类只调 {@link Music#searchBest}（同属 music 包），不碰存储、不碰 View。
 */
public final class CoverSearch {

    /** 记忆表容量：够覆盖一次行程里听过的歌，又不至于长期占内存。 */
    static final int MEMO_SIZE = 32;

    /** 每个源只取 1 条：封面只需要一个地址，多取纯属浪费流量。 */
    private static final int PER_SOURCE = 1;

    /** 查询结果回调；没查到也会回调一次空串，调用方不必再设超时。 */
    public interface Callback {
        /**
         * @param coverUrl 封面地址；空串表示这首查不到封面
         */
        void onResolved(String coverUrl);
    }

    /** 访问序 LRU：最近查过的排后面，超限从队首淘汰。 */
    private static final Map<String, String> MEMO =
            new LinkedHashMap<String, String>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MEMO_SIZE;
                }
            };

    private static volatile ExecutorService io;

    private CoverSearch() {
    }

    /**
     * 查封面地址；必须在主线程调用，结果也回主线程。
     *
     * @param title  歌名，可为 null / 空（此时直接回调空串）
     * @param artist 歌手，可为 null / 空（只按歌名查）
     * @param cb     回调，可为 null（只查不用）
     */
    public static void resolve(final String title, final String artist, final Callback cb) {
        final String key = memoKey(title, artist);
        if (key.isEmpty()) {
            if (cb != null) {
                cb.onResolved("");
            }
            return;
        }
        String cached = memoGet(key);
        if (cached != null) {
            if (cb != null) {
                cb.onResolved(cached);
            }
            return;
        }
        executor().execute(new Runnable() {
            @Override
            public void run() {
                final String url = search(title, artist);
                memoPut(key, url);
                if (cb == null) {
                    return;
                }
                Handler handler = mainHandler();
                if (handler == null) {
                    cb.onResolved(url);
                    return;
                }
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResolved(url);
                    }
                });
            }
        });
    }

    /** 记忆表键：歌名 + 歌手归一化，空歌名返回空串（表示无从查起）。 */
    static String memoKey(String title, String artist) {
        String t = Match.normalize(Match.clean(title));
        if (t.isEmpty()) {
            return "";
        }
        return t + "|" + Match.normalize(Match.cleanArtist(artist));
    }

    /** 三源择优取第一条带封面地址的命中；任何异常都回落空串。 */
    static String search(String title, String artist) {
        try {
            List<Song> songs = Music.searchBest(title, artist, PER_SOURCE);
            for (Song song : songs) {
                if (song != null && song.coverUrl != null && !song.coverUrl.trim().isEmpty()) {
                    return song.coverUrl.trim();
                }
            }
            return "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** 清空记忆表（切源 / 退出页面时可用；单测也靠它隔离用例）。 */
    static void clearMemo() {
        synchronized (MEMO) {
            MEMO.clear();
        }
    }

    private static String memoGet(String key) {
        synchronized (MEMO) {
            return MEMO.get(key);
        }
    }

    private static void memoPut(String key, String url) {
        synchronized (MEMO) {
            MEMO.put(key, url == null ? "" : url);
        }
    }

    private static ExecutorService executor() {
        if (io == null) {
            synchronized (CoverSearch.class) {
                if (io == null) {
                    io = Executors.newSingleThreadExecutor(new ThreadFactory() {
                        @Override
                        public Thread newThread(Runnable r) {
                            Thread thread = new Thread(r, "lykeke-cover-search");
                            thread.setPriority(Thread.MIN_PRIORITY + 2);
                            return thread;
                        }
                    });
                }
            }
        }
        return io;
    }

    /** 主线程 Handler；没有 Looper（纯 JVM 单测）时返回 null，由调用方就地回调。 */
    private static Handler mainHandler() {
        Looper looper = Looper.getMainLooper();
        return looper == null ? null : new Handler(looper);
    }
}
