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

/**
 * 壁纸模式快捷方式「显隐 + 无死路」的接线守卫。
 *
 * <p>守三条派单验收：
 * <ol>
 *   <li><b>默认隐藏且范围只在壁纸模式</b>：{@code WallpaperModeView} 按注入的判定决定
 *       {@code ll_wallpaper_shortcuts} 的显隐；Dock 底栏 / 车辆 / 地图模式的视图一个字没动；</li>
 *   <li><b>切换立即生效</b>：设置页切换之后走
 *       {@code WallpaperModeView#refreshShortcutsVisibility()} 重算一次，不靠重启；</li>
 *   <li><b>没有死路</b>：快捷菜单「桌面快捷方式」在隐藏状态下点击先打开开关再开选择器。</li>
 * </ol>
 *
 * <p><b>为什么扫源码而不是起 Android 框架</b>：本项目单测无 Robolectric（见
 * {@code app/build.gradle}），这一层验证一直用「读源码锁结构」的手法
 * （与 {@code CommonSettingsEntryTest} / {@code QuickMenuReachabilityTest} 同一路数）。
 * 真机行为另有 API 19 模拟器 1280×768 的实测日志。
 */
public class ShortcutVisibilityWiringTest {

    private static final String WALLPAPER =
            "app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java";
    private static final String LAUNCHER =
            "app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java";
    private static final String COMMON_HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/CommonSettingsHost.java";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/DayNightSettingsPage.java";
    private static final String SECTION =
            "app/src/main/java/com/lykeke/launcher/ui/ShortcutsVisibilitySection.java";
    private static final String VISIBILITY =
            "app/src/main/java/com/lykeke/launcher/desktop/DesktopShortcutVisibility.java";
    private static final String ROW_VISIBILITY =
            "app/src/main/java/com/lykeke/launcher/desktop/ShortcutRowVisibility.java";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";

    private String wallpaper;
    private String launcher;
    private String commonHost;
    private String page;
    private String section;
    private String visibility;
    private String rowVisibility;
    private String strings;

    @Before
    public void load() throws IOException {
        wallpaper = withoutComments(read(WALLPAPER));
        launcher = withoutComments(read(LAUNCHER));
        commonHost = withoutComments(read(COMMON_HOST));
        page = withoutComments(read(PAGE));
        section = withoutComments(read(SECTION));
        visibility = withoutComments(read(VISIBILITY));
        rowVisibility = withoutComments(read(ROW_VISIBILITY));
        strings = read(STRINGS);
    }

    // ---------------- 1. 壁纸模式：显隐由开关决定 ----------------

    @Test
    public void wallpaperRowVisibilityGoesThroughTheSwitch() {
        assertTrue("壁纸视图要有注入判定的入口",
                wallpaper.contains("public void setShortcutsVisibility("));
        assertTrue("显隐写入必须收在一处（syncSmallRow）",
                wallpaper.contains("shortcutVisibility.apply(shortcutRowHost)"));
        // 关着时整段收起，且是 GONE（连 marginTop 一起让出来）
        assertTrue("隐藏时整段 GONE", rowVisibility.contains("row.setVisibility(View.GONE)"));
    }

    @Test
    public void noInjectedSwitchMeansShowWhenThereIsContent() {
        // null 判定退回改前行为：探针页 / 单测不必为了显示一格先造一个设置源
        assertTrue("没有判定时按「有内容就显示」处理",
                rowVisibility.contains("if (visible == null)"));
    }

    /** 兜底方向必须是「显示」：判定抛异常时不许让用户配好的东西凭空消失。 */
    @Test
    public void aThrowingPredicateFallsBackToVisible() {
        assertTrue("判定方法本身必须在", rowVisibility.contains("boolean isVisible()"));
        assertTrue("判定抛异常时必须兜到显示", rowVisibility.contains("catch (Exception"));
        // 兜底值不能是 false：那是「一崩就把用户配好的快捷方式藏起来」
        assertFalse("兜底不许藏起来",
                rowVisibility.contains("catch (Exception ignored) { return false;"));
    }

    @Test
    public void switchingTakesEffectWithoutRestart() {
        assertTrue("壁纸视图要有一个「再算一次」的出口",
                wallpaper.contains("public void refreshShortcutsVisibility()"));
        assertTrue("宿主在开关回调里调它",
                launcher.contains("modeWallpaper.refreshShortcutsVisibility()"));
        assertTrue("设置页的切换要转发到宿主",
                commonHost.contains("page.attachShortcutsSection(onShortcutsVisibility)"));
    }

    // ---------------- 2. 范围只在壁纸模式 ----------------

    /**
     * 车辆 / 地图模式没有这一段（也没有显示开关）：范围外什么都别动。
     *
     * <p>判据是「两个模式的视图里没有快捷方式容器」，而不是「文件没被改」——
     * 后者在 git 里有，但单测读不到。
     */
    @Test
    public void vehicleAndMapModesAreUntouched() throws IOException {
        assertFalse("车辆模式里不该有快捷方式行",
                read("app/src/main/res/layout/view_mode_vehicle.xml")
                        .contains("ll_wallpaper_shortcuts"));
        boolean mapHasIt = new File(repoRootFile(),
                "app/src/main/res/layout/view_mode_map.xml").isFile()
                && read("app/src/main/res/layout/view_mode_map.xml")
                        .contains("ll_wallpaper_shortcuts");
        assertFalse("地图模式里不该有快捷方式行", mapHasIt);
    }

    // ---------------- 3. 没有死路 ----------------

    /**
     * 快捷菜单「桌面快捷方式」在隐藏状态下点击：先开开关、再开选择器。
     *
     * <p>顺序是硬要求——先开选择器再把开关打开，用户会看到自己配的东西在背后忽然出现。
     */
    @Test
    public void quickMenuRowIsNotADeadEnd() {
        assertTrue("菜单那一路要经过一个会开开关的出口",
                launcher.contains("openShortcutPicker(shortcutsVisible)"));
        int at = launcher.indexOf("private void openShortcutPicker(");
        assertTrue("出口本身必须存在", at > 0);
        String body = launcher.substring(at, launcher.indexOf("\n    }", at));
        assertTrue("隐藏时先打开开关", body.contains("visible.show()"));
        assertTrue("打开之后立即让桌面跟上", body.contains("refreshShortcutsVisibility()"));
        assertTrue("最后才开选择器", body.contains("shortcutHost.openPicker()"));
        int showAt = body.indexOf("visible.show()");
        int pickAt = body.indexOf("shortcutHost.openPicker()");
        assertTrue("顺序：先开开关再开选择器", showAt >= 0 && showAt < pickAt);
    }

    /** 已经开着时不许重复写盘（幂等），仍然落到选择器上。 */
    @Test
    public void alreadyVisibleSkipsTheWrite() {
        assertTrue("已经是开的就不进写盘那一支",
                launcher.contains("if (visible != null && !visible.isVisible())"));
    }

    // ---------------- 4. 设置入口 ----------------

    @Test
    public void theSwitchIsInTheExistingDayNightSettingsPage() throws IOException {
        assertTrue("日夜设置页要建这一段",
                page.contains("ShortcutsVisibilitySection.attach(this, settings, l)"));
        assertTrue("段要挂进滚动内容列（与每行卡片数同一范式）",
                section.contains("page.scrollContent()"));
        assertTrue("没有 Context / 找不到滚动区时跳过", section.contains("if (parent == null)"));
        assertTrue("按钮要有稳定 id", section.contains("R.id.btn_shortcuts_visible_toggle"));
        assertTrue("控件 id 必须真的声明", readIds().contains("btn_shortcuts_visible_toggle"));
    }

    @Test
    public void theSwitchShowsItsCurrentStateAndSaysDataIsKept() {
        assertTrue("标题", strings.contains("name=\"shortcuts_visible_title\""));
        assertTrue("两档文案", strings.contains("name=\"shortcuts_visible_on\"")
                && strings.contains("name=\"shortcuts_visible_off\""));
        assertTrue("说明必须写「关掉不删已配的」",
                strings.contains("name=\"shortcuts_visible_hint\">只影响壁纸桌面的显示；"
                        + "已添加的快捷方式不会被删掉<"));
        assertTrue("按钮文案读当前档", section.contains("R.string.shortcuts_visible_on")
                && section.contains("R.string.shortcuts_visible_off"));
    }

    /** 开关段只管显示键，不许顺手清清单（那是用户数据）。 */
    @Test
    public void theSectionNeverWritesTheShortcutList() {
        assertFalse("开关段不许碰清单键", section.contains("KEY_SHORTCUTS"));
        assertFalse("开关段不许调清空", section.contains("clearAll"));
        assertTrue("只走一个显示键", section.contains("DesktopShortcutVisibility.KEY_VISIBLE"));
    }

    @Test
    public void theKeyIsDeclaredOnceInTheDomainLayer() {
        assertEquals("落盘键字面量只在 domain 层写一次",
                "desktop_shortcuts_visible",
                between(visibility, "public static final String KEY_VISIBLE = \"", "\";"));
        assertTrue("出厂档是隐藏", visibility.contains("DEFAULT_VISIBLE = false"));
    }

    // ---------------- 工具 ----------------

    private String readIds() throws IOException {
        return read("app/src/main/res/values/ids.xml");
    }

    private static File repoRootFile() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }

    private static String between(String source, String open, String close) {
        int at = source.indexOf(open);
        if (at < 0) {
            return "";
        }
        int start = at + open.length();
        int end = source.indexOf(close, start);
        return end < 0 ? "" : source.substring(start, end);
    }

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRootFile(), relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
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
}
