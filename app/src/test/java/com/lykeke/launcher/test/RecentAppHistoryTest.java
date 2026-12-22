package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.domain.RecentAppHistory;
import com.lykeke.launcher.domain.RecentTaskEntry;
import com.lykeke.launcher.storage.StorageRepository;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.List;

/**
 *
 * <p>守四件事：<b>落盘格式是契约</b>（{@code 包名=毫秒}，{@code \n} 分隔，新在前，
 * 坏行跳过、含保留字符的条目丢弃）；<b>去重与截断口径</b>（同一应用只留一条、置顶、
 * 超出 {@link RecentAppHistory#MAX_RECENT} 砍最旧的）；<b>读回不重排</b>
 * （时钟回拨也不许把顺序翻面）；<b>零权限自证</b>（源码里不出现系统最近任务的两条 API）。
 *
 * <p>纯 JVM：{@link InMemorySharedPreferences} 当存储源，跑起来不需要模拟器。
 */
public class RecentAppHistoryTest {

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;
    /** 可拨的测试时钟：默认从 1000 起，每次 {@link #tick()} 加一秒。 */
    private FakeClock clock;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
        clock = new FakeClock(1000L);
    }

    // ---------------- 空表 ----------------

    @Test
    public void emptyHistoryReturnsAnEmptyListInsteadOfNull() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        assertNotNull("空表的 list() 也不许返回 null", history.list());
        assertEquals(0, history.list().size());
        assertTrue(history.isEmpty());
        assertEquals("空表序列化成空串", "", history.serialize());
    }

    @Test
    public void listOfAFreshStoreDoesNotAllocateTheStorageKey() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        // 只读不写：构造时不该往闪存里塞一个空串，否则「有没有历史」这个判定就失真了
        assertNull(storage.getString(RecentAppHistory.KEY_RECENT_APPS, null));
        assertTrue(history.isEmpty());
    }

    // ---------------- record：置顶 / 去重 / 时间戳 ----------------

    @Test
    public void recordPutsTheNewestEntryFirst() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        assertTrue(history.record("com.a"));
        tick();
        assertTrue(history.record("com.b"));
        tick();
        assertTrue(history.record("com.c"));

        List<RecentTaskEntry> list = history.list();
        assertEquals(3, list.size());
        assertEquals("最近打开的排第一", "com.c", list.get(0).getPackageName());
        assertEquals("com.b", list.get(1).getPackageName());
        assertEquals("com.a", list.get(2).getPackageName());
    }

    @Test
    public void repeatedOpenKeepsOneEntryAndBumpsItToTheTop() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        history.record("com.a");
        tick();
        history.record("com.b");
        tick();
        history.record("com.a");

        List<RecentTaskEntry> list = history.list();
        assertEquals("同一应用只留一条", 2, list.size());
        assertEquals("com.a", list.get(0).getPackageName());
        assertEquals("com.b", list.get(1).getPackageName());
        assertEquals("重复打开要更新时间戳", clock.nowMs(), list.get(0).getLastActiveMs());
    }

    @Test
    public void everyRecordLandsOnDiskImmediately() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        int before = prefs.getCommitCount();
        history.record("com.a");
        assertEquals("车机熄火即断电：记一次必须落一次盘", before + 1, prefs.getCommitCount());
        assertEquals("com.a=" + clock.nowMs(),
                storage.getString(RecentAppHistory.KEY_RECENT_APPS, null));
    }

    @Test
    public void recordRejectsBlankOrUnrepresentablePackages() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        int before = prefs.getCommitCount();
        assertFalse(history.record(null));
        assertFalse(history.record(""));
        assertFalse(history.record("   "));
        assertFalse("含 = 无法表示", history.record("com=a"));
        assertFalse("含换行无法表示", history.record("com\na"));
        assertEquals("被拒的写不许落盘", before, prefs.getCommitCount());
        assertTrue(history.isEmpty());
    }

    // ---------------- 截断 ----------------

    @Test
    public void moreThanMaxRecentDropsTheOldest() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        for (int i = 0; i < RecentAppHistory.MAX_RECENT + 5; i++) {
            history.record("com.app" + i);
            tick();
        }
        List<RecentTaskEntry> list = history.list();
        assertEquals(RecentAppHistory.MAX_RECENT, list.size());
        assertEquals("12 条是契约值", 12, RecentAppHistory.MAX_RECENT);
        assertEquals("最新的仍在最前", "com.app16", list.get(0).getPackageName());
        assertEquals("最旧的被截掉", "com.app5", list.get(list.size() - 1).getPackageName());
        for (RecentTaskEntry entry : list) {
            assertFalse("被截掉的条目不许还留在表里",
                    entry.getPackageName().equals("com.app4"));
        }
    }

    @Test
    public void reOpeningAnOldEntryDoesNotCountAgainstTheLimit() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        for (int i = 0; i < RecentAppHistory.MAX_RECENT; i++) {
            history.record("com.app" + i);
            tick();
        }
        // 再打开最早那条：是「更新」不是「新增」，表长不该变
        history.record("com.app0");
        assertEquals(RecentAppHistory.MAX_RECENT, history.list().size());
        assertEquals("com.app0", history.list().get(0).getPackageName());
    }

    // ---------------- remove / clear ----------------

    @Test
    public void removeIsIdempotent() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        history.record("com.a");
        history.record("com.b");

        assertTrue(history.remove("com.a"));
        assertEquals(1, history.list().size());
        assertEquals("com.b", history.list().get(0).getPackageName());
        assertEquals("com.b=" + clock.nowMs(),
                storage.getString(RecentAppHistory.KEY_RECENT_APPS, null));

        assertTrue("本来就没有也算成功", history.remove("com.a"));
        assertTrue(history.remove(null));
        assertTrue(history.remove("   "));
        assertEquals(1, history.list().size());
    }

    @Test
    public void clearEmptiesTheTableAndDropsTheStorageKey() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        history.record("com.a");
        history.record("com.b");
        assertTrue(history.clear());

        assertTrue(history.isEmpty());
        assertEquals(0, history.list().size());
        assertNull("清空后落盘键必须消失，不留空串",
                storage.getString(RecentAppHistory.KEY_RECENT_APPS, null));
        assertTrue("本来就是空的也返回 true", history.clear());
    }

    // ---------------- 序列化往返 ----------------

    @Test
    public void serializeUsesTheContractFormatAndRoundTripsInOrder() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        history.record("com.a");
        tick();
        history.record("com.b");
        String raw = history.serialize();
        assertEquals("com.b=" + clock.nowMs() + "\ncom.a=1000", raw);

        RecentAppHistory restored = new RecentAppHistory(null, clock);
        restored.reload(raw);
        assertEquals(raw, restored.serialize());
        assertEquals("com.b", restored.list().get(0).getPackageName());
        assertEquals("com.a", restored.list().get(1).getPackageName());
    }

    @Test
    public void historySurvivesARestart() {
        new RecentAppHistory(storage, clock).record("com.a");
        // 新实例从同一份存储源重建，等价于「熄火重启后再读」
        RecentAppHistory reopened = new RecentAppHistory(storage, clock);
        assertEquals(1, reopened.list().size());
        assertEquals("com.a", reopened.list().get(0).getPackageName());
        assertEquals(1000L, reopened.list().get(0).getLastActiveMs());
    }

    @Test
    public void reloadReplacesInsteadOfMerging() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        history.record("com.old");
        history.reload("com.new=5");
        assertEquals(1, history.list().size());
        assertEquals("reload 是整表重建", "com.new", history.list().get(0).getPackageName());
    }

    @Test
    public void reloadToleratesNullAndEmpty() {
        RecentAppHistory history = new RecentAppHistory(storage, clock);
        history.record("com.a");
        history.reload(null);
        assertTrue(history.isEmpty());
        history.record("com.b");
        history.reload("");
        assertTrue(history.isEmpty());
    }

    // ---------------- 读回不重排（时钟回拨） ----------------

    /**
     * 落盘串里时间戳递减（模拟系统时钟被往回校了一次）：读回必须保持串里的顺序。
     *
     * <p>若按时间戳重排，最后一条「刚打开的」会被排到最底下——用户看到的是
     * 「最近任务里刚才用的应用跑到末尾了」。顺序由写的人定，读的人不重新解释。
     */
    @Test
    public void reloadDoesNotReorderEvenWhenTheClockWentBackwards() {
        RecentAppHistory history = new RecentAppHistory(null, clock);
        history.reload("com.newest=9000\ncom.middle=5000\ncom.oldest=1000");
        List<RecentTaskEntry> list = history.list();
        assertEquals("com.newest", list.get(0).getPackageName());
        assertEquals("com.middle", list.get(1).getPackageName());
        assertEquals("com.oldest", list.get(2).getPackageName());
        assertEquals(9000L, list.get(0).getLastActiveMs());
        assertEquals(1000L, list.get(2).getLastActiveMs());
    }

    @Test
    public void writeOrderIsKeptVerbatimAcrossAFullRoundTrip() {
        RecentAppHistory history = new RecentAppHistory(null, clock);
        history.reload("com.a=3000\ncom.b=2000\ncom.c=1000");
        String raw = history.serialize();
        assertEquals("com.a=3000\ncom.b=2000\ncom.c=1000", raw);
    }

    // ---------------- 坏行跳过 ----------------

    @Test
    public void badLinesAreSkippedInsteadOfKillingTheTable() {
        RecentAppHistory history = new RecentAppHistory(null, clock);
        history.reload("com.good=123\n"
                + "这行没有分隔符\n"
                + "=只有值没有键\n"
                + "com.novalue=\n"
                + "com.badtime=不是数字\n"
                + "\n"
                + "com.good2=456");
        assertEquals(2, history.list().size());
        assertEquals("com.good", history.list().get(0).getPackageName());
        assertEquals("com.good2", history.list().get(1).getPackageName());
        assertEquals("坏行不许留在表里", "com.good=123\ncom.good2=456", history.serialize());
    }

    @Test
    public void packagesWithReservedCharactersAreDroppedOnReload() {
        RecentAppHistory history = new RecentAppHistory(null, clock);
        // 两个等号：前半是包名、后半是时间戳，第三段没法表示 → 整行跳过
        history.reload("com.a=1=2");
        assertTrue("含第二个等号的行按契约整行丢弃", history.isEmpty());
    }

    @Test
    public void zeroTimestampIsACceptedValueNotABadLine() {
        RecentAppHistory history = new RecentAppHistory(null, clock);
        history.reload("com.a=0");
        assertEquals(1, history.list().size());
        assertEquals(0L, history.list().get(0).getLastActiveMs());
        assertFalse("0 是「未知时刻」，条目本身有效", history.list().get(0).hasTime());
    }

    @Test
    public void duplicateLinesOnDiskAreCollapsedKeepingTheFirst() {
        RecentAppHistory history = new RecentAppHistory(null, clock);
        history.reload("com.a=200\ncom.a=100\ncom.b=50");
        assertEquals("同一包名在串里重复时只留先出现的那条", 2, history.list().size());
        assertEquals("com.a", history.list().get(0).getPackageName());
        assertEquals(200L, history.list().get(0).getLastActiveMs());
    }

    // ---------------- 存储源为 null（纯内存模式） ----------------

    @Test
    public void nullStorageDegradesToMemoryWithoutThrowing() {
        RecentAppHistory history = new RecentAppHistory(null, clock);
        assertTrue(history.isEmpty());
        assertTrue(history.record("com.a"));
        assertEquals(1, history.list().size());
        assertEquals("com.a=1000", history.serialize());
        assertTrue(history.remove("com.a"));
        assertTrue(history.isEmpty());
        assertTrue(history.clear());
        assertFalse(history.record(null));
    }

    @Test
    public void nullClockFallsBackToTheSystemClock() {
        RecentAppHistory history = new RecentAppHistory(storage, null);
        long before = System.currentTimeMillis();
        history.record("com.a");
        long after = System.currentTimeMillis();
        long saved = history.list().get(0).getLastActiveMs();
        assertTrue("没有注入时钟时用系统时钟，落在调用前后的区间内",
                saved >= before && saved <= after);
    }

    // ---------------- 返回的列表不可改内部 ----------------

    @Test
    public void listIsASnapshotThatCannotMutateTheHistory() {
        final RecentAppHistory history = new RecentAppHistory(storage, clock);
        history.record("com.a");
        try {
            history.list().clear();
            fail("list() 必须返回不可变副本，外部清空不该动到内部顺序");
        } catch (UnsupportedOperationException expected) {
            // 契约如此
        }
        assertEquals(1, history.list().size());
    }


    /**
     *
     * {@code UsageStatsManager} 零命中。当时定的是「零权限方案 A」，这条路整体封死。
     *
     * <p><b>为什么变</b>：差距表 #39「Dock 按包名隐藏」与 #30「返回球只认全屏应用」的
     * 这两条权限（原话「A. 加」「权限你都加吧」），范围严格限定这两条。
     * 决策变了，钉住旧决策的断言必须跟着改。
     *
     * <p><b>改成了什么</b>：完整的新护栏挪到
     * {@link ForegroundProbeGuardTest}——系统接口只许出现在<b>一个写死的文件</b>里、
     * 权限只许出现在 manifest、调用点必须被能力门包住、版本守卫在段内。
     * 那四条合起来比原来这一条严格得多（原来只回答「有没有碰」，
     * 现在还要回答「在哪碰、有没有过能力门、权限清单是不是只有批准的那两条」）。
     *
     * <p>这里保留的事：<b>本类</b>（最近任务历史）依然一行系统接口都不许碰——
     * 它是纯本机落盘的历史表，与「探测前台」是两件事，不能借着这次授权顺手改。
     */
    @Test
    public void recentAppHistoryItselfStillTouchesNoSystemRecentTaskApi() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/domain/RecentAppHistory.java");
        assertFalse("最近任务历史是纯本机落盘的表，不许碰系统最近任务接口",
                source.contains("getRecentTasks"));
        assertFalse("最近任务历史是纯本机落盘的表，不许碰系统使用统计接口",
                source.contains("UsageStatsManager"));
        assertFalse("最近任务历史不许 import ActivityManager",
                source.contains("android.app.ActivityManager"));
    }

    @Test
    public void historyStaysOutOfAndroidFrameworkPackages() throws Exception {
        String source = read("app/src/main/java/com/lykeke/launcher/domain/RecentAppHistory.java");
        assertFalse("domain 层不许 import android.content",
                source.contains("import android.content"));
        assertFalse("domain 层不许 import android.view", source.contains("import android.view"));
    }

    // ---------------- 工具 ----------------

    private void tick() {
        clock.advance(1000L);
    }

    private static String read(String relativePath) throws Exception {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        if (!direct.isFile()) {
            fail("找不到 " + relativePath + "，当前目录 " + new File(".").getAbsolutePath());
        }
        return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
    }

    /** 可拨的时钟：单测里不许依赖 {@code System.currentTimeMillis} 的真实流逝。 */
    private static final class FakeClock implements RecentAppHistory.Clock {
        private long now;

        FakeClock(long start) {
            this.now = start;
        }

        void advance(long delta) {
            now += delta;
        }

        @Override
        public long nowMs() {
            return now;
        }
    }
}
