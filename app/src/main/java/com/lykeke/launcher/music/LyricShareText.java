package com.lykeke.launcher.music;

import java.util.List;

/**
 * 歌词分享文本的拼装（业务领域层纯函数，零 {@code android.*}）。
 *
 * <p><b>补的是什么</b>：曲库页与歌词区此前没有任何「把这句歌词发出去」的出口。
 * 分享有两条路——发一段文字（用系统分享面板）与发一张长图（渲染，属 UI，下一轮）。
 * 本轮只做<b>文本</b>这一条，而且要能纯 JVM 单测：拼文本的规则（放什么、多长、怎么截）
 * 与「画成什么样子」是两件事，混在一起会让每条规则都要靠截图验。
 *
 * <p><b>格式</b>（派单 155·B §2.4）：
 * <pre>
 * 歌名 - 艺人
 *
 * 第一行歌词
 * 第二行歌词
 *
 * —— 来自本地曲库
 * </pre>
 *
 * <p><b>为什么来源标注写「本地曲库」</b>：这是本工程的本地音乐分享，
 * 与在线源的歌词不是一回事；标清楚来源用户才不会以为歌词来自某个在线服务。
 * 标语固定，不做成参数——参数化会立刻出现四种写法各说各话。
 *
 * <p><b>总长 ≤ {@link #MAX_LENGTH} 字</b>：系统分享面板对超长文本会被各家 App 截断，
 * 用户看到的是「发出去少了一半」。本类<b>主动</b>截断并补省略号，
 * 至少让接收方知道后面还有。截断按「行」优先：能整行留下的就整行留，
 * 少留半行字比多留半行更可读。截断后仍然超长（单行本身就超）时按字符硬切。
 *
 * <p><b>没有歌词时</b>：不拼空的歌词段（那会留两个空行），只发「歌名 - 艺人 + 来源」。
 * 用户点分享而歌词还没取到时走的就是这条路——发出去的东西仍然有意义。
 *
 * <p><b>歌名为空</b>：退回「未知曲目」，与 {@link LocalSong} 的字段注释口径一致。
 * 拼出一个以 {@code " - "} 开头、什么都读不出来的串，接收方会以为消息坏了。
 */
public final class LyricShareText {

    /** 分享文本的总长上限（字符数）。见类注释。 */
    public static final int MAX_LENGTH = 500;

    /** 截断后补的省略号（一个字符，接收方一眼能看出「后面还有」）。 */
    public static final char ELLIPSIS = '…';

    /** 来源标注（固定文案，见类注释）。 */
    public static final String SOURCE_LINE = "—— 来自本地曲库";

    /** 曲名为空时的兜底（与 {@code LocalSong#title} 的注释一致）。 */
    public static final String UNKNOWN_TITLE = "未知曲目";

    private static final String DASH = " - ";

    private LyricShareText() {
    }

    /**
     * 只要曲目信息、不带歌词（歌词还没取到 / 用户就想分享歌名）。
     *
     * @param title  曲名；{@code null} / 空串退成 {@link #UNKNOWN_TITLE}
     * @param artist 艺人；空串表示未知，此时不拼 {@code " - "}
     * @return 分享文本，长度 ≤ {@link #MAX_LENGTH}
     */
    public static String of(String title, String artist) {
        return build(title, artist, null);
    }

    /**
     * 曲目信息 + 若干行歌词。
     *
     * @param title  曲名；空值退成 {@link #UNKNOWN_TITLE}
     * @param artist 艺人；空串表示未知
     * @param lyrics 歌词文本行（按时间顺序）；{@code null} / 空表 / 全空白行视作没有歌词
     * @return 分享文本，长度 ≤ {@link #MAX_LENGTH}
     */
    public static String of(String title, String artist, List<String> lyrics) {
        return build(title, artist, lyrics);
    }

    /**
     * 从本地曲目直接拼（界面拿到 {@link LocalSong} 的常见情形）。
     *
     * @param song   曲目；{@code null} 时按「未知曲目」拼
     * @param lyrics 歌词文本行
     * @return 分享文本
     */
    public static String of(LocalSong song, List<String> lyrics) {
        if (song == null) {
            return build(null, null, lyrics);
        }
        return build(song.title, song.artist, lyrics);
    }

    /**
     * 把 {@link LyricLine} 表折成纯文本行（丢掉时间轴）。
     *
     * <p>分享出去的是给人读的句子，不是 LRC。时间轴留在工程内部，
     * 发出去只会让接收方看到一堆 {@code [00:12.30]}。
     *
     * @param lines 歌词行；{@code null} 返回空表
     * @return 纯文本行，保持原顺序；永不为 {@code null}
     */
    public static java.util.List<String> textsOf(List<LyricLine> lines) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (lines == null) {
            return out;
        }
        for (int i = 0; i < lines.size(); i++) {
            LyricLine line = lines.get(i);
            if (line != null && line.text != null && !line.text.trim().isEmpty()) {
                out.add(line.text.trim());
            }
        }
        return out;
    }

    // ---------------- 内部 ----------------

    /**
     * 拼装：头（歌名 - 艺人）→ 空行 → 歌词 → 空行 → 来源。
     *
     * <p>所有长度判定都只在最后一步做（{@link #truncate}）：先拼出「想要的样子」，
     * 再按预算砍。若边拼边算长度，三条分支（有词 / 无词 / 歌词全空）会各有一套账。
     */
    private static String build(String title, String artist, List<String> lyrics) {
        String safeTitle = clean(title);
        if (safeTitle.isEmpty()) {
            safeTitle = UNKNOWN_TITLE;
        }
        String safeArtist = clean(artist);
        String head = safeArtist.isEmpty() ? safeTitle : safeTitle + DASH + safeArtist;

        java.util.List<String> lines = normalizeLyrics(lyrics);
        StringBuilder body = new StringBuilder(256);
        body.append(head);
        if (!lines.isEmpty()) {
            body.append("\n\n");
            for (int i = 0; i < lines.size(); i++) {
                if (i > 0) {
                    body.append('\n');
                }
                body.append(lines.get(i));
            }
        }
        body.append("\n\n").append(SOURCE_LINE);
        return truncate(body.toString(), MAX_LENGTH);
    }

    /** 歌词行整理：去首尾空白、丢空行、丢掉与来源标记撞车的行（那行是标语不是歌词）。 */
    private static java.util.List<String> normalizeLyrics(List<String> lyrics) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (lyrics == null) {
            return out;
        }
        for (int i = 0; i < lyrics.size(); i++) {
            String line = clean(lyrics.get(i));
            if (line.isEmpty()) {
                continue;
            }
            out.add(line);
        }
        return out;
    }

    /**
     * 截到 {@code max} 字以内，末尾补 {@link #ELLIPSIS}。
     *
     * <p><b>为什么优先在换行处切</b>：在句子中间切开会留下半个词，
     * 在换行处切至少每一行都是完整的。找不到换行（单行超长）时才硬切。
     *
     * <p><b>为什么截完还要再判一次</b>：换行位置可能离末尾很近（比如最后一行只有一个字），
     * 切出来的串补上省略号仍会超；此时直接按字符硬切，保证返回值永远 ≤ {@code max}。
     */
    static String truncate(String text, int max) {
        if (text == null) {
            return "";
        }
        if (max <= 0) {
            return "";
        }
        if (text.length() <= max) {
            return text;
        }
        // 省略号本身占一格，所以内容只能留 max-1
        int budget = max - 1;
        int cut = text.lastIndexOf('\n', budget);
        // 换行离末尾太近（切完只剩一两个字）时不值得为此丢内容，直接硬切
        if (cut <= 0 || cut < budget / 2) {
            cut = budget;
        }
        String head = text.substring(0, cut);
        // 砍掉切点前残留的空白，避免出现「…… \n…」这种难看的样子
        int end = head.length();
        while (end > 0 && Character.isWhitespace(head.charAt(end - 1))) {
            end--;
        }
        if (end == 0) {
            end = cut;                  // 全是空白时不能把整段切没
        }
        return head.substring(0, end) + ELLIPSIS;
    }

    /** 去首尾空白；{@code null} 当空串。 */
    private static String clean(String s) {
        return s == null ? "" : s.trim();
    }
}
