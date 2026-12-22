package com.lykeke.launcher.music;

import java.util.List;

/**
 * 歌词行的「选中 / 跳转」计算（纯 JVM，不碰 Android API）。
 *
 * <p><b>为什么单独成类</b>：歌词能反控播放器（选中某一行 → 跳到那一行）这件事，
 * 判据必须是纯函数才能在 JVM 上单测：选中第 N 行，跳转目标毫秒是不是
 * 恰好等于那一行的 {@link LyricLine#timeMs}——这一条必须钉死，
 * 否则「按了跳到别的句」在真车上才暴露。
 *
 * <p><b>分行号是什么</b>：行号是<b>歌词表里的下标</b>（0 起），
 * 与「屏上显示的第几行」无关——屏上永远显示当前行上下各两行，
 * 但用户能选的是整张表里的任意一行。
 *
 * <p><b>分层</b>：纯数据运算，不碰任何 Android API。
 */
final class LyricSelection {

    /** 没有选中任何一行。 */
    static final int NONE = -1;

    private LyricSelection() {
    }

    /**
     * 移动选中行：{@code delta} 为正往下、负往上。
     *
     * <p><b>两端自指</b>：第一行往上、最后一行往下都停在原地——
     * 与竖轨那条闭合链同一口径（车机方控连按不该把焦点甩出列表）。
     *
     * <p><b>「还没有选中」怎么算</b>：{@code from} 传 {@link #NONE}（-1）时
     * 基准点是「第一行之前」，于是第一次往下走正好落在第 0 行。
     * 调用方若要「从正在唱的那一行往下走」，先把那个下标传进来即可。
     *
     * @param lines  歌词表；null / 空表返回 {@link #NONE}
     * @param from   当前选中的行号；{@link #NONE} 时基准点在第一行之前
     * @param delta  移动步数
     * @return 新的行号；没有可选的行时返回 {@link #NONE}
     */
    static int move(List<LyricLine> lines, int from, int delta) {
        if (lines == null || lines.isEmpty()) {
            return NONE;
        }
        int base = from < 0 ? -1 : from;
        if (base > lines.size() - 1) {
            base = lines.size() - 1;
        }
        int next = base + delta;
        if (next < 0) {
            next = 0;
        }
        if (next > lines.size() - 1) {
            next = lines.size() - 1;
        }
        return next;
    }

    /**
     * 选中那一行要跳到的毫秒。
     *
     * @param lines 歌词表；null / 空表返回 -1
     * @param index 行号；越界返回 -1
     * @return 那一行的起始毫秒；没有那一行时返回 -1
     */
    static long seekTargetMs(List<LyricLine> lines, int index) {
        if (lines == null || index < 0 || index >= lines.size()) {
            return -1L;
        }
        LyricLine line = lines.get(index);
        if (line == null) {
            return -1L;
        }
        return line.timeMs;
    }
}
