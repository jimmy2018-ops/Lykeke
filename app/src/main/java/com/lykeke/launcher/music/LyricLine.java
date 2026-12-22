package com.lykeke.launcher.music;

import java.util.List;

/**
 * 一行歌词。
 *
 * <p><b>逐字时间表（{@link #words}）</b>：增强 LRC / KRC 里那种
 * {@code <起始,时长,0>字} 的逐字标注解析出来的字级时间表。
 * <ul>
 *   <li>为 {@code null} 表示<b>这一行没有逐字数据</b>——渲染退回整行擦除
 *       （{@link LyricWipeTextView#setProgress(float)}）；</li>
 *   <li>非空时 {@link LyricWord#startMs} 是<b>绝对</b>毫秒，与 {@link #timeMs} 同一时间轴。</li>
 * </ul>
 *
 * <p><b>为什么旧构造保留</b>：{@code LyricLine(long, String)} 是既有调用点
 * （测试、别的解析路径）正在用的签名，删掉就得连着改一片。逐字表是<b>加上去</b>的
 * 信息，不是替换——没有逐字数据的那一行照旧能用。
 */
public class LyricLine {

    /** 这一行的起始毫秒（绝对时间）。 */
    public final long timeMs;
    /** 这一行的纯文本（逐字时间戳已剥掉）。 */
    public final String text;
    /**
     * 字级时间表；{@code null} 表示没有逐字数据（渲染走整行擦除）。
     *
     * <p>不可变列表：解析出来之后不再改，免得渲染侧读到一半变了。
     */
    public final List<LyricWord> words;

    /**
     * 旧构造：只有行起点与纯文本（没有逐字数据）。
     *
     * @param timeMs 行起点（绝对毫秒）
     * @param text   纯文本
     */
    public LyricLine(long timeMs, String text) {
        this(timeMs, text, null);
    }

    /**
     * 全参构造。
     *
     * @param timeMs 行起点（绝对毫秒）
     * @param text   纯文本
     * @param words  字级时间表；{@code null} 表示没有逐字数据
     */
    public LyricLine(long timeMs, String text, List<LyricWord> words) {
        this.timeMs = timeMs;
        this.text = text;
        this.words = words;
    }

    /** 这一行有没有逐字数据。 */
    public boolean hasWords() {
        return words != null && !words.isEmpty();
    }

    /** 形如 "19.2" 的时间文本（用于日志输出）。 */
    public String timeText() {
        return String.format(java.util.Locale.US, "%.1fs", timeMs / 1000.0);
    }

    @Override
    public String toString() {
        return timeText() + " " + text;
    }
}
