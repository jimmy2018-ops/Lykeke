package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * 队列落盘单测（纯 JVM，零 Android 实例化）。
 *
 * <p>钉住三类最容易出事的口径：
 * <ul>
 *   <li><b>坏数据不崩</b>——断电写出半行、下标越界都只回退成空队列，不许抛；</li>
 *   <li><b>往返不丢</b>——顺序与下标必须逐字恢复，否则冷启动后「上次听到哪首」就没了；</li>
 *   <li><b>幂等</b>——内容没变不重复写盘，车机每写一次都是一次闪存擦写。</li>
 * </ul>
 */
public class QueueStoreTest {

    private static final String A = "/storage/emulated/0/Music/a.mp3";
    private static final String B = "/storage/emulated/0/Music/b.mp3";
    private static final String C = "/storage/emulated/0/Music/c.mp3";

    private FakeKeyValueStore disk;
    private QueueStore store;

    @Before
    public void setUp() {
        disk = new FakeKeyValueStore();
        store = new QueueStore(disk);
    }

    /** 装一条队列（不改盘，只用于 save 入参）。 */
    private static PlayQueue queueOf(List<String> paths, int index) {
        PlayQueue queue = new PlayQueue();
        queue.setTracks(paths, index);
        return queue;
    }

    // ---------------- 空数据 ----------------

    /** 从没落过盘：读出来是空队列（下标 -1），且不写盘。 */
    @Test
    public void emptyDiskGivesAnEmptyQueue() {
        PlayQueue restored = store.load();
        assertTrue(restored.tracks().isEmpty());
        assertEquals(-1, restored.index());
        assertNull(restored.current());
        assertEquals("读操作不该写盘", 0, disk.writes());
    }

    // ---------------- 坏数据 ----------------

    /** 各种坏数据一律回退成空队列，不抛异常。 */
    @Test
    public void brokenDataFallsBackToEmptyQueue() {
        for (String broken : Arrays.asList(
                "",                                              // 空串
                "   ",                                           // 全空白
                "{\"tracks\":[\"/a.mp3\"],\"index\":0",          // 截断（少右括号）
                "[\"/a.mp3\"]",                                  // 不是对象，是数组
                "\"just a string\"",                             // 裸字符串
                "123",                                           // 裸数字
                "null",                                          // 字面 null
                "not json at all",                               // 完全不是 JSON
                "{}",                                            // 没有 tracks
                "{\"tracks\":null,\"index\":0}",                 // tracks 是 null
                "{\"tracks\":{\"a\":1},\"index\":0}",            // tracks 不是数组
                "{\"tracks\":[\"/a.mp3\"],\"index\":5}",         // index 越界
                "{\"tracks\":[\"/a.mp3\"],\"index\":-3}",        // index 负数
                "{\"tracks\":[],\"index\":0}",                   // 空数组却给了下标
                "{\"tracks\":[\"/a.mp3\"],\"index\":\"x\"}",     // index 不是数字
                "{\"tracks\":[\"/a.mp3\"],\"index\":1.5}",       // index 不是整数
                "{\"tracks\":[\"/a.mp3\"]}")) {                  // 缺 index
            disk.setRaw(QueueStore.KEY, broken);
            PlayQueue fresh = new QueueStore(disk).load();
            assertTrue("坏数据应回退为空队列：" + broken, fresh.tracks().isEmpty());
            assertEquals("坏数据应回退空下标：" + broken, -1, fresh.index());
        }
    }

    /** 数组里混进非字符串元素：跳过坏项，好的照收，下标按过滤后的表判。 */
    @Test
    public void nonStringTrackElementsAreSkipped() {
        disk.setRaw(QueueStore.KEY,
                "{\"tracks\":[\"" + A + "\",{\"x\":1},null,42,\"" + B + "\"],\"index\":1}");
        PlayQueue restored = new QueueStore(disk).load();
        assertEquals(Arrays.asList(A, B), restored.tracks());
        assertEquals(B, restored.current());
    }

    // ---------------- 往返 ----------------

    /** 路径数组 + 下标往返：顺序、当前曲、下标逐字一致。 */
    @Test
    public void pathsAndIndexRoundTrip() {
        PlayQueue original = queueOf(Arrays.asList(A, B, C), 1);
        assertTrue(store.save(original));

        PlayQueue restored = store.load();
        assertEquals(Arrays.asList(A, B, C), restored.tracks());
        assertEquals(1, restored.index());
        assertEquals(B, restored.current());
        assertEquals(1, disk.writes());
    }

    /** 落盘格式是「对象 + tracks 数组 + groups 数组 + index」，用 gson 生成（不手拼）。 */
    @Test
    public void persistedJsonHasTheExpectedShape() {
        store.save(queueOf(Arrays.asList(A, B), 0));
        assertEquals("{\"tracks\":[\"" + A + "\",\"" + B + "\"],"
                        + "\"groups\":[\"library\",\"library\"],\"index\":0}",
                disk.raw(QueueStore.KEY));
    }

    //
    // 这一组测试钉死的是一句狠话：**缺组信息绝不能当成坏数据把队列清掉**。
    // 用户排了半天的队列，因为升级了一个版本就没了，比组头画得不对严重得多。

    /**
     * 旧格式（没有 {@code groups}）：曲目数与顺序一字不改，全部归「本地曲库」。
     *
     * <p>断言的是三件事：条数、顺序、每一行的组。少验任何一条都可能漏掉
     * 「组补错位」这类只在组头上看得见的错。
     */
    @Test
    public void legacyQueueWithoutGroupsStillLoadsAndFallsIntoOneGroup() {
        // 逐字模拟旧版本写出去的形态：只有 tracks 与 index。
        disk.setRaw(QueueStore.KEY,
                "{\"tracks\":[\"" + A + "\",\"" + B + "\",\"" + C + "\"],\"index\":1}");

        PlayQueue restored = new QueueStore(disk).load();
        assertEquals("曲目数与顺序都不许变", Arrays.asList(A, B, C), restored.tracks());
        assertEquals("当前下标也不许变", 1, restored.index());
        assertEquals(B, restored.current());

        List<QueueGroup> groups = restored.groups();
        assertEquals("每一行都要有组（长度与曲目数恒等）", 3, groups.size());
        for (int i = 0; i < groups.size(); i++) {
            assertEquals("旧队列一律归兜底组（本地曲库整库）",
                    QueueGroup.library(), groups.get(i));
        }
        assertEquals("整条只有一个段", 1, QueueGrouping.sections(groups).size());
        assertEquals(B, restored.current());
    }

    /** 旧格式里曲目数为 1（最少的合法队列）：同样要读得回来，不许当坏数据。 */
    @Test
    public void legacySingleTrackQueueSurvives() {
        disk.setRaw(QueueStore.KEY, "{\"tracks\":[\"" + A + "\"],\"index\":0}");
        PlayQueue restored = new QueueStore(disk).load();
        assertEquals(Arrays.asList(A), restored.tracks());
        assertEquals(0, restored.index());
        assertEquals(QueueGroup.library(), restored.groupOf(0));
    }

    /** 旧格式读回来之后再存一次：会补上 groups 字段，曲目一条不少。 */
    @Test
    public void legacyQueueIsRewrittenWithGroupsOnNextSave() {
        disk.setRaw(QueueStore.KEY,
                "{\"tracks\":[\"" + A + "\",\"" + B + "\"],\"index\":0}");
        PlayQueue restored = new QueueStore(disk).load();
        assertTrue(store.save(restored));
        assertEquals("{\"tracks\":[\"" + A + "\",\"" + B + "\"],"
                        + "\"groups\":[\"library\",\"library\"],\"index\":0}",
                disk.raw(QueueStore.KEY));
        assertEquals(Arrays.asList(A, B), new QueueStore(disk).load().tracks());
    }

    /**
     * {@code groups} 比 {@code tracks} 短（断电写半截）：短的那几行补整库，曲目一条不丢。
     *
     * <p>这一条与「旧格式」是同一类风险的另一个形态：断电会把数组写一半。
     */
    @Test
    public void shorterGroupsArrayIsPaddedNotDiscarded() {
        disk.setRaw(QueueStore.KEY,
                "{\"tracks\":[\"" + A + "\",\"" + B + "\",\"" + C + "\"],"
                        + "\"groups\":[\"album:海\"],\"index\":0}");
        PlayQueue restored = new QueueStore(disk).load();
        assertEquals("曲目一条都不能丢", Arrays.asList(A, B, C), restored.tracks());
        assertEquals(QueueGroup.album("海"), restored.groupOf(0));
        assertEquals("缺的补整库", QueueGroup.library(), restored.groupOf(1));
        assertEquals("缺的补整库", QueueGroup.library(), restored.groupOf(2));
    }

    /** {@code groups} 里某一行写坏了（对象 / null / 认不出的键）：那一行归未分组，曲目照读。 */
    @Test
    public void brokenGroupEntriesDegradeToOneRow() {
        disk.setRaw(QueueStore.KEY,
                "{\"tracks\":[\"" + A + "\",\"" + B + "\",\"" + C + "\"],"
                        + "\"groups\":[{\"x\":1},\"future:客厅\",\"folder:Music\"],\"index\":0}");
        PlayQueue restored = new QueueStore(disk).load();
        assertEquals("曲目一条都不能丢", Arrays.asList(A, B, C), restored.tracks());
        assertEquals(QueueGroup.ungrouped(), restored.groupOf(0));
        assertEquals(QueueGroup.ungrouped(), restored.groupOf(1));
        assertEquals(QueueGroup.folder("Music"), restored.groupOf(2));
    }

    /** {@code groups} 不是数组（写坏成对象 / 字符串）：当旧格式处理，全部归整库。 */
    @Test
    public void nonArrayGroupsFallsBackToLegacySemantics() {
        for (String broken : Arrays.asList(
                "{\"tracks\":[\"" + A + "\"],\"groups\":{\"a\":1},\"index\":0}",
                "{\"tracks\":[\"" + A + "\"],\"groups\":\"x\",\"index\":0}",
                "{\"tracks\":[\"" + A + "\"],\"groups\":null,\"index\":0}")) {
            disk.setRaw(QueueStore.KEY, broken);
            PlayQueue restored = new QueueStore(disk).load();
            assertEquals("曲目照样读得回来：" + broken, Arrays.asList(A), restored.tracks());
            assertEquals("当旧格式：归整库：" + broken,
                    QueueGroup.library(), restored.groupOf(0));
        }
    }

    /** 带组信息的队列往返：组的种类与名字逐字恢复（不只剩一个「有组」的信号）。 */
    @Test
    public void groupsRoundTripWithKindsAndNames() {
        PlayQueue queue = new PlayQueue();
        queue.setTracks(Arrays.asList(A, B, C),
                Arrays.asList(QueueGroup.library(), QueueGroup.album("叶惠美"),
                        QueueGroup.folder("Music")), 2);
        assertTrue(store.save(queue));

        PlayQueue restored = store.load();
        assertEquals(Arrays.asList(A, B, C), restored.tracks());
        assertEquals(2, restored.index());
        assertEquals(QueueGroup.library(), restored.groupOf(0));
        assertEquals(QueueGroup.album("叶惠美"), restored.groupOf(1));
        assertEquals(QueueGroup.folder("Music"), restored.groupOf(2));
    }

    /** 路径里的引号与反斜杠由 gson 转义，读回来还是原串（不手拼 JSON 的理由）。 */
    @Test
    public void pathsWithQuotesAndBackslashesSurvive() {
        String weird = "/storage/emulated/0/Music/含\"引号\\与反斜杠.mp3";
        store.save(queueOf(Arrays.asList(weird), 0));
        assertEquals(Arrays.asList(weird), store.load().tracks());
    }

    /** 曲目被移走 / 顺序被改：落盘的是改后的顺序，读回来一致。 */
    @Test
    public void reorderedQueuePersistsTheNewOrder() {
        PlayQueue queue = queueOf(Arrays.asList(A, B, C), 0);
        store.save(queue);
        assertTrue(queue.move(0, 2));                 // C 挪到最前
        store.save(queue);
        assertEquals(Arrays.asList(B, C, A), store.load().tracks());
        assertEquals("当前曲仍是同一首", A, store.load().current());
    }

    // ---------------- 幂等 ----------------

    /** 同一份内容连写三次：只写一次盘。 */
    @Test
    public void repeatedSaveOfTheSameContentWritesOnce() {
        PlayQueue queue = queueOf(Arrays.asList(A, B), 1);
        assertTrue(store.save(queue));
        assertEquals(1, disk.writes());
        assertTrue(store.save(queue));
        assertTrue(store.save(queue));
        assertEquals("内容没变不该重复写盘", 1, disk.writes());
    }

    /** 内容真的变了才写；改完再改回去是第二次写。 */
    @Test
    public void changedContentWritesAgain() {
        store.save(queueOf(Arrays.asList(A, B), 0));
        assertEquals(1, disk.writes());
        store.save(queueOf(Arrays.asList(A, B), 1));
        assertEquals("下标变了要落盘", 2, disk.writes());
        store.save(queueOf(Arrays.asList(A, B, C), 1));
        assertEquals("多了一首要落盘", 3, disk.writes());
    }

    /** 两个 QueueStore 指向同一份介质：一边写，另一边读得到（各页面各建一个的真实情形）。 */
    @Test
    public void twoStoresShareTheSameDisk() {
        QueueStore other = new QueueStore(disk);
        store.save(queueOf(Arrays.asList(A, B), 1));
        assertEquals(Arrays.asList(A, B), other.load().tracks());
        assertEquals(1, other.load().index());
    }

    // ---------------- 清空 ----------------

    /** 清空后落盘：读回来是空队列，不是上一份内容。 */
    @Test
    public void clearedQueueIsPersistedAsEmpty() {
        PlayQueue queue = queueOf(Arrays.asList(A, B, C), 2);
        store.save(queue);
        assertEquals(3, store.load().tracks().size());

        queue.clear();
        assertTrue(store.save(queue));

        PlayQueue restored = store.load();
        assertTrue(restored.tracks().isEmpty());
        assertEquals(-1, restored.index());
        assertEquals("{\"tracks\":[],\"groups\":[],\"index\":-1}", disk.raw(QueueStore.KEY));
    }

    /** 从未落过盘的「空队列」save：内容与缺键等价，照样写一次（此时盘上确实是空串）。 */
    @Test
    public void savingAnEmptyQueueIsIdempotent() {
        PlayQueue empty = new PlayQueue();
        assertTrue(store.save(empty));
        assertTrue(store.save(empty));
        assertEquals(1, disk.writes());
        assertTrue(store.load().tracks().isEmpty());
    }

    // ---------------- 写盘失败 ----------------

    /** 写不进去：返回 false，盘上还是上一份内容（不假装成功）。 */
    @Test
    public void failedWriteKeepsTheOldContent() {
        store.save(queueOf(Arrays.asList(A), 0));
        disk.setFailWrites(true);
        assertFalse(store.save(queueOf(Arrays.asList(A, B), 0)));
        assertEquals("写失败不该改掉盘上内容", Arrays.asList(A), store.load().tracks());
    }

    // ---------------- 分层守卫 ----------------

    /** 队列落盘类不许 import Android（介质是别人给的抽象）。 */
    @Test
    public void queueStoreImportsNothingFromAndroid() throws IOException {
        for (String name : new String[]{"QueueStore.java", "QueueHolder.java"}) {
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
    }

    /**
     * {@link MusicStores} 是「业务层给 UI 的工厂」，允许 import {@code storage.StorageRepository}
     * （它就是把那句 {@code getInstance} 收起来的唯一地方），但<b>不许</b>自己伸手去拿
     * {@code SharedPreferences}——那样介质就有两处实现了。
     */
    @Test
    public void musicStoresDoesNotTouchSharedPreferencesDirectly() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/music/MusicStores.java");
        assertFalse("工厂不许直接 import SharedPreferences",
                source.contains("import android.content.SharedPreferences"));
        assertTrue("工厂应把落盘交给 SharedPrefsKeyValueStore",
                source.contains("new SharedPrefsKeyValueStore("));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到被检查的源文件：" + file.getAbsolutePath(), file.isFile());
        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
        return new String(bytes, "UTF-8");
    }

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
