package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>守的是什么</b>：派单要求把<b>普通用户常用的</b>（日夜 / 云盘 / 使用说明）
 * 放到一级可达，同时<b>不许把诊断页搞坏</b>。所以这里同时验两边：
 * <ul>
 *   <li>快捷菜单里三条新行真的存在、可聚焦、接在监听上、能打开对应的页；</li>
 *   <li>工具箱的磁贴<b>一条都没少</b>——诊断类（方控诊断 / 故障汇报）继续留在原位，
 *       能力门绑定格式一个字节没动。</li>
 * </ul>
 *
 * 改成「使用说明」，打开的仍是工具箱那页 {@code HomeGuidePage}
 * （四个板块原样）——守卫随之改为验「开的是 HomeGuidePage + 过同一个能力门」。
 *
 * <p><b>为什么小部件不算在本轮的新行里</b>：快捷菜单里本来就有「挂载小部件」一行
 * 还在同一个位置——再加一条重复入口反而会让菜单更长。
 */
public class CommonSettingsEntryTest {

    private static final String LAYOUT = "app/src/main/res/layout/view_quick_menu.xml";
    private static final String MENU_VIEW =
            "app/src/main/java/com/lykeke/launcher/desktop/QuickMenuView.java";
    private static final String MENU_HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/QuickMenuHost.java";
    private static final String COMMON_HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/CommonSettingsHost.java";
    private static final String LAUNCHER =
            "app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java";
    private static final String TILES =
            "app/src/main/java/com/lykeke/launcher/domain/ToolboxTiles.java";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";

    private String layout;
    private String menuView;
    private String menuHost;
    private String commonHost;
    private String launcher;
    private String strings;

    @Before
    public void load() throws IOException {
        layout = read(LAYOUT);
        menuView = withoutComments(read(MENU_VIEW));
        menuHost = withoutComments(read(MENU_HOST));
        commonHost = withoutComments(read(COMMON_HOST));
        launcher = withoutComments(read(LAUNCHER));
        strings = read(STRINGS);
    }

    // ---------------- 1. 三条新行在菜单里，且在第一组 ----------------

    @Test
    public void threeCommonRowsExistRightAtTheTopOfTheMenu() {
        String[] rows = {"qm_row_daynight", "qm_row_cloud", "qm_row_guide"};
        for (String row : rows) {
            assertTrue("菜单缺了 " + row, layout.contains("android:id=\"@+id/" + row + "\""));
            int start = layout.indexOf("android:id=\"@+id/" + row + "\"");
            int tagStart = layout.lastIndexOf("<TextView", start);
            String tag = layout.substring(tagStart, layout.indexOf("/>", start));
            assertTrue(row + " 必须可聚焦（方向键要能停上去）", tag.contains("android:focusable=\"true\""));
            assertTrue(row + " 必须可点", tag.contains("android:clickable=\"true\""));
        }
        // 三条都要排在「桌面」分组标题之前（即第一组）
        int groupDesktop = layout.indexOf("qm_group_desktop");
        assertTrue("常用设置组要在「桌面」分组之前",
                layout.indexOf("qm_row_daynight") < groupDesktop);
        assertTrue(layout.indexOf("qm_row_cloud") < groupDesktop);
        assertTrue(layout.indexOf("qm_row_guide") < groupDesktop);
    }

    /** 小部件入口本来就在菜单里：本轮验它没被搬走、没被删。 */
    @Test
    public void widgetEntryStaysWhereItWas() {
        assertTrue("挂载小部件这一行不许被本轮改动删掉",
                layout.contains("android:id=\"@+id/qm_row_widgets\""));
    }

    // ---------------- 2. 视图 → 宿主 → 页面，三段接通 ----------------

    @Test
    public void everyCommonRowIsBoundToItsOwnCallback() {
        assertTrue(menuView.contains("R.id.qm_row_daynight"));
        assertTrue(menuView.contains("R.id.qm_row_cloud"));
        assertTrue(menuView.contains("R.id.qm_row_guide"));
        assertTrue(menuView.contains("listener.onDayNightPicked()"));
        assertTrue(menuView.contains("listener.onCloudSettingsPicked()"));
        assertTrue(menuView.contains("listener.onUsageGuidePicked()"));
        assertTrue(menuHost.contains("public void onDayNightPicked()"));
        assertTrue(menuHost.contains("public void onCloudSettingsPicked()"));
        assertTrue(menuHost.contains("public void onUsageGuidePicked()"));
    }

    /** 三个回调必须落到真实页面 / 说明页上，而不是空实现。 */
    @Test
    public void theThreeEntriesOpenTheRealPages() {
        assertTrue("日夜设置要开真页面",
                commonHost.contains("new DayNightSettingsPage("));
        assertTrue("云盘设置要开真页面",
                commonHost.contains("new CloudSettingsPage("));
        assertTrue("使用说明要开工具箱那页（同一份内容，不另护一份）",
                commonHost.contains("new HomeGuidePage("));
        assertTrue("三次都要过能力门（与工具箱磁贴同一口径）",
                commonHost.contains("overlay.open(FeatureFlags.FEATURE_DAYNIGHT_LIGHT")
                        && commonHost.contains("overlay.open(FeatureFlags.FEATURE_CLOUD_SETTINGS")
                        && commonHost.contains("overlay.open(FeatureFlags.FEATURE_HOME_GUIDE"));
    }

    @Test
    public void launcherWiresTheThreeEntries() {
        assertTrue(launcher.contains("commonSettings = CommonSettingsHost.attach(this)"));
        assertTrue(launcher.contains("commonSettings.openDayNight()"));
        assertTrue(launcher.contains("commonSettings.openCloudSettings()"));
        assertTrue(launcher.contains("commonSettings.openUsageGuide()"));
    }

    // ---------------- 3. 诊断页不许被搞坏 ----------------

    /**
     * 工具箱磁贴一条都不许少：诊断类（方控诊断 / 按键映射 / 故障汇报）仍在原位。
     *
     * <p>这一条是「不碰诊断页」的可测形态：磁贴目录是工具箱的唯一真相源，
     * 它没少东西，就说明本轮没从诊断页搬走任何入口。
     */
    @Test
    public void diagnosticEntriesStayInTheToolbox() throws IOException {
        String tiles = withoutComments(read(TILES));
        String[] diagnostic = {"ID_KEY_CAPTURE", "ID_KEY_MAP", "ID_BUG_REPORT"};
        for (String id : diagnostic) {
            assertTrue("诊断类入口 " + id + " 不许被搬走", tiles.contains(id));
        }
    }

    /** 快捷菜单里不许悄悄住进诊断类入口（那会让「诊断留在原位」这句话失真）。 */
    @Test
    public void diagnosticsDidNotMoveIntoTheQuickMenu() {
        assertFalse("方控诊断不该出现在桌面快捷菜单里",
                layout.contains("btnKeyCapture"));
        assertFalse("故障汇报不该出现在桌面快捷菜单里",
                layout.contains("btnBugReport"));
    }

    // ---------------- 4. 焦点落点 ----------------

    /**
     * 菜单打开时焦点必须落在第一行（无触摸屏时方向键要有落点）。
     *
     * 旧落点（应用抽屉）作为兜底保留——菜单被裁掉一行时也不至于没有焦点。
     */
    @Test
    public void focusLandsOnTheFirstRowWhenTheMenuOpens() {
        assertTrue("打开菜单要给焦点", menuView.contains("rowDayNight.requestFocus()"));
        assertTrue("旧落点保留做兜底", menuView.contains("rowDrawer.requestFocus()"));
    }

    // ---------------- 5. 文案 ----------------

    @Test
    public void theNewRowsHaveReadableLabels() {
        assertTrue(strings.contains("name=\"quick_menu_common_group\">常用设置<"));
        assertTrue(strings.contains("name=\"quick_menu_daynight\">日夜设置<"));
        assertTrue(strings.contains("name=\"quick_menu_cloud\">云盘设置<"));
        assertTrue("入口文案已是「使用说明」（资源名 guide_replay_entry 保留，值已换）",
                strings.contains("name=\"guide_replay_entry\">使用说明<"));
        assertTrue(strings.contains("name=\"quick_menu_desktop_group\">桌面<"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        if (!file.isFile()) {
            file = new File(relativePath);
        }
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
