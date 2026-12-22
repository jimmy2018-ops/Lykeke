package com.lykeke.launcher.wallpaper;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么这些断言不是「改了就完事」的自我表扬</b>：清单从浮层挪进页内，
 * 最容易掉的不是布局，而是**三条行为**——选中真的落 domain、取消只收段、
 * 已选那一条在清单里看得出来。每一条都在源码里点名到具体调用点，
 * 把「又退回弹窗」或「取消顺手把壁纸也改了」这两种回退钉死。
 *
 * <p>只读源码、不上真机：行为面这里验的是「接线还在」，实拍那一半在验证记录里。
 */
public class VideoSectionInlineTest {

    private static final String PICKER_VIEW =
            "app/src/main/java/com/lykeke/launcher/wallpaper/WallpaperPickerView.java";
    private static final String WALLPAPER_PAGE =
            "app/src/main/java/com/lykeke/launcher/wallpaper/WallpaperPage.java";
    private static final String PICKER_LAYOUT =
            "app/src/main/res/layout/view_wallpaper_picker.xml";
    private static final String ROW_LAYOUT =
            "app/src/main/res/layout/item_wallpaper_video.xml";

    @Test
    public void theListLivesInsideTheWallpaperPage() throws Exception {
        String layout = withoutComments(read(PICKER_LAYOUT));
        assertEquals("壁纸页里必须有清单那一段", true,
                layout.contains("@+id/wallpaper_video_section"));
        assertEquals("段里要有一列可滚动的清单", true,
                layout.contains("@+id/lv_wallpaper_video"));
        assertEquals("段末要有一枚取消", true,
                layout.contains("@+id/btn_wallpaper_video_cancel"));
        assertEquals("段默认收起（查不到视频时不占版面）", true,
                layout.contains("android:visibility=\"gone\""));
    }

    @Test
    public void pickingAVideoStillWritesTheController() throws Exception {
        String view = withoutComments(read(PICKER_VIEW));
        assertEquals("选中一条要交给宿主", true,
                view.contains("pickListener.onVideoPicked("));

        String page = withoutComments(read(WALLPAPER_PAGE));
        assertEquals("宿主收到路径后仍走「先校验再落 domain」", true,
                page.contains("onVideoPicked(String path)")
                        && page.contains("checkThenApply(path)"));
        assertEquals("落 domain 的那一句还在", true,
                page.contains("controller.setVideoWallpaper(path)"));
    }

    @Test
    public void cancelOnlyClosesTheSection() throws Exception {
        String view = withoutComments(read(PICKER_VIEW));
        assertEquals("取消只收起本段", true,
                view.contains("hideVideoSection()"));
        assertEquals("取消不许碰 domain 的写口", false,
                view.contains("setVideoWallpaper"));
    }

    @Test
    public void theVideoInEffectIsMarkedInTheList() throws Exception {
        String view = withoutComments(read(PICKER_VIEW));
        assertEquals("行首要能标出「当前」那条", true,
                view.contains("R.string.wallpaper_video_current"));
        assertEquals("标记跟着 domain 的当前态走", true,
                view.contains("this.currentVideoPath = kind == WallpaperKind.VIDEO"));

        String row = read(ROW_LAYOUT);
        assertEquals("行首那一格要有 id 供代码填", true,
                row.contains("@+id/tv_wallpaper_video_flag"));
        assertEquals("行要可获焦（方控走得到）", true,
                row.contains("android:focusable=\"true\""));
    }

    @Test
    public void theSecondWindowIsGone() throws Exception {
        String page = withoutComments(read(WALLPAPER_PAGE));
        assertEquals("清单不再开第二个窗口", false,
                page.contains("showItems("));
        assertEquals("查不到视频的说明框仍保留", true,
                page.contains("showEmptyDialog()"));
        assertEquals("超限提示仍保留", true,
                page.contains("confirmOversize("));
    }

    /** 去掉行注释与块注释（判据只看真代码）。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /** 从仓库根读一份源码（单测的当前目录是 app 模块，逐级往上找 settings.gradle）。 */
    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertEquals("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), true, file.isFile());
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
}
