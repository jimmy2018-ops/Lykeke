package com.lykeke.launcher.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LRC / KRC 歌词解析。
 *
 * <p>LRC 行格式：{@code [mm:ss.xx]text}，可能一行多个时间标签。
 * 需要剥离元信息标签（{@code [ti:]} 等）与逐字时间戳（{@code <m,n,o>}）。
 */
public final class Lrc {

    /** 行首时间标签 */
    private static final Pattern TIME_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");
    /** 元信息标签，整行丢弃 */
    private static final Pattern META_TAG = Pattern.compile(
            "^\\s*\\[(id|ti|ar|al|by|offset|total|hash|sign|qq|language|kana|tool|re|ve)\\s*:.*?\\]\\s*$",
            Pattern.CASE_INSENSITIVE);
    /**
     * 制作人员行（{@code [00:00.00]词：周杰伦} 这种），整行丢弃。
     *
     * <b>带时间标签、格式完全合法</b>，于是被当成歌词播到屏上——音乐页右栏因此出现
     * 「词：周杰伦」「合声编写：周杰伦」这种不是歌词的行。它们是元信息，
     * 与 {@link #META_TAG} 同一性质，只是没有用 {@code [ti:]} 那种写法。
     *
     * <p><b>标签后面允许跟一小截后缀</b>（{@code {0,6}} 个非冒号字符）：
     * 真实歌词文件里同一类行有很多变体——「合声」/「合声编写」、
     * 「录音」/「录音助理」/「录音工程」、「混音」/「混音工程」。
     *
     * <p><b>判据是「行首直接就是标签」</b>，不是「行里出现过标签」——
     * 这样「词不达意」这类真歌词（行首不是标签 + 冒号）不会被误杀。
     */
    private static final Pattern CREDIT_LINE = Pattern.compile(
            "^\\s*(作词|作曲|编曲|填词|制作人|制作|监制|出品|录音|混音|母带|和声|合声|"
                    + "吉他|贝斯|键盘|弦乐|鼓|打击乐|口琴|长笛|小提|中提|大提|"
                    + "策划|统筹|发行|原唱|翻唱|词|曲)"
                    + "[^\\s:：]{0,6}\\s*[:：].*$",
            Pattern.CASE_INSENSITIVE);

    /** UTF-8 BOM（U+FEFF）：部分播放器导出的 LRC 在文件头带这个字符，解析前先剥掉。 */
    private static final char BOM = 0xFEFF;

    private Lrc() {
    }

    /** 解析 LRC 文本为按时间升序排列的歌词行。 */
    public static List<LyricLine> parse(String raw) {
        return parse(raw, null);
    }

    /**
     * 解析 LRC，并额外丢掉「开头那行「歌名 - 歌手」标题行」。
     *
     * {@code [00:00.000]晴天 - 周杰伦 (Jay Chou)}——它是这份歌词的<b>标题</b>，
     * 不是这一首的任何一句词。旧版把它当第一行歌词播出去，右栏第一行就顶着
     * 「晴天 - 周杰伦 (Jay Chou)」，看着像歌词错了。
     *
     * <p><b>判据故意写得很窄</b>：只有「行首就是这首歌的歌名」<b>且</b>同一行里
     * 还带一个 {@code " - "} 才丢。真歌词里出现歌名（比如副歌反复唱歌名）不会被误杀，
     * 因为它前面不会紧跟一个 {@code " - "}。拿不到歌名时（{@code title} 为 null）
     * 这条规则整条不生效，行为与 {@link #parse(String)} 完全一致。
     *
     * @param raw   LRC 原文
     * @param title 这首歌的歌名，可为 null
     * @return 按时间升序的歌词行；永不返回 null
     */
    public static List<LyricLine> parse(String raw, String title) {
        List<LyricLine> out = new ArrayList<LyricLine>();
        if (raw == null || raw.isEmpty()) {
            return out;
        }
        String header = headerOf(title);
        // 统一换行并去掉 BOM
        raw = raw.replace("\r\n", "\n").replace('\r', '\n');
        if (!raw.isEmpty() && raw.charAt(0) == BOM) {
            raw = raw.substring(1);
        }

        for (String line : raw.split("\n")) {
            List<Long> times = timesOf(line);
            if (times.isEmpty()) {
                continue;
            }
            // 逐字时间戳（<a,b,0>）走 LyricWordParser：它给出「纯文本 + 字级表」。
            // 旧版在这里用正则把标记整段剥掉——逐字数据就此丢掉，歌词只能整行擦除。
            LyricWordParser.Body body = bodyOf(line);
            String text = body.text;
            if (CREDIT_LINE.matcher(text).matches() || isHeaderLine(text, header)) {
                continue;
            }
            for (long t : times) {
                // 字级表的时间是「相对本行起点」的偏移；同一行多个时间标签时
                // 起点各不相同，所以每配一行就换算一次（换算成绝对毫秒）。
                out.add(new LyricLine(t, text, LyricWordParser.toAbsolute(body.words, t)));
            }
        }

        Collections.sort(out, new Comparator<LyricLine>() {
            @Override
            public int compare(LyricLine a, LyricLine b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        return out;
    }

    /**
     * 一行里所有前导时间标签折成的毫秒值。
     *
     * <p>元信息行（{@code [ti:]} 那种）与没有时间标签的行都返回空表——
     * 调用方据此跳过，本方法不自己判「这行是不是歌词」。
     *
     * @param line 原文一行
     * @return 时间戳列表；不是歌词行时为空表
     */
    private static List<Long> timesOf(String line) {
        List<Long> times = new ArrayList<Long>();
        if (line == null || line.isEmpty() || META_TAG.matcher(line).matches()) {
            return times;
        }
        Matcher m = TIME_TAG.matcher(line);
        int cursor = 0;
        while (m.find(cursor) && m.start() == cursor) {
            times.add(toMillis(m.group(1), m.group(2), m.group(3)));
            cursor = m.end();
            m = TIME_TAG.matcher(line);
        }
        return times;
    }

    /**
     * 一行里剥掉时间标签之后的正文（逐字时间戳由 {@link LyricWordParser} 处理）。
     *
     * @return 纯文本 + 字级表（字级表的时间相对本行起点）
     */
    private static LyricWordParser.Body bodyOf(String line) {
        Matcher m = TIME_TAG.matcher(line);
        int cursor = 0;
        while (m.find(cursor) && m.start() == cursor) {
            cursor = m.end();
            m = TIME_TAG.matcher(line);
        }
        return LyricWordParser.parse(line.substring(cursor));
    }

    /**
     * 是不是「歌名 - 歌手」那条标题行。
     *
     * <p>判据故意窄：行首必须是这首歌的歌名，<b>且</b>同一行里还有一个 {@code " - "}。
     * 真歌词里出现歌名（副歌反复唱歌名）不会命中，因为它前面没有紧跟 {@code " - "}。
     * {@code header} 为 null（拿不到歌名）时恒为 false，整条规则不生效。
     */
    private static boolean isHeaderLine(String text, String header) {
        return header != null && text.startsWith(header) && text.contains(" - ");
    }

    /** 标题行的前缀（歌名）；歌名为空时返回 null，表示这条规则不启用。 */
    private static String headerOf(String title) {
        if (title == null) {
            return null;
        }
        String trimmed = title.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static long toMillis(String mm, String ss, String frac) {
        long minutes = Long.parseLong(mm);
        long seconds = Long.parseLong(ss);
        long ms = 0;
        if (frac != null && !frac.isEmpty()) {
            // .5 -> 500ms, .05 -> 50ms, .050 -> 50ms
            String f = frac;
            while (f.length() < 3) {
                f = f + "0";
            }
            ms = Long.parseLong(f.substring(0, 3));
        }
        return minutes * 60_000L + seconds * 1000L + ms;
    }

    /**
     * 酷狗 KRC 格式：前 64 字节为密钥，与内容做 XOR 解密，之后是
     * {@code [start,dur]<start,dur,0>word ...} 结构。
     *
     * @return 解密后的文本；非 KRC 格式时返回 null
     */
    public static String decryptKrc(String raw) {
        if (raw == null || raw.length() < 64) {
            return null;
        }
        // KRC 头部含固定标记，不是合法 LRC 时说明格式不符
        byte[] bytes = raw.getBytes(java.nio.charset.Charset.forName("UTF-8"));
        if (bytes.length < 64) {
            return null;
        }
        byte[] key = new byte[64];
        System.arraycopy(bytes, 0, key, 0, 64);
        byte[] body = new byte[bytes.length - 64];
        System.arraycopy(bytes, 64, body, 0, body.length);

        byte[] out = new byte[body.length];
        for (int i = 0; i < body.length; i++) {
            out[i] = (byte) (body[i] ^ key[i % 64]);
        }
        String text = new String(out, java.nio.charset.Charset.forName("UTF-8"));
        // 解密结果应当含 KRC 的行结构，否则视为格式不符
        if (!text.contains("[") || !text.contains(",")) {
            return null;
        }
        return text;
    }

    /**
     * 解析 KRC 逐字歌词，取每行的起始时间、整行文本与字级时间表。
     * KRC 行格式：{@code [start,dur]<s,d,0>字<s,d,0>字...}
     *
     * <p><b>字级表是绝对时间</b>：KRC 的 {@code <s,d,0>} 里的 {@code s} 相对本行起点，
     * 这里按本行起点换算成绝对毫秒（与 {@link LyricLine#timeMs} 同一时间轴）。
     */
    public static List<LyricLine> parseKrc(String decrypted) {
        List<LyricLine> out = new ArrayList<LyricLine>();
        if (decrypted == null) {
            return out;
        }
        for (String line : decrypted.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            int open = line.indexOf('[');
            int close = line.indexOf(']', open + 1);
            if (open != 0 || close < 0) {
                continue;
            }
            String head = line.substring(1, close);
            int comma = head.indexOf(',');
            if (comma < 0) {
                continue;
            }
            long startMs;
            try {
                startMs = Long.parseLong(head.substring(0, comma).trim());
            } catch (NumberFormatException e) {
                continue;
            }
            LyricWordParser.Body body = LyricWordParser.parse(line.substring(close + 1));
            out.add(new LyricLine(startMs, body.text,
                    LyricWordParser.toAbsolute(body.words, startMs)));
        }
        Collections.sort(out, new Comparator<LyricLine>() {
            @Override
            public int compare(LyricLine a, LyricLine b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        return out;
    }

    /** 占位歌词文本（如"纯音乐，请欣赏"）不算有效歌词。 */
    public static boolean isPlaceholderLine(String text) {
        if (text == null) {
            return true;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return true;
        }
        return t.contains("纯音乐")
                || t.contains("请欣赏")
                || t.contains("纯音频")
                || t.contains("暂无歌词")
                || t.contains("歌词不存在")
                || t.contains(" instrumental");
    }

    /** 有效歌词判定：至少要有若干行非占位内容。 */
    public static boolean isUsable(List<LyricLine> lines) {
        if (lines == null || lines.isEmpty()) {
            return false;
        }
        int real = 0;
        for (LyricLine l : lines) {
            if (!isPlaceholderLine(l.text)) {
                real++;
            }
        }
        // 全部是时间标签+元信息的空歌词同样不可用
        return real >= 2;
    }

    /** 将歌词行还原为 LRC 文本。 */
    public static String toLrc(List<LyricLine> lines) {
        StringBuilder sb = new StringBuilder();
        for (LyricLine l : lines) {
            long ms = l.timeMs;
            long m = ms / 60000;
            long s = (ms % 60000) / 1000;
            long c = ms % 1000;
            sb.append(String.format(java.util.Locale.US, "[%02d:%02d.%03d]", m, s, c));
            sb.append(l.text).append('\n');
        }
        return sb.toString();
    }
}
