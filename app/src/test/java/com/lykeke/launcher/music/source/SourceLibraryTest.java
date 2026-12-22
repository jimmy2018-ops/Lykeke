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
 * {@link SourceLibrary} 与 {@link SourceStores} 的 JVM 单测（业务门面 + 工厂接线）。
 */
public class SourceLibraryTest {

    /** 同步执行器：本用例要确定结果。 */
    private static final SourceSync.Executor DIRECT = new SourceSync.Executor() {
        @Override
        public void execute(Runnable task) {
            task.run();
        }
    };

    /**
     * 每次都回同一段 Emby 响应的假 fetcher。
     *
     * 用户 id（拼流地址必填），而本类各用例断言的是「曲库请求发了几次」。
     */
    private static final class FixedFetcher implements JsonFetcher {
        /** {@code /emby/Users*} 的固定回复：单用户，id 为 {@code u1}。 */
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

    private static SourceLibrary library(JsonFetcher fetcher, SourceConfig... configs) {
        FakeSourceStore media = new FakeSourceStore();
        SourceStore store = new SourceStore(media);
        for (SourceConfig config : configs) {
            store.add(config);
        }
        return new SourceLibrary(store, new SourceSync(fetcher));
    }

    private static SourceConfig emby() {
        return new SourceConfig(SourceKind.EMBY, "EMBY", "emby.local", 8096, "u", "p");
    }

    private static LocalSong local(String path, String title) {
        return new LocalSong(1L, title, "本地歌手", "本地专辑", 100000L, path, 512L);
    }

    // ---------------- 门面 ----------------

    /** 没配来源时：不发请求，直接回调空结果。 */
    @Test
    public void noConfiguredSourceMakesNoRequest() {
        FixedFetcher fetcher = new FixedFetcher(EMBY_ITEMS, null);
        SourceLibrary library = library(fetcher);
        assertFalse(library.hasConfiguredSource());
        final List<List<MergedSong>> got = new ArrayList<List<MergedSong>>();
        library.refresh(DIRECT, new SourceLibrary.Callback() {
            @Override
            public void onRefreshed(List<MergedSong> songs, SourceSync.Result result) {
                got.add(songs);
            }
        });
        assertEquals(1, got.size());
        assertTrue(got.get(0).isEmpty());
        assertEquals(0, fetcher.calls);
        assertNotNull(library.lastResult());
    }

    /** 配了来源：拉到远端曲目，并与本机合流。 */
    @Test
    public void refreshFetchesAndMerges() {
        FixedFetcher fetcher = new FixedFetcher(EMBY_ITEMS, null);
        SourceLibrary library = library(fetcher, emby());
        assertTrue(library.hasConfiguredSource());
        final List<List<MergedSong>> got = new ArrayList<List<MergedSong>>();
        library.refresh(DIRECT, new SourceLibrary.Callback() {
            @Override
            public void onRefreshed(List<MergedSong> songs, SourceSync.Result result) {
                got.add(songs);
            }
        });
        assertEquals(2, library.remoteTracks().size());
        assertTrue(library.lastResult().ok());
        assertEquals(1, got.size());
        assertEquals(2, got.get(0).size());
    }

    /** 拉完之后与本机曲库合流：本机在前。 */
    @Test
    public void mergedPutsLocalFirst() {
        FixedFetcher fetcher = new FixedFetcher(EMBY_ITEMS, null);
        SourceLibrary library = library(fetcher, emby());
        library.refresh(DIRECT, null);
        List<MergedSong> merged = library.merged(java.util.Arrays.asList(local("/a.mp3", "本机")));
        assertEquals(3, merged.size());
        assertTrue(merged.get(0).isLocal());
        assertFalse(merged.get(1).isLocal());
    }

    /** 从没拉过时 {@link SourceLibrary#merged} 只有本机曲目。 */
    @Test
    public void mergedWithoutRefreshIsLocalOnly() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null), emby());
        assertEquals(1, library.merged(java.util.Arrays.asList(local("/a.mp3", "A"))).size());
        assertNull(library.lastResult());
    }

    /** 拉取失败：远端列表为空，错误可读。 */
    @Test
    public void failedRefreshKeepsRemoteEmpty() {
        SourceLibrary library = library(new FixedFetcher(null, "连接超时（8 秒）"), emby());
        library.refresh(DIRECT, null);
        assertTrue(library.remoteTracks().isEmpty());
        assertTrue(library.lastResult().hasErrors());
        assertTrue(library.lastResult().firstError().contains("超时"));
    }

    /** 取消后不再拉。 */
    @Test
    public void cancelStopsRefresh() {
        FixedFetcher fetcher = new FixedFetcher(EMBY_ITEMS, null);
        SourceLibrary library = library(fetcher, emby());
        library.cancel();
        library.refresh(DIRECT, null);
        assertTrue(library.remoteTracks().isEmpty());
        assertEquals(0, fetcher.calls);
    }

    /** {@link SourceLibrary#playable} 只返回本机（队列 / 收藏按路径存）。 */
    @Test
    public void playableIsLocalOnly() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null), emby());
        library.refresh(DIRECT, null);
        assertEquals(1, library.playable(java.util.Arrays.asList(local("/a.mp3", "A"))).size());
        assertTrue(library.playable(null).isEmpty());
    }

    /** 门面暴露来源配置（下一轮「添加来源」页直接用它）。 */
    @Test
    public void storeExposed() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null), emby());
        assertNotNull(library.store());
        assertEquals(1, library.store().size());
    }


    /**
     * 远端行能变成可播来源，且 URL 用的是曲目上回填的 {@code UserId}。
     *
     * <p>这条钉住本轮的核心结论：远端曲目<b>不是</b>「要等下一版」，此刻就能出声。
     */
    @Test
    public void remoteRowIsPlayable() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null), emby());
        library.refresh(DIRECT, null);
        MergedSong row = library.merged(null).get(0);
        assertFalse(row.isLocal());
        assertEquals("", library.explain(row));
        com.lykeke.launcher.cloud.ExoPlayback.Source source = library.sourceOf(row);
        assertNotNull(source);
        assertTrue(source.remoteUrl.contains("/emby/Audio/a1/stream?UserId=u1"));
        assertNotNull(source.headers);
        assertTrue(source.isValid());
    }

    /** 本机行给的是本地文件来源（远端走 URL，本机走 File）。 */
    @Test
    public void localRowIsPlayableFromFile() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null));
        MergedSong row = MergedSong.ofLocal(local("/sdcard/a.mp3", "A"));
        com.lykeke.launcher.cloud.ExoPlayback.Source source = library.sourceOf(row);
        assertNotNull(source);
        assertNotNull(source.localFile);
        // 路径用 File 比 File：JVM 单测跑在 Windows 上，getPath 会把 / 换成 \，
        // 直接比字符串等于在断言「宿主机分隔符」，与车机行为无关。
        assertEquals(new java.io.File("/sdcard/a.mp3"), source.localFile);
        assertNull(source.remoteUrl);
    }

    /** 本机文件不在时 {@code explain} 说得出原因（而不是静默播不出声）。 */
    @Test
    public void missingLocalFileExplained() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null));
        MergedSong row = MergedSong.ofLocal(local("/sdcard/不存在.mp3", "A"));
        assertFalse(library.explain(row).isEmpty());
        assertFalse(library.sourceOf(row).isValid());
    }

    /** 远端行所属来源已被删掉：返回 null 并给出人话原因。 */
    @Test
    public void remoteRowWithoutSourceExplained() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null), emby());
        library.refresh(DIRECT, null);
        MergedSong row = MergedSong.ofRemote(new RemoteTrack("x", "孤儿曲", "", "", 0, 0, "", "", "已删除的来源"));
        assertNull(library.sourceOf(row));
        assertTrue(library.explain(row).contains("来源"));
    }

    /** {@code null} 行不崩。 */
    @Test
    public void nullRowSafe() {
        SourceLibrary library = library(new FixedFetcher(EMBY_ITEMS, null));
        assertNull(library.sourceOf(null));
        assertFalse(library.explain(null).isEmpty());
    }

    /** 构造器参数校验。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullStoreRejected() {
        new SourceLibrary(null, new SourceSync(new FixedFetcher(EMBY_ITEMS, null)));
    }

    /** 构造器参数校验（第二个）。 */
    @Test(expected = IllegalArgumentException.class)
    public void nullSyncRejected() {
        new SourceLibrary(new SourceStore(new FakeSourceStore()), null);
    }

    // ---------------- 工厂 ----------------

    /** 介质为空时工厂返回 {@code null}（调用方显示错误态，而不是造一份纯内存表）。 */
    @Test
    public void factoryRejectsNullMedia() {
        assertNull(SourceStores.of(null));
    }

    /** 工厂造出的门面可用。 */
    @Test
    public void factoryCreatesUsableLibrary() {
        SourceLibrary library = SourceStores.create(new FakeSourceStore());
        assertNotNull(library.store());
        assertTrue(library.merged(null).isEmpty());
    }

    /** 进程单例：同一个介质两次取到同一个对象。 */
    @Test
    public void factoryIsSingleton() {
        FakeSourceStore media = new FakeSourceStore();
        SourceLibrary first = SourceStores.of(media);
        SourceLibrary second = SourceStores.of(new FakeSourceStore());
        assertEquals(first, second);
    }

    /** {@code create} 不进单例（每次都是新对象）。 */
    @Test
    public void createIsNotSingleton() {
        assertFalse(SourceStores.create(new FakeSourceStore())
                == SourceStores.create(new FakeSourceStore()));
    }

    /** 门面为 null 时 {@link SourceStores#mergeOrLocal} 退化成只返回本机。 */
    @Test
    public void mergeOrLocalHandlesNullLibrary() {
        List<MergedSong> merged = SourceStores.mergeOrLocal(null,
                java.util.Arrays.asList(local("/a.mp3", "A"), local("/b.mp3", "B")));
        assertEquals(2, merged.size());
        assertTrue(merged.get(0).isLocal());
        assertTrue(SourceStores.mergeOrLocal(null, null).isEmpty());
    }

    /** 门面存在但没拉过时 {@link SourceStores#mergeOrLocal} 也只返回本机。 */
    @Test
    public void mergeOrLocalUsesLibraryWhenPresent() {
        SourceLibrary library = SourceStores.create(new FakeSourceStore());
        assertEquals(1, SourceStores.mergeOrLocal(library,
                java.util.Arrays.asList(local("/a.mp3", "A"))).size());
    }

    /** {@code create(null)} 直接报错（而不是静默造一个坏对象）。 */
    @Test(expected = IllegalArgumentException.class)
    public void createRejectsNull() {
        SourceStores.create(null);
    }
}
