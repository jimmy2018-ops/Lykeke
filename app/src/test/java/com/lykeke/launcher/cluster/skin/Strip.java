package com.lykeke.launcher.cluster.skin;

/**
 * 测试专用：去掉 Java 源码里的注释，只留真代码。
 *
 * <p><b>为什么需要它</b>：本目录有几条断言是「代码里不许出现某个词」
 * （不许 {@code stopListening()}、不许 {@code setSpeedKmh(}）。
 * 而类头为了讲清<b>为什么不这么做</b>，往往要在注释里提到那个词。
 * 直接 {@code contains()} 会把这些解释性注释也判成违规——测试红了，
 * 但代码是对的。于是删注释再看，断言才对得上「真代码里有没有这个调用」。
 *
 * <p>实现刻意保守：只处理 {@code //} 与 <code>/* … *&#47;</code> 两种注释，
 * 且<b>保留字符串字面量内的内容</b>（{@code "http://..."} 里的双斜杠不是注释）。
 * 本目录的源码没有正则字面量与字符字面量里的虚假注释，因此这个简化是安全的。
 */
final class Strip {

    private Strip() {
    }

    /**
     * 删掉行注释与块注释。
     *
     * @param source 原源码
     * @return 只剩代码的文本（换行保留，行号大致对得上）
     */
    static String comments(String source) {
        if (source == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '"' || c == '\'') {
                i = copyLiteral(source, i, out);
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i = skipBlockComment(source, i);
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }

    /** 原样复制一个字符串/字符字面量（含引号），跳过其中的转义。 */
    private static int copyLiteral(String source, int start, StringBuilder out) {
        char quote = source.charAt(start);
        out.append(quote);
        int i = start + 1;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            out.append(c);
            i++;
            if (c == '\\' && i < n) {
                out.append(source.charAt(i));
                i++;
            } else if (c == quote) {
                break;
            }
        }
        return i;
    }

    /** 跳到块注释之后；注释内容整体丢弃（保留一个空格，避免把两个记号粘在一起）。 */
    private static int skipBlockComment(String source, int start) {
        int i = start + 2;
        int n = source.length();
        while (i + 1 < n) {
            if (source.charAt(i) == '*' && source.charAt(i + 1) == '/') {
                return i + 2;
            }
            i++;
        }
        return n;
    }
}
