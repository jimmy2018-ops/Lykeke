package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.music.LocalSong;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>要钉死的是三条：
 * <ol>
 *   <li>冷启动（新进程、同一份介质）时 {@code merged()} 立刻含远端歌；</li>
 *   <li>拉取<b>成功</b>才覆盖索引；失败 / 取消不覆盖（一次超时不该把离线歌单清空）；</li>
 *   <li>没接索引介质时行为与本轮之前逐字相同（老路径零影响）。</li>
 * </ol>
 */
public class SourceLibraryIndexTest {

    /** 同步执行器：本用例要确定结果。 */
    private static final SourceSync.Executor DIRECT = new SourceSync.Executor() {
        @Override
        public void execute(Runnable task) {
            task.run();
        }
    };

    /** 每次都回同一段 Emby 响应的假 fetcher；{@code /emby/Users*} 单独作答。 */
    private static final class FixedFetcher implements JsonFetcher {
        private static final String USERS = "[{\"Id\":\"u1\",\"Name\":\"u\"}]";
        final String body;
        final String error;
        int calls;

        FixedFetcher(String body, String error) {
            this.body = body;
            this.error = error;
        }

        @Override
        public Reply get(String url, java.util.Map<String, String> headers) {
            if (url.indexOf("/emby/Users") >= 0) {
                return Reply.ok(USERS);
            }
            calls++;
            return error == null ? Reply.ok(body) : Reply.fail(error);
        }
    }

    private static final String EMBY_ITEMS = "{\"Items\":[{\"Id\":\"a1\",\"Name\":\"甲\","
            + "\"Type\":\"Audio\"},{\"Id\":\"a2\",\"Name\":\"乙\",\"Type\":\"Audio\"}]}";

    private static SourceConfig emby() {
        return new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096, "u", "p");
    }

    private static LocalSong local(String path, String title) {
        return new LocalSong(1L, title, "本地歌手", "本地专辑", 100000L, path, 512L);
    }

    /** 造一套带索引的门面（与 {@code SourceStores.create} 同构）。 */
    private static SourceLibrary library(FakeSourceStore media, JsonFetcher fetcher,
                                         SourceConfig... configs) {
        SourceStore store = new SourceStore(media);
        for (SourceConfig config : configs) {
            store.add(config);
        }
        return new SourceLibrary(store, new SourceSync(fetcher), new SourceIndexStore(media));
    }

    // ---------------- 冷启动 ----------------

    /** 拉过一次之后重启：新门面<b>不用发请求</b>就能给出远端歌（熄火断电 + 地库没网）。 */
    @Test
    public void coldStartShowsIndexWithoutNetwork() {
        FakeSourceStore media = new FakeSourceStore();
        SourceLibrary first = library(media, new FixedFetcher(EMBY_ITEMS, null), emby());
        first.refresh(DIRECT, null);
        assertEquals(2, first.remoteTracks().size());

        // 模拟重启：新进程、同一份介质、网络不可用
        FixedFetcher offline = new FixedFetcher(null, "连接超时（8 秒）");
        SourceLibrary restarted = library(media, offline, emby());
        assertEquals(0, offline.calls);                     // 构造期一个请求都不发
        assertEquals(2, restarted.remoteTracks().size());
        assertTrue(restarted.showingIndexOnly());
        assertEquals("甲", restarted.merged(null).get(0).title());
    }

    /** 冷启动的远端行<b>照样可播</b>（索引里带着 userId 与 id，能拼出流地址）。 */
    @Test
    public void indexRowIsPlayable() {
        FakeSourceStore media = new FakeSourceStore();
        library(media, new FixedFetcher(EMBY_ITEMS, null), emby()).refresh(DIRECT, null);

        SourceLibrary restarted = library(media, new FixedFetcher(EMBY_ITEMS, null), emby());
        MergedSong row = restarted.merged(null).get(0);
        assertFalse(row.isLocal());
        assertEquals("", restarted.explain(row));
        assertNotNull(restarted.sourceOf(row));
        assertTrue(restarted.sourceOf(row).remoteUrl.contains("/emby/Audio/a1/stream?UserId=u1"));
    }

    /** 冷启动时本机曲目在前、索引里的远端曲目在后（顺序口径不变）。 */
    @Test
    public void indexMergesAfterLocal() {
        FakeSourceStore media = new FakeSourceStore();
        library(media, new FixedFetcher(EMBY_ITEMS, null), emby()).refresh(DIRECT, null);

        SourceLibrary restarted = library(media, new FixedFetcher(EMBY_ITEMS, null), emby());
        List<MergedSong> merged = restarted.merged(java.util.Arrays.asList(local("/a.mp3", "本机")));
        assertEquals(3, merged.size());
        assertTrue(merged.get(0).isLocal());
        assertFalse(merged.get(1).isLocal());
    }

    /** 从没同步过时 {@code showingIndexOnly()} 是假（不把空表说成「来自索引」）。 */
    @Test
    public void noIndexIsNotShowingIndexOnly() {
        SourceLibrary library = library(new FakeSourceStore(),
                new FixedFetcher(EMBY_ITEMS, null), emby());
        assertFalse(library.showingIndexOnly());
        assertNull(library.lastResult());
    }

    // ---------------- 覆盖规则 ----------------

    /** 后台 refresh 成功后覆盖索引：新歌单顶掉旧歌单。 */
    @Test
    public void successfulRefreshOverwritesIndex() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore index = new SourceIndexStore(media);
        // 先塞一份旧索引
        index.save(java.util.Arrays.asList(
                new RemoteTrack("old1", "旧歌", "", "", 0L, 0L, "", "", "EMBY")));

        SourceStore store = new SourceStore(media);
        store.add(emby());
        SourceLibrary library = new SourceLibrary(store, new SourceSync(
                new FixedFetcher(EMBY_ITEMS, null)), index);
        assertEquals(1, library.remoteTracks().size());     // 冷启动看到旧索引

        library.refresh(DIRECT, null);
        assertEquals(2, library.remoteTracks().size());     // 刷新后是新歌单
        assertEquals("甲", library.remoteTracks().get(0).title);
        assertEquals(2, new SourceIndexStore(media).load().size());
    }

    /** 刷新失败：保留旧索引（一次超时不该把离线歌单清空）。 */
    @Test
    public void failedRefreshKeepsIndex() {
        FakeSourceStore media = new FakeSourceStore();
        library(media, new FixedFetcher(EMBY_ITEMS, null), emby()).refresh(DIRECT, null);

        SourceLibrary failing = library(media, new FixedFetcher(null, "连接超时（8 秒）"), emby());
        failing.refresh(DIRECT, null);
        assertTrue(failing.lastResult().hasErrors());
        assertEquals(2, failing.remoteTracks().size());     // 仍然是索引里的那两首
        assertEquals(2, new SourceIndexStore(media).load().size());
    }

    /** 拉到空表也不覆盖索引（「服务器回空库」与「刚才出错了」长得一样，宁可留旧的）。 */
    @Test
    public void emptyRefreshKeepsIndex() {
        FakeSourceStore media = new FakeSourceStore();
        library(media, new FixedFetcher(EMBY_ITEMS, null), emby()).refresh(DIRECT, null);

        SourceLibrary empty = library(media,
                new FixedFetcher("{\"Items\":[]}", null), emby());
        empty.refresh(DIRECT, null);
        assertEquals(2, empty.remoteTracks().size());       // 旧索引仍在
    }

    /** 被取消的同步不落盘：半拉的表会把完整歌单换成残缺的。 */
    @Test
    public void cancelledRefreshKeepsIndex() {
        FakeSourceStore media = new FakeSourceStore();
        library(media, new FixedFetcher(EMBY_ITEMS, null), emby()).refresh(DIRECT, null);

        SourceLibrary cancelled = library(media,
                new FixedFetcher(EMBY_ITEMS, null), emby());
        cancelled.cancel();
        cancelled.refresh(DIRECT, null);
        assertEquals(2, new SourceIndexStore(media).load().size());
    }

    /** 没配来源时：不发请求，索引里的歌也照样可见（用户可能在别的网络下配过）。 */
    @Test
    public void noConfiguredSourceStillShowsIndex() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore index = new SourceIndexStore(media);
        index.save(java.util.Arrays.asList(
                new RemoteTrack("a1", "索引里的歌", "", "", 0L, 0L, "", "", "旧来源")));

        FixedFetcher fetcher = new FixedFetcher(EMBY_ITEMS, null);
        SourceLibrary library = new SourceLibrary(new SourceStore(media),
                new SourceSync(fetcher), index);
        library.refresh(DIRECT, null);
        assertEquals(0, fetcher.calls);
        assertEquals(1, library.merged(null).size());
        assertNotNull(library.lastResult());
    }

    /** 写盘失败不影响本次结果（内存里照样是刚拉到的歌）。 */
    @Test
    public void indexWriteFailureDoesNotLoseResult() {
        FakeSourceStore media = new FakeSourceStore();
        SourceLibrary library = library(media, new FixedFetcher(EMBY_ITEMS, null), emby());
        media.setFailWrites(true);
        library.refresh(DIRECT, null);
        assertEquals(2, library.remoteTracks().size());
    }

    // ---------------- 兼容 ----------------

    /** 不接索引介质（两个参数的老构造器）：行为与本轮之前逐字相同。 */
    @Test
    public void libraryWithoutIndexStillWorks() {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        store.add(emby());
        SourceLibrary library = new SourceLibrary(store,
                new SourceSync(new FixedFetcher(EMBY_ITEMS, null)));
        assertNull(library.index());
        library.refresh(DIRECT, null);
        assertEquals(2, library.remoteTracks().size());
        // 没接索引就不该往盘上写任何索引
        assertNull(media.raw(SourceIndexStore.KEY));
    }

    /** 工厂 {@code SourceStores.create} 造出的门面带着索引（生产路径）。 */
    @Test
    public void factoryCreatesLibraryWithIndex() {
        SourceLibrary library = SourceStores.create(new FakeSourceStore());
        assertNotNull(library.index());
    }

    /** 工厂造出的门面：同一次同步写下的索引，下一个门面读得到（真的走了同一份介质）。 */
    @Test
    public void factoryRoundTripThroughMedia() {
        FakeSourceStore media = new FakeSourceStore();
        SourceLibrary first = new SourceLibrary(new SourceStore(media),
                new SourceSync(new FixedFetcher(EMBY_ITEMS, null)), new SourceIndexStore(media));
        first.store().add(emby());
        first.refresh(DIRECT, null);

        SourceLibrary second = SourceStores.create(media);
        assertEquals(2, second.remoteTracks().size());
        assertTrue(second.showingIndexOnly());
    }

    /** 索引里的曲目来源被删掉后：{@code explain} 说得出原因，不静默。 */
    @Test
    public void indexRowWithoutSourceExplained() {
        FakeSourceStore media = new FakeSourceStore();
        SourceIndexStore index = new SourceIndexStore(media);
        index.save(java.util.Arrays.asList(
                new RemoteTrack("a1", "孤儿歌", "", "", 0L, 0L, "", "", "已删除的来源")));
        SourceLibrary library = new SourceLibrary(new SourceStore(media),
                new SourceSync(new FixedFetcher(EMBY_ITEMS, null)), index);
        MergedSong row = library.merged(null).get(0);
        assertNull(library.sourceOf(row));
        assertTrue(library.explain(row).contains("来源"));
    }

    /** 索引介质里多余的坏数据不影响门面构造（构造不抛）。 */
    @Test
    public void brokenIndexDoesNotBreakConstruction() {
        FakeSourceStore media = new FakeSourceStore();
        media.setRaw(SourceIndexStore.KEY, "{\"version\":1,\"sources\":[");
        SourceLibrary library = library(media, new FixedFetcher(EMBY_ITEMS, null), emby());
        assertTrue(library.remoteTracks().isEmpty());
        assertFalse(library.showingIndexOnly());
    }

    /** 索引与来源配置同时存在时，来源配置仍然完好（两者共用一份介质、键不同）。 */
    @Test
    public void indexDoesNotClobberConfig() {
        FakeSourceStore media = new FakeSourceStore();
        SourceLibrary library = library(media, new FixedFetcher(EMBY_ITEMS, null), emby());
        library.refresh(DIRECT, null);
        assertEquals(1, new SourceStore(media).size());
        assertEquals(2, new SourceIndexStore(media).load().size());
    }

    /** 两次同步：第一条来源的 label 变了，索引里不该留下旧 label 的孤儿条目。 */
    @Test
    public void renamedSourceReplacesOldEntries() {
        FakeSourceStore media = new FakeSourceStore();
        SourceLibrary first = library(media, new FixedFetcher(EMBY_ITEMS, null), emby());
        first.refresh(DIRECT, null);
        assertEquals(2, first.remoteTracks().size());

        // 用户改名：整条来源替换（SourceStore.update 按 identity 定位），再同步一次
        List<RemoteTrack> fresh = new ArrayList<RemoteTrack>();
        fresh.add(new RemoteTrack("a1", "甲", "", "", 0L, 0L, "", "", "新名字"));
        new SourceIndexStore(media).save(fresh);
        assertEquals(1, new SourceIndexStore(media).load().size());
        assertEquals("新名字", new SourceIndexStore(media).load().get(0).sourceLabel);
    }
}
