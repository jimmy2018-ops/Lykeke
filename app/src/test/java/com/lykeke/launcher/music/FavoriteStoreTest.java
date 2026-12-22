package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * 收藏数据层单测（纯 JVM，零 Android 实例化）。
 *
 * <p>覆盖派单 §3.1 点名的四类：空数据 / 截断 JSON / 重复收藏幂等 / 写盘失败。
 * 另加一条分层守卫：{@code music} 包业务类不许 import Android（介质只许走
 * {@link SharedPrefsKeyValueStore}），这条靠读源码钉死——它一旦破，本类就跑不起来了。
 */
public class FavoriteStoreTest {

    private static final String A = "/storage/emulated/0/Music/a.mp3";
    private static final String B = "/storage/emulated/0/Music/b.mp3";
    private static final String C = "/storage/emulated/0/Music/c.mp3";

    private FakeKeyValueStore disk;
    private FavoriteStore store;

    @Before
    public void setUp() {
        disk = new FakeKeyValueStore();
        store = new FavoriteStore(disk);
    }

    // ---------------- 空数据 ----------------

    /** 从没收藏过：空列表、size 0、任何路径都判否，且一次盘都不用写。 */
    @Test
    public void emptyStoreHasNoFavorites() {
        assertTrue(store.favorites().isEmpty());
        assertEquals(0, store.size());
        assertFalse(store.isFavorite(A));
        assertEquals(0, disk.writes());
    }

    /** null / 空串 / 全空白路径：不抛、不写盘、判否。 */
    @Test
    public void blankPathIsRejected() {
        assertFalse(store.isFavorite(null));
        assertFalse(store.isFavorite("   "));
        assertFalse(store.setFavorite(null, true));
        assertFalse(store.setFavorite("", true));
        assertFalse(store.toggle("  "));
        assertEquals(0, store.size());
        assertEquals(0, disk.writes());
    }

    // ---------------- 坏数据 ----------------

    /** 截断的 JSON（断电写半行）：回退成空集合，不抛异常。 */
    @Test
    public void truncatedJsonFallsBackToEmpty() {
        for (String broken : Arrays.asList(
                "[\"/a.mp3\",",                    // 截断
                "[\"/a.mp3\"",                     // 少右括号
                "not json at all",
                "{\"favorites\":[]}",              // 不是数组
                "null",
                "",
                "   ")) {
            disk.setRaw(FavoriteStore.KEY, broken);
            FavoriteStore fresh = new FavoriteStore(disk);
            assertTrue("坏数据应回退为空：" + broken, fresh.favorites().isEmpty());
            assertEquals("坏数据应回退为空：" + broken, 0, fresh.size());
        }
    }

    /** 数组里混进非字符串元素：跳过坏项，好的照收。 */
    @Test
    public void nonStringElementsAreSkipped() {
        disk.setRaw(FavoriteStore.KEY, "[\"" + A + "\",{\"x\":1},null,\"" + B + "\",42]");
        FavoriteStore fresh = new FavoriteStore(disk);
        assertEquals(2, fresh.size());
        assertTrue(fresh.isFavorite(A));
        assertTrue(fresh.isFavorite(B));
    }

    /** 落盘串里的空串与重复项被清掉，保证 size() 与列表长度一致。 */
    @Test
    public void blankAndDuplicateEntriesAreDropped() {
        disk.setRaw(FavoriteStore.KEY,
                "[\"" + A + "\",\"\",\"  \",\"" + A + "\",\"" + B + "\"]");
        FavoriteStore fresh = new FavoriteStore(disk);
        assertEquals(Arrays.asList(A, B), fresh.favorites());
        assertEquals(2, fresh.size());
    }

    // ---------------- 幂等 ----------------

    /** 同一首连点三次「收藏」：状态一致、只写一次盘。 */
    @Test
    public void repeatedFavoriteIsIdempotent() {
        assertTrue(store.setFavorite(A, true));
        assertEquals(1, disk.writes());
        assertTrue(store.setFavorite(A, true));
        assertTrue(store.setFavorite(A, true));
        assertEquals("重复收藏不该再写盘", 1, disk.writes());
        assertEquals(Arrays.asList(A), store.favorites());
        assertEquals(1, store.size());
    }

    /** 取消一首本来就没收藏的歌：目标状态成立，返回 true 但不写盘。 */
    @Test
    public void removingWhatIsNotThereIsANoOp() {
        assertTrue(store.setFavorite(A, false));
        assertEquals(0, disk.writes());
        assertEquals(0, store.size());

        store.setFavorite(A, true);
        int afterAdd = disk.writes();
        assertTrue(store.setFavorite(A, false));
        assertEquals(0, store.size());
        assertTrue(store.setFavorite(A, false));
        assertEquals("重复取消不该再写盘", afterAdd + 1, disk.writes());
    }

    /** toggle 返回切换后的状态，与落盘串逐字一致。 */
    @Test
    public void toggleReturnsTheStateAfterSwitching() {
        assertTrue(store.toggle(A));
        assertTrue(store.isFavorite(A));
        assertEquals("[\"" + A + "\"]", disk.raw(FavoriteStore.KEY));

        assertFalse(store.toggle(A));
        assertFalse(store.isFavorite(A));
        assertEquals("[]", disk.raw(FavoriteStore.KEY));
    }

    /** 收藏顺序 = 加入顺序，与重新解析后一致（冷启动恢复）。 */
    @Test
    public void favoritesKeepInsertionOrderAcrossRestart() {
        store.setFavorite(A, true);
        store.setFavorite(B, true);
        store.setFavorite(C, true);
        store.setFavorite(B, false);
        store.setFavorite(B, true);            // 取消后再收：排到末尾

        List<String> expected = Arrays.asList(A, C, B);
        assertEquals(expected, store.favorites());

        FavoriteStore restarted = new FavoriteStore(disk);
        assertEquals("冷启动要能原样恢复", expected, restarted.favorites());
        assertTrue(restarted.isFavorite(B));
        assertFalse(restarted.isFavorite("/storage/emulated/0/Music/zzz.mp3"));
    }

    /** favorites() 是副本：外部改它不动内部状态。 */
    @Test
    public void favoritesReturnsACopy() {
        store.setFavorite(A, true);
        List<String> copy = store.favorites();
        copy.clear();
        assertEquals(1, store.size());
        assertTrue(store.isFavorite(A));
    }

    /** 两个实例指向同一份偏好：一边写，另一边下一次读就能看见（各页面各建一个实例的真实情形）。 */
    @Test
    public void twoInstancesShareTheSameDisk() {
        FavoriteStore other = new FavoriteStore(disk);
        store.setFavorite(A, true);
        assertTrue(other.isFavorite(A));
        other.setFavorite(B, true);
        assertEquals(Arrays.asList(A, B), store.favorites());
    }

    // ---------------- 写盘失败 ----------------

    /** 写不进去：状态保持原样（界面看到的与磁盘一致），不假装成功。 */
    @Test
    public void failedWriteKeepsTheOldState() {
        store.setFavorite(A, true);
        disk.setFailWrites(true);

        assertFalse(store.setFavorite(B, true));
        assertEquals("写失败不该进内存缓存", 1, store.size());
        assertFalse(store.isFavorite(B));

        assertEquals("写失败时 toggle 返回切换前的状态", true, store.toggle(A));
        assertTrue(store.isFavorite(A));
    }

    // ---------------- 分层守卫 ----------------

    /**
     * 除 {@link SharedPrefsKeyValueStore} 外，{@code music} 包这五个类不许 import {@code android.*}。
     *
     * <p>为什么用读源码而不是反射：反射看不出 import，也看不出"注释里被误写成代码"；
     * 这条守卫的真正价值是「下次谁给 FavoriteStore 加一行 SharedPreferences，
     * 单测当场就红」，而不是等真机上 JVM 变体起不来。
     */
    @Test
    public void businessClassesImportNothingFromAndroid() throws IOException {
        String[] allowed = {"SharedPrefsKeyValueStore.java"};
        for (String name : new String[]{"KeyValueStore.java", "FavoriteStore.java",
                "Playlist.java", "PlaylistStore.java", "PlayQueue.java"}) {
            String source = read("app/src/main/java/com/lykeke/launcher/music/" + name);
            for (String line : source.split("\n")) {
                String trimmed = line.trim();
                if (!trimmed.startsWith("import ")) {
                    continue;
                }
                assertFalse(name + " 不许 import Android：" + trimmed,
                        trimmed.startsWith("import android."));
            }
        }
        // 反向确认：介质实现**必须**碰 StorageRepository，否则这个类就没意义了
        String media = read("app/src/main/java/com/lykeke/launcher/music/" + allowed[0]);
        assertTrue("介质实现应包装 StorageRepository",
                media.contains("com.lykeke.launcher.storage.StorageRepository"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到被检查的源文件：" + file.getAbsolutePath(), file.isFile());
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        return new String(bytes, "UTF-8");
    }

    /** 从单测工作目录往上找含 settings.gradle 的仓库根（Gradle 的工作目录通常是模块目录）。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        for (int i = 0; i < 6 && dir != null; i++) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
