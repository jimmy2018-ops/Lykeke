package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** {@link LyricFetcher} 调度、校验与缓存的单元测试。不依赖 Android 框架。 */
public class LyricFetcherTest {

    private static final String TITLE = "海阔天空";
    private static final String ARTIST = "Beyond";
    private static final int DURATION = 326;

    private static final String LRC = "[00:01.00]今天我\n"
            + "[00:05.50]寒夜里看雪飘过\n"
            + "[00:09.00]怀着冷却了的心窝飘远方\n";

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 固定返回一份歌词的假源，并记下被调用次数。 */
    private static final class FakeProvider implements ILyricProvider {
        private final String label;
        private final List<LyricLine> lines;
        private final String candTitle;
        private final String candArtist;
        private final int candDuration;
        private final boolean boom;
        int calls;

        FakeProvider(String label, List<LyricLine> lines, String candTitle,
                     String candArtist, int candDuration, boolean boom) {
            this.label = label;
            this.lines = lines;
            this.candTitle = candTitle;
            this.candArtist = candArtist;
            this.candDuration = candDuration;
            this.boom = boom;
        }

        static FakeProvider good(String label) {
            return new FakeProvider(label, Lrc.parse(LRC), TITLE, ARTIST, DURATION, false);
        }

        @Override
        public List<LyricLine> fetch(String title, String artist, int durationSec) {
            calls++;
            if (boom) {
                throw new IllegalStateException("模拟断网");
            }
            return lines;
        }

        @Override
        public ILyricProvider.Hit fetchHit(String title, String artist, int durationSec) {
            List<LyricLine> got = fetch(title, artist, durationSec);
            return got == null ? null
                    : new ILyricProvider.Hit(got, candTitle, candArtist, candDuration);
        }

        @Override
        public String name() {
            return label;
        }
    }

    private LyricFetcher fetcher(ILyricProvider... providers) {
        File dir = new File(tmp.getRoot(), LyricFetcher.CACHE_DIR);
        return new LyricFetcher(dir, Arrays.asList(providers));
    }

    private static void writeLrc(File file, String text) throws Exception {
        OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
        try {
            w.write(text);
        } finally {
            w.close();
        }
    }

    private File audioWithSidecar() throws Exception {
        File mp3 = tmp.newFile("song.mp3");
        File lrc = new File(mp3.getParentFile(), "song.lrc");
        writeLrc(lrc, LRC);
        return mp3;
    }

    @Test
    public void localSidecarWinsAndNoProviderIsTouched() throws Exception {
        FakeProvider online = FakeProvider.good("online");
        LyricFetcher f = fetcher(online);

        LyricFetcher.Result r = f.load(audioWithSidecar().getAbsolutePath(),
                TITLE, ARTIST, DURATION);

        assertEquals(LyricFetcher.SOURCE_LOCAL, r.source);
        assertEquals(3, r.lines.size());
        assertEquals("今天我", r.lines.get(0).text);
        assertEquals(0, online.calls);
    }

    @Test
    public void onlineHitIsCachedAndServedOfflineNextTime() {
        FakeProvider online = FakeProvider.good("kugou");
        LyricFetcher f = fetcher(online);

        LyricFetcher.Result first = f.load(null, TITLE, ARTIST, DURATION);
        assertEquals("kugou", first.source);
        assertEquals(1, online.calls);
        assertTrue(first.hasLyric());

        LyricFetcher.Result second = f.load(null, TITLE, ARTIST, DURATION);
        assertEquals(LyricFetcher.SOURCE_CACHE, second.source);
        assertEquals("命中缓存后不得再打在线源", 1, online.calls);
        assertEquals(3, second.lines.size());
    }

    @Test
    public void cacheSurvivesNewInstance() {
        fetcher(FakeProvider.good("kugou")).load(null, TITLE, ARTIST, DURATION);

        FakeProvider online = FakeProvider.good("kugou");
        LyricFetcher fresh = fetcher(online);
        LyricFetcher.Result r = fresh.load(null, TITLE, ARTIST, DURATION);

        assertEquals(LyricFetcher.SOURCE_CACHE, r.source);
        assertEquals(0, online.calls);
    }

    @Test
    public void mismatchedCandidateIsRejectedAndNextSourceTried() {
        // 同名翻唱：标题一样，歌手与时长都对不上
        FakeProvider wrong = new FakeProvider("cover", Lrc.parse(LRC),
                TITLE, "某个翻唱歌手", 120, false);
        FakeProvider right = FakeProvider.good("netease");
        LyricFetcher f = fetcher(wrong, right);

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertEquals("netease", r.source);
        assertEquals(1, wrong.calls);
        assertEquals(1, right.calls);
    }

    @Test
    public void placeholderOnlyLyricIsRejected() {
        // 三行里两行是「纯音乐，请欣赏」，有效行不足 → 视为取词失败，换下一个源
        List<LyricLine> placeholder = Lrc.parse("[00:01.00]纯音乐，请欣赏\n"
                + "[00:30.00]请欣赏\n"
                + "[01:00.00]本曲目暂无歌词\n");
        assertFalse(Lrc.isUsable(placeholder));
        FakeProvider empty = new FakeProvider("kugou", placeholder, TITLE, ARTIST, DURATION, false);
        FakeProvider fallback = FakeProvider.good("qq");
        LyricFetcher f = fetcher(empty, fallback);

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertEquals("qq", r.source);
        assertEquals(1, empty.calls);
    }

    @Test
    public void titleOnlySourceIsAcceptedWhenTitleMatches() {
        // 源只报歌名、歌手与时长都未知：歌名对得上就收
        FakeProvider titleOnly = new FakeProvider("qq", Lrc.parse(LRC), TITLE, "", 0, false);
        LyricFetcher f = fetcher(titleOnly);

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertEquals("qq", r.source);
        assertTrue(r.hasLyric());
    }

    @Test
    public void titleOnlySourceIsRejectedWhenTitleDiffers() {
        FakeProvider wrong = new FakeProvider("qq", Lrc.parse(LRC), "完全不同的歌名", "", 0, false);
        LyricFetcher f = fetcher(wrong);

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertFalse("歌名对不上的命中不得落盘", r.hasLyric());
    }

    @Test
    public void throwingProviderDoesNotBreakTheChain() {
        FakeProvider broken = new FakeProvider("kugou", Lrc.parse(LRC),
                TITLE, ARTIST, DURATION, true);
        FakeProvider ok = FakeProvider.good("qq");
        LyricFetcher f = fetcher(broken, ok);

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertEquals("qq", r.source);
        assertEquals(1, broken.calls);
    }

    @Test
    public void noSourceAtAllDegradesToEmptyResult() {
        LyricFetcher f = fetcher(new NoOnlineProvider());

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertFalse(r.hasLyric());
        assertTrue(r.lines.isEmpty());
        assertEquals(LyricFetcher.SOURCE_NONE, r.source);
    }

    @Test
    public void blankTitleSkipsOnlineEntirely() {
        FakeProvider online = FakeProvider.good("kugou");
        LyricFetcher f = fetcher(online);

        LyricFetcher.Result r = f.load(null, "  ", "", 0);

        assertFalse(r.hasLyric());
        assertEquals(0, online.calls);
    }

    @Test
    public void corruptCacheIsDroppedAndRefetched() throws Exception {
        FakeProvider online = FakeProvider.good("kugou");
        LyricFetcher f = fetcher(online);
        f.load(null, TITLE, ARTIST, DURATION);

        File cache = new File(new File(tmp.getRoot(), LyricFetcher.CACHE_DIR),
                LyricFetcher.cacheKey(TITLE, ARTIST) + LocalLyric.LRC_EXT);
        assertTrue(cache.isFile());
        writeLrc(cache, "断电留下的半截内容，没有任何时间标签");

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertEquals("坏缓存应被丢弃并重新取词", "kugou", r.source);
        assertEquals(2, online.calls);
    }

    @Test
    public void cacheKeyIsStableAndTitleArtistSensitive() {
        String a = LyricFetcher.cacheKey(TITLE, ARTIST);
        assertEquals(a, LyricFetcher.cacheKey(" " + TITLE + " ", ARTIST));
        assertNotEquals(a, LyricFetcher.cacheKey(TITLE, "别的歌手"));
        assertNotEquals(a, LyricFetcher.cacheKey("别的歌", ARTIST));
        assertEquals(32, a.length());
    }

    @Test
    public void providersListIsSnapshotNotLiveView() {
        List<ILyricProvider> list = new ArrayList<ILyricProvider>();
        list.add(FakeProvider.good("kugou"));
        LyricFetcher f = new LyricFetcher(new File(tmp.getRoot(), LyricFetcher.CACHE_DIR), list);
        list.clear();

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertEquals("构造后外部改动不应影响调度", "kugou", r.source);
    }

    @Test
    public void emptyProvidersDegradeGracefully() {
        LyricFetcher f = new LyricFetcher(null, Collections.<ILyricProvider>emptyList());

        LyricFetcher.Result r = f.load(null, TITLE, ARTIST, DURATION);

        assertFalse(r.hasLyric());
        f.close();
    }

    @Test
    public void resultLinesAreImmutable() {
        LyricFetcher.Result r = fetcher(FakeProvider.good("kugou"))
                .load(null, TITLE, ARTIST, DURATION);

        try {
            r.lines.add(new LyricLine(0, "x"));
            throw new AssertionError("结果列表应当只读");
        } catch (UnsupportedOperationException expected) {
            // 预期
        }
    }
}
