package com.lykeke.launcher.music;

import android.os.Handler;

/**
 * 播放进度定时回调（domain 层，只管「按节拍问一句进度」，不管进度怎么算）。
 *
 * 而这段是一套自洽的小状态机——起表、到点回调、停表，三件事只互相依赖，
 * 与播放器、歌词、线程池都无关。抽出来控制器只剩「进度怎么取」这一个方法。
 *
 * 外部源没有真实值时一律回调 {@code (0, 0)}，页面读到 {@code durationMs <= 0} 就隐藏进度条。
 * API 19 上这是唯一诚实的做法，绝不拿估算值凑时长。
 */
public final class ProgressTicker {

    /** 一次进度回调。 */
    public interface Sink {
        /**
         * @param positionMs 当前位置毫秒
         * @param durationMs 总时长毫秒；≤0 表示「不知道」，页面据此隐藏进度条
         */
        void onProgress(int positionMs, int durationMs);
    }

    /** 进度取数来源：本机播放器或外部播放器，由调用方决定。 */
    public interface Source {
        /**
         * @return 长度为 2 的数组 {位置, 时长}；时长 ≤0 表示不知道
         */
        long[] read();
    }

    private final Handler handler;
    private final long intervalMs;
    private final Sink sink;
    private final Source source;
    private Runnable ticker;

    /**
     * @param handler    宿主线程的 Handler（通常是主线程）
     * @param intervalMs 回调间隔毫秒，必须 &gt; 0
     * @param sink       回调，null 时 {@link #start()} 什么都不做
     * @param source     取数来源，null 时按「不知道」处理
     */
    public ProgressTicker(Handler handler, long intervalMs, Sink sink, Source source) {
        this.handler = handler;
        this.intervalMs = intervalMs > 0 ? intervalMs : 500L;
        this.sink = sink;
        this.source = source;
    }

    /** 起表；已在跑则忽略（不会出现两个节拍叠在一起）。 */
    public void start() {
        if (ticker != null || handler == null || sink == null) {
            return;
        }
        ticker = new Runnable() {
            @Override
            public void run() {
                publish();
                handler.postDelayed(this, intervalMs);
            }
        };
        handler.postDelayed(ticker, intervalMs);
    }

    /** 停表；没在跑则无副作用。 */
    public void stop() {
        if (ticker != null) {
            handler.removeCallbacks(ticker);
            ticker = null;
        }
    }

    /** 一次回调。取不到真实时长就报 {@code (0, 0)}，不编造。 */
    void publish() {
        if (sink == null) {
            return;
        }
        long[] read = source == null ? null : source.read();
        if (read == null || read.length < 2 || read[0] < 0L || read[1] <= 0L) {
            sink.onProgress(0, 0);
            return;
        }
        sink.onProgress((int) Math.min(read[0], read[1]), (int) read[1]);
    }
}
