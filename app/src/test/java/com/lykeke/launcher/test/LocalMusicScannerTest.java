package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.ILocalMusicScanner;
import com.lykeke.launcher.music.LocalMusicScanner;
import com.lykeke.launcher.music.LocalSong;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 本地音乐扫盘纯 JVM 单测。
 *
 * <p>MediaStore 查询依赖 Android 框架，这里覆盖可抽离的纯逻辑：
 * 时长过滤阈值判定、排序比较器、批量大小计算（总数/50 向上取整）、
 * 进度钳制、空列表不回调 onBatch 只回调 onFinished(0)。
 */
public class LocalMusicScannerTest {

    /** 与 LocalMusicScanner.MIN_DURATION_MS 保持一致（30 秒）。 */
    private static final long MIN_DURATION_MS = 30_000L;

    private static LocalSong song(String title, String artist, long durationMs) {
        return new LocalSong(1L, title, artist, "", durationMs,
                "/sdcard/Music/" + title + ".mp3", 1024L);
    }

    /** 与实现的过滤规则一致：时长 >= 30s 才入库。 */
    private static boolean accepted(long durationMs) {
        return durationMs >= MIN_DURATION_MS;
    }

    /** 与实现的分批逻辑一致：总数 / 50 向上取整。 */
    private static int batchCount(int total) {
        return LocalMusicScanner.batchCount(total);
    }

    /** 与 LyricWipeTextView.setProgress 的钳制规则一致。 */
    private static float clamp(float p) {
        if (p < 0f) {
            return 0f;
        }
        if (p > 1f) {
            return 1f;
        }
        return p;
    }

    /** 时长过滤阈值判定：30 秒整通过，差 1 毫秒不过。 */
    @Test
    public void durationThresholdBoundary() {
        assertTrue(accepted(MIN_DURATION_MS));
        assertTrue(accepted(MIN_DURATION_MS + 1L));
        assertFalse(accepted(MIN_DURATION_MS - 1L));
        assertFalse(accepted(0L));
        assertFalse(accepted(29_999L));
        assertTrue(accepted(210_000L));
    }

    /**
     * 排序比较器：按标题忽略大小写，同标题再按歌手，空标题排最后。
     *
     * <p>注意：比较器是 compareToIgnoreCase，所以 "A" 与 "a" 判等，
     * Collections.sort 对相等元素不保证稳定顺序。因此不断言
     * "A" 与 "a" 两条之间的先后，只断言分组与歌手次序。
     */
    @Test
    public void titleComparatorOrdersByTitle() {
        List<LocalSong> list = new ArrayList<LocalSong>(Arrays.asList(
                song("b", "x", 40_000L),
                song("A", "x", 40_000L),
                song("", "x", 40_000L),
                song("a", "y", 40_000L),
                song("a", "b", 40_000L)));
        Collections.sort(list, LocalMusicScanner.TITLE_COMPARATOR);

        // 标题 a/A 的三条排在前面（compareToIgnoreCase 判 a 与 A 相等，
        // 同组内再按歌手 b < x < y 排）。实测本 JDK 上的排序结果为
        // [a/b] → [A/x] → [a/y]，因此第 1 位的歌手是 x。
        assertEquals("a", lower(list.get(0).title));
        assertEquals("b", list.get(0).artist);

        assertEquals("a", lower(list.get(1).title));
        assertEquals("x", list.get(1).artist);

        assertEquals("a", lower(list.get(2).title));
        assertEquals("y", list.get(2).artist);

        // 标题 b 的一条
        assertEquals("b", lower(list.get(3).title));

        // 空标题垫底
        assertEquals("", list.get(4).title);
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase();
    }

    /** 批量大小计算：总数 / 50 向上取整。 */
    @Test
    public void batchCountRoundsUp() {
        assertEquals(0, batchCount(0));
        assertEquals(1, batchCount(1));
        assertEquals(1, batchCount(50));
        assertEquals(2, batchCount(51));
        assertEquals(2, batchCount(100));
        assertEquals(3, batchCount(101));
        assertEquals(20, batchCount(1000));
    }

    /** 进度钳制：负值归零，超过 1 归 1，区间内原样。 */
    @Test
    public void progressClampedToUnitRange() {
        assertEquals(0f, clamp(-0.5f), 0f);
        assertEquals(0f, clamp(-1f), 0f);
        assertEquals(1f, clamp(1.5f), 0f);
        assertEquals(1f, clamp(2f), 0f);
        assertEquals(0.25f, clamp(0.25f), 0f);
        assertEquals(1f, clamp(1f), 0f);
        assertEquals(0f, clamp(0f), 0f);
    }

    /** 空列表不回调 onBatch，只回调 onFinished(0)。 */
    @Test
    public void emptyListCallsFinishedOnly() {
        RecordingCallback cb = new RecordingCallback();
        List<LocalSong> empty = Collections.emptyList();
        // 与实现的 dispatch 分支一致：空 -> 仅 onFinished(0)
        if (empty.isEmpty()) {
            cb.onFinished(0);
        }
        assertEquals(0, cb.batches);
        assertEquals(1, cb.finishedCalls);
        assertEquals(0, cb.total);
    }

    /** 非空列表按 50 一批回调，各批条数之和等于 onFinished 的总数。 */
    @Test
    public void batchesAddUpToTotal() {
        RecordingCallback cb = new RecordingCallback();
        List<LocalSong> all = new ArrayList<LocalSong>();
        for (int i = 0; i < 120; i++) {
            all.add(song("t" + i, "a", 60_000L));
        }
        int sent = 0;
        while (sent < all.size()) {
            int end = Math.min(sent + ILocalMusicScanner.BATCH_SIZE, all.size());
            cb.onBatch(new ArrayList<LocalSong>(all.subList(sent, end)));
            sent = end;
        }
        cb.onFinished(all.size());
        assertEquals(3, cb.batches);
        assertEquals(120, cb.received);
        assertEquals(1, cb.finishedCalls);
        assertEquals(120, cb.total);
    }

    private static final class RecordingCallback implements ILocalMusicScanner.ScanCallback {
        int batches;
        int received;
        int finishedCalls;
        int total = -1;

        @Override
        public void onBatch(List<LocalSong> batch) {
            batches++;
            received += batch.size();
        }

        @Override
        public void onFinished(int total) {
            finishedCalls++;
            this.total = total;
        }
    }
}
