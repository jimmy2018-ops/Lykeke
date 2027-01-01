package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** {@link LyricCacheEviction} 淘汰规则与落盘集成的单元测试。不依赖 Android 框架。 */
public class LyricCacheEvictionTest {

    private static final String TITLE = "海阔天空";
    private static final String ARTIST = "Beyond";
    private static final int DURATION = 326;

    private static final String LRC = "[00:01.00]今天我\n"
            + "[00:05.50]寒夜里看雪飘过\n";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static LyricCacheEviction.Entry entry(String name, long size, long modified) {
        return new LyricCacheEviction.Entry(name, size, modified);
    }

    // ---------------- 纯函数：planEviction ----------------

    @Test
    public void underLimitKeepsEverything() {
        List<LyricCacheEviction.Entry> entries = new ArrayList<LyricCacheEviction.Entry>();
        entries.add(entry("a.lrc", 100L, 1L));
        entries.add(entry("b.lrc", 100L, 2L));

        assertTrue("没超上限一条都不删", LyricCacheEviction.planEviction(entries, 1000L).isEmpty());
        assertTrue("刚好等于上限也不删", LyricCacheEviction.planEviction(entries, 200L).isEmpty());
    }

    @Test
    public void overLimitDropsOldestFirst() {
        List<LyricCacheEviction.Entry> entries = new ArrayList<LyricCacheEviction.Entry>();
        entries.add(entry("new.lrc", 100L, 300L));
        entries.add(entry("old.lrc", 100L, 100L));
        entries.add(entry("mid.lrc", 100L, 200L));

        List<String> victims = LyricCacheEviction.planEviction(entries, 250L);

        assertEquals("超 50 字节删一条就够", 1, victims.size());
        assertEquals("old 最旧，先删 old", "old.lrc", victims.get(0));
    }

    @Test
    public void overLimitDropsAsManyAsNeeded() {
        List<LyricCacheEviction.Entry> entries = new ArrayList<LyricCacheEviction.Entry>();
        entries.add(entry("a.lrc", 100L, 1L));
        entries.add(entry("b.lrc", 100L, 2L));
        entries.add(entry("c.lrc", 100L, 3L));

        List<String> victims = LyricCacheEviction.planEviction(entries, 100L);

        assertEquals(2, victims.size());
        assertEquals("a.lrc", victims.get(0));
        assertEquals("b.lrc", victims.get(1));
    }

    @Test
    public void justWrittenFileIsAlwaysKept() {
        List<LyricCacheEviction.Entry> entries = new ArrayList<LyricCacheEviction.Entry>();
        entries.add(entry("fresh.lrc", 100L, 1L));
        entries.add(entry("other.lrc", 100L, 2L));

        // fresh 是最旧的（模拟时钟被拨回 / 车机 RTC 不准），仍必须保住
        List<String> victims = LyricCacheEviction.planEviction(entries, 100L, "fresh.lrc");

        assertEquals(1, victims.size());
        assertEquals("刚写入的要保住，删别人", "other.lrc", victims.get(0));
    }

    @Test
    public void justWrittenFileStaysWhenItIsTheOnlyOne() {
        List<LyricCacheEviction.Entry> entries = new ArrayList<LyricCacheEviction.Entry>();
        entries.add(entry("only.lrc", 500L, 1L));

        assertTrue("只剩刚写入的那一条时宁可超限也不删它",
                LyricCacheEviction.planEviction(entries, 100L, "only.lrc").isEmpty());
    }

    @Test
    public void tiesBreakByNameSoResultIsDeterministic() {
        List<LyricCacheEviction.Entry> entries = new ArrayList<LyricCacheEviction.Entry>();
        entries.add(entry("z.lrc", 60L, 7L));
        entries.add(entry("a.lrc", 60L, 7L));

        List<String> victims = LyricCacheEviction.planEviction(entries, 60L);

        assertEquals(1, victims.size());
        assertEquals("同修改时间按名字定序", "a.lrc", victims.get(0));
    }

    @Test
    public void nullAndEmptyInputsAreSafe() {
        assertTrue(LyricCacheEviction.planEviction(null, 0L).isEmpty());
        assertTrue(LyricCacheEviction.planEviction(
                Collections.<LyricCacheEviction.Entry>emptyList(), 0L).isEmpty());
        assertEquals("含 null 条目时只淘汰真正超出的那一条", 1,
                LyricCacheEviction.planEviction(
                        Arrays.asList(null, entry("a.lrc", 1L, 1L)), 0L).size());
    }

    @Test
    public void limitIsTheContracted10Mb() {
        assertEquals("派单红线：歌词缓存 ≤ 10MB", 10L * 1024L * 1024L,
                LyricFetcher.CACHE_LIMIT_BYTES);
    }

    // ---------------- 文件系统：trim ----------------

    @Test
    public void trimOnlyTouchesLrcFiles() throws Exception {
        File dir = tmp.newFolder(LyricFetcher.CACHE_DIR);
        write(dir, "a.lrc", 200L, 1L);
        write(dir, "junk.tmp", 200L, 1L);

        LyricCacheEviction.trim(dir, 100L, null);

        assertFalse("超限的 .lrc 被删", new File(dir, "a.lrc").exists());
        assertTrue("别的后缀不归它管", new File(dir, "junk.tmp").exists());
    }

    @Test
    public void trimKeepsJustWrittenFileOnDisk() throws Exception {
        File dir = tmp.newFolder(LyricFetcher.CACHE_DIR);
        write(dir, "fresh.lrc", 200L, 1L);
        write(dir, "other.lrc", 200L, 2L);

        LyricCacheEviction.trim(dir, 100L, "fresh.lrc");

        assertTrue("刚写入的留下", new File(dir, "fresh.lrc").exists());
        assertFalse("别人被删", new File(dir, "other.lrc").exists());
        assertEquals("总量只剩刚写入那份", 200L, LyricCacheEviction.totalBytes(dir));
    }

    @Test
    public void trimOnMissingDirIsSilent() {
        LyricCacheEviction.trim(null, 100L, null);
        LyricCacheEviction.trim(new File(tmp.getRoot(), "nope"), 100L, null);
        assertEquals(0L, LyricCacheEviction.totalBytes(null));
    }

    // ---------------- 集成：落盘后自动淘汰 ----------------

    @Test
    public void cacheWriteEvictsOldestUntilUnderLimit() throws Exception {
        File dir = tmp.newFolder(LyricFetcher.CACHE_DIR);
        // 先塞满 10MB + 1KB 的旧条目，共 11 份
        long chunk = LyricFetcher.CACHE_LIMIT_BYTES / 10L;
        for (int i = 0; i < 11; i++) {
            write(dir, "old" + i + ".lrc", chunk, 1000L + i);
        }
        long before = LyricCacheEviction.totalBytes(dir);
        assertTrue("前置条件：已超上限", before > LyricFetcher.CACHE_LIMIT_BYTES);

        LyricFetcher fetcher = new LyricFetcher(dir,
                Collections.<ILyricProvider>singletonList(good()));
        LyricFetcher.Result r = fetcher.load(null, TITLE, ARTIST, DURATION);

        assertEquals("新歌词照常写入并返回", "kugou", r.source);
        assertTrue("总量回到上限内",
                LyricCacheEviction.totalBytes(dir) <= LyricFetcher.CACHE_LIMIT_BYTES);
        File fresh = new File(dir, LyricFetcher.cacheKey(TITLE, ARTIST) + LocalLyric.LRC_EXT);
        assertTrue("刚写入的必须保留", fresh.isFile());
        assertFalse("最旧的 old0 被删", new File(dir, "old0.lrc").exists());
        assertTrue("较新的 old10 还在", new File(dir, "old10.lrc").exists());
    }

    @Test
    public void cacheWriteLeavesEverythingAloneWhenUnderLimit() throws Exception {
        File dir = tmp.newFolder(LyricFetcher.CACHE_DIR);
        write(dir, "keep.lrc", 100L, 1L);

        new LyricFetcher(dir, Collections.<ILyricProvider>singletonList(good()))
                .load(null, TITLE, ARTIST, DURATION);

        assertTrue("没超上限不淘汰任何已有文件", new File(dir, "keep.lrc").exists());
    }

    private static void write(File dir, String name, long size, long modified) throws Exception {
        File file = new File(dir, name);
        FileOutputStream out = new FileOutputStream(file);
        try {
            byte[] buf = new byte[(int) size];
            Arrays.fill(buf, (byte) 'x');
            out.write(buf);
        } finally {
            out.close();
        }
        if (!file.setLastModified(modified * 1000L)) {
            throw new IllegalStateException("无法设置修改时间：" + name);
        }
    }

    private static ILyricProvider good() {
        return new ILyricProvider() {
            @Override
            public List<LyricLine> fetch(String title, String artist, int durationSec) {
                return Lrc.parse(LRC);
            }

            @Override
            public Hit fetchHit(String title, String artist, int durationSec) {
                return new Hit(Lrc.parse(LRC), TITLE, ARTIST, DURATION);
            }

            @Override
            public String name() {
                return "kugou";
            }
        };
    }
}
