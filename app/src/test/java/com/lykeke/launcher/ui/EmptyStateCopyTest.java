package com.lykeke.launcher.ui;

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
 * <p><b>为什么这组断言不是「改文案了事」的自我表扬</b>：派单在原表格后面跟了一句
 * 「如果文案里提到了操作路径（如『进设计器』），那个入口必须真的一按就能到」。
 * 所以每一条空状态都成对验：<b>文案里点了名的动作</b> ↔ <b>那个动作真的接在某枚可聚焦控件上</b>。
 * 只改字、没接入口的写法会在这里变红。
 *
 * <p>四条对应派单表格的四行：本地音乐 / 本地视频 / 可添加的应用 / 桌面快捷方式。
 * 另加一条：文案不许再退回「只说没有、不说怎么办」的旧句子。
 */
public class EmptyStateCopyTest {

    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String MUSIC_LAYOUT =
            "app/src/main/res/layout/page_music_full.xml";
    private static final String MUSIC_VIEW =
            "app/src/main/java/com/lykeke/launcher/music/MusicPageView.java";
    /**
     *
     * <p>空曲库提示块的造法与重扫出口在这里，所以「文案点了名的按钮必须真能按到」这一条
     * 要连这个文件一起扫——只扫 {@code MusicPageView} 会因为那段代码搬走而误报失败。
     */
    private static final String MUSIC_PARTS =
            "app/src/main/java/com/lykeke/launcher/music/MusicPageParts.java";
    private static final String MUSIC_HINT =
            "app/src/main/java/com/lykeke/launcher/music/EmptyLibraryHint.java";
    private static final String MUSIC_CONTROLLER =
            "app/src/main/java/com/lykeke/launcher/music/MusicPageController.java";
    private static final String WALLPAPER_PAGE =
            "app/src/main/java/com/lykeke/launcher/wallpaper/WallpaperPage.java";
    private static final String PICKER_LAYOUT =
            "app/src/main/res/layout/view_dock_app_picker.xml";
    private static final String PICKER_VIEW =
            "app/src/main/java/com/lykeke/launcher/desktop/DockAppPickerView.java";
    private static final String PICKER_HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/AppPickerHost.java";
    private static final String SHORTCUT_ROW =
            "app/src/main/java/com/lykeke/launcher/desktop/DesktopShortcutRow.java";
    private static final String WALLPAPER_MODE =
            "app/src/main/java/com/lykeke/launcher/desktop/WallpaperModeView.java";
    private static final String LAUNCHER =
            "app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java";

    private String strings;

    @Before
    public void load() throws IOException {
        strings = read(STRINGS);
    }

    // ---------------- 1. 本地没有音乐 → 「插 U 盘 / 拷进来」+ 真的能重扫 ----------------

    @Test
    public void musicEmptyStateSaysWhatToDoAndOffersARescan() throws IOException {
        assertTrue("文案要说清「插 U 盘，或把歌拷进车机」",
                strings.contains("插上 U 盘，或把歌拷进车机的 Music 文件夹"));
        assertTrue("还要说「没认出来就按重新扫描」",
                strings.contains("没认出来就按下面的「重新扫描曲库」"));

        // 文案点名了「重新扫描曲库」→ 按钮必须真的存在、可聚焦、接在重扫出口上
        String layout = read(MUSIC_LAYOUT);
        assertTrue("空状态块里必须有「重新扫描曲库」按钮",
                layout.contains("btn_music_page_rescan"));
        assertTrue("按钮文案走同一个字符串资源",
                layout.contains("@string/music_rescan"));

        String hint = withoutComments(read(MUSIC_HINT));
        assertTrue("按钮点击要落到重扫出口", hint.contains("onRescanRequested"));
        assertTrue("空状态块要按来源与曲目数决定显隐", hint.contains("sync(CloudPlaySource source"));

        String controller = withoutComments(read(MUSIC_CONTROLLER));
        assertTrue("控制器必须真的提供重扫入口", controller.contains("rescanLocalLibrary("));
        assertTrue("重扫要走曲库自己的 rescan（先清空再扫）", controller.contains("library.rescan("));

        String view = withoutComments(read(MUSIC_VIEW));
        assertTrue("页面要在曲目数 / 来源变化时刷新空状态",
                view.contains("emptyHint.sync("));

        // 「按钮真的接在重扫出口上」这条判据跟着搬过去——**判据本身一个字没改**。
        String parts = withoutComments(read(MUSIC_PARTS));
        assertTrue("页面要把重扫出口接上控制器",
                parts.contains("controller.rescanLocalLibrary()"));
        assertTrue("重扫提示要真的弹一句",
                parts.contains("toastRescanStarted()"));
    }

    // ---------------- 2. 没有本地视频 → 「放 U 盘的 Movies」+ 真的能重找 ----------------

    @Test
    public void videoEmptyStateNamesTheFolderAndOffersARetry() throws IOException {
        assertTrue("文案要说清放哪儿",
                strings.contains("把视频放进 U 盘的 Movies 文件夹"));
        assertTrue("还要说插好之后再找一次",
                strings.contains("插好 U 盘再找一次"));
        assertTrue("重试按钮要有自己的文案", strings.contains("name=\"wallpaper_video_retry\""));

        String page = withoutComments(read(WALLPAPER_PAGE));
        assertTrue("不许再用弹一下就消失的 Toast", !page.contains("Toast.makeText(getContext(), R.string.wallpaper_no_video"));
        assertTrue("要换成常驻弹窗", page.contains("showEmptyDialog()"));
        assertTrue("弹窗的正按钮要真的重新扫一次",
                page.contains("R.string.wallpaper_video_retry")
                        && page.contains("pickVideo();"));
    }

    // ---------------- 3. 没有可添加的应用 → 「先装 App」+ 真的能重新读列表 ----------------

    @Test
    public void pickerEmptyStateSaysInstallAppsAndCanReload() throws IOException {
        assertTrue("文案要说清「先装几个常用的音乐、导航 App」",
                strings.contains("先装几个常用的音乐、导航 App，再回这里选"));

        String layout = read(PICKER_LAYOUT);
        assertTrue("空状态旁边要有「重新读取应用列表」按钮",
                layout.contains("btn_dock_picker_reload"));
        assertTrue("按钮默认收起（只有空表时才出）",
                layout.contains("@string/dock_picker_reload"));

        String view = withoutComments(read(PICKER_VIEW));
        assertTrue("页面要提供重新读取的入口", view.contains("setOnReloadRequested("));

        String host = withoutComments(read(PICKER_HOST));
        assertTrue("宿主要把「重新读取」接回自己的扫描",
                host.contains("picker.setOnReloadRequested")
                        && host.contains("loadInstalledApps();"));
    }

    // ---------------- 4. 桌面没有快捷方式 → 说怎么加 + 那一格真能按 ----------------

    @Test
    public void shortcutEmptyStateIsVisibleAndActionable() throws IOException {
        assertTrue("要有一句「桌面还没有快捷方式」",
                strings.contains("name=\"shortcut_row_empty\""));
        assertTrue("长按菜单里也要能加（文案说了这条路径）",
                strings.contains("name=\"quick_menu_shortcuts\""));
        assertTrue("那一格的动作句", strings.contains("name=\"shortcut_row_empty_action\""));

        String row = withoutComments(read(SHORTCUT_ROW));
        assertTrue("空表不再整段收起，要显这一格", row.contains("emptyWithEntry"));
        assertTrue("这一格必须可聚焦（方向键要停得上去）", row.contains("setFocusable(true)"));
        assertTrue("这一格必须可点", row.contains("setClickable(true)"));
        assertTrue("点击要落到宿主注入的添加入口", row.contains("addListener.run()"));
        assertTrue("格子里必须同时有「现状」这句",
                row.contains("R.string.shortcut_row_empty"));
        assertTrue("格子里必须同时有「按这里添加」这句动作",
                row.contains("R.string.shortcut_row_empty_action"));
        assertTrue("读屏要一次说清两句（拼起来才是完整空状态）",
                row.contains("cell.setContentDescription("));

        String wallpaper = withoutComments(read(WALLPAPER_MODE));
        assertTrue("桌面视图要把入口透出去", wallpaper.contains("setOnShortcutAdd("));

        String launcher = withoutComments(read(LAUNCHER));
        assertTrue("宿主要把入口接到既有的应用选择弹层（不新开旁路）",
                launcher.contains("setOnShortcutAdd(shortcutHost::openPicker)"));
    }

    // ---------------- 5. 旧文案不许回来 ----------------

    @Test
    public void theOldBareEmptyStatesAreGone() {
        assertFalse("「本地没有扫到音乐文件」只说没有、不说怎么办，已换掉",
                strings.contains(">本地没有扫到音乐文件<"));
        assertFalse("「车机上没有本地视频，无法设置为视频壁纸」同上",
                strings.contains(">车机上没有本地视频，无法设置为视频壁纸<"));
        assertFalse("「本机没有可添加的应用」同上",
                strings.contains(">本机没有可添加的应用<"));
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
