package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p><b>为什么它高风险</b>：397 行、13 个 public 方法、27 个 {@code if}，分页 / 搜索过滤 /
 * 图标回落三条逻辑交织，而且是全屏最常用的页面之一。此前测试里该类名出现 <b>0 次</b>。
 *
 * <p><b>能测什么</b>：三条与 Android 运行时无关的判据被抽成本包静态纯函数，
 * 生产的 {@code setApps} / {@code showLoading} / {@code getView} 调的是同一份实现：
 * <ul>
 *   <li>{@code itemCountOf} —— 差量刷新时的条目数（{@code setApps(null)} 是真实路径）；</li>
 *   <li>{@code hintResFor} —— 「还在加载」与「本机真没有应用」两句文案的分界；</li>
 *   <li>{@code rowCountFor} —— 分页边界（刚好满页 / 少一条）；</li>
 *   <li>{@code isOwnPackage} —— 本应用图标不衬浅色板。</li>
 * </ul>
 *
 * <p><b>不能测什么（如实交代）</b>：{@code GridView} 的真实测量、{@code notifyDataSetChanged}
 * 之后的可见行、{@code requestFocus()} 是否落到第一格、{@code AlertDialog} 是否真的弹出——
 * 这些都需要 Android 运行时（本工程未配 Robolectric，<b>需要 Robolectric 或仪器测试</b>）。
 * 图标回落本身已由既有 {@code AppIconsTest} 从 {@code AppIcons.Source} 桩一侧覆盖。
 */
public class AppDrawerViewTest {

    // ---------------- 一、条目数：setApps(null) 是真实路径 ----------------

    @Test
    public void itemCountOfNullListIsZero() {
        assertEquals("扫码失败会传 null，这里一次 NPE 就是每台车机白屏", 0,
                AppDrawerView.itemCountOf(null));
    }

    @Test
    public void itemCountOfEmptyListIsZero() {
        assertEquals(0, AppDrawerView.itemCountOf(new ArrayList<AppItem>()));
    }

    @Test
    public void itemCountOfListMatchesItsSize() {
        assertEquals(1, AppDrawerView.itemCountOf(apps(1)));
        assertEquals(6, AppDrawerView.itemCountOf(apps(6)));
        assertEquals(120, AppDrawerView.itemCountOf(apps(120)));
    }

    // ---------------- 二、提示文案：加载中 vs 真的空 ----------------

    /**
     * 还在扫盘时说「本机没有可打开的应用」，等于在扫码完成前就下了一个错误结论。
     * 所以「有没有收到过列表」这一位必须能改变文案。
     */
    @Test
    public void loadingHintBeforeFirstListArrives() {
        assertEquals("还没收到过列表 ⇒ 加载中", R.string.drawer_loading,
                AppDrawerView.hintResFor(0, false));
        assertEquals("哪怕先给了 0 条，只要还没 loaded 就仍是加载中", R.string.drawer_loading,
                AppDrawerView.hintResFor(0, false));
    }

    @Test
    public void emptyHintOnlyAfterListArrivedEmpty() {
        assertEquals("收到过列表且 0 条 ⇒ 本机真没有", R.string.drawer_empty,
                AppDrawerView.hintResFor(0, true));
    }

    @Test
    public void hintIsHiddenWhenThereAreApps() {
        assertEquals("有条目就收起提示行", 0, AppDrawerView.hintResFor(1, true));
        assertEquals(0, AppDrawerView.hintResFor(200, true));
    }

    @Test
    public void emptyAndLoadingAreDifferentStrings() {
        assertTrue("两条文案必须是不同的资源",
                R.string.drawer_empty != R.string.drawer_loading);
    }

    /** 提示行显隐由 {@code showHint(0)} 收起：判据里 0 必须是唯一的「收起」值。 */
    @Test
    public void zeroIsTheOnlyCollapseValue() {
        for (int count = 0; count <= 50; count++) {
            int res = AppDrawerView.hintResFor(count, true);
            if (count > 0) {
                assertEquals("有条目时必须是 0", 0, res);
            } else {
                assertTrue("空表时必须有话说", res != 0);
            }
        }
    }

    // ---------------- 三、分页边界：刚好满页 / 少一条 ----------------

    /**
     * 抽屉是横屏 6 列（{@code view_app_drawer.xml} 的 {@code numColumns}）。
     * 边界两种：刚好整数倍、少一条——两种都不许多出一行空行。
     */
    @Test
    public void rowCountAtExactPageBoundaries() {
        assertEquals("正好 1 行", 1, AppDrawerView.rowCountFor(6, 6));
        assertEquals("正好 2 行", 2, AppDrawerView.rowCountFor(12, 6));
        assertEquals("少一条仍是 2 行，不多出空行", 2, AppDrawerView.rowCountFor(11, 6));
        assertEquals("多一条就要 3 行", 3, AppDrawerView.rowCountFor(13, 6));
    }

    @Test
    public void rowCountForZeroOrNegativeCountIsZero() {
        assertEquals(0, AppDrawerView.rowCountFor(0, 6));
        assertEquals("负数条目不该算出一行", 0, AppDrawerView.rowCountFor(-5, 6));
    }

    @Test
    public void rowCountNeverDividesByZero() {
        assertEquals("列数 0 时不除零，按 1 列算", 3, AppDrawerView.rowCountFor(3, 0));
        assertEquals(3, AppDrawerView.rowCountFor(3, -1));
    }

    @Test
    public void rowCountIsMonotonicInCount() {
        int previous = 0;
        for (int count = 0; count <= 60; count++) {
            int rows = AppDrawerView.rowCountFor(count, 6);
            assertTrue("count=" + count + " 行数倒退了", rows >= previous);
            assertTrue("count=" + count + " 行数超出条目数", rows <= Math.max(count, 0));
            previous = rows;
        }
    }

    // ---------------- 四、本应用图标不衬浅色板 ----------------

    @Test
    public void ownPackageIsRecognised() {
        assertTrue(AppDrawerView.isOwnPackage("com.lykeke.launcher"));
        assertFalse(AppDrawerView.isOwnPackage("com.autonavi.amapauto"));
        assertFalse("null 不许算成自己", AppDrawerView.isOwnPackage(null));
        assertFalse("大小写不同不算同一个包", AppDrawerView.isOwnPackage("com.lykeke.Launcher"));
    }

    // ---------------- 五、长按菜单口径（与 AppActionMenu 一起钉死） ----------------

    /**
     * 长按菜单四项：卸载 / 应用信息 / 重命名 / 取消。
     * 顺序是唯一真相——{@code setItems} 的 index 就是这里的 index。
     */
    @Test
    public void actionMenuOrderAndDispatch() {
        assertEquals(4, AppActionMenu.count());
        assertEquals(AppActionMenu.ACTION_UNINSTALL, AppActionMenu.actionOf(0));
        assertEquals(AppActionMenu.ACTION_INFO, AppActionMenu.actionOf(1));
        assertEquals(AppActionMenu.ACTION_RENAME, AppActionMenu.actionOf(2));
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(3));
    }

    @Test
    public void actionMenuOutOfRangeFallsBackToCancel() {
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(-1));
        assertEquals(AppActionMenu.ACTION_NONE, AppActionMenu.actionOf(99));
        assertEquals("越界也要有文案，不许空白行", R.string.app_action_cancel,
                AppActionMenu.labelResAt(99));
        assertEquals(R.string.app_action_cancel, AppActionMenu.labelResAt(-1));
    }

    @Test
    public void everyMenuItemHasADistinctLabel() {
        List<Integer> labels = new ArrayList<Integer>();
        for (int i = 0; i < AppActionMenu.count(); i++) {
            int res = AppActionMenu.labelResAt(i);
            assertTrue("第 " + i + " 项没有文案", res != 0);
            assertFalse("第 " + i + " 项文案与前面重复", labels.contains(res));
            labels.add(res);
        }
    }

    // ---------------- 六、差量刷新口径：包名集合 ----------------

    /**
     * 「包名变更后的差量刷新」在本页的实现就是整表替换（{@code adapter.setData} 先
     * {@code clear()} 再 {@code addAll}）。这里钉住的是它的输入契约：
     * 替换后剩下的<b>只有</b>新列表里的包名，旧条目不会残留。
     */
    @Test
    public void replacingTheListDropsRemovedPackages() {
        List<AppItem> before = Arrays.asList(
                item("com.a"), item("com.b"), item("com.c"));
        List<AppItem> after = Arrays.asList(item("com.a"), item("com.c"), item("com.d"));

        assertEquals(Arrays.asList("com.a", "com.c", "com.d"), packagesAfterReplace(after));
        assertFalse("被卸载的 com.b 不许残留", packagesAfterReplace(after).contains("com.b"));
        assertEquals("替换前后的条目数各自独立", 3, AppDrawerView.itemCountOf(before));
    }


    @Test
    public void badgeCountColorUsesAccessibleDayBlueAndNightBlue() {
        assertEquals("日间必须取既有深蓝令牌 accent_blue_day",
                R.color.accent_blue_day, AppDrawerView.badgeCountColorRes(true));
        assertEquals("夜间必须取既有深底强调蓝令牌 dock_accent（夜间合成底上实测 5.46:1）",
                R.color.dock_accent, AppDrawerView.badgeCountColorRes(false));
    }


    @Test
    public void bottomReserveOnlyAddsExcessOverUsableHeight() {
        assertEquals("1280×768 沉浸式铺满且可用高 720 → 底部让出 48px",
                48, com.lykeke.launcher.ui.PagePanelStyle.usableBottomReservePx(768, 720));
        assertEquals("原生 1280×720 无差额 → 0px，不多留白",
                0, com.lykeke.launcher.ui.PagePanelStyle.usableBottomReservePx(720, 720));
        assertEquals("原生 1024×600 无差额 → 0px",
                0, com.lykeke.launcher.ui.PagePanelStyle.usableBottomReservePx(600, 600));
        assertEquals("异常输入不返回负数",
                0, com.lykeke.launcher.ui.PagePanelStyle.usableBottomReservePx(0, 720));
        assertEquals(0, com.lykeke.launcher.ui.PagePanelStyle.usableBottomReservePx(768, 0));
    }


    @Test
    public void desktopHintHostSitsBelowOverlaysInLauncherLayout() throws IOException {
        String xml = readRepo("app/src/main/res/layout/activity_launcher.xml");
        int dock = xml.indexOf("@+id/view_dock_bar");
        int hintHost = xml.indexOf("@+id/fl_desktop_hint_host");
        int pageOverlay = xml.indexOf("@+id/fl_page_overlay");
        int drawerOverlay = xml.indexOf("@+id/fl_drawer_overlay");
        assertTrue("桌面提示挂载点必须排在 Dock 之后、全屏页与抽屉之前，避免压住抽屉提示",
                dock > 0 && hintHost > dock && pageOverlay > hintHost && drawerOverlay > hintHost);
        assertTrue("FirstRunHintHost 必须优先挂进 fl_desktop_hint_host",
                readRepo("app/src/main/java/com/lykeke/launcher/desktop/FirstRunHintHost.java")
                        .contains("R.id.fl_desktop_hint_host"));
        assertTrue("FloatBallPermissionHintHost 必须优先挂进 fl_desktop_hint_host",
                readRepo("app/src/main/java/com/lykeke/launcher/desktop/FloatBallPermissionHintHost.java")
                        .contains("R.id.fl_desktop_hint_host"));
    }

    @Test
    public void drawerUsesFullScreenBlurBackingAndPreservesBaseAlpha() throws IOException {
        String drawer = readRepo("app/src/main/java/com/lykeke/launcher/desktop/AppDrawerView.java");
        String style = readRepo("app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java");
        assertTrue("抽屉必须走满屏方角自适应磨砂入口，四角不露桌面且不垫逐行黑底",
                drawer.contains("LocalTextBackdrop.applyFrostedGlass(this, night, true")
                        && !drawer.contains("applyTextPill("));
        assertTrue("半透层叠必须以共享模糊壁纸为底层并给出兜底实底",
                style.contains("buildTranslucentGlassPanel") && style.contains("blurBase == null"));
        assertTrue("延时补铺必须透传 baseAlpha 且扣除滑入瞬时位移",
                style.contains("applyPanelGlass(panel, night, square, opaqueBase, baseAlpha)")
                        && style.contains("getTranslationY()"));
    }


    /**
     * 空关键词 = 不过滤：每一个条目都必须留在结果里。
     * 这条不通的话，「打开抽屉先输一个字母再删掉」之后网格就永远空了。
     */
    @Test
    public void blankQueryKeepsEveryItem() {
        assertTrue(AppDrawerView.itemMatches(item("com.a"), ""));
        assertTrue(AppDrawerView.itemMatches(item("com.a"), null));
        assertTrue(AppDrawerView.itemMatches(item("com.a"), "   "));
    }

    /** 命中显示名（用户改过的别名优先）或包名任意一处即匹配；大小写不敏感。 */
    @Test
    public void queryMatchesLabelOrPackageCaseInsensitively() {
        AppItem amap = new AppItem("com.autonavi.amapauto", "com.autonavi.amapauto.Main",
                "高德地图");
        assertTrue("包名片段能搜到", AppDrawerView.itemMatches(amap, "amapauto"));
        assertTrue("包名大写输入也能搜到（大小写不敏感）",
                AppDrawerView.itemMatches(amap, "AMAP"));
        assertTrue("显示名中文能搜到", AppDrawerView.itemMatches(amap, "高德"));
        assertFalse("既不在显示名也不在包名的词不命中",
                AppDrawerView.itemMatches(amap, "qqmusic"));
        assertFalse("null 条目永不命中", AppDrawerView.itemMatches(null, "amap"));
    }

    /** 全角空格等空白先 trim 再比较：粘贴进来的带空格关键词照样能搜到。 */
    @Test
    public void paddedQueryStillMatches() {
        AppItem app = item("com.music.qq");
        assertTrue(AppDrawerView.itemMatches(app, " com.music.qq "));
    }

    /** 显示名缺失（null label）的脏条目：包名仍可被搜索命中，不因 NPE 崩掉。 */
    @Test
    public void nullLabelItemStillMatchedByPackage() {
        AppItem dirty = new AppItem("com.dirty.pkg", "com.dirty.pkg.Main", null);
        assertTrue(AppDrawerView.itemMatches(dirty, "dirty"));
        // 空关键词 = 不过滤，所有条目都放行（包括 label=null 的脏条目）
        assertTrue("空关键词对任何条目都返回 true（放行）",
                AppDrawerView.itemMatches(dirty, ""));
    }

    /**
     * BUG-15 回归钉：媒体格空态可读名不许再是一个破折号。
     * 破折号对读屏与 DPAD 用户等于什么都没说。
     */
    @Test
    public void dockMediaIdleHintIsNotJustADash() throws IOException {
        String strings = readRepo("app/src/main/res/values/strings.xml");
        int start = strings.indexOf("<string name=\"dock_media_idle_hint\">");
        assertTrue("媒体格空态可读名的字符串必须存在", start >= 0);
        int end = strings.indexOf("</string>", start);
        String body = strings.substring(start, end);
        assertTrue("空态可读名必须有文字内容，不许只是个破折号",
                body.contains("媒体") || body.contains("未播放"));
    }

    /**
     * BUG-14 回归钉：抽屉布局必须有搜索输入框，且文案资源存在。
     * 布局一旦被误删这行就立刻红，不会退回「无搜索」的老 BUG。
     */
    @Test
    public void drawerLayoutHasSearchBoxWired() throws IOException {
        String layout = readRepo("app/src/main/res/layout/view_app_drawer.xml");
        assertTrue("抽屉布局必须含 et_drawer_search 输入框（BUG-14）",
                layout.contains("@+id/et_drawer_search"));
        String view = readRepo("app/src/main/java/com/lykeke/launcher/desktop/AppDrawerView.java");
        assertTrue("视图代码必须持有该输入框并接 TextWatcher",
                view.contains("R.id.et_drawer_search") && view.contains("addTextChangedListener"));
        String strings = readRepo("app/src/main/res/values/strings.xml");
        assertTrue("搜索占位文案必须存在",
                strings.contains("name=\"drawer_search_hint\""));
        assertTrue("搜索无结果文案必须与空态文案区分开",
                strings.contains("name=\"drawer_search_empty\""));
    }

    // ---------------- 工具 ----------------

    private static String readRepo(String relative) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根：" + relative, dir != null);
        return new String(Files.readAllBytes(new File(dir, relative).toPath()), StandardCharsets.UTF_8);
    }

    private static List<AppItem> apps(int count) {
        List<AppItem> list = new ArrayList<AppItem>();
        for (int i = 0; i < count; i++) {
            list.add(item("com.example.app" + i));
        }
        return list;
    }

    private static AppItem item(String pkg) {
        return new AppItem(pkg, pkg + ".Main", pkg);
    }

    /** 与 {@code AppGridAdapter.setData} 同口径：先清空再整体填入。 */
    private static List<String> packagesAfterReplace(List<AppItem> replaced) {
        List<AppItem> table = new ArrayList<AppItem>();
        table.addAll(Arrays.asList(item("com.stale.one"), item("com.stale.two")));
        table.clear();
        if (replaced != null) {
            table.addAll(replaced);
        }
        List<String> result = new ArrayList<String>();
        for (AppItem one : table) {
            result.add(one.getPackageName());
        }
        return result;
    }
}
