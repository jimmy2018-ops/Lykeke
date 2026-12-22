package com.lykeke.launcher.music;

/**
 * 歌词里的一个字（KRC / 增强 LRC 的「逐字时间戳」单位）。
 *
 * <p><b>为什么要有它</b>：逐字时间戳（{@code <起始,时长,0>}）原先在
 * {@link Lrc} 解析时被整段剥掉，只剩一行纯文本——
 * 于是歌词只能「整行擦除」，唱到哪个字看不出来。
 * 现在把它留下来，逐字擦除才有数据可依（界面规范.md §8.9.5）。
 *
 * <p><b>时间轴口径</b>：{@link #startMs} 是<b>绝对</b>毫秒，与
 * {@link LyricLine#timeMs} 同一时间轴（从歌的开头算起）。
 * 解析时把 LRC / KRC 里那个「相对本行起点」的偏移加上本行起点，
 * 换算这一步只在解析处做一次，别处一律拿绝对值。
 *
 * <p><b>分层</b>：纯数据，不碰任何 Android API。
 */
public final class LyricWord {

    /** 这个字在整行里的起始毫秒（绝对时间）。 */
    public final long startMs;
    /** 这个字的时长（毫秒）。 */
    public final long durMs;
    /** 这个字在整行正文（{@link LyricLine#text}）里的起始字符下标。 */
    public final int charStart;
    /** 这个字占几个字符。 */
    public final int charCount;

    /**
     * @param startMs   绝对起始毫秒
     * @param durMs     时长毫秒
     * @param charStart 在整行正文里的起始字符下标
     * @param charCount 占几个字符
     */
    public LyricWord(long startMs, long durMs, int charStart, int charCount) {
        this.startMs = startMs;
        this.durMs = durMs;
        this.charStart = charStart;
        this.charCount = charCount;
    }

    /** 这个字唱完的时刻（绝对毫秒）。 */
    public long endMs() {
        return startMs + durMs;
    }

    /** 这个字在整行正文里的结束字符下标（不含）。 */
    public int charEnd() {
        return charStart + charCount;
    }

    @Override
    public String toString() {
        return timeMs() + " " + charStart + "+" + charCount;
    }

    /** 形如 "19.2" 的时间文本（用于日志输出）。 */
    public String timeMs() {
        return String.format(java.util.Locale.US, "%.1fs", startMs / 1000.0);
    }
}
