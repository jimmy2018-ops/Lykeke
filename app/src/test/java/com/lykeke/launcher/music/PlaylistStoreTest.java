package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 歌单数据层单测（纯 JVM，零 Android 实例化）。
 *
 * <p>核心要钉死的是「一条数据一个出处」：内置「喜欢」的曲目必须<b>只</b>来自收藏，
 * 落盘串里不许出现它；以及派单点名的四条：同名歌单不冲突、内置歌单不可删/不可改名、
 * 截断 JSON 不崩、加曲去重幂等。
 */
public class PlaylistStoreTest {

    private static final String A = "/storage/emulated/0/Music/a.mp3";
    private static final String B = "/storage/emulated/0/Music/b.mp3";
    private static final String C = "/storage/emulated/0/Music/c.mp3";

    private FakeKeyValueStore disk;
    private FavoriteStore favorites;
    private PlaylistStore store;

    @Before
    public void setUp() {
        disk = new FakeKeyValueStore();
        favorites = new FavoriteStore(disk);
        store = new PlaylistStore(disk, favorites);
    }

    private static List<String> names(List<Playlist> playlists) {
        List<String> out = new ArrayList<String>();
        for (Playlist playlist : playlists) {
            out.add(playlist.name);
        }
        return out;
    }

    // ---------------- 空数据 / 内置「喜欢」 ----------------

    /** 从没建过歌单：只有一条内置「喜欢」，空、不可删、不可改名。 */
    @Test
    public void emptyStoreOnlyHasTheLikedPlaylist() {
        List<Playlist> all = store.playlists();
        assertEquals(1, all.size());
        Playlist liked = all.get(0);
        assertEquals(PlaylistStore.SYSTEM_LIKED_ID, liked.id);
        assertTrue(liked.systemLiked);
        assertEquals(0, liked.size());
        assertEquals(0, disk.writes());

        assertFalse("内置「喜欢」不可删", store.delete(liked.id));
        assertFalse("内置「喜欢」不可改名", store.rename(liked.id, "我的最爱"));
        assertEquals(0, disk.writes());
    }

    /** 「喜欢」恒排第一，用户歌单按创建顺序跟在后面。 */
    @Test
    public void likedPlaylistAlwaysComesFirst() {
        String first = store.create("通勤");
        String second = store.create("夜路");
        assertNotNull(first);
        assertNotNull(second);

        List<Playlist> all = store.playlists();
        assertEquals(3, all.size());
        assertEquals(PlaylistStore.SYSTEM_LIKED_ID, all.get(0).id);
        assertEquals(Arrays.asList(PlaylistStore.SYSTEM_LIKED_NAME, "通勤", "夜路"), names(all));
    }

    // ---------------- 收藏与「喜欢」只有一个真相 ----------------

    /** 收藏一首歌，歌单页立刻能在「喜欢」里看见——不另存一份。 */
    @Test
    public void likedPlaylistReflectsFavoritesWithoutASecondCopy() {
        favorites.setFavorite(A, true);
        favorites.setFavorite(B, true);

        Playlist liked = store.byId(PlaylistStore.SYSTEM_LIKED_ID);
        assertNotNull(liked);
        assertEquals(Arrays.asList(A, B), liked.trackPaths);

        // 落盘串里不许出现「喜欢」的曲目：它没有自己的记录
        String raw = disk.raw(PlaylistStore.KEY);
        assertTrue("喜欢不该落进歌单串：" + raw,
                raw == null || !raw.contains(A));
    }

    /** 对「喜欢」加曲 = 收藏；移曲 = 取消收藏；重复操作幂等。 */
    @Test
    public void addAndRemoveTrackOnLikedDelegatesToFavorites() {
        assertTrue(store.addTrack(PlaylistStore.SYSTEM_LIKED_ID, A));
        assertTrue(favorites.isFavorite(A));
        assertFalse("已在里面再点一次加曲应返回 false", store.addTrack(PlaylistStore.SYSTEM_LIKED_ID, A));

        assertTrue(store.removeTrack(PlaylistStore.SYSTEM_LIKED_ID, A));
        assertFalse(favorites.isFavorite(A));
        assertFalse("不在里面再点一次移曲应返回 false",
                store.removeTrack(PlaylistStore.SYSTEM_LIKED_ID, A));
    }

    // ---------------- 新建 / 改名 / 删除 ----------------

    /** 同名歌单允许建两条，靠 id 区分；两条互不影响。 */
    @Test
    public void duplicateNamesAreAllowedAndDistinguishedById() {
        String one = store.create("开车");
        String two = store.create("开车");
        assertNotNull(one);
        assertNotNull(two);
        assertFalse("id 必须不同", one.equals(two));

        store.addTrack(one, A);
        assertEquals(1, store.byId(one).size());
        assertEquals("同名另一条不该被加曲", 0, store.byId(two).size());
        assertEquals(Arrays.asList("开车", "开车"),
                names(store.playlists().subList(1, 3)));
    }

    /** 名字空白时用默认名，不让界面拿到空标题行。 */
    @Test
    public void blankNameFallsBackToDefault() {
        String id = store.create("   ");
        assertEquals(PlaylistStore.DEFAULT_NAME, store.byId(id).name);
        assertTrue(store.rename(id, null));
        assertEquals(PlaylistStore.DEFAULT_NAME, store.byId(id).name);
    }

    /** 改生命周期：建 → 改名 → 重启后仍在 → 删掉。 */
    @Test
    public void createRenameDeleteSurvivesRestart() {
        String id = store.create("通勤");
        assertTrue(store.rename(id, "早高峰"));

        PlaylistStore restarted = new PlaylistStore(disk, new FavoriteStore(disk));
        assertEquals("早高峰", restarted.byId(id).name);

        assertTrue(restarted.delete(id));
        assertNull(restarted.byId(id));
        assertEquals(1, restarted.playlists().size());
        assertFalse("删两次：第二次返回 false", restarted.delete(id));
    }

    /** 改名成同名：幂等，不写盘。 */
    @Test
    public void renamingToTheSameNameDoesNotWrite() {
        String id = store.create("通勤");
        int writes = disk.writes();
        assertTrue(store.rename(id, " 通勤 "));
        assertEquals("同名不该再写盘", writes, disk.writes());
        assertEquals("通勤", store.byId(id).name);
    }

    /** 不存在的 id：改名 / 删除 / 加曲 / 移曲全部返回 false，不抛。 */
    @Test
    public void unknownIdIsRejectedEverywhere() {
        assertFalse(store.rename("no-such-id", "x"));
        assertFalse(store.delete("no-such-id"));
        assertFalse(store.addTrack("no-such-id", A));
        assertFalse(store.removeTrack("no-such-id", A));
        assertNull(store.byId("no-such-id"));
        assertNull(store.byId(null));
        assertFalse(store.rename(null, "x"));
        assertFalse(store.delete("  "));
    }

    // ---------------- 加曲 / 移曲 ----------------

    /** 加曲去重：已在里面返回 false，且不重复写盘；顺序 = 加入顺序。 */
    @Test
    public void addTrackDeduplicatesAndKeepsOrder() {
        String id = store.create("通勤");
        assertTrue(store.addTrack(id, A));
        assertTrue(store.addTrack(id, B));
        int writes = disk.writes();

        assertFalse("重复加曲返回 false", store.addTrack(id, A));
        assertEquals("重复加曲不该写盘", writes, disk.writes());
        assertEquals(Arrays.asList(A, B), store.byId(id).trackPaths);

        assertEquals(2, store.byId(id).size());
        assertFalse(store.addTrack(id, "   "));
    }

    /** 移曲：移掉后其余顺序不变；移不在列表里的返回 false。 */
    @Test
    public void removeTrackKeepsTheRest() {
        String id = store.create("通勤");
        store.addTrack(id, A);
        store.addTrack(id, B);
        store.addTrack(id, C);

        assertTrue(store.removeTrack(id, B));
        assertEquals(Arrays.asList(A, C), store.byId(id).trackPaths);
        assertFalse("本来就不在列表里", store.removeTrack(id, B));
        assertEquals(Arrays.asList(A, C), store.byId(id).trackPaths);
    }

    /** 同一首歌可以同时进多条歌单与「喜欢」，互不干扰。 */
    @Test
    public void oneTrackCanLiveInSeveralPlaylists() {
        String one = store.create("通勤");
        String two = store.create("夜路");
        store.addTrack(one, A);
        store.addTrack(two, A);
        store.addTrack(PlaylistStore.SYSTEM_LIKED_ID, A);

        assertEquals(1, store.byId(one).size());
        assertEquals(1, store.byId(two).size());
        assertEquals(1, store.byId(PlaylistStore.SYSTEM_LIKED_ID).size());

        store.removeTrack(one, A);
        assertEquals(0, store.byId(one).size());
        assertEquals(1, store.byId(two).size());
        assertTrue("删别人家的不该动收藏", favorites.isFavorite(A));
    }

    /** trackPaths 是只读副本：外部改不动内部状态。 */
    @Test
    public void trackPathsAreReadOnlyCopies() {
        String id = store.create("通勤");
        store.addTrack(id, A);
        Playlist playlist = store.byId(id);
        try {
            playlist.trackPaths.clear();
            throw new AssertionError("trackPaths 必须不可变");
        } catch (UnsupportedOperationException expected) {
            // 正确：抛只读异常说明拿到了不可变视图
        }
        assertEquals(1, store.byId(id).size());
    }

    // ---------------- 坏数据 ----------------

    /** 截断 / 非数组 / 元素不合法：用户歌单回退为空，但「喜欢」照常在。 */
    @Test
    public void truncatedJsonFallsBackToEmptyButLikedSurvives() {
        favorites.setFavorite(A, true);
        for (String broken : Arrays.asList(
                "[{\"id\":\"x\",\"name\":\"y\"},",
                "[{\"id\":\"x\"",
                "not json",
                "{\"playlists\":[]}",
                "null",
                "")) {
            disk.setRaw(PlaylistStore.KEY, broken);
            List<Playlist> all = store.playlists();
            assertEquals("坏数据只剩「喜欢」：" + broken, 1, all.size());
            assertEquals(PlaylistStore.SYSTEM_LIKED_ID, all.get(0).id);
            assertEquals("收藏不受歌单串坏掉影响：" + broken, 1, all.get(0).size());
        }
    }

    /** 单项坏掉只丢那一项：缺 id / 重名 id / 冒用「喜欢」id 的都清掉，好的留下。 */
    @Test
    public void brokenEntriesAreDroppedOneByOne() {
        disk.setRaw(PlaylistStore.KEY, "["
                + "{\"id\":\"keep-1\",\"name\":\"留\",\"tracks\":[\"" + A + "\"]},"
                + "{\"name\":\"缺 id\"},"
                + "{\"id\":\"keep-1\",\"name\":\"重复 id\"},"
                + "{\"id\":\"" + PlaylistStore.SYSTEM_LIKED_ID + "\",\"name\":\"假冒喜欢\"},"
                + "{\"id\":\"keep-2\",\"name\":\"留2\",\"tracks\":\"not-an-array\"},"
                + "\"bare-string\","
                + "{\"id\":\"keep-3\",\"name\":\"\",\"tracks\":[\"" + B + "\",\"" + B + "\"]}"
                + "]");
        List<Playlist> all = store.playlists();
        assertEquals(4, all.size());                           // 喜欢 + 三条合法
        assertNotNull(store.byId("keep-1"));
        assertEquals("重复 id 的后一条被丢，保留第一条",
                "留", store.byId("keep-1").name);
        Playlist keep2 = store.byId("keep-2");
        assertNotNull(keep2);
        assertEquals("tracks 不是数组当空表", 0, keep2.size());
        assertEquals("空名字回落默认名", PlaylistStore.DEFAULT_NAME, store.byId("keep-3").name);
        assertEquals("tracks 内部去重", 1, store.byId("keep-3").size());
    }

    // ---------------- 写盘失败 ----------------

    /** 写盘失败：新建返回 null、加曲返回 false，状态保持原样。 */
    @Test
    public void failedWriteKeepsTheOldState() {
        String id = store.create("通勤");
        store.addTrack(id, A);
        disk.setFailWrites(true);

        assertNull("写不进去就不该返回一个不存在的 id", store.create("夜路"));
        assertFalse(store.addTrack(id, B));
        assertEquals("界面看到的仍是磁盘上的旧状态", 1, store.byId(id).size());

        disk.setFailWrites(false);
        assertEquals(2, store.playlists().size());
    }

    // ---------------- 分层守卫 ----------------

    /** 落盘串里不许出现内置「喜欢」的 id（它不属于用户歌单表）。 */
    @Test
    public void likedPlaylistIsNeverSerialized() {
        store.create("通勤");
        String raw = disk.raw(PlaylistStore.KEY);
        assertNotNull(raw);
        assertFalse("落盘串不该包含 system-liked：" + raw,
                raw.contains(PlaylistStore.SYSTEM_LIKED_ID));
        assertEquals("只有用户歌单进串", 1, PlaylistStore.parse(raw).size());
    }
}
