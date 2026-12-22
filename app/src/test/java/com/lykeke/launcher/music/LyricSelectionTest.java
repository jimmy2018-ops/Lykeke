package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p><b>守的是「选中第 N 行 → 跳到那一行的毫秒」这一条</b>：
 * 跳到的必须是<b>那一行自己的</b> {@link LyricLine#timeMs}，
 * 一毫秒都不许差。跳错了就是「按了跳到别的句」——那种错只在真车上才暴露。
 *
 * <p><b>为什么能在 JVM 上测</b>：判据抽到了纯函数
 * {@link LyricSelection#seekTargetMs} 与 {@link LyricSelection#move}，
 * {@code LyricPane} 只负责把「第几行」变成「第几毫秒」再交给出口。
 */
public class LyricSelectionTest {

    /** 三行歌词，时间分别是 1000 / 2000 / 3000。 */
    private static List<LyricLine> threeLines() {
        List<LyricLine> lines = new ArrayList<LyricLine>();
        lines.add(new LyricLine(1000L, "第一句"));
        lines.add(new LyricLine(2000L, "第二句"));
        lines.add(new LyricLine(3000L, "第三句"));
        return lines;
    }

    /**
     * 选中第 N 行 → 回调拿到的毫秒 == 那一行的 {@code timeMs}。
     */
    @Test
    public void selectedLineYieldsThatLinesOwnTime() {
        List<LyricLine> lines = threeLines();
        for (int i = 0; i < lines.size(); i++) {
            long target = LyricSelection.seekTargetMs(lines, i);
            assertEquals("第 " + i + " 行的跳转目标必须等于它自己的 timeMs",
                    lines.get(i).timeMs, target);
        }
    }

    /**
     * 选中第 N 行 → 出口收到的那一毫秒（模拟 {@code LyricPane} 走的路）。
     */
    @Test
    public void seekSinkReceivesTheSelectedLinesTime() {
        final List<Long> got = new ArrayList<Long>();
        List<LyricLine> lines = threeLines();
        // 模拟：选中第 1 行 → 出口被叫 → 拿到那一行的毫秒
        int selected = LyricSelection.move(lines, 0, 1);
        long target = LyricSelection.seekTargetMs(lines, selected);
        got.add(target);
        assertEquals(1, got.size());
        assertEquals("选中第 1 行 → 跳到 2000ms", 2000L, got.get(0).longValue());
    }

    /**
     * 上下键在歌词表里走：往下走一行、往上走一行。
     *
     * <p><b>「还没选中」时往下走落在第 0 行</b>：
     * 基准点定在第一行之前，第一次往下正好落在第一行。
     */
    @Test
    public void moveWalksTheTable() {
        List<LyricLine> lines = threeLines();
        assertEquals("从没有选中往下走 → 第 0 行", 0,
                LyricSelection.move(lines, LyricSelection.NONE, 1));
        assertEquals("往下走 → 第 1 行", 1, LyricSelection.move(lines, 0, 1));
        assertEquals("往上走 → 第 0 行", 0, LyricSelection.move(lines, 1, -1));
    }

    /**
     * 两端自指：车机方控连按不该把焦点甩出列表。
     */
    @Test
    public void endsPointToThemselves() {
        List<LyricLine> lines = threeLines();
        assertEquals("第一行往上停原地", 0, LyricSelection.move(lines, 0, -1));
        assertEquals("最后一行往下停原地", 2, LyricSelection.move(lines, 2, 1));
    }

    /**
     * 没有歌词 / 下标越界：没有跳转目标（-1），出口不该被叫。
     */
    @Test
    public void noTargetWithoutLines() {
        assertEquals(-1L, LyricSelection.seekTargetMs(null, 0));
        assertEquals(-1L, LyricSelection.seekTargetMs(threeLines(), -1));
        assertEquals(-1L, LyricSelection.seekTargetMs(threeLines(), 3));
        assertEquals("空表时移动没有目标", LyricSelection.NONE,
                LyricSelection.move(java.util.Collections.<LyricLine>emptyList(),
                        LyricSelection.NONE, 1));
    }

    /**
     * 逐字高亮的判据：唱到第几个字就亮几个字。
     */
    @Test
    public void wordHighlightFollowsTheSungCharacter() {
        List<LyricWord> words = Arrays.asList(
                new LyricWord(1000L, 500L, 0, 1),
                new LyricWord(1500L, 500L, 1, 1),
                new LyricWord(2000L, 500L, 2, 1));
        assertEquals("还没唱到第一个字", 0, LyricWordTimeline.litCharCount(words, 999L));
        assertEquals("唱到第一个字", 1, LyricWordTimeline.litCharCount(words, 1000L));
        assertEquals("唱到第二个字", 2, LyricWordTimeline.litCharCount(words, 1500L));
        assertEquals("唱完第三个字", 3, LyricWordTimeline.litCharCount(words, 2500L));
        assertTrue("没有字级表时是 0", LyricWordTimeline.litCharCount(null, 1000L) == 0);
    }
}
