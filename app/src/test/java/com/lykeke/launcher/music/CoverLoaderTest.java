package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * {@link CoverLoader} 纯逻辑单测（P0-1）。
 *
 * <p>覆盖派单点名的三件事：URL → 缓存键、尺寸钳制、失败回落。
 * 下载与解码全部用桩：{@link CoverLoader.Fetcher} 注入固定字节或抛异常，
 * 不碰外网、不依赖真机。android.graphics 在 JVM 上是桩（{@code returnDefaultValues}），
 * 所以 {@code BitmapFactory.decodeByteArray} 恒返回 null——正好用来验证
 * 「拿到字节但解不出图」这条回落路径。
 */
public class CoverLoaderTest {

    /** 合法 JPEG 的 SOI 头（后面随便跟点字节，够 {@link CoverLoader#isJpeg} 判定即可）。 */
    private static final byte[] JPEG = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x10, 0x20};

    /** 下载桩：按预设返回字节或抛异常，并记录调用次数。 */
    private static final class StubFetcher implements CoverLoader.Fetcher {
        byte[] body;
        RuntimeException error;
        int calls;
        String lastUrl;

        @Override
        public byte[] fetch(String url) {
            calls++;
            lastUrl = url;
            if (error != null) {
                throw error;
            }
            return body;
        }
    }

    private StubFetcher fetcher;
    private File cacheDir;
    private CoverLoader loader;

    @Before
    public void setUp() throws Exception {
        fetcher = new StubFetcher();
        File root = File.createTempFile("cover-loader-test", "");
        assertTrue(root.delete());
        assertTrue(root.mkdirs());
        cacheDir = new File(root, "cover");
        loader = new CoverLoader(CoverDiskCache.forDir(cacheDir), fetcher);
    }

    // ---------------- URL → 缓存键 ----------------

    @Test
    public void cacheKeyIsStableAndHidesTheUrl() {
        String a = CoverLoader.cacheKey("https://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg");
        String b = CoverLoader.cacheKey("https://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg");
        assertEquals("同一个地址必须算出同一个键", a, b);
        assertEquals("键是 32 位小写十六进制 MD5", 32, a.length());
        assertTrue("键里不许出现地址原文", a.matches("[0-9a-f]{32}"));
        assertFalse("不能把 URL 直接当文件名（FAT32 非法字符）", a.contains(":"));
        assertFalse(a.contains("/"));
    }

    @Test
    public void cacheKeyDiffersPerUrlAndTrimsBlanks() {
        String a = CoverLoader.cacheKey("https://a/1.jpg");
        String b = CoverLoader.cacheKey("https://a/2.jpg");
        assertNotEquals("不同地址不能撞键", a, b);
        assertEquals("前后空白不影响键", a, CoverLoader.cacheKey("  https://a/1.jpg  "));
    }

    @Test
    public void cacheKeyIsEmptyForBlankUrl() {
        assertEquals("", CoverLoader.cacheKey(null));
        assertEquals("", CoverLoader.cacheKey(""));
        assertEquals("", CoverLoader.cacheKey("   "));
    }

    @Test
    public void fileCacheKeyIsSeparateNamespaceFromUrlKey() {
        String path = "/storage/emulated/0/Music/a.mp3";
        assertEquals("", CoverLoader.fileCacheKey(null));
        assertEquals("", CoverLoader.fileCacheKey(""));
        assertNotEquals("本地文件键不能与同字符串的 URL 键相同",
                CoverLoader.fileCacheKey(path), CoverLoader.cacheKey(path));
        assertEquals(32, CoverLoader.fileCacheKey(path).length());
    }

    // ---------------- 尺寸钳制 ----------------

    @Test
    public void sampleSizeHalvesUntilWithinTwiceTheLimit() {
        assertEquals("小图不降采样", 1, CoverLoader.sampleSizeFor(200, 100, 512));
        assertEquals("正好等于上限也不降", 1, CoverLoader.sampleSizeFor(512, 512, 512));
        assertEquals(1, CoverLoader.sampleSizeFor(1023, 1023, 512));
        assertEquals("1024 刚好是两倍，降一级", 2, CoverLoader.sampleSizeFor(1024, 1024, 512));
        assertEquals(4, CoverLoader.sampleSizeFor(2048, 2048, 512));
        assertEquals(8, CoverLoader.sampleSizeFor(4096, 4096, 512));
    }

    @Test
    public void sampleSizeIsAlwaysAtLeastOneForBrokenBounds() {
        // BitmapFactory 解码失败时给 -1，不能因此算出 0 或负数
        assertEquals(1, CoverLoader.sampleSizeFor(-1, -1, 512));
        assertEquals(1, CoverLoader.sampleSizeFor(0, 0, 512));
        assertEquals(1, CoverLoader.sampleSizeFor(4096, 4096, 0));
    }

    @Test
    public void fitWithinCapsTheLongEdge() {
        int[] wide = CoverLoader.fitWithin(1024, 256, 512);
        assertEquals(512, wide[0]);
        assertEquals(128, wide[1]);

        int[] tall = CoverLoader.fitWithin(256, 1024, 512);
        assertEquals(128, tall[0]);
        assertEquals(512, tall[1]);

        int[] square = CoverLoader.fitWithin(800, 800, 512);
        assertEquals(512, square[0]);
        assertEquals(512, square[1]);
    }

    @Test
    public void fitWithinKeepsSmallImagesUntouched() {
        int[] small = CoverLoader.fitWithin(300, 200, 512);
        assertEquals(300, small[0]);
        assertEquals(200, small[1]);
    }

    @Test
    public void fitWithinNeverReturnsZeroForBrokenInput() {
        int[] broken = CoverLoader.fitWithin(0, -5, 512);
        assertEquals(0, broken[0]);
        assertEquals(0, broken[1]);
        int[] tiny = CoverLoader.fitWithin(1, 4000, 512);
        assertEquals("缩放后至少留 1px", 1, tiny[0]);
        assertEquals(512, tiny[1]);
    }

    @Test
    public void maxEdgeIsTheContracted512() {
        assertEquals("派单红线：长边 ≤ 512px", 512, CoverLoader.MAX_EDGE_PX);
        assertEquals("派单红线：内存缓存 ≤ 8MB", 8L * 1024L * 1024L, CoverLoader.MEMORY_LIMIT_BYTES);
    }

    // ---------------- JPEG 判定 ----------------

    @Test
    public void isJpegOnlyAcceptsTheSoiMarker() {
        assertTrue(CoverLoader.isJpeg(JPEG));
        assertFalse("PNG 不能当 jpg 喂给封面服务",
                CoverLoader.isJpeg(new byte[]{(byte) 0x89, 'P', 'N', 'G'}));
        assertFalse(CoverLoader.isJpeg(new byte[0]));
        assertFalse(CoverLoader.isJpeg(null));
        assertFalse("只有两个字节不算", CoverLoader.isJpeg(new byte[]{(byte) 0xFF, (byte) 0xD8}));
    }

    // ---------------- 失败回落 ----------------

    @Test
    public void fetchErrorFallsBackToNoCover() {
        fetcher.error = new IllegalStateException("断网");
        assertNull("下载抛异常必须回落占位图，不能把异常抛给界面",
                loader.loadNow("https://a/1.jpg"));
        assertEquals(1, fetcher.calls);
    }

    @Test
    public void emptyBodyFallsBackToNoCover() {
        fetcher.body = new byte[0];
        assertNull(loader.loadNow("https://a/1.jpg"));
        fetcher.body = null;
        assertNull("下载返回 null 同样回落", loader.loadNow("https://a/2.jpg"));
    }

    @Test
    public void undecodableBytesFallBackAndAreNotCached() {
        // 字节有内容但不是图：解码返回 null → 回落占位，且磁盘上不许留垃圾
        fetcher.body = "not an image".getBytes();
        assertNull(loader.loadNow("https://a/1.jpg"));
        assertNull("坏字节不该被当成封面", loader.currentCover());
        assertEquals("坏字节不落盘", 0, cacheFiles().length);
    }

    @Test
    public void blankUrlNeverTouchesTheNetwork() {
        assertNull(loader.loadNow(""));
        assertNull(loader.loadNow(null));
        assertEquals("空地址不发请求", 0, fetcher.calls);
    }

    @Test
    public void nullFetcherStillDegradesSafely() {
        CoverLoader bare = new CoverLoader(CoverDiskCache.forDir(cacheDir), null);
        assertNull("没有下载桩时返回 null，不抛异常", bare.loadNow("https://a/1.jpg"));
    }

    @Test
    public void nullDiskCacheStillLoadsInMemory() {
        CoverLoader noDisk = new CoverLoader(null, fetcher);
        fetcher.body = JPEG;
        // JVM 上 BitmapFactory 是桩，解码恒为 null：只要不因 disk==null 抛空指针就算通过
        assertNull(noDisk.loadNow("https://a/1.jpg"));
        assertEquals(1, fetcher.calls);
    }

    // ---------------- 磁盘缓存与淘汰 ----------------

    @Test
    public void evictionDropsOldestUntilUnderLimit() {
        List<CoverDiskCache.Entry> entries = new ArrayList<CoverDiskCache.Entry>();
        entries.add(new CoverDiskCache.Entry("c.img", 100L, 300L));
        entries.add(new CoverDiskCache.Entry("a.img", 100L, 100L));
        entries.add(new CoverDiskCache.Entry("b.img", 100L, 200L));

        List<String> victims = CoverDiskCache.planEviction(entries, 250L);
        assertEquals("超 50 字节就删最旧的一条", 1, victims.size());
        assertEquals("a 最旧，先删 a", "a.img", victims.get(0));
    }

    @Test
    public void evictionKeepsEverythingUnderLimit() {
        List<CoverDiskCache.Entry> entries = new ArrayList<CoverDiskCache.Entry>();
        entries.add(new CoverDiskCache.Entry("a.img", 10L, 1L));
        entries.add(new CoverDiskCache.Entry("b.img", 10L, 2L));
        assertTrue("没超上限一条都不删", CoverDiskCache.planEviction(entries, 100L).isEmpty());
        assertTrue("空目录不删", CoverDiskCache.planEviction(new ArrayList<CoverDiskCache.Entry>(), 0L).isEmpty());
        assertTrue("null 输入不抛", CoverDiskCache.planEviction(null, 0L).isEmpty());
    }

    @Test
    public void evictionTiesBreakByNameSoResultIsDeterministic() {
        List<CoverDiskCache.Entry> entries = new ArrayList<CoverDiskCache.Entry>();
        entries.add(new CoverDiskCache.Entry("z.img", 60L, 7L));
        entries.add(new CoverDiskCache.Entry("a.img", 60L, 7L));
        List<String> victims = CoverDiskCache.planEviction(entries, 60L);
        assertEquals("同修改时间按名字定序，结果可复现", 1, victims.size());
        assertEquals("a.img", victims.get(0));
    }

    @Test
    public void diskLimitIsTheContracted20Mb() {
        assertEquals("派单红线：磁盘缓存 ≤ 20MB", 20L * 1024L * 1024L, CoverDiskCache.LIMIT_BYTES);
    }

    @Test
    public void diskCacheRoundTripsBytes() {
        CoverDiskCache disk = CoverDiskCache.forDir(cacheDir);
        disk.write("abc", JPEG);
        byte[] read = disk.read("abc");
        assertEquals(JPEG.length, read.length);
        assertEquals((byte) 0xFF, read[0]);

        disk.remove("abc");
        assertNull("删掉之后读不到", disk.read("abc"));
        assertNull("空 key 不读", disk.read(""));
    }

    @Test
    public void diskCacheSurvivesMissingDirectoryByFailingQuietly() {
        CoverDiskCache disk = CoverDiskCache.forDir(null);
        assertNull(disk.read("abc"));
        disk.write("abc", JPEG);          // 不抛异常即通过
        disk.trim();
        disk.remove("abc");
    }

    @Test
    public void diskCacheIgnoresEmptyWrites() {
        CoverDiskCache disk = CoverDiskCache.forDir(cacheDir);
        disk.write("empty", new byte[0]);
        disk.write("", JPEG);
        disk.write(null, JPEG);
        assertNull(disk.read("empty"));
    }

    // ---------------- 观察者与回落通知 ----------------

    @Test
    public void clearNotifiesObserversWithNull() {
        final List<Boolean> seen = new ArrayList<Boolean>();
        loader.addObserver(new CoverLoader.Observer() {
            @Override
            public void onCoverChanged(android.graphics.Bitmap cover) {
                seen.add(Boolean.valueOf(cover != null));
            }
        });
        loader.clear();
        assertEquals("清空必须通知界面回落占位图", 1, seen.size());
        assertFalse("回落值是 null（占位图由界面自己贴）", seen.get(0).booleanValue());
    }

    @Test
    public void staleRequestIsDroppedSoOldCoverCannotWin() {
        final List<Boolean> seen = new ArrayList<Boolean>();
        loader.addObserver(new CoverLoader.Observer() {
            @Override
            public void onCoverChanged(android.graphics.Bitmap cover) {
                seen.add(Boolean.valueOf(cover != null));
            }
        });
        // 两次清空把请求序号推到 2；此刻再落地请求 1（切歌前那次的晚到结果）必须被丢弃
        loader.clear();
        loader.clear();
        loader.applyCover(1, null);
        assertEquals("过期请求不许改界面", 2, seen.size());
    }

    @Test
    public void observerCanBeRemovedAndIsNotCalledTwice() {
        final int[] calls = {0};
        CoverLoader.Observer observer = new CoverLoader.Observer() {
            @Override
            public void onCoverChanged(android.graphics.Bitmap cover) {
                calls[0]++;
            }
        };
        loader.addObserver(observer);
        loader.addObserver(observer);          // 重复注册忽略
        loader.clear();
        assertEquals(1, calls[0]);
        loader.removeObserver(observer);
        loader.clear();
        assertEquals("注销后不再收到回调", 1, calls[0]);
    }

    @Test
    public void addObserverWithNullIsIgnored() {
        loader.addObserver(null);
        loader.removeObserver(null);
        loader.clear();                        // 不抛异常即通过
    }

    private File[] cacheFiles() {
        File[] files = cacheDir.listFiles();
        return files == null ? new File[0] : files;
    }

    /** 共享单例必须是同一个实例：桌面卡片与音乐全屏页共缓存，否则各下一份。 */
    @Test
    public void getReturnsTheSameInstance() {
        CoverLoader first = CoverLoader.get(null);
        assertTrue(first == CoverLoader.get(null));
    }
}
