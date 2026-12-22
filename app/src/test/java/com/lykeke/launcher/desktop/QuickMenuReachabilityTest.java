package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * 上只有前 6 行画得出来，底部「设置」与它后面 8 行要滚才够得着；而且焦点走到链尾后
 * 按 DOWN 会<b>离开面板</b>落到桌面上（实测接到过 {@code view_back_button} 与一块无 id 的
 * {@code FrameLayout}）。这是功能直接不可达的 P0，不能在下一轮被悄悄改回去。
 *
 * <p><b>为什么是扫源码而不是起 Android 框架</b>：本项目单测无 Robolectric（见
 * {@code app/build.gradle}），这层验证一直用「读布局 + 读视图源码锁结构」的手法
 * （与 {@code CommonSettingsEntryTest} / {@code DockDesignerWiringTest} 同一路数）。
 * 真机行为（方向键逐行滚入、面板不越界）另有 API 19 模拟器 1280×768 的实测记录，
 */
public class QuickMenuReachabilityTest {

    private static final String LAYOUT = "app/src/main/res/layout/view_quick_menu.xml";
    private static final String MENU_VIEW =
            "app/src/main/java/com/lykeke/launcher/desktop/QuickMenuView.java";
    private static final String MENU_HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/QuickMenuHost.java";

    private static final String[] ROWS = {
            "qm_row_daynight", "qm_row_cloud", "qm_row_volume", "qm_row_guide",
            "qm_row_drawer", "qm_row_design", "qm_row_nav_reorder", "qm_row_dock_design",
            "qm_row_dock_apps", "qm_row_dock_reorder", "qm_row_shortcuts", "qm_row_widgets",
            "qm_row_recent", "qm_row_settings",
    };

    private String layout;
    private String menuView;
    private String menuHost;

    @Before
    public void load() throws IOException {
        layout = read(LAYOUT);
        menuView = withoutComments(read(MENU_VIEW));
        menuHost = withoutComments(read(MENU_HOST));
    }

    // ---------------- 1. 14 行入口一个不少、顺序不变 ----------------

    /**
     * 14 行全在，且布局里的先后顺序就是 {@link #ROWS} 的顺序。
     *
     * <p>「全在」防的是漏行，「顺序」防的是重排——顺序是用户在方向键上的行走路径，
     * 也是 {@code QuickMenuHost} 的动作索引（{@code actions[0..13]}）的对齐依据。
     */
    @Test
    public void allFourteenRowsExistInOrder() {
        int previous = -1;
        for (String row : ROWS) {
            int at = layout.indexOf("android:id=\"@+id/" + row + "\"");
            assertTrue("菜单缺了 " + row, at >= 0);
            assertTrue(row + " 的位置跑到上一行前面去了（顺序被改）", at > previous);
            previous = at;
        }
        assertEquals("菜单入口行数必须是 14", 14, ROWS.length);
    }

    /**
     * 动作索引不许动：{@code QuickMenuHost} 仍按 {@code actions[0][9][13]} 取第 1 / 第 10 / 第 14 个出口。
     *
     * <p>本轮的修法只动布局与视图，<b>一个索引都不许变</b>：索引一错，「设置」按下去
     * 会跑到「应用抽屉」上，而这种错编译期看不出来。
     */
    @Test
    public void quickMenuHostActionIndexesAreUntouched() {
        assertTrue("actions[0] 必须仍是应用抽屉", menuHost.contains("this.openAppDrawer = actions[0]"));
        assertTrue("actions[9] 必须仍是工具箱（设置行）",
                menuHost.contains("this.openToolbox = actions[9]"));
        assertTrue("actions[13] 必须仍是使用说明入口（原新手引导，早期迭代 B 改语义不改槽位）",
                menuHost.contains("this.openUsageGuide = actions[13]"));
        assertTrue("14 个出口一个不少",
                menuHost.contains("openUsageGuide}"));
    }

    // ---------------- 2. 滚动容器结构 ----------------

    /**
     * 可滚动的只有「内容清单」，标题与底部「设置」都在滚动区之外。
     *
     * <p>这条是本轮修法的<b>核心结构断言</b>：设置行一旦被包进滚动区，就会退回
     * 「要翻过 9 行才按得到」的老毛病。
     */
    @Test
    public void onlyTheListScrollsWhileTitleAndSettingsStayPinned() {
        int scrollOpen = layout.indexOf("android:id=\"@+id/qm_scroll\"");
        assertTrue("必须有一个独立的滚动区 qm_scroll", scrollOpen > 0);
        int scrollClose = closingIndexOfScroll();

        assertTrue("标题必须在滚动区之外（常驻）",
                layout.indexOf("android:id=\"@+id/qm_title\"") < scrollOpen);
        int settingsAt = layout.indexOf("android:id=\"@+id/qm_row_settings\"");
        assertTrue("「设置」行必须在滚动区之外（常驻底部）", settingsAt > scrollClose);

        // 其余 13 行都在滚动区里面
        for (String row : ROWS) {
            int at = layout.indexOf("android:id=\"@+id/" + row + "\"");
            if ("qm_row_settings".equals(row)) {
                continue;
            }
            assertTrue(row + " 应该放在可滚动的清单里", at > scrollOpen && at < scrollClose);
        }
    }

    /** 滚动区必须是有高度上限的那一种，且上限来自 dimens（不是写死的字面量）。 */
    @Test
    public void theListHasACappedHeightFromResources() throws IOException {
        String block = layout.substring(layout.indexOf("android:id=\"@+id/qm_scroll\""));
        assertTrue("滚动区要用 MaxHeightScrollView，否则 android:maxHeight 不生效",
                layout.contains("<com.lykeke.launcher.desktop.MaxHeightScrollView"));
        assertTrue("上限由视图从 dimens 下发", menuView.contains("R.dimen.quick_menu_scroll_max_height"));
        assertTrue("维度必须真的存在", dimensHas("quick_menu_scroll_max_height"));
        assertFalse("不许在布局里写死高度上限", block.contains("android:maxHeight"));
    }

    /** 面板本身也夹一道，屏幕比 346dp 矮时不能贴满整屏。 */
    @Test
    public void thePanelItselfIsCappedToo() {
        assertTrue("面板要用能夹高的容器",
                layout.contains("<com.lykeke.launcher.desktop.MaxHeightLinearLayout"));
        assertTrue(menuView.contains("R.dimen.quick_menu_max_height"));
    }

    // ---------------- 3. 方向键：焦点不许跑出菜单 ----------------

    /**
     * 焦点链必须以「设置行」收口、以首行开头，且首尾都自封。
     *
     * <p>这是「无触摸屏也能走到最后一行」的代码级证据：链条闭合之后，
     * 方向键不再退回几何搜索，也就不可能落到桌面控件上。
     */
    @Test
    public void focusChainIsSealedInsideTheMenu() {
        assertTrue("必须在构造时接链", menuView.contains("sealFocusLoop();"));
        assertTrue("要按布局顺序收集行", menuView.contains("collectRows(scrollContent, order)"));
        assertTrue("设置行必须排在链条末尾", menuView.contains("order.add(rowSettings)"));
        assertTrue("首行 UP 自指", menuView.contains("head.setNextFocusUpId(head.getId())"));
        assertTrue("末行 DOWN 自指", menuView.contains("tail.setNextFocusDownId(tail.getId())"));
        assertTrue("左右也不许出菜单", menuView.contains("row.setNextFocusLeftId(row.getId())"));
        assertTrue("导航组显隐会改变链条长度，要重接", menuView.contains("sealFocusLoop();\n        }"));
    }

    /**
     * 导航组显隐切换之后链条要重建。
     *
     * <p>不重建的话，能力门开关一次导航快捷，链条就断在 GONE 的那 4 格上，
     * 「最近任务 → 设置」这段走不通。
     */
    @Test
    public void naviToggleRebuildsTheChain() {
        int setter = menuView.indexOf("public void setNaviEnabled(boolean enabled)");
        assertTrue(setter > 0);
        String body = menuView.substring(setter, menuView.indexOf("\n    }", setter));
        assertTrue("setNaviEnabled 里要重接焦点链", body.contains("sealFocusLoop()"));
    }

    /**
     * 打开菜单时清单回到顶部。
     *
     * <p>不回到顶部的话，上一轮停在中间的位置会让「焦点在首行、首行在屏幕外」，
     * 按 DOWN 反而往下走，看起来像卡住。
     */
    @Test
    public void showResetsTheListToTheTop() {
        int show = menuView.indexOf("public void show()");
        assertTrue(show > 0);
        String body = menuView.substring(show, menuView.indexOf("\n    }", show));
        assertTrue("show() 里要先把清单滚回顶部", body.contains("scroll.scrollTo(0, 0)"));
        assertTrue("落点仍是首行", body.contains("rowDayNight.requestFocus()"));
    }

    // ---------------- 4. 夹高口径（纯算术，可单测） ----------------

    /** 上限没设：一律不夹。 */
    @Test
    public void noCapWhenLimitIsUnset() {
        assertEquals(MaxHeightMeasure.NO_CAP,
                MaxHeightMeasure.capOfPacked(0, MaxHeightMeasure.EXACTLY, 384));
        assertEquals(MaxHeightMeasure.NO_CAP,
                MaxHeightMeasure.capOfPacked(-1, MaxHeightMeasure.AT_MOST, 384));
    }

    /**
     *
     * <p>旧实现在这一支直接 {@code return}，于是 346dp 的上限从没生效，
     * 面板一直撑满整屏——设置行被滚到屏外就是它的直接后果。
     */
    @Test
    public void exactlySpecTallerThanTheLimitIsStillCapped() {
        assertEquals(346, MaxHeightMeasure.capOfPacked(346, MaxHeightMeasure.EXACTLY, 384));
    }

    /** EXACTLY 但没超过上限：按父容器的尺寸走，不必重算。 */
    @Test
    public void exactlySpecWithinTheLimitIsLeftAlone() {
        assertEquals(MaxHeightMeasure.NO_CAP,
                MaxHeightMeasure.capOfPacked(346, MaxHeightMeasure.EXACTLY, 320));
    }

    /** AT_MOST 取两者较小的那个，不会把内容撑破父容器。 */
    @Test
    public void atMostTakesTheSmallerOfTheTwo() {
        assertEquals(300, MaxHeightMeasure.capOfPacked(346, MaxHeightMeasure.AT_MOST, 300));
        assertEquals(346, MaxHeightMeasure.capOfPacked(346, MaxHeightMeasure.AT_MOST, 800));
    }

    /** UNSPECIFIED（悬浮窗那种父容器）：直接按上限量，不能放任内容按自己想要的量。 */
    @Test
    public void unspecifiedUsesTheConfiguredLimit() {
        assertEquals(346, MaxHeightMeasure.capOfPacked(346, MaxHeightMeasure.UNSPECIFIED, 0));
    }

    /** 压高只在「量出来比上限高」时发生。 */
    @Test
    public void shrinkOnlyWhenMeasuredHeightExceedsTheCap() {
        assertFalse(MaxHeightMeasure.overflows(300, 346));
        assertTrue(MaxHeightMeasure.overflows(400, 346));
        assertFalse("不夹高时永不作废量出来的高度", MaxHeightMeasure.overflows(9999, MaxHeightMeasure.NO_CAP));
    }

    /**
     * 单测拼规范的编码与平台一致：高 2 位模式、低 30 位尺寸。
     *
     * <p>{@code View.MeasureSpec.makeMeasureSpec} 在不加载 Android 运行时的单测里返回 0
     * （已实测），所以 {@link MaxHeightMeasure#spec} 自己拼；这条断言钉住它没拼错。
     */
    @Test
    public void specPackingMatchesThePlatformLayout() {
        assertEquals(1 << 30 | 384, MaxHeightMeasure.spec(384, MaxHeightMeasure.EXACTLY));
        assertEquals(2 << 30 | 346, MaxHeightMeasure.spec(346, MaxHeightMeasure.AT_MOST));
        assertEquals(0, MaxHeightMeasure.spec(0, MaxHeightMeasure.UNSPECIFIED));
    }

    // ---------------- 5. 「设置」是出口，不是清单里的一条 ----------------

    /**
     * 「设置」开的是工具箱，且先收菜单。
     *
     * <p>它常驻底部的理由就是「调完菜单要走它」，这条把「走得到」与「走得对」一起钉住。
     */
    @Test
    public void settingsRowStillOpensTheToolbox() {
        assertTrue(menuView.contains("listener.onSettingsPicked()"));
        assertTrue(menuHost.contains("dismissThen(openToolbox)"));
    }

    // ---------------- 工具 ----------------

    /** 找到 qm_scroll 那个标签的结束位置（自闭合或收尾标签），用来判「行在不在滚动区里」。 */
    private int closingIndexOfScroll() {
        int close = layout.lastIndexOf("</com.lykeke.launcher.desktop.MaxHeightScrollView>");
        assertTrue("滚动区没有正常收尾", close > 0);
        return close;
    }

    private static boolean dimensHas(String name) throws IOException {
        String dimens = read("app/src/main/res/values/dimens.xml");
        return dimens.contains("<dimen name=\"" + name + "\">");
    }

    private static String read(String relativePath) throws IOException {
        File file = repoFile(relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static File repoFile(String relativePath) {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            File candidate = new File(dir, relativePath);
            if (candidate.isFile()) {
                return candidate;
            }
            dir = dir.getParentFile();
        }
        return new File(relativePath);
    }

    /** 去掉行注释与块注释：断言不受注释里出现的字样干扰。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /** 供后续轮次复用的行 id 清单（顺序即界面顺序）。 */
    static List<String> rows() {
        List<String> copy = new ArrayList<String>();
        for (String row : ROWS) {
            copy.add(row);
        }
        return copy;
    }

    /** 供后续轮次断言「布局里真的有这么多行」用；保留 {@link Pattern} 的引用避免误删。 */
    static int countRows(String source) {
        Matcher matcher = Pattern.compile("android:id=\"@\\+id/qm_row_[a-z_]+\"").matcher(source);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }
}
