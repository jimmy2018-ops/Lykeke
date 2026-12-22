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
 * 最近播放落盘单测（纯 JVM，零 Android 实例化）。
 *
 * <p>钉住派单 §2.1 的六条硬口径 + 两类工程口径：
 * <ul>
 *   <li><b>最近在前</b>——下标 0 就是刚听的那首，界面不用再排；</li>
 *   <li><b>置顶去重</b>——同一首再播就是挪到首位、只剩一条，不是再存一条；</li>
 *   <li><b>上限 50</b>——超了从最旧那头丢；</li>
 *   <li><b>坏数据不崩</b>——断电写半行回退空表，单项坏只丢那一项；</li>
 *   <li><b>写盘失败不更新内存</b>——界面看到的状态必须与盘上一致；</li>
 *   <li><b>零 Android import</b>——介质是别人给的抽象，业务层不许自己伸手拿 SharedPreferences。</li>
 * </ul>
 */
public class RecentStoreTest {

    private static final String A = "/storage/emulated/0/Music/a.mp3";
    private static final String B = "/storage/emulated/0/Music/b.mp3";
    private static final String C = "/storage/emulated/0/Music/c.mp3";

    private FakeKeyValueStore disk;
    private RecentStore store;

    @Before
    public void setUp() {
        disk = new FakeKeyValueStore();
        store = new RecentStore(disk);
    }

    // ---------------- 空数据 ----------------

    /** 从没播过：空列表、size 0，且一次盘都不用写。 */
    @Test
    public void emptyDiskGivesAnEmptyList() {
        assertTrue(store.recent().isEmpty());
        assertEquals(0, store.size());
        assertEquals("读操作不该写盘", 0, disk.writes());
    }

    /** null / 空串 / 全空白路径：直接忽略，不写盘、不新增条目。 */
    @Test
    public void blankPathIsIgnored() {
        store.add(null);
        store.add("");
        store.add("   ");
        assertEquals(0, store.size());
        assertEquals(0, disk.writes());
    }

    // ---------------- 坏数据 ----------------

    /** 截断 / 非数组 / 裸值一律回退成空集合，不抛异常。 */
    @Test
    public void brokenDataFallsBackToEmpty() {
        for (String broken : Arrays.asList(
                "",                                  // 空串
                "   ",                               // 全空白
                "[\"" + A + "\",",                   // 截断（断电写半行）
                "[\"" + A + "\"",                    // 少右括号
                "not json at all",                   // 完全不是 JSON
                "{\"recent\":[]}",                   // 是对象，不是数组
                "\"" + A + "\"",                     // 裸字符串
                "123",                               // 裸数字
                "null",                              // 字面 null
                "[")) {                              // 只有左括号
            disk.setRaw(RecentStore.KEY, broken);
            RecentStore fresh = new RecentStore(disk);
            assertTrue("坏数据应回退为空：" + broken, fresh.recent().isEmpty());
            assertEquals("坏数据应回退为空：" + broken, 0, fresh.size());
        }
    }

    /** 数组里混进非字符串元素 / 空串 / 重复项：只丢那几项，好的照收且顺序不变。 */
    @Test
    public void brokenItemsAreDroppedButGoodOnesSurvive() {
        disk.setRaw(RecentStore.KEY,
                "[\"" + A + "\",{\"x\":1},null,\"  \",42,true,\"" + B + "\",\"" + A + "\"]");
        RecentStore fresh = new RecentStore(disk);
        assertEquals(Arrays.asList(A, B), fresh.recent());
        assertEquals(2, fresh.size());
    }

    // ---------------- 最近在前 / 置顶去重 ----------------

    /** 依次播 A、B、C：最近在前，第一项是最后播的那首。 */
    @Test
    public void newestIsAlwaysFirst() {
        store.add(A);
        assertEquals(Arrays.asList(A), store.recent());
        store.add(B);
        assertEquals(Arrays.asList(B, A), store.recent());
        store.add(C);
        assertEquals(Arrays.asList(C, B, A), store.recent());
        assertEquals(3, store.size());
    }

    /** 已经播过的歌再播一次：挪到首位、只剩一条，不是再存一条。 */
    @Test
    public void repeatedPlayMovesToTopWithoutDuplicating() {
        store.add(A);
        store.add(B);
        store.add(C);
        store.add(A);                       // 又听回 A
        assertEquals(Arrays.asList(A, C, B), store.recent());
        assertEquals("同一首只留一条", 3, store.size());
    }

    /** 连续 add 同一条：仍然只有一条、在首位，且不重复写盘（车机每次写都是闪存擦写）。 */
    @Test
    public void repeatedAddOfTheSamePathIsIdempotent() {
        store.add(A);
        assertEquals(1, disk.writes());
        store.add(A);
        store.add(A);
        store.add(A);
        assertEquals("重复播同一首不该再写盘", 1, disk.writes());
        assertEquals(Arrays.asList(A), store.recent());
        assertEquals(1, store.size());
    }

    // ---------------- 上限 ----------------

    /** 超过 MAX 就丢最旧的那头：留下最新的 MAX 条，第一条仍是最后播的。 */
    @Test
    public void oldestEntriesFallOffBeyondTheLimit() {
        int extra = 10;
        int total = RecentStore.MAX + extra;
        for (int i = 0; i < total; i++) {
            store.add("/storage/emulated/0/Music/" + i + ".mp3");
        }
        assertEquals("超过上限要截断", RecentStore.MAX, store.size());
        List<String> list = store.recent();
        assertEquals(RecentStore.MAX, list.size());
        assertEquals("/storage/emulated/0/Music/" + (total - 1) + ".mp3", list.get(0));
        assertEquals("末尾是最旧的那条", "/storage/emulated/0/Music/" + extra + ".mp3",
                list.get(list.size() - 1));
        assertFalse("最早那几条应已被丢弃", list.contains("/storage/emulated/0/Music/0.mp3"));
    }

    /** 盘上若被写入超长数组（旧上限 / 手改），读进来也自愈到 MAX 条。 */
    @Test
    public void overlongPersistedArrayIsTrimmedOnRead() {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < RecentStore.MAX + 5; i++) {
            if (i > 0) {
                json.append(',');
            }
            json.append("\"/m/").append(i).append(".mp3\"");
        }
        json.append(']');
        disk.setRaw(RecentStore.KEY, json.toString());
        RecentStore fresh = new RecentStore(disk);
        assertEquals(RecentStore.MAX, fresh.size());
        assertEquals("截断保留最近的那一头", "/m/0.mp3", fresh.recent().get(0));
    }

    // ---------------- 落盘往返 ----------------

    /** 落盘格式是 JSON 字符串数组，用 gson 生成（不手拼）。 */
    @Test
    public void persistedJsonHasTheExpectedShape() {
        store.add(A);
        store.add(B);                       // 最近在前 → B 在数组第 0 位
        assertEquals("[\"" + B + "\",\"" + A + "\"]", disk.raw(RecentStore.KEY));
    }

    /** 冷启动（新建一个 Store 指向同一份盘）读回来的顺序与内容一致。 */
    @Test
    public void orderSurvivesAColdStart() {
        store.add(A);
        store.add(B);
        store.add(C);
        RecentStore restarted = new RecentStore(disk);
        assertEquals(Arrays.asList(C, B, A), restarted.recent());
        assertEquals(3, restarted.size());
    }

    /** 路径里的引号与反斜杠由 gson 转义，读回来还是原串。 */
    @Test
    public void pathsWithQuotesAndBackslashesSurvive() {
        String weird = "/storage/emulated/0/Music/含\"引号\\与反斜杠.mp3";
        store.add(weird);
        assertEquals(Arrays.asList(weird), new RecentStore(disk).recent());
    }

    /** 两个 Store 指向同一份介质：一边写，另一边读得到（各页面各建一个的真实情形）。 */
    @Test
    public void twoStoresShareTheSameDisk() {
        RecentStore other = new RecentStore(disk);
        store.add(A);
        store.add(B);
        assertEquals(Arrays.asList(B, A), other.recent());
    }

    // ---------------- 清空 ----------------

    /** 清空后落盘：读回来是空表，不是上一份内容；再清一次不重复写盘。 */
    @Test
    public void clearIsPersistedAsEmpty() {
        store.add(A);
        store.add(B);
        assertEquals(2, store.size());

        store.clear();
        assertEquals(0, store.size());
        assertTrue(store.recent().isEmpty());
        assertEquals("[]", disk.raw(RecentStore.KEY));
        assertTrue("清空要跨冷启动", new RecentStore(disk).recent().isEmpty());

        int writes = disk.writes();
        store.clear();
        assertEquals("已经是空的就不该再写盘", writes, disk.writes());
    }


    /** 删掉中间那一条：其余两条原位不动、顺序不乱。 */
    @Test
    public void removeDropsOnlyThatEntry() {
        store.add(A);
        store.add(B);
        store.add(C);                       // 最近在前 → C, B, A
        assertTrue("存在的条目要删得掉", store.remove(B));
        assertEquals(Arrays.asList(C, A), store.recent());
        assertEquals(2, store.size());
    }

    /** 不存在的条目：静默返回 false，不写盘、不改内容（界面连点两下的真实情形）。 */
    @Test
    public void removeOfMissingEntryIsSilentAndWritesNothing() {
        store.add(A);
        int writes = disk.writes();
        assertFalse("不在表里不该报成功", store.remove("/storage/emulated/0/Music/ghost.mp3"));
        assertEquals("内容一个字都不动", Arrays.asList(A), store.recent());
        assertEquals("没删成就不该擦一次闪存", writes, disk.writes());
    }

    /** 空 store 上删：静默返回 false，一次盘都不写。 */
    @Test
    public void removeOnEmptyStoreIsSilent() {
        assertFalse(store.remove(A));
        assertEquals(0, store.size());
        assertEquals("空表上删不该写盘", 0, disk.writes());
        assertTrue(store.recent().isEmpty());
    }

    /** 删到一条不剩：结果为空表，且落盘成 {@code []}（不是上一份内容）。 */
    @Test
    public void removingEveryEntryLeavesAnEmptyPersistedList() {
        store.add(A);
        store.add(B);
        assertTrue(store.remove(A));
        assertTrue(store.remove(B));
        assertTrue(store.recent().isEmpty());
        assertEquals(0, store.size());
        assertEquals("[]", disk.raw(RecentStore.KEY));
    }

    /** 落盘一致：删完新建一个 Store 指向同一份盘，读回来的就是删完的那份。 */
    @Test
    public void removeIsPersistedAcrossAColdStart() {
        store.add(A);
        store.add(B);
        store.add(C);
        assertTrue(store.remove(C));
        RecentStore restarted = new RecentStore(disk);
        assertEquals("冷启动读回来与内存一致", Arrays.asList(B, A), restarted.recent());
        assertEquals("盘上不含被删那条", "[\"" + B + "\",\"" + A + "\"]",
                disk.raw(RecentStore.KEY));
    }

    /** 删空白 / null 路径：静默返回 false，不比「不存在」特殊。 */
    @Test
    public void removeOfBlankPathIsSilent() {
        store.add(A);
        assertFalse(store.remove(null));
        assertFalse(store.remove(""));
        assertFalse(store.remove("   "));
        assertEquals(Arrays.asList(A), store.recent());
    }

    // ---------------- 写盘失败 / 副本 ----------------

    /** 写不进去：内存<b>不</b>更新，界面看到的状态与盘上一致（不假装成功）。 */
    @Test
    public void failedWriteKeepsTheOldState() {
        store.add(A);
        disk.setFailWrites(true);
        store.add(B);
        assertEquals("写失败不该把 B 算进来", Arrays.asList(A), store.recent());
        assertEquals(1, store.size());
        assertEquals("盘上仍是上一份", "[\"" + A + "\"]", disk.raw(RecentStore.KEY));

        disk.setFailWrites(false);
        assertEquals(Arrays.asList(A), new RecentStore(disk).recent());
    }

    /** recent() 返回副本：改它不影响 Store 的内部表。 */
    @Test
    public void recentReturnsACopy() {
        store.add(A);
        store.add(B);
        List<String> handed = store.recent();
        handed.clear();
        handed.add("/somewhere/else.mp3");
        assertEquals(Arrays.asList(B, A), store.recent());
        assertEquals(2, store.size());
    }

    /** 拿到的列表是新对象（不是同一个引用），否则界面排序会把内部表改乱。 */
    @Test
    public void recentReturnsANewListEachTime() {
        List<String> first = store.recent();
        List<String> second = store.recent();
        assertFalse("两次调用必须是两个对象", first == second);
        assertTrue(first.isEmpty());
        assertTrue(second.isEmpty());
    }

    // ---------------- 分层守卫 ----------------

    /** 最近播放落盘类不许 import Android（介质是别人给的抽象）。 */
    @Test
    public void recentStoreImportsNothingFromAndroid() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/music/RecentStore.java");
        for (String line : source.split("\n")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("import ")) {
                continue;
            }
            assertFalse("RecentStore 不许 import Android：" + trimmed,
                    trimmed.startsWith("import android."));
        }
        assertTrue("KEY 是落盘协议的一部分", source.contains("music_recent_v1"));
    }

    /** 上限常量是 50，且可被单测读到（派单 §2.1「常量，可单测」）。 */
    @Test
    public void maxIsFifty() {
        assertEquals(50, RecentStore.MAX);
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
