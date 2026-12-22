package com.lykeke.launcher.music;

import java.util.Locale;

/**
 * 在线取词用的搜索参数归一化（业务领域层纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么需要它</b>：本地文件的元数据是「作者怎么写就怎么存」的，而在线曲库里
 * 同一首歌长这样：{@code 海阔天空 (Live)} / {@code 晴天 feat. 某某} /
 * {@code 十年【伴奏】}。原样拿去搜，命中率会被这些版本尾巴拖垮——
 * 曲库里一首都不叫「晴天 feat. 某某」。{@link LyricFetcher} 已有的
 * {@link Match#clean} 是<b>打分</b>用的清洗（它连版本噪声词一起削），
 * 而搜索需要的是「去掉不影响身份的部分、保住能缩小范围的部分」，两件事不一样：
 * 打分要能认出「这就是同一首」，搜索要能<b>多召回</b>。所以单独一层，不改 {@link Match}。
 *
 * <p><b>归一化规则</b>（派单 155·B §2.3）：
 * <ol>
 *   <li><b>去括号内容</b>：{@code ()} {@code （）} {@code []} {@code 【】} 四种括号及其内容；
 *       支持嵌套（{@code (Live (Remastered))} 整块去掉）；</li>
 *   <li><b>去 {@code feat.} 尾巴</b>：{@code feat.} / {@code feat} / {@code ft.} / {@code ft}
 *       之后的部分（含前面的连接符 {@code -} {@code ,} {@code /}）；</li>
 *   <li><b>trim</b>：首尾空白与残留分隔符；中间连续空白压成一个空格；</li>
 *   <li><b>小写</b>：按 {@link Locale#US}；</li>
 *   <li><b>超长截断</b>：超过 {@link #MAX_TITLE} 个字符截断。在线接口对标题长度有上限，
 *       而曲库里确实存在「整段介绍塞进标题」的文件；截断比被接口拒掉更好——那首歌至少还能搜到。</li>
 * </ol>
 *
 * <p><b>艺人可能为空</b>：本地标签缺艺人时是空串。调用方（{@link ILyricProvider}）
 * 已约定「空艺人 = 只比歌名」，本类<b>如实</b>返回空串，不填「未知歌手」这类假值——
 * 假值会被当真歌手发出去，搜出别的东西。
 *
 * <p><b>时长</b>：{@code LocalSong#durationMs} 毫秒折成秒（向下取整）。缺时长（≤0）返回 {@code 0}，
 * 与 {@link ILyricProvider} 的「0 表示未知」口径一致。
 */
public final class LyricSearchQuery {

    /** 标题截断上限（字符数）。320 个汉字已远超任何正常歌名，够用又不至于被接口拒掉。 */
    public static final int MAX_TITLE = 320;

    /** 艺人截断上限（字符数）：合作曲目的艺人栏可能很长，同样要挡一下。 */
    public static final int MAX_ARTIST = 120;

    /** {@code feat.} 的识别前缀（小写，逐个按「前面必须是边界」匹配）。 */
    private static final String[] FEAT_MARKS = {"feat.", "feat ", "ft.", "ft "};

    private LyricSearchQuery() {
    }

    /**
     * 一次搜索的入参。
     *
     * <p>三个字段都做了归一化：标题与艺人可直接拿去请求，时长配合打分判同曲。
     */
    public static final class Query {
        /** 归一化后的标题；曲名为空时为空串（调用方据此跳过在线检索）。 */
        public final String title;
        /** 归一化后的艺人；本地缺艺人时为空串（调用方退化成「只比歌名」）。 */
        public final String artist;
        /** 时长秒数；{@code 0} 表示未知。 */
        public final int durationSec;

        Query(String title, String artist, int durationSec) {
            this.title = title;
            this.artist = artist;
            this.durationSec = durationSec;
        }

        /** 有没有可检索的标题（没有就别发请求了）。 */
        public boolean usable() {
            return !title.isEmpty();
        }

        @Override
        public String toString() {
            return title + " | " + artist + " | " + durationSec + "s";
        }
    }

    /**
     * 把一首本地曲目折成搜索入参。
     *
     * @param song 本地曲目；{@code null} 返回空查询（{@link Query#usable()} 为 {@code false}）
     * @return 归一化后的查询；永不为 {@code null}
     */
    public static Query of(LocalSong song) {
        if (song == null) {
            return new Query("", "", 0);
        }
        return new Query(
                normalizeTitle(song.title),
                normalizeArtist(song.artist),
                toSeconds(song.durationMs));
    }

    /** 直接给三段的便捷重载（云盘条目没有 {@link LocalSong} 时用）。 */
    public static Query of(String title, String artist, long durationMs) {
        return new Query(normalizeTitle(title), normalizeArtist(artist), toSeconds(durationMs));
    }

    /**
     * 标题归一化：去括号 → 去 {@code feat.} 尾巴 → 压空白 → 去残留分隔符 → 折小写 → 截断。
     *
     * @param title 原始曲名；{@code null} 返回空串
     * @return 归一化标题；永不为 {@code null}
     */
    public static String normalizeTitle(String title) {
        return finish(title, MAX_TITLE);
    }

    /**
     * 艺人归一化：规则与标题一致（括号与 {@code feat.} 在艺人栏同样常见）。
     *
     * @param artist 原始艺人；{@code null} 返回空串
     * @return 归一化艺人；永不为 {@code null}
     */
    public static String normalizeArtist(String artist) {
        return finish(artist, MAX_ARTIST);
    }

    /**
     * 毫秒折秒（向下取整）。
     *
     * @param durationMs 时长毫秒；≤0 返回 {@code 0}
     * @return 秒数，永不为负
     */
    public static int toSeconds(long durationMs) {
        if (durationMs <= 0L) {
            return 0;
        }
        long sec = durationMs / 1000L;
        return sec > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sec;
    }

    // ---------------- 内部 ----------------

    /** 四步归一化的唯一实现（标题与艺人共用，避免两份规则走样）。 */
    private static String finish(String raw, int max) {
        if (raw == null) {
            return "";
        }
        String s = stripFeat(stripBrackets(raw));
        s = collapseSpaces(s);
        s = trimSeparators(s);
        s = s.toLowerCase(Locale.US);
        return s.length() > max ? s.substring(0, max).trim() : s;
    }

    /**
     * 去掉括号及其内容，含嵌套。
     *
     * <p>整块删（不保留括号内的文字）：括号里放的是版本信息（Live / 伴奏 / 无损），
     * 正是让在线检索命中率下降的那部分。全角括号与半角混着用时按同一个深度计数，
     * 因为用户与标签工具都不区分它们。
     *
     * @param s 原始串；{@code null} 返回空串
     * @return 去掉括号内容后的串
     */
    static String stripBrackets(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isOpen(c)) {
                depth++;
            } else if (isClose(c)) {
                if (depth > 0) {
                    depth--;            // 多出来的右括号直接吞掉：不配对时不能把深度算成 -1
                }
            } else if (depth == 0) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean isOpen(char c) {
        return c == '(' || c == '（' || c == '[' || c == '【';
    }

    private static boolean isClose(char c) {
        return c == ')' || c == '）' || c == ']' || c == '】';
    }

    /**
     * 砍掉 {@code feat.} / {@code ft.} 之后的部分。
     *
     * <p>「之后」是搜索口径而非展示口径：用户找的是主唱那首歌，
     * 把嘉宾名带上只会让检索结果变少。
     *
     * @param s 已去括号的串
     * @return 砍掉尾巴后的串
     */
    static String stripFeat(String s) {
        if (s == null) {
            return "";
        }
        String lower = s.toLowerCase(Locale.US);
        int cut = -1;
        for (int i = 0; i < FEAT_MARKS.length; i++) {
            String mark = FEAT_MARKS[i];
            int from = 0;
            while (true) {
                int idx = lower.indexOf(mark, from);
                if (idx < 0) {
                    break;
                }
                // 必须是词首：`defeat` 里的 `feat` 不是嘉宾标记
                boolean wordStart = idx == 0 || !Character.isLetterOrDigit(lower.charAt(idx - 1));
                if (wordStart && (cut < 0 || idx < cut)) {
                    cut = idx;
                    break;
                }
                from = idx + 1;
            }
        }
        return cut < 0 ? s : s.substring(0, cut);
    }

    /** 把连续空白（含全角空格、制表符）压成单个半角空格，并去首尾空白。 */
    static String collapseSpaces(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        boolean pendingSpace = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                pendingSpace = sb.length() > 0;
                continue;
            }
            if (pendingSpace) {
                sb.append(' ');
                pendingSpace = false;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /** 去掉首尾的分隔符（去掉 {@code feat.} 之后常留下 `-` / `,` / `/` 这类孤立符号）。 */
    static String trimSeparators(String s) {
        if (s == null) {
            return "";
        }
        int start = 0;
        int end = s.length();
        while (start < end && isSeparator(s.charAt(start))) {
            start++;
        }
        while (end > start && isSeparator(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(start, end);
    }

    private static boolean isSeparator(char c) {
        return c == ' ' || c == '-' || c == '–' || c == '—' || c == '_'
                || c == '|' || c == ',' || c == '，' || c == '、' || c == '·'
                || c == '/' || c == '&' || c == '+';
    }
}
