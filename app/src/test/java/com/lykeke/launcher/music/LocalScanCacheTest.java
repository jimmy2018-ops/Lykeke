package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 启动预热开关的判定单测（纯 JVM）。
 *
 * 扫完了是空也不再自动扫**。这三条是「启动后延迟扫一次」不会退化成
 * 「每次启动都扫一遍全盘」的全部依据，所以逐条断言。
 *
 * <p>同时验证缓存本身的发布 / 收尾 / 订阅派发形状——曲库页靠
 * {@code onSongs} + {@code onFinished} 两条回调判五态，形状错了页面就停在「正在扫描…」。
 */
public class LocalScanCacheTest {

    @After
    public void tearDown() {
        LocalScanCache.clear();
    }

    // ---------------- 要不要起扫 ----------------

    /** 全新进程：没在扫、没结果、也没收尾过 —— 该起扫。 */
    @Test
    public void freshProcessNeedsWarmup() {
        assertTrue(LocalScanCache.needsWarmup(false, false, 0));
    }

    /** 已有结果：直接用，不重扫。 */
    @Test
    public void existingSongsDoNotNeedAWarmup() {
        assertFalse(LocalScanCache.needsWarmup(false, true, 6));
    }

    /** 有人在扫：不许再叠一路（两路结果会互相覆盖）。 */
    @Test
    public void anOngoingScanBlocksAWarmup() {
        assertFalse(LocalScanCache.needsWarmup(true, false, 0));
    }

    /** 扫完了是空的：那是事实（没拷歌进来），不自动重试。 */
    @Test
    public void emptySettledLibraryDoesNotAutoRetry() {
        assertFalse(LocalScanCache.needsWarmup(false, true, 0));
    }

    // ---------------- 缓存里能不能直接显示 ----------------

    /** 收尾过且有歌 —— 曲库页可以直接用缓存，不必再扫。 */
    @Test
    public void reusableOnlyWhenSettledAndNonEmpty() {
        assertTrue(LocalScanCache.hasReusableResult(true, 6));
        assertFalse("没歌当然没得复用", LocalScanCache.hasReusableResult(true, 0));
        assertFalse("还在扫的结果不是最终态，不能直接当曲库", LocalScanCache.hasReusableResult(false, 6));
    }

    // ---------------- 发布 / 收尾 ----------------

    /** 发布换代：每次拿到新对象（不可变），条数跟着变。 */
    @Test
    public void publishReplacesTheSnapshot() {
        LocalScanCache.publish(one("a"));
        assertEquals(1, LocalScanCache.size());
        LocalScanCache.publish(one("b"));
        assertEquals(1, LocalScanCache.size());
        assertEquals("b", LocalScanCache.snapshot().get(0).title);
    }

    /** 快照不可变：外面改它会抛，缓存不会被改乱。 */
    @Test
    public void snapshotIsUnmodifiable() {
        LocalScanCache.publish(one("a"));
        try {
            LocalScanCache.snapshot().clear();
            org.junit.Assert.fail("快照应当不可变");
        } catch (UnsupportedOperationException expected) {
            // 正是要的行为
        }
        assertEquals(1, LocalScanCache.size());
    }

    /** 收尾把两个状态位翻好，并派发一次 onFinished。 */
    @Test
    public void settleMarksFinishedAndNotifies() {
        final List<Integer> finished = new ArrayList<Integer>();
        LocalScanCache.addListener(new LocalScanCache.Listener() {
            @Override
            public void onSongs(List<LocalSong> songs) {
            }

            @Override
            public void onFinished(int total) {
                finished.add(total);
            }
        });
        LocalScanCache.beginScan();
        assertTrue(LocalScanCache.scanning());
        LocalScanCache.settle(one("a"));
        assertFalse("收尾后不该还标着在扫", LocalScanCache.scanning());
        assertTrue(LocalScanCache.settled());
        assertEquals(Arrays.asList(1), finished);
    }

    /** 收尾传 null：只改状态、不动内容（预热失败时走这条）。 */
    @Test
    public void settleWithNullKeepsContent() {
        LocalScanCache.publish(one("a"));
        LocalScanCache.settle(null);
        assertEquals(1, LocalScanCache.size());
        assertTrue(LocalScanCache.settled());
    }

    /** 订阅方收到发布的那份快照；退订后不再收到。 */
    @Test
    public void listenersReceivePublishesAndCanUnsubscribe() {
        final List<Integer> counts = new ArrayList<Integer>();
        LocalScanCache.Listener listener = new LocalScanCache.Listener() {
            @Override
            public void onSongs(List<LocalSong> songs) {
                counts.add(songs.size());
            }

            @Override
            public void onFinished(int total) {
            }
        };
        LocalScanCache.addListener(listener);
        LocalScanCache.publish(one("a"));
        LocalScanCache.publish(two());
        assertEquals(Arrays.asList(1, 2), counts);

        LocalScanCache.removeListener(listener);
        LocalScanCache.publish(one("c"));
        assertEquals("退订之后不该再收到", Arrays.asList(1, 2), counts);
    }

    /** 某个订阅方抛异常不影响其余订阅方（一个页面渲染炸了不该让曲库停更）。 */
    @Test
    public void oneBrokenListenerDoesNotStarveTheOthers() {
        final int[] good = {0};
        LocalScanCache.addListener(new LocalScanCache.Listener() {
            @Override
            public void onSongs(List<LocalSong> songs) {
                throw new IllegalStateException("模拟页面渲染炸了");
            }

            @Override
            public void onFinished(int total) {
            }
        });
        LocalScanCache.addListener(new LocalScanCache.Listener() {
            @Override
            public void onSongs(List<LocalSong> songs) {
                good[0]++;
            }

            @Override
            public void onFinished(int total) {
            }
        });
        LocalScanCache.publish(one("a"));
        assertEquals(1, good[0]);
    }

    /** clear 复位三态与订阅（恢复出厂 / 单测）。 */
    @Test
    public void clearResetsEverything() {
        LocalScanCache.publish(two());
        LocalScanCache.settle(null);
        LocalScanCache.clear();
        assertEquals(0, LocalScanCache.size());
        assertFalse(LocalScanCache.scanning());
        assertFalse(LocalScanCache.settled());
        assertTrue(LocalScanCache.needsWarmup(
                LocalScanCache.scanning(), LocalScanCache.settled(), LocalScanCache.size()));
    }

    /** 快照是同一个对象引用（不每次拷贝）：曲库页高频读它，不该每次 O(n) 复制。 */
    @Test
    public void snapshotIsTheSameInstanceUntilRepublished() {
        LocalScanCache.publish(one("a"));
        assertSame(LocalScanCache.snapshot(), LocalScanCache.snapshot());
    }

    // ---------------- 工具 ----------------

    private static LocalSong song(String title) {
        return new LocalSong(1L, title, "艺人", "", 200_000L, "/m/" + title + ".mp3", 1L);
    }

    private static List<LocalSong> one(String title) {
        return new ArrayList<LocalSong>(Arrays.asList(song(title)));
    }

    private static List<LocalSong> two() {
        return new ArrayList<LocalSong>(Arrays.asList(song("a"), song("b")));
    }
}
