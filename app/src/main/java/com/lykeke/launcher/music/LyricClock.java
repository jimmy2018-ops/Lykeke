package com.lykeke.launcher.music;

/**
 * 播放位置时钟（纯 Java，零 Android 依赖）。
 *
 * <p>桌面磁贴的歌词行要跟着当前曲目走，位置来源有两个：
 * <ol>
 *   <li><b>真实进度</b>：API 21 起 {@link MusicSessionTracker} 从系统媒体会话读到
 *       {@code PlaybackState.getPosition()}，经 {@link NowPlaying#setRealPosition(long)}
 *       落到这里。播放中位置会随真实时间往前推，暂停就停住——播放器给的是「上次上报时的位置」，
 *       不是实时的，所以仍要按 {@code uptimeMillis} 补上这一段间隔。</li>
 *   <li><b>估算</b>：拿不到真实进度（API 19 车机、播放器不报位置、会话刚断）时，
 *       从「首次看到这首歌」起按真实时间累计，暂停冻结、继续接着走。</li>
 * </ol>
 *
 * <p>真实进度优先且一旦拿到就不再回退到估算：估算的锚点可能从歌中间才开始，
 * 两者混用会让歌词来回跳。只有切歌 / 会话销毁（{@link #reset(long)} 或
 * {@link NowPlaying#clearRealPosition()}）才回到估算。
 *
 * <p>用 {@code uptimeMillis} 口径（调用方传入），不读系统时钟，避免用户改时间导致跳变。
 */
public final class LyricClock {

    /** 本段播放开始前已累计的位置（毫秒）。 */
    private long baseMs;

    /** 本段播放开始的时刻（调用方的时间口径，毫秒）。 */
    private long startedAtMs;

    private boolean running;

    /** 上一帧真实位置，用来识别播放器是否换了新的上报（跳转 / 重播）。 */
    private long lastRealMs = NowPlaying.NO_POSITION;

    /** 上一帧真实播放态；暂停→继续时位置可能一模一样，必须靠它重新立锚点。 */
    private boolean lastRealPlaying;

    /** 归零并重新计时：切歌时调用。真实进度的识别锚点也一并清掉。 */
    public void reset(long nowMs) {
        baseMs = 0L;
        startedAtMs = nowMs;
        running = false;
        lastRealMs = NowPlaying.NO_POSITION;
        lastRealPlaying = false;
    }

    /**
     * 切换播放/暂停。状态没变时什么都不做，避免反复重置锚点。
     *
     * @param playing 是否正在播放
     * @param nowMs   当前时刻
     */
    public void setRunning(boolean playing, long nowMs) {
        if (running == playing) {
            return;
        }
        if (playing) {
            startedAtMs = nowMs;
        } else {
            baseMs = positionMs(nowMs);
        }
        running = playing;
    }

    /**
     * 当前播放位置（毫秒），恒非负。
     *
     * <p>有真实进度就用真实进度：播放中按 {@code nowMs} 往前补，暂停停在播放器报的位置。
     * 没有真实进度才退回估算。
     *
     * @param nowMs 当前时刻
     */
    public long positionMs(long nowMs) {
        long real = NowPlaying.realPositionMs();
        if (real >= 0L) {
            return realPosition(real, nowMs);
        }
        if (!running) {
            return baseMs;
        }
        long elapsed = nowMs - startedAtMs;
        return baseMs + Math.max(0L, elapsed);
    }

    /**
     * 把播放器报来的位置换算到当前时刻。
     *
     * <p>播放器只在状态变化时才上报位置，两次上报之间要自己补间隔。这里不用
     * {@code PlaybackState.getLastPositionUpdateTime()}——那是 {@code elapsedRealtime}
     * 口径，和调用方传进来的 {@code uptimeMillis} 混用会算错；改为记住「这次上报是
     * 什么时候收到的」，用同一口径往后推。位置或播放态任一变化就换锚点：
     * 拖进度条、重播、跳转都会产生新位置，暂停后继续则位置相同、只有播放态变。
     *
     * @param real  播放器报来的位置
     * @param nowMs 当前时刻
     */
    private long realPosition(long real, long nowMs) {
        boolean playing = NowPlaying.realPlaying();
        if (real != lastRealMs || playing != lastRealPlaying) {
            lastRealMs = real;
            lastRealPlaying = playing;
            startedAtMs = nowMs;
        }
        if (!playing) {
            return real;
        }
        return real + Math.max(0L, nowMs - startedAtMs);
    }

    /** 是否在走时。 */
    public boolean isRunning() {
        return running;
    }

    /** 当前用的是不是真实进度（界面调试与单测用）。 */
    public boolean usingRealPosition() {
        return NowPlaying.hasRealPosition();
    }
}
