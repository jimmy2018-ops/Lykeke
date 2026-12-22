package com.lykeke.launcher.probe;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 属性快照：解析 {@code getprop} 输出 + 落盘文本格式（纯函数，零 Android 依赖）。
 *
 * <p><b>为什么解析必须独立</b>：跑 {@code exec} 的代码在 JVM 单测里跑不了（没有
 * {@code /system/bin/getprop}），所以「拿文本」与「读文本」分开；本类只做后者，可被 JUnit
 * 直接喂畸形输入验证。解析规则三条：①行必须以 {@code [} 开头、{@code ]} 结尾；②切分点是
 * <b>第一个</b> {@code "]: ["}，value 里再出现该串也原样保留；③值可为空串，键不得为空。
 * 其余行（空行、日志混入、截断末行）整行跳过。落盘文本与输入同构，只多一行采集时刻头。
 */
public final class PropSnapshot implements IProbeSnapshot {

    /** 落盘头：采集时刻。解析键值表时它不以 {@code [} 开头，自然被跳过。 */
    public static final String HEADER_PREFIX = "# captured_at: ";

    private static final String SEPARATOR = "]: [";

    private final long capturedAtMs;
    private final Map<String, String> properties;

    private PropSnapshot(long capturedAtMs, Map<String, String> properties) {
        this.capturedAtMs = capturedAtMs;
        this.properties = Collections.unmodifiableMap(properties);
    }

    /** 解析 {@code getprop} 原始输出；raw 为 null 或空串时返回空表快照（永不返回 null）。 */
    public static PropSnapshot parse(long atMs, String raw) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (raw != null) {
            int from = 0;
            while (from < raw.length()) {
                int end = nextBreak(raw, from);
                String line = raw.substring(from, end);
                String key = keyOf(line);
                if (key != null) {
                    out.put(key, valueOf(line));
                }
                from = end + 1;
            }
        }
        return new PropSnapshot(atMs, out);
    }

    /** 一行 {@code [key]: [value]} 里的键；不是合法行返回 null（空行、截断行、日志混入都走这里）。 */
    static String keyOf(String line) {
        int cut = cutOf(line);
        return cut > 0 ? line.substring(1, cut) : null;
    }

    /** 一行 {@code [key]: [value]} 里的值（可为空串）；调用方须先用 {@link #keyOf} 判过合法性。 */
    static String valueOf(String line) {
        int cut = cutOf(line);
        return cut > 0 ? line.substring(cut + SEPARATOR.length(), line.length() - 1) : "";
    }

    /**
     * 合法行的切分点下标（{@code "]: ["} 里 {@code ]} 的位置）；不合法返回 -1。
     *
     * <p>要求 ≥ 1 位键：空键 {@code []: [v]} 的切分点是 1，与「键 0 个字符」等价，同样判非法。
     */
    private static int cutOf(String line) {
        if (line == null || line.length() < 2
                || line.charAt(0) != '[' || !line.endsWith("]")) {
            return -1;
        }
        int cut = line.indexOf(SEPARATOR);
        return cut >= 2 ? cut : -1;
    }

    /** 从落盘文本里读采集时刻；没有头或头里的数字坏了都返回 0。 */
    public static long capturedAtOf(String raw) {
        if (raw != null) {
            int from = 0;
            while (from < raw.length()) {
                int end = nextBreak(raw, from);
                String line = raw.substring(from, end);
                if (line.startsWith(HEADER_PREFIX)) {
                    try {
                        return Long.parseLong(line.substring(HEADER_PREFIX.length()).trim());
                    } catch (NumberFormatException e) {
                        return 0L;
                    }
                }
                from = end + 1;
            }
        }
        return 0L;
    }

    /**
     * 落盘文本：一行头 + 按键排序的 {@code [key]: [value]} 逐行。
     *
     * <p>排序只为让两次快照的文件能直接 diff，不代表任何语义；snapshot 为 null 返回空串。
     */
    public static String toDiskText(IProbeSnapshot snapshot) {
        if (snapshot == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(HEADER_PREFIX).append(snapshot.capturedAtMs()).append('\n');
        for (Map.Entry<String, String> entry
                : new TreeMap<String, String>(snapshot.properties()).entrySet()) {
            sb.append('[').append(entry.getKey()).append(SEPARATOR)
                    .append(entry.getValue()).append("]\n");
        }
        return sb.toString();
    }

    /**
     * 关键字过滤：键或值包含关键字即命中（忽略大小写）；keyword 为 null 或空串表示全部命中。
     */
    public static boolean matches(String key, String value, String keyword) {
        if (keyword == null || keyword.isEmpty()) {
            return true;
        }
        String needle = keyword.toLowerCase();
        return lower(key).contains(needle) || lower(value).contains(needle);
    }

    @Override
    public Map<String, String> properties() {
        return properties;
    }

    @Override
    public long capturedAtMs() {
        return capturedAtMs;
    }

    @Override
    public int size() {
        return properties.size();
    }

    /** 从 {@code from} 起的一行结束下标（不含换行符）；没有换行时返回文本长度。 */
    private static int nextBreak(String raw, int from) {
        int end = raw.indexOf('\n', from);
        return end < 0 ? raw.length() : end;
    }

    private static String lower(String text) {
        return text == null ? "" : text.toLowerCase();
    }
}
