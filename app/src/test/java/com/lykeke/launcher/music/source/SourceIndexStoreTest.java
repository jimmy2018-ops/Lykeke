package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>对应的参考能力是 {@code ImportSourceIndexMode = LOCAL_INDEX | ONLINE}（只取行为，
 * 代码一行不搬）。本工程这一侧要钉死的是「断电 + 没网」两件事：
 * <ul>
 *   <li>写进去、重启后读得出来（冷启动立刻有内容）；</li>
 *   <li>两条上限生效（2000 首/来源、200 KB 总量），且<b>落盘串永远是合法 JSON</b>；</li>
 *   <li>坏数据 / 版本不符一律丢弃，不抛；</li>
 *   <li>内容没变就不重复擦闪存。</li>
 * </ul>
 */
public class SourceIndexStoreTest {

    private static RemoteTrack track(String id, String title, String label) {
        return new RemoteTrack(id, title, "歌手", "专辑", 253000L, 8123456L,
                "music/" + id + ".mp3", "mp3", label);
    }

    private static List<RemoteTrack> tracks(String label, int count) {
        List<RemoteTrack> out = new ArrayList<RemoteTrack>(count);
        for (int k = 0; k < count; k++) {
            out.add(track("t" + k, "曲目 " + k, label));
        }
        return out;
    }

    // ---------------- 写读往返 ----------------

    /** 写进去、换一个实例读回来：字段逐项一致（冷启动路径）。 */
    @Test
    public void saveThenLoadRoundTrip() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        assertTrue(store.save(java.util.Arrays.asList(track("a1", "第一首", "家里NAS"))));

        SourceIndexStore reopened = new SourceIndexStore(media);
        List<RemoteTrack> read = reopened.load();
        assertEquals(1, read.size());
        RemoteTrack one = read.get(0);
        assertEquals("a1", one.id);
        assertEquals("第一首", one.title);
        assertEquals("歌手", one.artist);
        assertEquals("专辑", one.album);
        assertEquals(253000L, one.durationMs);
        assertEquals(8123456L, one.size);
        assertEquals("music/a1.mp3", one.remotePath);
        assertEquals("mp3", one.suffix);
        assertEquals("家里NAS", one.sourceLabel);
    }

    /** 多个来源：按落盘顺序（来源在前的先出），互不串味。 */
    @Test
    public void multipleSourcesKeepTheirLabel() {
        FakeSourceStore media = new FakeSourceStore();
        List<RemoteTrack> all = new ArrayList<RemoteTrack>();
        all.add(track("a1", "A", "家里NAS"));
        all.add(track("b1", "B", "办公室"));
        assertTrue(new SourceIndexStore(media).save(all));

        List<RemoteTrack> read = new SourceIndexStore(media).load();
        assertEquals(2, read.size());
        assertEquals("家里NAS", read.get(0).sourceLabel);
        assertEquals("办公室", read.get(1).sourceLabel);
    }

    /** 按来源名只取一台的曲目。 */
    @Test
    public void loadByLabelFilters() {
        FakeSourceStore media = new FakeSourceStore();
        List<RemoteTrack> all = new ArrayList<RemoteTrack>();
        all.add(track("a1", "A", "家里NAS"));
        all.add(track("b1", "B", "办公室"));
        SourceIndexStore store = new SourceIndexStore(media);
        store.save(all);

        assertEquals(1, store.load("家里NAS").size());
        assertEquals("a1", store.load("家里NAS").get(0).id);
        assertEquals(2, store.load().size());
        assertTrue(new SourceIndexStore(media).load("不存在的来源").isEmpty());
        assertTrue(new SourceIndexStore(media).load(null).isEmpty());
    }

    /** Emby 的 {@code userId} 也要落盘（否则离线表里的 Emby 曲目点了拼不出流地址）。 */
    @Test
    public void embyUserIdSurvives() {
        FakeSourceStore media = new FakeSourceStore();
        RemoteTrack emby = new RemoteTrack("a1", "甲", "", "", 0L, 0L, "", "", "EMBY", "u-42");
        assertTrue(new SourceIndexStore(media).save(java.util.Arrays.asList(emby)));
        assertEquals("u-42", new SourceIndexStore(media).load().get(0).userId);
    }

    /** Subsonic 曲目没有 {@code userId}：读回来仍是 {@code null}（不写成空串）。 */
    @Test
    public void subsonicTrackHasNoUserId() {
        FakeSourceStore media = new FakeSourceStore();
        new SourceIndexStore(media).save(java.util.Arrays.asList(track("a1", "A", "NAS")));
        assertEquals(null, new SourceIndexStore(media).load().get(0).userId);
    }

    /** 空表也写：清空索引后读回来是空（而不是抛）。 */
    @Test
    public void saveEmptyClears() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        store.save(tracks("NAS", 3));
        assertTrue(store.save(new ArrayList<RemoteTrack>()));
        assertTrue(new SourceIndexStore(media).load().isEmpty());
    }

    /** 从没写过时读到空表。 */
    @Test
    public void loadWithoutSaveIsEmpty() {
        assertTrue(new SourceIndexStore(new FakeSourceStore()).load().isEmpty());
    }

    /** 落盘串是带版本号的对象（不是裸数组）：以后加整表级字段不用迁移。 */
    @Test
    public void persistedFormIsVersionedObject() {
        FakeSourceStore media = new FakeSourceStore();
        new SourceIndexStore(media).save(tracks("NAS", 1));
        String raw = media.raw(SourceIndexStore.KEY);
        assertTrue(raw.startsWith("{\"version\":" + SourceIndexStore.VERSION + ",\"sources\":["));
        assertTrue(raw.endsWith("]}"));
    }

    // ---------------- 上限 ----------------

    /**
     * 单来源上限：2000 首这条按「条数」判，与字节上限无关。
     *
     * <p>曲目刻意用最短字段（只有 id），让 2000 条塞得进 200 KB——否则被字节上限先截，
     * 就测不出「条数上限」这条规则本身。
     */
    @Test
    public void respectsPerSourceLimit() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        List<RemoteTrack> shortTracks = new ArrayList<RemoteTrack>();
        for (int k = 0; k < SourceIndexStore.MAX_TRACKS_PER_SOURCE + 30; k++) {
            shortTracks.add(new RemoteTrack("t" + k, "", "", "", 0L, 0L, "", "", "N"));
        }
        store.save(shortTracks);
        List<RemoteTrack> read = store.load("N");
        assertEquals(SourceIndexStore.MAX_TRACKS_PER_SOURCE, read.size());
        assertEquals("t0", read.get(0).id);
        assertEquals("t" + (SourceIndexStore.MAX_TRACKS_PER_SOURCE - 1), read.get(read.size() - 1).id);
    }

    /**
     * 总字节上限：塞进大量长歌名后，落盘串仍不超过 200 KB，且<b>仍是合法 JSON</b>。
     *
     * <p>这条是本类最要紧的断言：截断切在 JSON 中间会写出一份解不开的文件，
     * 下次冷启动就是「索引全没了」，比没有索引更糟。
     */
    @Test
    public void respectsByteLimitAndStaysValidJson() {
        FakeSourceStore media = new FakeSourceStore();
        List<RemoteTrack> many = new ArrayList<RemoteTrack>();
        for (int k = 0; k < 4000; k++) {
            many.add(new RemoteTrack("id" + k, "一个相当长的中文曲名用来撑爆字节上限第" + k + "首",
                    "一个相当长的歌手名字", "一个相当长的专辑名字", 300000L, 9000000L,
                    "music/a/very/long/path/" + k + ".flac", "flac", "家里NAS"));
        }
        SourceIndexStore store = new SourceIndexStore(media);
        assertTrue(store.save(many));

        String raw = media.raw(SourceIndexStore.KEY);
        assertTrue("落盘串超上限：" + raw.length(),
                SourceIndexStore.utf8Length(raw) <= SourceIndexStore.MAX_BYTES);
        assertFalse("截断后不该留半截", store.load().isEmpty());
        // 能重新解析且条数一致 = 截断切在两条曲目之间
        assertEquals(store.load().size(), new SourceIndexStore(media).load().size());
    }

    /** 一个来源被截断时，后面的来源照样有内容（不是「前面满了全丢」）。 */
    @Test
    public void truncationKeepsLaterSourcesWhenRoomRemains() {
        FakeSourceStore media = new FakeSourceStore();
        List<RemoteTrack> all = new ArrayList<RemoteTrack>();
        all.addAll(tracks("第一台", 10));
        all.addAll(tracks("第二台", 10));
        SourceIndexStore store = new SourceIndexStore(media);
        store.save(all);
        assertEquals(10, store.load("第二台").size());
    }

    /** 字节计数：ASCII / 中文 / 补充平面字符各自按 UTF-8 计。 */
    @Test
    public void utf8LengthCountsBytes() {
        assertEquals(0, SourceIndexStore.utf8Length((CharSequence) ""));
        assertEquals(0, SourceIndexStore.utf8Length((CharSequence) null));
        assertEquals(3, SourceIndexStore.utf8Length("abc"));
        assertEquals(3, SourceIndexStore.utf8Length("家"));
        assertEquals(4, SourceIndexStore.utf8Length("\uD83C\uDFB5"));   // 🎵
    }

    // ---------------- 坏数据 ----------------

    /** 截断的 JSON → 空表，不抛。 */
    @Test
    public void brokenJsonYieldsEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY, "{\"version\":1,\"sources\":[{\"label\":\"NA");
        assertTrue(new SourceIndexStore(media).load().isEmpty());
    }

    /** 版本不符 → 整份丢弃（宁可少一份离线表，也不要把旧格式解成错数据）。 */
    @Test
    public void versionMismatchYieldsEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY,
                "{\"version\":99,\"sources\":[{\"label\":\"NAS\",\"tracks\":[{\"i\":\"a1\"}]}]}");
        assertTrue(new SourceIndexStore(media).load().isEmpty());
    }

    /** 没有 version 键 → 同样丢弃。 */
    @Test
    public void missingVersionYieldsEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY,
                "{\"sources\":[{\"label\":\"NAS\",\"tracks\":[{\"i\":\"a1\"}]}]}");
        assertTrue(new SourceIndexStore(media).load().isEmpty());
    }

    /** 根不是对象 → 空表。 */
    @Test
    public void nonObjectRootYieldsEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY, "[]");
        assertTrue(new SourceIndexStore(media).load().isEmpty());
    }

    /** 单个来源坏掉只丢那一条。 */
    @Test
    public void brokenGroupDropsOnlyItself() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY, "{\"version\":1,\"sources\":["
                + "{\"label\":\"\",\"tracks\":[{\"i\":\"a1\"}]},"
                + "{\"label\":\"好来源\",\"tracks\":[{\"i\":\"b1\",\"t\":\"乙\"}]}]}");
        List<RemoteTrack> read = new SourceIndexStore(media).load();
        assertEquals(1, read.size());
        assertEquals("b1", read.get(0).id);
        assertEquals("好来源", read.get(0).sourceLabel);
    }

    /** 缺 id 的曲目丢那一首，其余照收（没有 id 就取不到流）。 */
    @Test
    public void trackWithoutIdIsDropped() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY, "{\"version\":1,\"sources\":[{\"label\":\"NAS\","
                + "\"tracks\":[{\"t\":\"无 id\"},{\"i\":\"ok1\",\"t\":\"有 id\"}]}]}");
        List<RemoteTrack> read = new SourceIndexStore(media).load();
        assertEquals(1, read.size());
        assertEquals("ok1", read.get(0).id);
    }

    /** 数组里混进非对象 → 跳过，不抛。 */
    @Test
    public void nonObjectTrackSkipped() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY, "{\"version\":1,\"sources\":[{\"label\":\"NAS\","
                + "\"tracks\":[1,\"x\",null,{\"i\":\"ok1\"}]}]}");
        assertEquals(1, new SourceIndexStore(media).load().size());
    }

    /** {@code null} / 空串 / {@code sources} 不是数组 → 空表。 */
    @Test
    public void degenerateInputsYieldEmpty() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        assertTrue(store.load().isEmpty());

        media.setRaw(SourceIndexStore.KEY, "");
        assertTrue(store.load().isEmpty());

        media.setRaw(SourceIndexStore.KEY, "{\"version\":1,\"sources\":{}}");
        assertTrue(store.load().isEmpty());
    }

    // ---------------- 幂等与断电 ----------------

    /** 内容没变就不重复写盘（车机上每次写都是一次闪存擦写）。 */
    @Test
    public void unchangedContentDoesNotRewrite() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        store.save(tracks("NAS", 2));
        int writes = media.writes();
        assertTrue(store.save(tracks("NAS", 2)));
        assertEquals(writes, media.writes());
    }

    /** 写盘失败：返回 false，内存表不更新（界面看到的与盘上一致）。 */
    @Test
    public void writeFailureReported() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        media.setFailWrites(true);
        assertFalse(store.save(tracks("NAS", 1)));
        assertTrue(store.load().isEmpty());
    }

    /** {@code clear()} 之后读回空表；再 clear 一次不重复写盘。 */
    @Test
    public void clearEmptiesAndIsIdempotent() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        store.save(tracks("NAS", 1));
        store.clear();
        assertTrue(store.load().isEmpty());
        int writes = media.writes();
        store.clear();
        assertEquals(writes, media.writes());
    }

    /** 外部改盘（另一个实例写）：本实例下次读能看到新内容，不会拿旧缓存糊弄。 */
    @Test
    public void externalWriteIsVisible() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore first = new SourceIndexStore(media);
        first.save(tracks("旧", 1));

        SourceIndexStore second = new SourceIndexStore(media);
        second.save(tracks("新", 2));

        assertEquals(2, first.load().size());
        assertEquals("新", first.load().get(0).sourceLabel);
    }

    /** {@code load()} 返回不可变表（界面乱改会抛，而不是悄悄破坏内部状态）。 */
    @Test
    public void loadReturnsUnmodifiable() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore store = new SourceIndexStore(media);
        store.save(tracks("NAS", 1));
        try {
            store.load().clear();
            assertTrue("不可变表不该允许 clear", false);
        } catch (UnsupportedOperationException expected) {
            assertNotNull(expected);
        }
    }

    /** 构造器要求介质非空。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullMediaRejected() {
        new SourceIndexStore(null);
    }
}
