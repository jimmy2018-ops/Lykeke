package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 逐字时间戳（{@code <起始,时长,0>}）的解析（纯 JVM，不碰 Android API）。
 *
 * <p><b>为什么单独成类</b>：这段逻辑要能在 JVM 上直接单测，
 * 而 {@link Lrc} 是解析器（还管着时间标签、元信息、制作人员行），
 * 混在一起两边都测不干净。
 *
 * <p><b>格式</b>：{@code <a,b,0>字<b,b,0>字…}
 * <ul>
 *   <li>{@code a} = 这个字相对<b>本行起点</b>的毫秒偏移；</li>
 *   <li>{@code b} = 这个字的时长。</li>
 * </ul>
 * 「相对本行起点」是 KRC 的写法（{@code [行起点,行时长]} 后面跟一串相对偏移），
 * 增强 LRC 里那种绝对时间戳的写法（{@code <00:12.00>}）格式不同，不走这里。
 *
 * <p><b>不变量</b>：字级表必须<b>盖满整行正文</b>——
 * 否则「哪些字该亮」就有洞（洞里的字永远不亮）。
 * 盖不满就整份丢掉（{@link Body#words} 为 null），
 * 渲染退回整行擦除（见 {@link LyricWipeTextView#setProgress(float)}），
 * 宁可粗一点也不能缺一块。
 */
final class LyricWordParser {

    /** 逐字时间戳 {@code <起始,时长,0>}。 */
    private static final Pattern WORD_SPAN = Pattern.compile("<(\\d+),(\\d+),(\\d+)>");

    /**
     * <b>任何</b>尖括号标记（{@code <...>}）。
     *
     * <p><b>为什么要单独一条</b>：{@link #WORD_SPAN} 只认三个字段的完整写法。
     * 真实歌词里有的是残缺的（{@code <1000>}、{@code <0,500>}）——
     * 它们不是逐字时间戳，但也<b>绝不是歌词</b>。
     * 只用 {@link #WORD_SPAN} 剥的话，这些残缺标记会原样漏到屏上
     * （用户看到「今天<1000>」）。
     *
     * <p>所以纯文本那一路要按<b>形状</b>剥（尖括号包住的一段），
     * 字级表那一路仍按 {@link #WORD_SPAN} 认（有完整三字段才算一条时间戳）。
     */
    private static final Pattern ANY_SPAN = Pattern.compile("<[^<>]*>");

    private LyricWordParser() {
    }

    /**
     * 一行正文解析出来的两样东西：纯文本 + 字级时间戳表。
     *
     * <p>没有逐字时间戳时 {@link #words} 为 null（不是空表——
     * 空表与「没有」在渲染侧是同一个意思，但 null 更明确）。
     */
    static final class Body {

        /** 这一行的纯文本（逐字时间戳已剥掉，两端已去空白）。 */
        final String text;
        /** 字级时间戳表；null 表示这一行没有逐字数据。相对本行起点的偏移。 */
        final List<LyricWord> words;

        Body(String text, List<LyricWord> words) {
            this.text = text;
            this.words = words;
        }
    }

    /**
     * 解析一行正文里的逐字时间戳。
     *
     * @param raw 剥掉行首时间标签之后的原文（可能带 {@code <a,b,0>}）
     * @return 纯文本 + 字级表；解析不出就只给纯文本
     */
    static Body parse(String raw) {
        if (raw == null || raw.isEmpty()) {
            return new Body("", null);
        }
        List<Chunk> chunks = split(raw);
        if (chunks == null) {
            // 没有可用的逐字数据：正文剥掉标记字符后照旧给纯文本。
            //
            // **为什么要在这里也剥一遍**：split 返回 null 有两种情形——
            // ① 压根没有时间戳（剥不剥都一样）；
            // ② 第一个时间戳之前就有实打实的文字（那段没有时间，给不了字级表）。
            // ② 若不剥，屏上会直接出现 `<0,500,0>` 这种标记——
            // 那是把原文的内部结构漏给了用户看。
            //
            // 剥的时候按**形状**剥（ANY_SPAN）：残缺标记（`<1000>`）同样不是歌词，
            // 只按 WORD_SPAN 剥的话它会原样漏到屏上。
            return new Body(ANY_SPAN.matcher(raw).replaceAll("").trim(), null);
        }
        return assemble(chunks);
    }

    /** 一段带时间戳的文字。 */
    private static final class Chunk {

        /** 相对本行起点的起始毫秒。 */
        final long relStart;
        /** 时长毫秒。 */
        final long relDur;
        /** 这一段文字（标记已剥掉）。 */
        final String text;
        /** 这一段<b>原本</b>一个字都没有（只有标记）：时间轴有洞。 */
        final boolean empty;

        Chunk(long relStart, long relDur, String text, boolean empty) {
            this.relStart = relStart;
            this.relDur = relDur;
            this.text = text;
            this.empty = empty;
        }
    }

    /**
     * 把原文按逐字时间戳切成若干段。
     *
     * <p><b>「洞」是什么</b>：一个时间戳后面<b>一个字都没有</b>
     * （{@code <0,500,0><500,500,0>今天} 里的第一个标记）。
     * 那条时间戳对应的词不知去向，于是后面那段时间轴会整体错位——
     * 「今天」被算到 500ms 才开始，而真实是 0ms。
     * 这种表<b>不可信</b>，整份丢掉（见 {@link #assemble}）。
     *
     * <p><b>末尾那一段不算洞</b>：{@code <0,500,0>今天<1000,500,0>} 这种
     * 行尾多挂一个时间戳，是真实歌词里常见的写法（那一行本来就在这儿唱完了）。
     * 它不影响前面那些字的时刻，只是末尾多一条没人唱的时间戳。
     *
     * @return null 表示原文里没有逐字时间戳
     */
    private static List<Chunk> split(String raw) {
        List<Chunk> chunks = new ArrayList<Chunk>();
        Matcher m = WORD_SPAN.matcher(raw);
        int textStart = 0;
        long relStart = 0;
        long relDur = 0;
        boolean seen = false;
        while (m.find()) {
            String chunk = raw.substring(textStart, m.start());
            if (seen) {
                // 这一段对应上一个时间戳：它后面一个字都没有 → 时间轴有洞
                chunks.add(new Chunk(relStart, relDur, clean(chunk), chunk.isEmpty()));
            } else if (!chunk.trim().isEmpty()) {
                // 第一个时间戳之前就有实打实的文字：那段没有时间，不给时间戳
                return null;
            }
            relStart = toLong(m.group(1));
            relDur = toLong(m.group(2));
            textStart = m.end();
            seen = true;
        }
        if (!seen) {
            return null;
        }
        String tail = raw.substring(textStart);
        chunks.add(new Chunk(relStart, relDur, clean(tail), false));
        return chunks;
    }

    /**
     * 把一段文字里的标记字符剥掉（按形状剥，残缺标记也剥）。
     *
     * <p><b>为什么字级表那一路也要剥</b>：一段文字里可能混着残缺标记
     * （{@code <1000>} 这种）。它不是歌词，不该出现在屏上；
     * 但它也不是完整的时间戳，给不了字级表——剥掉就对了。
     */
    private static String clean(String text) {
        return ANY_SPAN.matcher(text).replaceAll("");
    }

    /**
     * 把分段拼回「纯文本 + 字级表」。
     *
     * <p>字符下标算的是<b>纯文本</b>里的位置（不是原文里的位置——
     * 原文里还夹着 {@code <a,b,0>} 那几个标记字符）。
     *
     * <p><b>盖不满整行怎么办</b>：{@link #covers} 判的是「字级表有没有漏字」——
     * 只要有一段文字不属于任何一个字级表，就整份丢掉（退回整行擦除）。
     * 漏掉的字会永远不亮，那是屏上一个洞。
     */
    private static Body assemble(List<Chunk> chunks) {
        String all = plainText(chunks);
        int lead = leadingWhitespace(all);
        String text = all.substring(lead, trailingCut(all, lead));
        List<LyricWord> words = hasHole(chunks)
                ? null : buildWords(chunks, text, lead);
        if (words == null || !covers(words, text)) {
            // 字级表盖不满整行（格式怪）：宁可不给，退回整行擦除
            return new Body(text, null);
        }
        return new Body(text, words);
    }

    /** 有一段是「只有时间戳、没有字」吗：有就说明时间轴有洞。 */
    private static boolean hasHole(List<Chunk> chunks) {
        for (Chunk chunk : chunks) {
            if (chunk.empty) {
                return true;
            }
        }
        return false;
    }

    /** 纯文本：各段文字接起来（标记已剥掉）。 */
    private static String plainText(List<Chunk> chunks) {
        StringBuilder builder = new StringBuilder();
        for (Chunk chunk : chunks) {
            if (!chunk.empty) {
                builder.append(chunk.text);
            }
        }
        return builder.toString();
    }

    /** 前导空白有几个。 */
    private static int leadingWhitespace(String text) {
        int lead = 0;
        while (lead < text.length() && Character.isWhitespace(text.charAt(lead))) {
            lead++;
        }
        return lead;
    }

    /** 尾部空白的结束下标（不含尾部空白）。 */
    private static int trailingCut(String text, int lead) {
        int end = text.length();
        while (end > lead && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        return end;
    }

    /**
     * 字级表：每段文字对应一个字级表项，字符下标落在<b>纯文本</b>里。
     *
     * @param chunks 分段
     * @param text   纯文本（已去两端空白）
     * @param lead   被去掉的<b>前导</b>空白数（字符下标要减掉它）
     * @return 字级表；空段不产出项
     */
    private static List<LyricWord> buildWords(List<Chunk> chunks, String text, int lead) {
        List<LyricWord> words = new ArrayList<LyricWord>();
        int offset = 0;
        for (Chunk chunk : chunks) {
            if (chunk.empty) {
                continue;
            }
            int start = Math.max(0, offset - lead);
            int stop = Math.min(text.length(), offset + chunk.text.length() - lead);
            offset += chunk.text.length();
            if (stop <= start) {
                continue;
            }
            words.add(new LyricWord(chunk.relStart, chunk.relDur, start, stop - start));
        }
        return words;
    }

    /**
     * 字级表的字加起来是否正好是整行正文。
     *
     * <p><b>判据是「拼回去的字与原文逐字相同」</b>，不是「长度相同」：
     * 长度相同但中间跳了一段（那段没有时间戳）的情况，
     * 拼回去的字与原文对不上——那一段就是永远不亮的洞。
     *
     * <p><b>为什么要连位置一起比</b>：光比长度会放过「跳段」的情形：
     * 原文「今天我你」（4 字）与字级表「今天」（2 字）长度不同，
     * 但原文「今天你你」与字级表「今天我」长度相同却跳了位置——
     * 比对逐字内容才抓得住。
     */
    private static boolean covers(List<LyricWord> words, String text) {
        if (words.isEmpty()) {
            return false;
        }
        StringBuilder joined = new StringBuilder();
        int cursor = 0;
        for (LyricWord word : words) {
            // 字级表必须是连续覆盖：从上一个字的末尾接着往下，不许跳
            if (word.charStart != cursor) {
                return false;
            }
            int stop = Math.min(word.charEnd(), text.length());
            joined.append(text, word.charStart, stop);
            cursor = stop;
        }
        return joined.length() == text.length() && joined.toString().equals(text);
    }

    /** 数字解析；不认得就当 0（宁可少亮一个字，也不要整行崩）。 */
    private static long toLong(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /**
     * 把「相对本行起点」的偏移换算成<b>绝对</b>毫秒。
     *
     * <p><b>为什么要这一步</b>：{@code <a,b,0>} 里的 {@code a} 是相对本行起点的偏移
     * （KRC 的写法），而 {@link LyricWord#startMs} 的口径是绝对时间
     * ——与 {@link LyricLine#timeMs} 同一时间轴。渲染侧只认绝对值，
     * 换算只在解析处做一次，别处一律拿绝对值。
     *
     * <p><b>为什么不在解析时直接算</b>：一行可能带<b>多个</b>时间标签
     * （{@code [00:10.00][01:20.00]同一句词}），同一份字级表要配到不同起点上——
     * 起点不同，换算结果就不同。所以解析时保留相对值，由调用方按行起点换算。
     *
     * @param words    相对本行起点的字级表；可为 null
     * @param lineMs   本行起点（绝对毫秒）
     * @return 绝对时间的字级表；{@code words} 为 null 时返回 null
     */
    static List<LyricWord> toAbsolute(List<LyricWord> words, long lineMs) {
        if (words == null || words.isEmpty()) {
            return null;
        }
        List<LyricWord> out = new ArrayList<LyricWord>(words.size());
        for (LyricWord word : words) {
            if (word == null) {
                continue;
            }
            out.add(new LyricWord(lineMs + word.startMs, word.durMs,
                    word.charStart, word.charCount));
        }
        return out;
    }
}
