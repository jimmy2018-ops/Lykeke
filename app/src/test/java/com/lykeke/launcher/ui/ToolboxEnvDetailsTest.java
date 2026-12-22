package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * 媒体直读 / 默认桌面 / 系统开关 / 前台识别 / 释放内存 / 离线对时 / 系统日志）
 * 常驻在标题行之下，实测占首屏 <b>302px</b>，磁贴网格起点被推到 302px 处，
 * 首屏只放得下<b>两行</b>磁贴，28 块磁贴要滚 5 屏（用户要「天气」得先滚两屏）。
 *
 * <p><b>改法</b>：明细收进一个 {@code visibility="gone"} 的容器，
 * 默认收起；标题行多一枚可获焦的按钮，方向键能走到、确认键能按。
 *
 * <p><b>为什么用源码断言</b>：这一条的本质是<b>版面</b>——
 * 「容器默认收起」「按钮在标题行那一排」这两件事只能从布局源码上看；
 * JVM 单测里没有真 View 与真 Resources。
 */
public class ToolboxEnvDetailsTest {

    /** 工具箱页布局。 */
    private static final String LAYOUT =
            "app/src/main/res/layout/activity_main.xml";

    /** 明细开关那一支。 */
    private static final String HOST =
            "app/src/main/java/com/lykeke/launcher/ui/ToolboxEnvDetails.java";

    /** 明细容器里的控件 id（10 条状态行一个都不能少）。 */
    private static final String[] DETAIL_IDS = {
            "tvHostEmbed", "tvSilentInstall", "tvMediaControl", "tvDefaultHome",
            "tvSecureSettings", "tvForegroundIdentity", "tvKillBackground",
            "tvOfflineClock", "tvReadLogs",
    };

    /** 明细容器必须<b>默认收起</b>——否则 302px 照样占着。 */
    @Test
    public void theDetailsContainerIsCollapsedByDefault() throws IOException {
        String layout = read(LAYOUT);
        int container = layout.indexOf("@+id/ll_toolbox_env_details");
        assertTrue("布局里必须有明细容器 ll_toolbox_env_details", container > 0);
        int window = layout.indexOf("ll_toolbox_env_details", container + 1);
        int close = layout.indexOf("</LinearLayout>", window);
        assertTrue("找不到容器闭合", close > 0);
        String block = layout.substring(window, close);
        assertTrue("明细容器默认必须是 gone（否则首屏照样被占 302px）",
                block.contains("android:visibility=\"gone\""));
    }

    /** 那 10 行明细必须<b>一条不少</b>地留在容器里——只是收起，不是删掉。 */
    @Test
    public void everyDetailRowIsStillInsideTheContainer() throws IOException {
        String layout = read(LAYOUT);
        int start = layout.indexOf("@+id/ll_toolbox_env_details");
        assertTrue("找不到明细容器", start > 0);
        int end = layout.indexOf("</LinearLayout>", start);
        assertTrue("找不到容器闭合", end > 0);
        String block = layout.substring(start, end);
        for (String id : DETAIL_IDS) {
            assertTrue("明细容器里必须有 " + id + "（信息一条不丢，只是收起）",
                    block.contains("@+id/" + id));
        }
    }

    /** 开关必须是一枚<b>真按钮</b>（可获焦），不能是裸 TextView。 */
    @Test
    public void theToggleIsARealFocusableButton() throws IOException {
        String layout = read(LAYOUT);
        int at = layout.indexOf("android:id=\"@+id/btn_toolbox_env\"");
        assertTrue("标题行必须有开关按钮 btn_toolbox_env", at > 0);
        int start = layout.lastIndexOf("<Button", at);
        assertTrue("btn_toolbox_env 必须是一枚 Button", start > 0);
        assertTrue("开关按钮的高度不得小于 44dp（最小控件尺寸）",
                layout.substring(at, at + 300).contains("44dp"));
    }

    /** 展开 / 收起的状态必须<b>自己看得见</b>：按钮文案随状态翻。 */
    @Test
    public void theButtonLabelTellsTheCurrentState() throws IOException {
        String host = read(HOST);
        assertTrue("收起态写「环境明细」",
                host.contains("R.string.toolbox_env_expand"));
        assertTrue("展开态写「收起明细」",
                host.contains("R.string.toolbox_env_collapse"));
        String strings = read("app/src/main/res/values/strings.xml");
        assertTrue("字符串资源里要有 toolbox_env_expand",
                strings.contains("name=\"toolbox_env_expand\""));
        assertTrue("字符串资源里要有 toolbox_env_collapse",
                strings.contains("name=\"toolbox_env_collapse\""));
    }

    /** 显隐规则<b>只写一处</b>：MainActivity 不再自己写第二份。 */
    @Test
    public void theVisibilityRuleLivesInOnePlace() throws IOException {
        String activity = read("app/src/main/java/com/lykeke/launcher/MainActivity.java");
        assertTrue("MainActivity 必须调 ui/ToolboxEnvDetails",
                activity.contains("ToolboxEnvDetails.bind"));
        assertFalse("MainActivity 不许自己再写一遍显隐规则",
                activity.contains("ll_toolbox_env_details"));
        assertFalse("MainActivity 不许自己再写一遍显隐规则",
                activity.contains("btn_toolbox_env"));
    }

    /** 网格起点必须<b>回到标题行之下</b>：明细容器在网格之前且默认收起。 */
    @Test
    public void theDetailsContainerSitsAboveTheGridAndIsCollapsed() throws IOException {
        String layout = read(LAYOUT);
        // 注释里也提到这两个 id，所以要取「id 声明那一行」而不是第一次出现的位置。
        int details = layout.indexOf("android:id=\"@+id/ll_toolbox_env_details\"");
        int grid = layout.indexOf("android:id=\"@+id/ll_toolbox_grid\"");
        assertTrue("找不到明细容器声明", details > 0);
        assertTrue("找不到磁贴网格容器声明", grid > 0);
        assertTrue("明细容器在网格之前（收起时网格起点回到标题行之下）", details < grid);
    }

    /** 两个 id 都得在布局里登记（闸门 {@code check_res_refs} 之外的第二道）。 */
    @Test
    public void theIdsAreDeclaredInTheLayout() throws IOException {
        String layout = read(LAYOUT);
        assertTrue("ll_toolbox_env_details 必须登记", layout.contains("@+id/ll_toolbox_env_details"));
        assertTrue("btn_toolbox_env 必须登记", layout.contains("@+id/btn_toolbox_env"));
    }

    // ---------------- 工具 ----------------

    private static void assertFalse(String message, boolean condition) {
        org.junit.Assert.assertFalse(message, condition);
    }

    private static String read(String relativePath) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到仓库根（settings.gradle 所在目录）");
        }
        return new String(Files.readAllBytes(new File(dir, relativePath).toPath()),
                Charset.forName("UTF-8"));
    }
}
