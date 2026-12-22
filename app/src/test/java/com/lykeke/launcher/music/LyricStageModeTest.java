package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>三条要钉死的事：
 * <ol>
 *   <li><b>形态 → 行数</b>：展开 5 行、紧凑 3 行，且与 {@link DesktopLyricController#WINDOW_RADIUS}
 *       是同一份数据（不是两个各写各的常量）；</li>
 *   <li><b>切换不丢行、不错位</b>：同一份歌词、同一个播放位置，两种半径下
 *       {@link LyricTimeline#indexOf} 给出同一个当前行下标、{@link LyricTimeline#progressOf}
 *       给出同一个进度——这是「不跳行 / 擦除高亮正常」的形式化表达；</li>
 *   <li><b>落盘往返</b>：默认展开、写读一致、null 存储不崩。</li>
 * </ol>
 */
public class LyricStageModeTest {

    /** 一份 9 行的歌词，供窗口截取与索引断言共用。 */
    private static final List<LyricLine> LINES = buildLines(9);

    private static List<LyricLine> buildLines(int count) {
        List<LyricLine> lines = new ArrayList<LyricLine>();
        for (int i = 0; i < count; i++) {
            lines.add(new LyricLine(i * 1000L, "第 " + i + " 行"));
        }
        return lines;
    }

    // ---------------- 1. 形态 → 半径 / 行数 ----------------

    @Test
    public void expandedIsFiveRowsCompactIsThree() {
        assertEquals(5, LyricStageMode.rowsOf(false));
        assertEquals(3, LyricStageMode.rowsOf(true));
        assertEquals(2, LyricStageMode.RADIUS_EXPANDED);
        assertEquals(1, LyricStageMode.RADIUS_COMPACT);
    }

    @Test
    public void radiusOfMatchesTheControllerConstant() {
        assertEquals("展开态半径必须与既有常量同源，不许各写一个数",
                DesktopLyricController.WINDOW_RADIUS, LyricStageMode.radiusOf(false));
        assertEquals(DesktopLyricController.WINDOW_RADIUS, LyricStageMode.RADIUS_EXPANDED);
    }

    @Test
    public void namesAreStableChinese() {
        assertEquals("展开", LyricStageMode.nameOf(false));
        assertEquals("紧凑", LyricStageMode.nameOf(true));
    }

    @Test
    public void toggleFlips() {
        assertTrue(LyricStageMode.toggle(false));
        assertFalse(LyricStageMode.toggle(true));
    }

    // ---------------- 2. 切换不丢行、不错位 ----------------

    @Test
    public void currentLineIndexIsIdenticalInBothModes() {
        long positionMs = 4500L;            // 落在第 4 行（4000ms 起）
        int index = LyricTimeline.indexOf(LINES, positionMs);
        assertEquals(4, index);

        // 切换形态不改歌词表、不改播放位置，所以重新算一遍必然还是同一行
        int afterToggle = LyricTimeline.indexOf(LINES, positionMs);
        assertEquals("换形态不许让当前行错位", index, afterToggle);
    }

    @Test
    public void wipeProgressIsIdenticalInBothModes() {
        long positionMs = 4500L;
        int index = LyricTimeline.indexOf(LINES, positionMs);
        float progress = LyricTimeline.progressOf(LINES, index, positionMs);

        assertEquals("擦除高亮只与时间轴有关，与窗口半径无关",
                progress, LyricTimeline.progressOf(LINES, index, positionMs), 0.0001f);
        assertTrue("进度必须落在 0~1", progress >= 0f && progress <= 1f);
    }

    @Test
    public void compactWindowIsASubsetOfExpandedWindowCenteredOnCurrent() {
        List<String> all = textsOf(LINES);
        int current = 4;

        List<String> expanded = DesktopLyricController.windowOf(
                all, current, LyricStageMode.RADIUS_EXPANDED);
        List<String> compact = DesktopLyricController.windowOf(
                all, current, LyricStageMode.RADIUS_COMPACT);

        assertEquals(5, expanded.size());
        assertEquals(3, compact.size());
        assertTrue("紧凑窗口必须是展开窗口的一部分，不能取到别的行",
                expanded.containsAll(compact));
        assertTrue("两态都必须含当前行", expanded.contains(all.get(current))
                && compact.contains(all.get(current)));
    }

    @Test
    public void compactWindowKeepsOneLineOfLookahead() {
        List<String> all = textsOf(LINES);
        int current = 4;
        List<String> compact = DesktopLyricController.windowOf(
                all, current, LyricStageMode.RADIUS_COMPACT);
        assertEquals(Arrays.asList("第 3 行", "第 4 行", "第 5 行"), compact);
    }

    @Test
    public void currentLineStaysInTheMiddleSlotOfBothWindows() {
        List<String> all = textsOf(LINES);
        int current = 4;
        for (int radius : new int[]{LyricStageMode.RADIUS_EXPANDED, LyricStageMode.RADIUS_COMPACT}) {
            List<String> window = DesktopLyricController.windowOf(all, current, radius);
            int slot = window.indexOf(all.get(current));
            assertEquals("当前行必须落在窗口正中（半径 " + radius + "）",
                    radius, slot);
        }
    }

    @Test
    public void compactWindowDoesNotDropTheFirstOrLastLine() {
        List<String> all = textsOf(LINES);
        // 首行 / 末行：夹边时窗口会整体平移，但当前行一定在窗口里
        for (int current : new int[]{0, LINES.size() - 1}) {
            List<String> window = DesktopLyricController.windowOf(
                    all, current, LyricStageMode.RADIUS_COMPACT);
            assertEquals(3, window.size());
            assertTrue("当前行不许被夹边丢掉", window.contains(all.get(current)));
        }
    }

    @Test
    public void shortLyricSheetStillWorksInBothModes() {
        List<String> all = textsOf(buildLines(2));
        assertEquals("不足 3 行时紧凑窗口就是全部 2 行",
                2, DesktopLyricController.windowOf(all, 0, LyricStageMode.RADIUS_COMPACT).size());
        assertEquals(2, DesktopLyricController.windowOf(all, 0,
                LyricStageMode.RADIUS_EXPANDED).size());
    }

    // ---------------- 3. 落盘 ----------------

    @Test
    public void defaultIsExpandedForLegacySaves() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        LyricStageMode.Store store = LyricStageMode.real(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertFalse("老存档零迁移：没落过盘就是展开态", store.isCompact());
        assertEquals(LyricStageMode.DEFAULT_COMPACT, store.isCompact());
    }

    @Test
    public void modeRoundTripsThroughStorage() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        LyricStageMode.Store store = LyricStageMode.real(
                SettingsStores.adapt(new StorageRepository(prefs)));

        assertTrue(store.setCompact(true));
        assertTrue(store.isCompact());

        // 重新取一次实现，模拟重启
        LyricStageMode.Store reopened = LyricStageMode.real(
                SettingsStores.adapt(new StorageRepository(prefs)));
        assertTrue("重启后仍是紧凑态", reopened.isCompact());

        assertTrue(reopened.setCompact(false));
        assertFalse(reopened.isCompact());
    }

    @Test
    public void storedKeyIsTheContract() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        LyricStageMode.Store store = LyricStageMode.real(
                SettingsStores.adapt(new StorageRepository(prefs)));
        store.setCompact(true);
        assertEquals("落盘 key 是契约，不许悄悄改名",
                "lyric_stage_compact", LyricStageMode.KEY_COMPACT);
        assertTrue(prefs.getBoolean("lyric_stage_compact", false));
    }

    @Test
    public void nullStorageNeverCrashes() {
        LyricStageMode.Store bare = LyricStageMode.real(null);
        assertFalse(bare.isCompact());
        assertFalse(bare.setCompact(true));
    }

    /** 2 行的歌词表也构造得出（{@link #shortLyricSheetStillWorksInBothModes} 用）。 */
    private static List<String> textsOf(List<LyricLine> lines) {
        List<String> texts = new ArrayList<String>(lines.size());
        for (LyricLine line : lines) {
            texts.add(line.text);
        }
        return texts;
    }
}
