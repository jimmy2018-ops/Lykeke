package com.lykeke.launcher.music;

import java.util.List;

/**
 * 歌词时间轴计算（domain 层，纯函数）。
 *
 * <p>输入是排好序的 {@link LyricLine} 与当前播放毫秒，输出「该显示哪一行」
 * 和「这一行擦到哪了」。{@link LyricWipeTextView} 只吃 0~1 的进度，
 * 具体怎么算留在这里，好处是这段逻辑能在 JVM 上直接单测。
 */
public final class LyricTimeline {

    /** 找不到已开始的行时的返回值。 */
    public static final int NO_LINE = -1;

    /** 默认行时长，用于最后一行或时间戳重复的场景。 */
    private static final long DEFAULT_LINE_MS = 3000L;

    private LyricTimeline() {
    }

    /**
     * 当前该显示第几行：最后一行 {@code timeMs <= positionMs}。
     *
     * @param lines       按时间升序的歌词行
     * @param positionMs  当前播放位置
     * @return 行号，播放位置还在第一行之前时返回 {@link #NO_LINE}
     */
    public static int indexOf(List<LyricLine> lines, long positionMs) {
        if (lines == null || lines.isEmpty()) {
            return NO_LINE;
        }
        for (int i = lines.size() - 1; i >= 0; i--) {
            LyricLine line = lines.get(i);
            if (line != null && line.timeMs <= positionMs) {
                return i;
            }
        }
        return NO_LINE;
    }

    /**
     * 当前行的擦除进度：本行到下一行之间走了多少。
     *
     * <p>最后一行没有「下一行」，按 3 秒的默认行时长算，
     * 保证进度条仍能走满而不是卡在 0。
     *
     * @return 0 ~ 1，越界值已钳制
     */
    public static float progressOf(List<LyricLine> lines, int index, long positionMs) {
        if (lines == null || index < 0 || index >= lines.size()) {
            return 0f;
        }
        LyricLine current = lines.get(index);
        if (current == null) {
            return 0f;
        }
        long end = nextTimeMs(lines, index, current.timeMs + DEFAULT_LINE_MS);
        long span = end - current.timeMs;
        if (span <= 0) {
            return 1f;
        }
        return clamp01((float) (positionMs - current.timeMs) / (float) span);
    }

    /** 第 index 行的文本；越界返回空串，界面不需要再判 null。 */
    public static String textAt(List<LyricLine> lines, int index) {
        if (lines == null || index < 0 || index >= lines.size()) {
            return "";
        }
        LyricLine line = lines.get(index);
        return line == null || line.text == null ? "" : line.text;
    }

    private static long nextTimeMs(List<LyricLine> lines, int index, long fallback) {
        for (int i = index + 1; i < lines.size(); i++) {
            LyricLine next = lines.get(i);
            if (next != null && next.timeMs > lines.get(index).timeMs) {
                return next.timeMs;
            }
        }
        return fallback;
    }

    private static float clamp01(float value) {
        if (value < 0f) {
            return 0f;
        }
        return value > 1f ? 1f : value;
    }
}
