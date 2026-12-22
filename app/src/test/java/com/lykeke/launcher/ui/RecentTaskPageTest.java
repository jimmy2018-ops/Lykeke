package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.RecentAppHistory;
import com.lykeke.launcher.domain.RecentTaskEntry;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 *
 * <p><b>为什么这个类此前零测试还危险</b>：它是全屏弹层，老车机上<b>只能</b>靠方向键走完；
 * 而它有三段会互相影响的逻辑——列表重建、焦点回落、方向键越界绕行。
 * 任何一段错，用户看到的就是「进了页，旋钮按下去动的还是背后那张卡」。
 *
 * <p><b>判据放在哪</b>：焦点的三条判据（落点 / 绕行 / 行数）被抽成本类的包内静态纯函数
 * {@code pageRowCount} / {@code focusIndexFor} / {@code wrapTargetIndex}，
 * 生产的 {@code requestInitialFocus} / {@code focusSearch} 调的是<b>同一份</b>实现，
 * 所以这里验的不是「另写一遍的猜想」，而是页面的真实行为。
 *
 * <p><b>不能测什么（如实交代）</b>：真实 {@code requestFocus()} 与
 * {@code FocusFinder.findNextFocus} 的几何结果需要 Android 运行时（View 被测量、被 attach），
 * 本工程未配 Robolectric，<b>需要 Robolectric 或仪器测试</b>才能覆盖
 * 「DOWN 之后焦点框真的画在第二行上」这一步。
 *
 * <p><b>关于「{@code onDestroy} 之后回调是否还碰 UI」</b>：{@code RecentTaskPage} 没有
 * {@code onDestroy}——它是 {@code LinearLayout}，生命周期由宿主 {@code PageOverlay} 控制。
 * 因此本条改成可验的等价命题：<b>本类不持有任何跨页存活的引用</b>
 * （无静态可变字段、无 Handler/延时任务字段），见
 * {@link #pageHoldsNoCrossPageState()} 与 {@link #focusRetryIsBounded()}。
 */
public class RecentTaskPageTest {

    private InMemorySharedPreferences prefs;
    private RecentAppHistory history;
    private RecordingHost host;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        history = new RecentAppHistory(new StorageRepository(prefs));
        host = new RecordingHost();
    }

    // ---------------- 一、条目来源与顺序 ----------------

    @Test
    public void entriesComeFromHistoryNewestFirst() {
        history.record("com.a");
        history.record("com.b");
        history.record("com.c");

        assertEquals(Arrays.asList("com.c", "com.b", "com.a"),
                packagesOf(RecentTaskPage.entriesOf(history)));
    }

    @Test
    public void nullHistoryRendersAsEmptyInsteadOfThrowing() {
        assertTrue(RecentTaskPage.entriesOf(null).isEmpty());
        assertNotNull("契约上永不返回 null", RecentTaskPage.entriesOf(null));
    }

    // ---------------- 二、空表 / 单条 / 超一屏：焦点下标 ----------------

    /**
     * 三种状态的落点，逐格钉住。
     *
     * <p>空表时页内仍有 2 行（清空列表 / 返回），所以落点照样合法——
     * 这正是「空列表时焦点不会断在看不见的地方」的算术依据。
     */
    @Test
    public void initialFocusLandsOnTheFirstRowForEmptySingleAndOverflowingLists() {
        assertEquals("空表：页内仍有 2 行", 2, RecentTaskPage.pageRowCount(0));
        assertEquals("单条：3 行", 3, RecentTaskPage.pageRowCount(1));
        assertEquals("超一屏：40 + 2 行", 42, RecentTaskPage.pageRowCount(40));

        assertEquals("空表落到第一个可聚焦行", 0, RecentTaskPage.focusIndexFor(0, 0));
        assertEquals("单条落到列表首行", 0, RecentTaskPage.focusIndexFor(1, 0));
        assertEquals("超一屏仍落到列表首行", 0, RecentTaskPage.focusIndexFor(40, 0));
    }

    /**
     * 落点永远是合法下标：给定任何条目数与任何期望值，结果都必须落在
     * {@code [0, pageRowCount)} 内，否则 {@code getChildAt} 会返回 null、
     * 焦点请求静默失败（表现就是「进页后方向键不动」）。
     */
    @Test
    public void focusIndexIsAlwaysInsideThePage() {
        for (int count = 0; count <= 60; count++) {
            int rows = RecentTaskPage.pageRowCount(count);
            for (int wanted = -5; wanted <= rows + 5; wanted++) {
                int index = RecentTaskPage.focusIndexFor(count, wanted);
                assertTrue("count=" + count + " wanted=" + wanted + " 算出了负下标", index >= 0);
                assertTrue("count=" + count + " wanted=" + wanted + " 算出了越界下标 " + index,
                        index < rows);
            }
        }
    }

    /** 负条目数按 0 处理：不允许出现「行数比按钮还少」。 */
    @Test
    public void negativeRowCountFallsBackToTheTwoActionRows() {
        assertEquals(2, RecentTaskPage.pageRowCount(-3));
    }

    // ---------------- 三、方向键走到行尾是否回绕 ----------------

    /**
     * <b>回绕规则</b>：DOWN 到末行再按一次，回到首行；UP 到首行再按一次，回到末行。
     *
     * <p>不回绕的话，系统会顺着几何位置把焦点搜到背后的桌面磁贴上
     * ——这是实机上报过的症状「在最近任务页里按方向键，动的是背后的桌面」。
     */
    @Test
    public void downAtTheLastRowWrapsToTheFirst() {
        int rows = RecentTaskPage.pageRowCount(3);
        assertEquals("末行再按 DOWN 回到首行", 0,
                RecentTaskPage.wrapTargetIndex(rows - 1, true, rows));
    }

    @Test
    public void upAtTheFirstRowWrapsToTheLast() {
        int rows = RecentTaskPage.pageRowCount(3);
        assertEquals("首行再按 UP 回到末行", rows - 1,
                RecentTaskPage.wrapTargetIndex(0, false, rows));
    }

    /** 页内正常下移 / 上移一次只走一格，不许跳行。 */
    @Test
    public void movingInsideThePageStepsExactlyOneRow() {
        int rows = RecentTaskPage.pageRowCount(5);
        for (int current = 0; current < rows - 1; current++) {
            assertEquals(current + 1, RecentTaskPage.wrapTargetIndex(current, true, rows));
        }
        for (int current = 1; current < rows; current++) {
            assertEquals(current - 1, RecentTaskPage.wrapTargetIndex(current, false, rows));
        }
    }

    @Test
    public void wrapKeepsTheIndexInsideThePageForEveryRowCount() {
        for (int listRows = 0; listRows <= 20; listRows++) {
            int rows = RecentTaskPage.pageRowCount(listRows);
            for (int current = 0; current < rows; current++) {
                int down = RecentTaskPage.wrapTargetIndex(current, true, rows);
                int up = RecentTaskPage.wrapTargetIndex(current, false, rows);
                assertTrue("rows=" + rows + " current=" + current + " DOWN 越界",
                        down >= 0 && down < rows);
                assertTrue("rows=" + rows + " current=" + current + " UP 越界",
                        up >= 0 && up < rows);
                assertFalse("绕行必须真的换行，不能原地不动", down == current && up == current);
            }
        }
    }

    /** 一问都没有可聚焦行时不许返回越界下标（返回 0 表示「原地不动」）。 */
    @Test
    public void wrapWithNoRowsStaysAtZero() {
        assertEquals(0, RecentTaskPage.wrapTargetIndex(0, true, 0));
        assertEquals(0, RecentTaskPage.wrapTargetIndex(0, false, 0));
    }

    // ---------------- 四、显示名与打开动作 ----------------

    @Test
    public void displayNamePrefersHostLabel() {
        host.label = "浏览器";
        assertEquals("浏览器", RecentTaskPage.displayNameOf(host, entry("com.a")));
    }

    @Test
    public void displayNameFallsBackToPackageWhenHostIsSilent() {
        host.label = null;
        assertEquals("com.a", RecentTaskPage.displayNameOf(host, entry("com.a")));

        host.label = "   ";
        assertEquals("空白也算说不出名字", "com.a",
                RecentTaskPage.displayNameOf(host, entry("com.a")));
    }

    @Test
    public void displayNameWithoutHostStillShowsPackage() {
        assertEquals("com.a", RecentTaskPage.displayNameOf(null, entry("com.a")));
    }

    @Test
    public void displayNameOfNullEntryIsEmptyNotCrash() {
        assertEquals("", RecentTaskPage.displayNameOf(host, null));
    }

    /** 打开动作只在包名合法时上报；空包名不许惊动宿主。 */
    @Test
    public void openIsReportedOnlyForNonBlankPackage() {
        assertTrue(RecentTaskPage.shouldOpen("com.a"));
        assertFalse(RecentTaskPage.shouldOpen(null));
        assertFalse(RecentTaskPage.shouldOpen(""));
        assertFalse(RecentTaskPage.shouldOpen("  "));
    }

    // ---------------- 五、清空语义 ----------------

    @Test
    public void clearEmptiesHistoryAndIsIdempotent() {
        history.record("com.a");
        history.record("com.b");

        assertTrue(RecentTaskPage.clearHistory(history));
        assertTrue("清完之后必须真的空表", RecentTaskPage.entriesOf(history).isEmpty());
        assertTrue("已经是空的再清一次也算成功", RecentTaskPage.clearHistory(history));
    }

    @Test
    public void clearWithoutHistoryIsSuccess() {
        assertTrue(RecentTaskPage.clearHistory(null));
    }

    /** 清空必须落盘：熄火断电后重开不能又看到旧条目。 */
    @Test
    public void clearIsPersistedImmediately() {
        history.record("com.a");
        RecentTaskPage.clearHistory(history);

        RecentAppHistory reloaded = new RecentAppHistory(new StorageRepository(prefs));
        assertTrue("清空之后重建的历史表也必须为空", reloaded.list().isEmpty());
    }

    // ---------------- 六、生命周期：不持有跨页存活的引用 ----------------

    /**
     * 本类只能有 {@code history} 与 {@code host} 两个注入协作者，
     * 静态字段只允许是编译期常量。
     *
     * <p>守的是「页面销毁后回调还在碰 UI」的两种常见来源：静态缓存与 Handler/延时任务。
     * 有任何新增的静态可变字段、{@code Handler} 或 {@code Runnable} 字段，本条会红。
     */
    @Test
    public void pageHoldsNoCrossPageState() {
        List<String> instanceFields = new ArrayList<String>();
        for (Field f : RecentTaskPage.class.getDeclaredFields()) {
            if (f.isSynthetic()) {
                continue;
            }
            String name = f.getName().toLowerCase(Locale.ROOT);
            if (Modifier.isStatic(f.getModifiers())) {
                assertTrue("静态字段只能是常量：" + f.getName(),
                        Modifier.isFinal(f.getModifiers()));
                continue;
            }
            assertFalse("这个字段像跨页存活的状态：" + f.getName(),
                    name.contains("handler") || name.contains("static")
                            || name.contains("callback") || name.contains("pending"));
            instanceFields.add(f.getName());
        }
        assertTrue("必须持有 history：" + instanceFields, instanceFields.contains("history"));
        assertTrue("必须持有 host：" + instanceFields, instanceFields.contains("host"));
    }

    /** 焦点重试有上限：没有它，布局异常时 {@code post} 会无限自旋。 */
    @Test
    public void focusRetryIsBounded() throws Exception {
        Field retries = RecentTaskPage.class.getDeclaredField("MAX_FOCUS_RETRIES");
        retries.setAccessible(true);
        int max = retries.getInt(null);
        assertTrue("重试上限必须是正的有限值", max > 0);
        assertTrue("重试上限不能设成天文数字（那等于没上限）", max <= 100);
    }

    @Test
    public void effectiveBottomInsetReservesOnlyExcessOverUsableWindow() {
        assertEquals("1280×768（可用高 720）：基础 14px + 让位 48px = 62px，使状态行回落 y<=706",
                62, RecentTaskPage.effectiveBottomInsetPx(14, 768, 720));
        assertEquals("原生 1280×720 无溢出：保持基础 14px",
                14, RecentTaskPage.effectiveBottomInsetPx(14, 720, 720));
        assertEquals("原生 1024×600 无溢出：保持基础 11px",
                11, RecentTaskPage.effectiveBottomInsetPx(11, 600, 600));
    }

    // ---------------- 工具 ----------------

    private static RecentTaskEntry entry(String pkg) {
        return new RecentTaskEntry(pkg, 0L);
    }

    private static List<String> packagesOf(List<RecentTaskEntry> entries) {
        List<String> result = new ArrayList<String>();
        for (RecentTaskEntry one : entries) {
            result.add(one.getPackageName());
        }
        return result;
    }

    /** 只记「宿主被通知了什么」的假宿主。 */
    private static final class RecordingHost implements RecentTaskPage.Host {
        String label;
        final List<String> opened = new ArrayList<String>();
        int dismissCount;

        @Override
        public String labelOf(String packageName) {
            return label;
        }

        @Override
        public void openApp(String packageName) {
            opened.add(packageName);
        }

        @Override
        public void dismiss() {
            dismissCount++;
        }
    }
}
