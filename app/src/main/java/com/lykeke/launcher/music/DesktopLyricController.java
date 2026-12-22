package com.lykeke.launcher.music;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 桌面音乐磁贴的歌词行（domain 层）。
 *
 * <p>把「当前在播什么 → 取词 → 跟着时间走」收在一处，磁贴只负责把回调结果画出来。
 * 歌词不再需要占一个独立页面：桌面磁贴上就有一行滚动歌词，点开全屏页才看三行大歌词。
 *
 * <p><b>取词</b>沿用 {@link LyricFetcher} 的三级顺序（音频边车 → 本地缓存 → 在线），
 * 与音乐全屏页同一份实现，不另写一套。
 *
 * <p><b>进度</b>来自 {@link LyricClock}：外部音乐应用的播放进度拿不到，
 * 只能从「首次看到这首歌」起按真实时间估算，暂停冻结。这是客观限制，
 * 界面在拿不到歌词时明确显示「暂无歌词」，不编造内容。
 *
 * <p><b>老车机</b>：只有「有歌词 + 在播 + 磁贴可见」三者同时成立才起 500ms 定时器，
 * 其余情况一律停表，不空转；磁贴不可见走 {@link #setActive(boolean)} 冻结而不是清空，
 * 切走模式再回来歌词仍停在第几句，不会从头重放。
 */
public class DesktopLyricController {

    /** 歌词行刷新间隔：与全屏页同一档，肉眼跟得上又不占 CPU。 */
    public static final long TICK_INTERVAL_MS = 500L;

    /**
     *
     * <p>取 2 是因为第一页全屏歌词舞台（{@code LyricStageView}）在 600dp 高的车机屏上
     * 正好排下「上 2 行 + 当前行 + 下 2 行」五档字号，再多一行就没有字号递减的余地。
     *
     * {@link LyricStageMode#RADIUS_COMPACT}，运行期经 {@link #setWindowRadius(int)} 切换；
     * 常量本身不变（既有单测与 {@code LyricStageView.rowCount()} 都以它为准）。
     */
    public static final int WINDOW_RADIUS = LyricStageMode.RADIUS_EXPANDED;

    /** 歌词回调，全部在主线程。 */
    public interface Listener {
        /**
         * 当前歌词行。
         *
         * @param text     当前行文本；没有歌词时为空串
         * @param progress 本行擦除进度 0~1
         * @param hasLyric 是否取到了歌词
         */
        void onLyricLine(String text, float progress, boolean hasLyric);
    }

    private final LyricFetcher fetcher;
    private final LyricClock clock = new LyricClock();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            emit();
            main.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    private List<LyricLine> lines = Collections.emptyList();
    private Listener listener;
    private LyricWindowListener windowListener;
    private String trackTitle;
    private String trackArtist;
    /** 曲目是否在播（磁贴隐藏时也记着，回来才知道该不该接着走）。 */
    private boolean trackPlaying;
    private boolean ticking;
    private boolean active = true;
    private boolean closed;
    /** 取词请求序号：切歌后晚到的旧结果直接丢弃。 */
    private int request;
    /** 上一次上报有没有歌词，用来跳过无变化的重复回调。 */
    private boolean emittedHasLyric;

    /**
     *
     * <p>默认等于 {@link #WINDOW_RADIUS}（展开态），所以在没人调
     */
    private int windowRadius = WINDOW_RADIUS;

    public DesktopLyricController(Context context) {
        this.fetcher = new LyricFetcher(context.getApplicationContext());
    }

    /** 注册回调；传 null 等价于停止上报。 */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /**
     *
     * <p>与 {@link #setListener(Listener)} 是两条独立的订阅：音乐磁贴要单行，
     * 全屏歌词舞台要五行窗口，两者同时存在、互不遮挡。
     *
     * <p><b>不加定时器</b>：分发与既有 {@link Listener#onLyricLine} 同一个 tick，
     * 老车机上不多一块表。
     *
     * @param listener 窗口回调；null 表示摘掉
     */
    public void setWindowListener(LyricWindowListener listener) {
        this.windowListener = listener;
    }

    /**
     * 跟随一首歌。歌名与歌手都没变时只更新播放态，不重新取词。
     *
     * @param title   歌名，可为空（空表示当前没有在播的歌）
     * @param artist  歌手，可为空
     * @param playing 是否正在播放
     */
    public void track(String title, String artist, boolean playing) {
        if (closed) {
            return;
        }
        String safeTitle = title == null ? "" : title.trim();
        String safeArtist = artist == null ? "" : artist.trim();
        if (safeTitle.isEmpty()) {
            clear();
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean sameTrack = safeTitle.equals(trackTitle) && safeArtist.equals(trackArtist);
        trackPlaying = playing;
        if (!sameTrack) {
            trackTitle = safeTitle;
            trackArtist = safeArtist;
            lines = Collections.emptyList();
            clock.reset(now);
            emit();
            fetch(safeTitle, safeArtist);
        }
        clock.setRunning(playing && active, now);
        syncTicker();
        emit();
    }

    /**
     * 磁贴可见性变化。
     *
     * <p>不可见时冻结计时并停表（不空转），可见时接着走——不清空歌词，
     * 否则切一次模式回来歌词就从头重放了。
     *
     * @param active true 表示磁贴可见、歌词该跟着走
     */
    public void setActive(boolean active) {
        if (closed || this.active == active) {
            return;
        }
        this.active = active;
        clock.setRunning(active && trackPlaying, SystemClock.uptimeMillis());
        syncTicker();
        if (active) {
            emit();
        }
    }

    /** 当前没有在播的歌：清空歌词并停表。 */
    public void clear() {
        trackTitle = null;
        trackArtist = null;
        trackPlaying = false;
        lines = Collections.emptyList();
        clock.reset(SystemClock.uptimeMillis());
        stopTicking();
        emit();
    }

    /** 释放线程与定时器。可重复调用。 */
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        stopTicking();
        listener = null;
        lines = Collections.emptyList();
        fetcher.close();
    }

    // ---------------- 内部 ----------------

    /** 后台取词，结果回主线程；过期请求丢弃。 */
    private void fetch(String title, String artist) {
        final int ticket = ++request;
        try {
            fetcher.loadAsync(null, title, artist, 0, new LyricFetcher.Callback() {
                @Override
                public void onResult(LyricFetcher.Result result) {
                    apply(ticket, result);
                }
            });
        } catch (RuntimeException closedExecutor) {
            apply(ticket, null);
        }
    }

    private void apply(int ticket, LyricFetcher.Result result) {
        if (closed || ticket != request) {
            return;
        }
        List<LyricLine> got = result == null ? null : result.lines;
        lines = got == null ? Collections.<LyricLine>emptyList() : got;
        emit();
        syncTicker();       // 没取到词就不空转，界面停在「暂无歌词」
    }

    /**
     * 算当前行并上报。
     *
     * <p>同一句歌词每 500ms 会重报一次擦除进度——{@code LyricWipeTextView} 自己会跳过
     * 未变化的进度，所以这里不必再判重；只在「有词 / 没词」切换时才多改一次文字。
     *
     * （{@link LyricWindowListener}）。两条订阅各自判空，没有订阅方的那条是空操作，
     * <b>不额外起定时器</b>。
     */
    private void emit() {
        emitLine();
        emitWindow();
    }

    private void emitLine() {
        if (closed || listener == null) {
            return;
        }
        if (lines.isEmpty()) {
            if (emittedHasLyric) {
                emittedHasLyric = false;
                listener.onLyricLine("", 0f, false);
            }
            return;
        }
        long positionMs = clock.positionMs(SystemClock.uptimeMillis());
        int index = LyricTimeline.indexOf(lines, positionMs);
        emittedHasLyric = true;
        listener.onLyricLine(LyricTimeline.textAt(lines, index),
                LyricTimeline.progressOf(lines, index, positionMs), true);
    }

    /** 邻行窗口上报：没人订阅时直接返回，不计算、不分配列表。 */
    private void emitWindow() {
        if (closed || windowListener == null) {
            return;
        }
        if (lines.isEmpty()) {
            windowListener.onLyricWindow(Collections.<String>emptyList(), -1, 0f, false);
            return;
        }
        long positionMs = clock.positionMs(SystemClock.uptimeMillis());
        int index = LyricTimeline.indexOf(lines, positionMs);
        List<String> texts = textsOf(lines);
        int start = windowStart(texts.size(), index, windowRadius);
        windowListener.onLyricWindow(windowOf(texts, index, windowRadius),
                index - start, LyricTimeline.progressOf(lines, index, positionMs), true);
    }

    /**
     *
     * <p><b>只改「取几行」，不碰任何索引</b>：当前行每次 tick 由
     * {@link LyricTimeline#indexOf} 从播放位置现算，本方法不动它、也不打断播放时钟，
     * 所以切换形态不会让歌词跳行或丢行。
     *
     * <p>换完立刻重发一次窗口，用户按下切换键当场就看到变化，不必等下一个 500ms tick。
     *
     * @param radius 新的邻行半径；负数按 0 处理（只显示当前行）
     */
    public void setWindowRadius(int radius) {
        this.windowRadius = Math.max(0, radius);
        emitWindow();
    }

    /** 当前邻行半径（{@link #WINDOW_RADIUS} 或紧凑态的 1）。 */
    public int windowRadius() {
        return windowRadius;
    }

    /**
     * 按当前行下标与半径取窗口；all 为 null/空、current 越界时返回空列表。
     *
     * <p>夹边语义：窗口不越界、不补空行，{@code all.size() < 2*radius+1} 时就返回整个列表。
     * 返回的是歌词<b>文本串</b>列表（从内部 {@link LyricLine} 取 {@code text}），不是行对象。
     *
     * @param all     全部歌词文本，可为 null
     * @param current 当前行下标，越界返回空列表
     * @param radius  上下各取几行；负数按 0 处理
     * @return 以当前行为中心的窗口，顺序即显示顺序；不会返回 null
     */
    public static List<String> windowOf(List<String> all, int current, int radius) {
        if (all == null || all.isEmpty() || current < 0 || current >= all.size()) {
            return Collections.emptyList();
        }
        int safeRadius = Math.max(0, radius);
        int start = windowStart(all.size(), current, safeRadius);
        int end = Math.min(all.size(), start + 2 * safeRadius + 1);
        return new ArrayList<String>(all.subList(start, end));
    }

    /**
     * 窗口起点：先按「当前行居中」算，再整体夹回 {@code [0, size-windowSize]}。
     *
     * <p>先夹边界再截取，才不会出现「用负下标 subList」或「尾部被截掉却仍居中」两种偏差。
     *
     * @param total   总行数
     * @param current 当前行下标
     * @param radius  窗口半径
     * @return 窗口起点（下标对 subList 合法）
     */
    private static int windowStart(int total, int current, int radius) {
        int last = total - (2 * radius + 1);
        int start = Math.min(current - radius, last);
        return Math.max(0, start);
    }

    /** 歌词行 → 文本串列表（空行给空串，界面无需再判 null）。 */
    private static List<String> textsOf(List<LyricLine> all) {
        List<String> texts = new ArrayList<String>(all.size());
        for (LyricLine line : all) {
            texts.add(line == null || line.text == null ? "" : line.text);
        }
        return texts;
    }

    /** 该不该转表：有歌词、在播、磁贴可见，三者同时成立才起定时器。 */
    private void syncTicker() {
        if (!closed && active && trackPlaying && !lines.isEmpty()) {
            startTicking();
        } else {
            stopTicking();
        }
    }

    private void startTicking() {
        if (ticking || closed) {
            return;
        }
        ticking = true;
        main.removeCallbacks(ticker);
        main.postDelayed(ticker, TICK_INTERVAL_MS);
    }

    private void stopTicking() {
        if (!ticking) {
            return;
        }
        ticking = false;
        main.removeCallbacks(ticker);
    }
}
