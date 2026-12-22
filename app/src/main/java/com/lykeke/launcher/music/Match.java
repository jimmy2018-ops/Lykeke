package com.lykeke.launcher.music;

/**
 * 歌词/歌曲匹配打分。
 *
 * <p>多源检索时，同一首歌在各源的标题写法往往不同（"海阔天空 - BEYOND" vs
 * "海阔天空 (Live)" vs "海阔天空 [HQ]"，艺人字段也可能带 feat./live 标记），
 * 需要清洗归一化后按相似度排序，自动挑最匹配的一条。
 */
public final class Match {

    /** 低于该分数认为不匹配 */
    public static final int MIN_SCORE = 60;

    /** 版本噪声词，出现在括号中时剥离 */
    private static final String[] BRACKET_NOISE = {
            "live", "remix", "remaster", "remastered", "acoustic",
            "instrumental", "demo", "cover", "mono", "stereo",
            "feat", "ft", "explicit", "clean", "radio", "edit", "mix",
            "version", "bonus", "album", "single", "hd", "hq", "mv",
            "伴奏", "现场", "翻唱", "高音质", "无损", "重制",
    };

    /** 艺人前缀噪声 */
    private static final String[] ARTIST_PREFIX = {"feat.", "feat ", "ft.", "ft "};

    private Match() {
    }

    /** 清洗标题：去括号内容、扩展名、版本噪声。 */
    public static String clean(String title) {
        if (title == null) {
            return "";
        }
        String s = stripBrackets(stripExtension(title.trim()));
        String lower = s.toLowerCase();
        for (String n : BRACKET_NOISE) {
            int idx = lower.lastIndexOf(n);
            if (idx > 0 && idx >= s.length() - n.length() - 6) {
                s = s.substring(0, idx);
                lower = s.toLowerCase();
            }
        }
        return trimSeparators(s).trim();
    }

    private static String stripExtension(String s) {
        int dot = s.lastIndexOf('.');
        if (dot > 0 && dot < s.length() - 1) {
            String ext = s.substring(dot + 1).toLowerCase();
            if (ext.equals("mp3") || ext.equals("flac") || ext.equals("wav")
                    || ext.equals("aac") || ext.equals("m4a") || ext.equals("ape")) {
                return s.substring(0, dot);
            }
        }
        return s;
    }

    private static String stripBrackets(String s) {
        StringBuilder sb = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(' || c == '（' || c == '[' || c == '【') {
                depth++;
            } else if (c == ')' || c == '）' || c == ']' || c == '】') {
                if (depth > 0) depth--;
            } else if (depth == 0) {
                sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    /** 去掉首尾的分隔符与空白。 */
    private static String trimSeparators(String s) {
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
                || c == '|' || c == ',' || c == '，' || c == '、' || c == '·';
    }

    /** 清洗艺人名：去 feat./ft. 之后的部分。 */
    public static String cleanArtist(String artist) {
        if (artist == null) {
            return "";
        }
        String s = artist.trim();
        String lower = s.toLowerCase();
        for (String p : ARTIST_PREFIX) {
            int idx = lower.indexOf(p);
            if (idx > 0) {
                s = s.substring(0, idx).trim();
                lower = s.toLowerCase();
            }
        }
        return s;
    }

    /** 归一化：转小写、去空格与标点，中英文保持对齐。 */
    public static String normalize(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
            // 其余（空格、标点、括号、分隔符）一律丢弃
        }
        return sb.toString();
    }

    /**
     * 综合打分。满分 100。
     *
     * @param durationSec 已知时长，0 表示未知（不参与时长比对）
     */
    public static int score(String title, String artist, int durationSec,
                            String candTitle, String candArtist, int candDurationSec) {
        int score = 0;

        String t1 = normalize(clean(title));
        String t2 = normalize(clean(candTitle));
        if (!t1.isEmpty() && !t2.isEmpty()) {
            if (t1.equals(t2)) {
                score += 55;
            } else if (t1.contains(t2) || t2.contains(t1)) {
                score += 40;
            } else {
                // 字符重合度
                int common = commonChars(t1, t2);
                int denom = Math.max(t1.length(), t2.length());
                if (denom > 0) {
                    score += (int) (20.0 * common / denom);
                }
            }
        }

        String a1 = normalize(cleanArtist(artist));
        String a2 = normalize(cleanArtist(candArtist));
        if (!a1.isEmpty() && !a2.isEmpty()) {
            if (a1.equals(a2)) {
                score += 35;
            } else if (a1.contains(a2) || a2.contains(a1)) {
                score += 25;
            } else {
                int denom = Math.max(a1.length(), a2.length());
                score += (int) (10.0 * commonChars(a1, a2) / denom);
            }
        }

        // 时长一致性：差异在 5 秒内视为一致
        if (durationSec > 0 && candDurationSec > 0) {
            int diff = Math.abs(durationSec - candDurationSec);
            if (diff <= 5) {
                score += 10;
            } else if (diff <= 15) {
                score += 5;
            }
        }

        return Math.min(100, score);
    }

    /** 两串字符的公共字符数（按较小长度做包含匹配）。 */
    private static int commonChars(String a, String b) {
        int n = 0;
        int i = 0, j = 0;
        // 简化 LCS，字符串都很短
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (i = 1; i <= a.length(); i++) {
            for (j = 1; j <= b.length(); j++) {
                if (a.charAt(i - 1) == b.charAt(j - 1)) {
                    dp[i][j] = dp[i - 1][j - 1] + 1;
                } else {
                    dp[i][j] = Math.max(dp[i - 1][j], dp[i][j - 1]);
                }
            }
        }
        n = dp[a.length()][b.length()];
        return n;
    }
}
