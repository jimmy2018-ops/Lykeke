package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CommunityLinks;
import com.lykeke.launcher.domain.ToolboxTiles;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 故障汇报页的接线与文案单测（读 XML 文本，无 Robolectric）。
 *
 * <p>守四件事，都是「改布局 / 改文案时最容易悄悄弄坏」的地方：
 * <ol>
 *   <li><b>三段都在</b>：诊断包 / 导出教程 / GitHub 上传教程各自的容器 id 存在；</li>
 *   <li><b>教程正文可聚焦</b>：无触摸屏车机上，长文本只有自己可聚焦才会被焦点滚进视野；</li>
 *   <li><b>两条导出路径都写了</b>：局域网下载（方法一）与 U 盘拷贝（方法二）——派单点名的 (a)(b)；</li>
 *   <li><b>上传教程给的是真地址</b>：文案里只有一个 {@code %1$s}，由
 *       {@link CommunityLinks#issuesUrl()} 填；页面自己不许硬编码仓库地址。</li>
 * </ol>
 */
public class BugReportPageTest {

    private static final String LAYOUT = "app/src/main/res/layout/page_bug_report.xml";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String PAGE = "app/src/main/java/com/lykeke/launcher/ui/BugReportPage.java";
    private static final String MAIN = "app/src/main/res/layout/activity_main.xml";

    @Test
    public void layoutHasAllThreeSectionsAndTheirAnchors() throws IOException {
        String xml = read(LAYOUT);
        for (String id : new String[]{
                "bug_report_section_package", "bug_report_section_export",
                "bug_report_section_github", "btn_bug_report_generate",
                "tv_bug_report_status", "tv_bug_report_export", "tv_bug_report_github",
                "btn_bug_report_close"}) {
            assertTrue("布局里缺控件 " + id, xml.contains("@+id/" + id));
        }
    }

    @Test
    public void tutorialTextsAreFocusableForTheDpad() throws IOException {
        String xml = read(LAYOUT);
        for (String id : new String[]{"tv_bug_report_export", "tv_bug_report_github"}) {
            String block = blockOf(xml, id);
            assertTrue(id + " 必须可聚焦，否则方向键读不到长正文",
                    block.contains("android:focusable=\"true\""));
            assertTrue(id + " 需要焦点底，否则看不出停在哪一段",
                    block.contains("@drawable/bg_item_selector"));
        }
    }

    @Test
    public void generateButtonExistsAndIsTheOnlyPrimaryAction() throws IOException {
        String xml = read(LAYOUT);
        String block = blockOf(xml, "btn_bug_report_generate");
        assertTrue("主操作按钮必须是 Primary 样式", block.contains("@style/Button.Primary"));
        assertFalse("本页不该有第二个主操作按钮",
                xml.split("@style/Button.Primary", -1).length - 1 > 1);
    }

    @Test
    public void exportTutorialCoversBothAllowedWays() throws IOException {
        String body = stringOf("bug_report_export_body");
        assertTrue("缺局域网下载这条路径", body.contains("局域网传输"));
        assertTrue("缺下载动作", body.contains("下载"));
        assertTrue("缺 U 盘 / 存储卡这条路径", body.contains("U 盘"));
        assertTrue("要让车主知道包名什么样子", body.contains("diagnostic-"));
        assertTrue("要教车主连同一个 WiFi", body.contains("WiFi"));
    }

    @Test
    public void githubTutorialTellsUsersToExportFirstThenUpload() throws IOException {
        String body = stringOf("bug_report_github_body");
        assertTrue("必须先写清「车机上不能上传」", body.contains("车机上不能上传"));
        assertTrue("要先导出到手机或电脑", body.contains("手机或电脑"));
        assertTrue("缺占位符 %1$s，地址就填不进去", body.contains("%1$s"));
        assertTrue("缺 New issue 这一步", body.contains("New issue"));
        assertTrue("缺把文件拖进去这一步", body.contains("拖到"));
        assertTrue("缺写一句现象这一步", body.contains("现象"));
        assertTrue("缺提交这一步", body.contains("Submit new issue"));
    }

    @Test
    public void githubBodyHasExactlyOneAddressPlaceholder() throws IOException {
        String body = stringOf("bug_report_github_body");
        assertEquals("占位符只该有一个，多一个 getString 就会少传参数",
                1, body.split("%1\\$s", -1).length - 1);
    }

    @Test
    public void pageFillsTheAddressFromTheSingleSource() throws IOException {
        String source = read(PAGE);
        assertTrue("地址必须来自 CommunityLinks，不许在页面里硬编码",
                source.contains("CommunityLinks.issuesUrl()"));
        assertFalse("页面里不许写死 github.com 地址", source.contains("https://github.com"));
    }

    @Test
    public void pageNeverOpensABrowserOrNetwork() throws IOException {
        String source = read(PAGE);
        for (String needle : new String[]{"Intent", "startActivity", "openConnection",
                "HttpURLConnection", "Socket", "WebView", "ACTION_VIEW"}) {
            assertFalse("故障汇报页不许出现 " + needle + "（零外联红线）",
                    source.contains(needle));
        }
    }

    @Test
    public void pageIsWiredIntoTheToolbox() throws IOException {
        String layout = read(MAIN);
        assertTrue("工具箱布局里缺故障汇报入口按钮",
                layout.contains("@+id/btnBugReport"));
        String catalog = read("app/src/main/java/com/lykeke/launcher/domain/ToolboxTiles.java");
        assertTrue("磁贴目录里缺故障汇报", catalog.contains("ID_BUG_REPORT"));
        String wiring = read("app/src/main/java/com/lykeke/launcher/ui/ToolboxWiring.java");
        assertTrue("装配层对照表里缺故障汇报",
                wiring.contains("ToolboxTiles.ID_BUG_REPORT"));
        String main = read("app/src/main/java/com/lykeke/launcher/PageEntries.java");
        assertTrue("入口登记表里缺 pageOverlay 的故障汇报页工厂",
                main.contains("new BugReportPage("));
    }

    @Test
    public void tileUsesAnExistingIconAndNoNewDrawable() {
        for (ToolboxTiles.Tile tile : ToolboxTiles.all()) {
            if (ToolboxTiles.ID_BUG_REPORT.equals(tile.id)) {
                assertTrue("磁贴图标必须复用既有资源", tile.iconRes != 0);
                return;
            }
        }
        assertTrue("磁贴目录里找不到 ID_BUG_REPORT", false);
    }

    // ---------------- 工具 ----------------

    private static String stringOf(String name) throws IOException {
        String xml = read(STRINGS);
        Matcher matcher = Pattern.compile(
                "<string name=\"" + name + "\"[^>]*>(.*?)</string>", Pattern.DOTALL).matcher(xml);
        assertTrue("strings.xml 里找不到 " + name, matcher.find());
        return matcher.group(1);
    }

    /** 取某个 id 所在的整个标签块（从含 id 的属性行往前找到标签开头，往后找到标签结尾）。 */
    private static String blockOf(String xml, String id) {
        int at = xml.indexOf("@+id/" + id);
        assertTrue("布局里找不到 " + id, at >= 0);
        int start = xml.lastIndexOf('<', at);
        int end = xml.indexOf('>', at);
        return start >= 0 && end > start ? xml.substring(start, end + 1) : "";
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath, direct.isFile());
        byte[] bytes = new byte[(int) direct.length()];
        FileInputStream in = new FileInputStream(direct);
        try {
            int count = in.read(bytes);
            assertEquals("整份读进来", bytes.length, count);
        } finally {
            in.close();
        }
        return new String(bytes, Charset.forName("UTF-8"));
    }
}
