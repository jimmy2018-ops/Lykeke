package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link QueueHolder} ↔ {@link RecentStore} 的接线单测（纯 JVM，零 Android 实例化）。
 *
 * 一个写入点。凡是绕过界面起播的播放（队列页点某一行、按「下一首」、播完自动接下一首）
 * 都不会被记下来，最近列表就会漏掉一整类真实播放，而且这种漏法在界面上看不出错——
 * 用户只会觉得「最近播放不准」。所以「三个确定了当前曲的入口都记」要能被钉死。
 *
 * <p>钉住的五条：
 * <ol>
 *   <li><b>{@code recent} 为 {@code null} 不崩、不记</b>——单测与「取不到落盘源」都走这条路；</li>
 *   <li>{@link QueueHolder#select} 选中的那首进首位；</li>
 *   <li>{@link QueueHolder#step} 切到的下一首进首位；</li>
 *   <li>{@link QueueHolder#syncTo} 的当前曲进首位；</li>
 *   <li><b>同一首重复 select 仍只有一条且在首位</b>（置顶去重由 Store 负责，本类不许自己记账）。</li>
 * </ol>
 *
 * <p>最后两条是<b>静态守卫</b>：一条钉「控制器真的把 Store 传了进来」，一条钉
 * 「三个入口都走同一个收尾函数」——运行时测得到的是本次行为，测不到「下次谁把这个实参删了」。
 */
public class QueueHolderRecentTest {

    private static final String A = "/storage/emulated/0/Music/a.mp3";
    private static final String B = "/storage/emulated/0/Music/b.mp3";
    private static final String C = "/storage/emulated/0/Music/c.mp3";

    private FakeKeyValueStore disk;
    private RecentStore recent;
    private List<LocalSong> songs;

    @Before
    public void setUp() {
        disk = new FakeKeyValueStore();
        recent = new RecentStore(disk);
        songs = new ArrayList<LocalSong>(Arrays.asList(
                song("A", A), song("B", B), song("C", C)));
    }

    // ---------------- recent 为 null ----------------

    /**
     * 没配 {@link RecentStore}：三个入口都照常工作，不抛、也不该凭空造出一个列表。
     *
     * <p>「不记」不是「少写一次日志」——{@code recent} 为 null 时任何一处漏判都会变成
     * 空指针，而那是在用户按「下一首」的路径上崩。
     */
    @Test
    public void nullRecentKeepsEveryEntryWorking() {
        QueueHolder holder = new QueueHolder(null, null);
        holder.syncTo(songs, A);
        assertEquals(A, holder.queue().current());

        assertEquals(1, holder.step(1, songs));
        assertEquals(B, holder.queue().current());
        assertEquals(2, holder.select(C, songs));
        assertEquals(C, holder.queue().current());

        assertEquals("没有 Store 就没有落盘", 0, disk.writes());
    }

    /** 单参构造（不记最近播放的老形态）行为不变：纯队列，照样能步进。 */
    @Test
    public void singleArgConstructorRecordsNothing() {
        QueueHolder holder = new QueueHolder(new QueueStore(disk));
        holder.syncTo(songs, A);
        holder.step(1, songs);
        assertNull("不该写最近播放的键", disk.raw(RecentStore.KEY));
        assertTrue(recent.recent().isEmpty());
    }

    /** 队列为空时按「下一首」：游标不动、最近播放也不该多出一条空项。 */
    @Test
    public void stepOnAnEmptyQueueRecordsNothing() {
        QueueHolder holder = holder();
        assertEquals(-1, holder.step(1, songs));
        assertNull(holder.queue().current());
        assertTrue("空队列没有当前曲可记", recent.recent().isEmpty());
    }

    // ---------------- select ----------------

    /** 队列页点某一行：被选中的那首立刻成为最近播放的第一条。 */
    @Test
    public void selectPutsTheChosenTrackFirst() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        recent.clear();

        assertEquals(1, holder.select(B, songs));
        assertEquals(Arrays.asList(B), recent.recent());
        assertEquals("点队列不该改动播放顺序里的其他项", 3, holder.queue().tracks().size());
    }

    /** 点的是队列里已有的一项：游标移动 + 记最近，两件事各算一次。 */
    @Test
    public void selectMovesTheCursorAndRemembers() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        recent.clear();

        holder.select(C, songs);
        assertEquals("游标要停在点的那一项", 2, holder.queue().index());
        assertEquals(Arrays.asList(C), recent.recent());
    }

    /** 点一个不在队列里的路径：什么都不做，最近播放也不该被这条路径污染。 */
    @Test
    public void selectOfAPathOutsideTheQueueIsIgnored() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        recent.clear();

        assertEquals(-1, holder.select("/storage/emulated/0/Music/ghost.mp3", songs));
        assertEquals(A, holder.queue().current());
        assertTrue("点不存在的项不该记进最近播放", recent.recent().isEmpty());
    }

    // ---------------- step ----------------

    /** 「下一首」：新当前曲进首位，上一首退到第二位。 */
    @Test
    public void stepForwardRemembersTheNewCurrent() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        recent.clear();

        assertEquals(1, holder.step(1, songs));
        assertEquals(B, holder.queue().current());
        assertEquals(Arrays.asList(B), recent.recent());

        assertEquals(2, holder.step(1, songs));
        assertEquals("最近在前：刚切的排第一", Arrays.asList(C, B), recent.recent());
    }

    /** 「上一首」同样记：最近播放不分方向，只要是「确定了当前曲」就记。 */
    @Test
    public void stepBackwardAlsoRemembers() {
        QueueHolder holder = holder();
        holder.syncTo(songs, B);
        recent.clear();

        assertEquals(0, holder.step(-1, songs));
        assertEquals(A, holder.queue().current());
        assertEquals(Arrays.asList(A), recent.recent());
    }

    /** 新当前曲已经不在曲库里（拔盘 / 删歌）：游标仍前进，最近播放照记那条路径。 */
    @Test
    public void stepStillRemembersWhenTheTrackLeftTheLibrary() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        recent.clear();

        List<LocalSong> shrunk = Arrays.asList(song("A", A));
        assertEquals("这一首不在曲库里了", -1, holder.step(1, shrunk));
        assertEquals(B, holder.queue().current());
        assertEquals("队列游标是权威的，最近也按它记", Arrays.asList(B), recent.recent());
    }

    // ---------------- syncTo ----------------

    /** 直接点曲库某一行（控制器 playAt）：当前曲进最近首位，整条队列按曲库重建。 */
    @Test
    public void syncToRemembersTheCurrentTrack() {
        QueueHolder holder = holder();
        holder.syncTo(songs, C);
        assertEquals(Arrays.asList(C), recent.recent());
        assertEquals(Arrays.asList(A, B, C), holder.queue().tracks());
        assertEquals(2, holder.queue().index());
    }

    /** 当前曲不在曲库（找不到）：队列与最近播放<b>都</b>不动，不能拿 -1 清掉用户排好的队列。 */
    @Test
    public void syncToOfAnUnknownPathChangesNothing() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        recent.clear();
        int writes = disk.writes();

        holder.syncTo(songs, "/storage/emulated/0/Music/ghost.mp3");
        assertEquals(A, holder.queue().current());
        assertEquals("找不到这一首就不该写盘", writes, disk.writes());
        assertTrue(recent.recent().isEmpty());
    }

    // ---------------- 幂等 ----------------

    /** 同一首连点几次：最近列表里仍<b>只有一条</b>，且在首位。 */
    @Test
    public void repeatedSelectKeepsASingleEntryOnTop() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        holder.select(B, songs);
        holder.select(A, songs);
        recent.clear();

        for (int i = 0; i < 5; i++) {
            holder.select(B, songs);
        }
        assertEquals("重复点同一首只留一条", 1, recent.size());
        assertEquals(Arrays.asList(B), recent.recent());
    }

    /** 同一条队列反复 syncTo：最近播放不重复、不增长，且不再动闪存。 */
    @Test
    public void repeatedSyncToIsIdempotent() {
        QueueHolder holder = holder();
        holder.syncTo(songs, B);
        int writes = disk.writes();
        holder.syncTo(songs, B);
        holder.syncTo(songs, B);
        assertEquals(1, recent.size());
        assertEquals("重复写同一首不该再动闪存", writes, disk.writes());
    }

    /** 落盘是真的：换一个 Store 指向同一份介质，最近播放还在（冷启动口径）。 */
    @Test
    public void recordingSurvivesAColdStart() {
        QueueHolder holder = holder();
        holder.syncTo(songs, A);
        holder.step(1, songs);
        assertEquals(Arrays.asList(B, A), new RecentStore(disk).recent());
    }

    // ---------------- 静态守卫：接线不许被拆掉 ----------------

    /**
     * 控制器造队列时必须把最近播放的<b>进程单例</b>传进去。
     *
     * <p>少了这个实参，{@link QueueHolder} 的三条记录全部落空，而且编译照过、界面照跑：
     * 用户只会发现「最近播放」永远是空的。这一条就是为那种静默失效写的。
     */
    @Test
    public void controllerWiresTheRecentStoreIntoTheQueue() throws IOException {
        String source = codeOnly(read("app/src/main/java/com/lykeke/launcher/music/"
                + "MusicPageController.java"));
        int at = source.indexOf("new QueueHolder(");
        assertTrue("控制器应该在这里造队列", at >= 0);
        int end = source.indexOf(';', at);
        assertTrue("构造语句没收尾", end > at);
        String call = source.substring(at, end);
        assertTrue("QueueHolder 必须拿到最近播放：" + call,
                call.contains("MusicStores.recent("));
    }

    /**
     * 三个「确定了当前曲」的入口都要记一次，而且只许有<b>一个</b>写入点。
     *
     * <p>只测行为不够：谁把某处的 {@code remember()} 删掉，只有「恰好走那条路」的用例才红；
     * 这里直接数调用点，删一处当场红。反过来，谁在某个入口里又手写一遍
     * {@code recent.add(...)}，就会出现两个写入点——那样下次改口径必漏一处。
     */
    @Test
    public void everyEntryPointRecordsExactlyOnce() throws IOException {
        String source = codeOnly(read("app/src/main/java/com/lykeke/launcher/music/"
                + "QueueHolder.java"));
        assertEquals("select / step / syncTo 三处都要调 remember()",
                3, count(source, "remember();"));
        assertEquals("最近播放的写入点只许有一个（remember 里那句 add）",
                1, count(source, "recent.add("));
        assertTrue("remember 里必须真的写进 RecentStore", source.contains("recent.add("));
    }

    // ---------------- 工具 ----------------

    private QueueHolder holder() {
        return new QueueHolder(new QueueStore(disk), recent);
    }

    private static LocalSong song(String title, String path) {
        return new LocalSong(1L, title, "artist", "album", 200_000L, path, 4_000_000L);
    }

    /** 读一个源文件（相对工程根）。 */
    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到被检查的源文件：" + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 抹掉注释：守卫按「代码」数调用点，注释里提到同名符号不该算进去。 */
    private static String codeOnly(String source) {
        StringBuilder out = new StringBuilder(source.length());
        boolean inBlock = false;
        for (String raw : source.split("\n", -1)) {
            String trimmed = raw.trim();
            if (inBlock) {
                int close = trimmed.indexOf("*/");
                if (close >= 0) {
                    inBlock = false;
                }
                out.append('\n');
                continue;
            }
            if (trimmed.startsWith("/*")) {
                inBlock = trimmed.indexOf("*/") < 0;
                out.append('\n');
                continue;
            }
            if (trimmed.startsWith("//") || trimmed.startsWith("*")) {
                out.append('\n');
                continue;
            }
            int lineComment = raw.indexOf("//");
            out.append(lineComment >= 0 ? raw.substring(0, lineComment) : raw).append('\n');
        }
        return out.toString();
    }

    private static int count(String source, String needle) {
        int hits = 0;
        int at = source.indexOf(needle);
        while (at >= 0) {
            hits++;
            at = source.indexOf(needle, at + needle.length());
        }
        return hits;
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
