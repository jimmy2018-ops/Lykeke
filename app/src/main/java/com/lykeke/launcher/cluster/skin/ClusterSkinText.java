package com.lykeke.launcher.cluster.skin;

/**
 * 纯 Java 文本规范化与单行省略（零 Android 依赖，JVM 可测）。
 *
 * <p>不用 {@code TextUtils.ellipsize}、不做跑马灯：换行 / 制表符压成单个空格，
 * 超宽时从右往左找能连同省略号「…」一起放下的最长前缀，连省略号都放不下就返回空串，
 * 绝不画出半个字或压到卡片边缘外。
 */
public final class ClusterSkinText {

    public static final String ELLIPSIS = "…";

    private ClusterSkinText() {
    }

    /** 宽度测量接口：View 侧用预分配的 Paint 实现，单测里用假字宽实现。 */
    public interface WidthMeasurer {
        float measure(String text, int start, int end);
    }

    /** 空白归一 + 单行化；本来就干净的字符串直接原样返回，不新建 String。 */
    public static String normalizeSingleLine(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        if (!needsNormalize(raw)) {
            return raw;
        }
        StringBuilder sb = new StringBuilder(raw.length());
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t' || c == '\u00A0'
                    || c == '\u000B' || c == '\f' || Character.isWhitespace(c)) {
                if (sb.length() > 0) {
                    pendingSpace = true;
                }
            } else {
                if (pendingSpace) {
                    sb.append(' ');
                    pendingSpace = false;
                }
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean needsNormalize(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c) || c == '\u00A0') {
                if (c != ' ' || i == 0 || i == s.length() - 1 || s.charAt(i - 1) == ' ') {
                    return true;
                }
            }
        }
        return false;
    }

    /** 单行省略：在 maxWidth 内放全文或「前缀…」，放不下省略号则返回空串（绝不出半字）。 */
    public static String ellipsize(String raw, float maxWidth, WidthMeasurer measurer) {
        String s = normalizeSingleLine(raw);
        if (s.isEmpty()) {
            return "";
        }
        if (measurer == null || Float.isNaN(maxWidth) || maxWidth <= 0f) {
            return "";
        }
        if (measurer.measure(s, 0, s.length()) <= maxWidth) {
            return s;
        }
        float ew = measurer.measure(ELLIPSIS, 0, ELLIPSIS.length());
        if (ew > maxWidth) {
            return "";
        }
        for (int end = s.length() - 1; end >= 0; end--) {
            if (fitsPrefix(s, end, maxWidth - ew, measurer)) {
                return s.substring(0, end) + ELLIPSIS;
            }
        }
        return ELLIPSIS;
    }

    private static boolean fitsPrefix(String s, int end, float budget, WidthMeasurer measurer) {
        float w = measurer.measure(s, 0, end);
        return !Float.isNaN(w) && w <= budget;
    }
}
