package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>守三件事：
 * ① {@link DesktopLyricController#windowOf} 的夹边 / 越界 / 空表 / 半径 0 语义；
 * ② 窗口行数与 {@link DesktopLyricController#WINDOW_RADIUS} 恒等（{@code rowCount()} 的唯一来源）；
 * ③ 返回的是文本串列表、不返回 null——界面不需要再做防御性判空。
 */
public class LyricWindowTest {

    private static final int RADIUS = DesktopLyricController.WINDOW_RADIUS;

    private static List<String> lines(int count) {
        List<String> all = new ArrayList<String>(count);
        for (int i = 0; i < count; i++) {
            all.add("L" + i);
        }
        return all;
    }

    // ---------------- 1. 行数口径 ----------------

    @Test
    public void windowRadiusIsTwoSoTheStageHasFiveRows() {
        assertEquals(2, RADIUS);
        assertEquals(5, RADIUS * 2 + 1);
        assertEquals(RADIUS * 2 + 1, LyricStageView.rowCount());
    }

    // ---------------- 2. 居中窗口 ----------------

    @Test
    public void middleLineGetsAFullyCentredWindow() {
        List<String> all = lines(10);
        assertEquals(Arrays.asList("L3", "L4", "L5", "L6", "L7"),
                DesktopLyricController.windowOf(all, 5, RADIUS));
    }

    @Test
    public void windowKeepsTheDisplayOrderOfTheSourceList() {
        List<String> window = DesktopLyricController.windowOf(lines(10), 5, RADIUS);
        for (int i = 1; i < window.size(); i++) {
            assertTrue("窗口顺序必须与歌词顺序一致",
                    window.get(i - 1).compareTo(window.get(i)) < 0);
        }
    }

    // ---------------- 3. 夹边 ----------------

    @Test
    public void firstLineClampsToTheHeadWithoutPadding() {
        assertEquals(Arrays.asList("L0", "L1", "L2", "L3", "L4"),
                DesktopLyricController.windowOf(lines(10), 0, RADIUS));
    }

    @Test
    public void lastLineClampsToTheTailWithoutPadding() {
        assertEquals(Arrays.asList("L5", "L6", "L7", "L8", "L9"),
                DesktopLyricController.windowOf(lines(10), 9, RADIUS));
    }

    @Test
    public void nearHeadStillKeepsTheWindowFullSize() {
        // current=1：居中会得到 -1..3，必须先夹回 0..4 而不是留空行
        assertEquals(Arrays.asList("L0", "L1", "L2", "L3", "L4"),
                DesktopLyricController.windowOf(lines(10), 1, RADIUS));
    }

    @Test
    public void shortListReturnsTheWholeList() {
        assertEquals(Arrays.asList("L0", "L1", "L2"),
                DesktopLyricController.windowOf(lines(3), 1, RADIUS));
    }

    @Test
    public void listShorterThanTheWindowNeverPadsEmptyLines() {
        List<String> window = DesktopLyricController.windowOf(lines(2), 0, RADIUS);
        assertEquals(2, window.size());
        for (String line : window) {
            assertTrue("不许补空行", !line.trim().isEmpty());
        }
    }

    // ---------------- 4. 空表 / 越界 / 半径 0 ----------------

    @Test
    public void nullOrEmptyListYieldsAnEmptyWindow() {
        assertNotNull(DesktopLyricController.windowOf(null, 0, RADIUS));
        assertTrue(DesktopLyricController.windowOf(null, 0, RADIUS).isEmpty());
        assertTrue(DesktopLyricController.windowOf(new ArrayList<String>(), 0, RADIUS).isEmpty());
    }

    @Test
    public void outOfRangeCurrentYieldsAnEmptyWindow() {
        assertTrue(DesktopLyricController.windowOf(lines(5), -1, RADIUS).isEmpty());
        assertTrue(DesktopLyricController.windowOf(lines(5), 5, RADIUS).isEmpty());
        assertTrue(DesktopLyricController.windowOf(lines(5), 99, RADIUS).isEmpty());
    }

    @Test
    public void radiusZeroGivesOnlyTheCurrentLine() {
        assertEquals(Arrays.asList("L3"), DesktopLyricController.windowOf(lines(10), 3, 0));
    }

    @Test
    public void negativeRadiusIsTreatedAsZero() {
        assertEquals(Arrays.asList("L3"), DesktopLyricController.windowOf(lines(10), 3, -4));
    }

    @Test
    public void radiusBiggerThanTheListStillReturnsEverything() {
        assertEquals(lines(4), DesktopLyricController.windowOf(lines(4), 2, 10));
    }

    // ---------------- 5. 结果不可被调用方改坏源表 ----------------

    @Test
    public void returnedWindowIsIndependentFromTheSourceList() {
        List<String> all = lines(10);
        List<String> window = DesktopLyricController.windowOf(all, 5, RADIUS);
        window.set(0, "changed");
        assertEquals("L3", all.get(3));
    }
}
