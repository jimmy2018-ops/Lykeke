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
 * <p><b>守的四条</b>（对应派单里「必须可测」的那部分）：
 * <ol>
 *   <li>页面顶部必须有白话说明与一条明确退路（没有 NAS / 云盘就插 U 盘，这页不用填）；</li>
 *   <li>高级三项（连接方式 / 证书 / 起始目录）必须在<b>默认可折叠</b>的容器里，
 *       且布局里写的是 {@code gone}——不是靠运行期某处 setVisibility 才藏起来；</li>
 *   <li>折叠按钮必须可聚焦，展开后能填（页面 Java 里必须有展开动作与重接焦点链）；</li>
 *   <li>术语白话：「协议」改叫「连接方式」，「自签证书」在高级区被解释成人话，
 *       主路径不再出现这两个词。</li>
 * </ol>
 *
 * <p>为什么不 new 页面：JVM 上没有布局，inflate 直接抛。而这些恰恰都是结构性事实，
 * 读文本比对钉得比运行时更死（与 {@code HomeGuidePageTest} 同一手法）。
 */
public class CloudSettingsPageLayoutTest {

    private static final String LAYOUT = "app/src/main/res/layout/page_cloud_settings.xml";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/CloudSettingsPage.java";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String CACHE_PANEL =
            "app/src/main/java/com/lykeke/launcher/ui/CloudSettingsCachePanel.java";

    private String layout;
    private String page;
    private String strings;
    private String cachePanel;

    @Before
    public void load() throws IOException {
        layout = read(LAYOUT);
        page = withoutComments(read(PAGE));
        strings = read(STRINGS);
        cachePanel = withoutComments(read(CACHE_PANEL));
    }

    // ---------------- 1. 白话说明 + 退路 ----------------

    @Test
    public void pageStartsWithPlainLanguageIntroAndAWayOut() {
        assertTrue("顶部要有「这是什么」",
                layout.contains("cloud_settings_section_intro"));
        assertTrue("顶部要有「没有 NAS 或云盘怎么办」",
                layout.contains("cloud_settings_section_fallback"));

        // 两段白话必须排在地址输入框之前——放在后面等于没解释
        assertTrue("说明段必须在地址之前",
                layout.indexOf("cloud_settings_section_intro")
                        < layout.indexOf("et_cloud_settings_address"));
        assertTrue("退路段也要在地址之前",
                layout.indexOf("cloud_settings_section_fallback")
                        < layout.indexOf("et_cloud_settings_address"));
    }

    @Test
    public void theWayOutMentionsUsbDriveExplicitly() {
        assertTrue("退路必须明说「插 U 盘也可以」",
                strings.contains("直接插 U 盘放歌也可以，这一页完全不用填"));
        assertTrue("还得说清插上之后去哪儿看",
                strings.contains("把来源切到「本地文件」"));
    }

    // ---------------- 2. 高级项默认折叠 ----------------

    @Test
    public void advancedFieldsAreCollapsedByDefaultInTheLayout() {
        int groupStart = layout.indexOf("android:id=\"@+id/cloud_settings_advanced_group\"");
        assertTrue("高级区容器必须存在", groupStart >= 0);
        int tagStart = layout.lastIndexOf("<LinearLayout", groupStart);
        int tagEnd = layout.indexOf(">", groupStart);
        String tag = layout.substring(tagStart, tagEnd);
        assertTrue("高级区默认必须是 gone（不是靠运行期藏）",
                tag.contains("android:visibility=\"gone\""));
    }

    @Test
    public void threeAdvancedSectionsLiveInsideTheCollapsedGroup() {
        int groupStart = layout.indexOf("cloud_settings_advanced_group");
        int groupEnd = layout.indexOf("</ScrollView>");
        String inside = layout.substring(groupStart, groupEnd);
        for (String section : new String[]{
                "cloud_settings_section_scheme",      // 连接方式（原「协议」）
                "cloud_settings_section_cert",        // 证书（自签证书的白话解释）
                "cloud_settings_section_root"}) {     // 起始目录
            assertTrue(section + " 必须在折叠区里，不能留在首屏", inside.contains(section));
        }
    }

    /** 主路径只剩 地址 / 用户名 / 密码 / 测试连接 / 保存。 */
    @Test
    public void mainPathKeepsOnlyTheFourThingsPeopleUnderstand() {
        int start = layout.indexOf("android:id=\"@+id/cloud_settings_advanced_group\"");
        int end = layout.indexOf("</LinearLayout>", layout.indexOf("cloud_settings_section_root"));
        // 「主路径」＝ 整页布局里去掉高级区那一段；测试/保存两个按钮在 ScrollView 之后，
        // 属于主路径（它们在高级区外面）
        String mainPath = layout.substring(0, start) + layout.substring(end);
        assertTrue("地址要在主路径", mainPath.contains("et_cloud_settings_address"));
        assertTrue("用户名要在主路径", mainPath.contains("et_cloud_settings_user"));
        assertTrue("密码要在主路径", mainPath.contains("et_cloud_settings_password"));
        assertTrue("测试连接要在主路径", mainPath.contains("btn_cloud_settings_test"));
        assertTrue("保存要在主路径", mainPath.contains("btn_cloud_settings_save"));
        assertFalse("连接方式不该出现在主路径里", mainPath.contains("btn_cloud_settings_https"));
        assertFalse("起始目录不该出现在主路径里", mainPath.contains("et_cloud_settings_root"));
    }

    // ---------------- 3. 展开之后真的能填 ----------------

    @Test
    public void expandingTheGroupIsBoundAndRebuildsTheFocusChain() {
        assertTrue("必须有展开 / 收起动作", page.contains("setAdvancedExpanded("));
        assertTrue("按钮点击要落到展开动作上", page.contains("setAdvancedExpanded(!advancedExpanded)"));
        assertTrue("展开后三段必须变 VISIBLE", page.contains("VISIBLE : GONE"));
        assertTrue("展开后必须重接焦点链，否则方向键进不去高级区",
                page.contains("bindFocusChain();"));
    }

    /** 折叠按钮本身必须可聚焦（它是方向键走到高级区的唯一入口）。 */
    @Test
    public void theCollapseToggleIsARealFocusableButton() {
        int start = layout.indexOf("android:id=\"@+id/btn_cloud_settings_advanced\"");
        assertTrue(start >= 0);
        int tagStart = layout.lastIndexOf("<Button", start);
        String tag = layout.substring(tagStart, layout.indexOf("/>", start));
        assertTrue("折叠入口必须是 Button（天然可聚焦），不是一段文字",
                layout.substring(tagStart, tagStart + 8).contains("<Button"));
        assertTrue("必须够高，方向键停得上去", tag.contains("\"48dp\""));
    }

    // ---------------- 4. 术语白话 ----------------

    @Test
    public void protocolIsCalledConnectionMethodEverywhere() {
        assertFalse("「协议」这个词不该再出现在云盘页的任何一句文案里",
                strings.contains("协议用下面两枚按钮"));
        assertTrue("连接方式保留", strings.contains("name=\"cloud_settings_scheme_label\">连接方式<"));
    }

    @Test
    public void selfSignedCertificateIsExplainedInsteadOfNamedOnly() {
        assertTrue("自签证书必须被解释成人话",
                strings.contains("自己给自己签的凭证"));
        assertTrue("还要说清遇到它怎么办",
                strings.contains("改成「不加密（http）」即可"));
        // 「自签证书」只允许出现在高级区的解释里，主路径不该出现
        int note = strings.indexOf("name=\"cloud_settings_cert_note\"");
        assertTrue(note >= 0);
        int schemeHint = strings.indexOf("name=\"cloud_settings_scheme_hint\"");
        String mainCopy = strings.substring(schemeHint, note);
        assertFalse("主路径的连接方式说明里不该出现「自签证书」这个术语",
                mainCopy.contains("自签证书"));
    }

    // ---------------- 5. 音频缓存区 ----------------

    @Test
    public void cacheSectionIsVisibleBetweenAccountAndAdvanced() {
        int cacheStart = layout.indexOf("android:id=\"@+id/cloud_settings_section_cache\"");
        int accountStart = layout.indexOf("android:id=\"@+id/cloud_settings_section_account\"");
        int accountEnd = layout.indexOf("</LinearLayout>", accountStart);
        int advancedButton = layout.indexOf("android:id=\"@+id/btn_cloud_settings_advanced\"");
        assertTrue("音频缓存段必须存在", cacheStart >= 0);
        assertTrue("音频缓存放在账号之后，不打乱地址与账号顺序", cacheStart > accountEnd);
        assertTrue("音频缓存放高级折叠按钮之前，不用展开高级也能看见",
                cacheStart < advancedButton);
        int cacheTagEnd = layout.indexOf(">", cacheStart);
        String cacheTag = layout.substring(layout.lastIndexOf("<LinearLayout", cacheStart),
                cacheTagEnd);
        assertFalse("音频缓存段常显，不默认 gone", cacheTag.contains("visibility=\"gone\""));
    }

    @Test
    public void cacheLimitChoicesUseFiveSmallButtonsNotRadioOrSwitch() {
        String section = cacheSectionXml();
        String code = withoutComments(section);
        String[] ids = {"0", "100", "200", "500", "1024"};
        int lastPos = -1;
        for (String mb : ids) {
            String id = "@+id/btn_cloud_settings_cache_limit_" + mb;
            int pos = code.indexOf(id);
            assertTrue("缺少档位按钮 " + id, pos >= 0);
            assertTrue("五个档位按钮必须按数值从小到大排", pos > lastPos);
            lastPos = pos;
            String tag = buttonTagContaining(code, id);
            assertTrue("档位按钮沿用 Button.Small", tag.contains("@style/Button.Small"));
            assertTrue("档位按钮 48dp 高，方向键停得稳", tag.contains("\"48dp\""));
            assertTrue("文案走 strings.xml", tag.contains("@string/cloud_settings_cache_limit_" + mb));
        }
        assertFalse("不引 RadioGroup", code.contains("RadioGroup"));
        assertFalse("不引 Switch", code.contains("Switch"));
        assertFalse("布局不内联中文", code.matches("(?s).*[\\u4e00-\\u9fff].*"));
    }

    @Test
    public void clearButtonUsageAndStatusLinesArePresent() {
        String section = withoutComments(cacheSectionXml());
        String clearTag = buttonTagContaining(section,
                "@+id/btn_cloud_settings_cache_clear");
        assertTrue("清空按钮沿用 Button.Small", clearTag.contains("@style/Button.Small"));
        assertTrue(clearTag.contains("@string/cloud_settings_cache_clear"));
        assertTrue("显示当前占用", section.contains("@+id/tv_cloud_settings_cache_usage"));
        assertTrue("有一行缓存状态提示", section.contains("@+id/tv_cloud_settings_cache_status"));
        assertTrue(strings.contains("<string name=\"cloud_settings_cache_title\">音频缓存</string>"));
        assertTrue(strings.contains("<string name=\"cloud_settings_cache_clear\">清空缓存</string>"));
    }

    @Test
    public void cacheControllerUsesPublicCloudApisAndShutsDownWorker() {
        assertTrue("上限走 saveCacheLimit", cachePanel.contains("store.saveCacheLimit("));
        assertTrue("初值读 load().cacheLimitMb", cachePanel.contains("store.load().cacheLimitMb"));
        assertTrue("档位取 CACHE_LIMIT_CHOICES_MB",
                cachePanel.contains("CloudConfig.CACHE_LIMIT_CHOICES_MB"));
        assertTrue("占用走 CloudFileCache.totalBytes()", cachePanel.contains("cache.totalBytes()"));
        assertTrue("清空走 CloudFileCache.clear()", cachePanel.contains("cache.clear()"));
        assertTrue("目录经 CloudFileCache.create 构造",
                cachePanel.contains("CloudFileCache.create("));
        assertFalse("不直接碰 SharedPreferences",
                cachePanel.contains("SharedPreferences") || page.contains("SharedPreferences"));
        assertFalse("不 import music 源码", cachePanel.contains("launcher.music"));
        assertTrue("切档按钮接了 LEFT/RIGHT", cachePanel.contains("setNextFocusLeftId(")
                && cachePanel.contains("setNextFocusRightId("));
        assertTrue("主线程回写带票据与销毁闸",
                cachePanel.contains("tickets.valid(ticket, detached)"));
        assertTrue("销毁时停掉后台线程池", cachePanel.contains("cacheWorker.shutdownNow()"));
        assertTrue("页面销毁调 cachePanel.detach()", page.contains("cachePanel.detach()"));
        assertTrue("日夜切档刷缓存按钮选中态", page.contains("cachePanel.paint("));
        assertTrue("仍走 FocusChain.link 接纵向链", page.contains("FocusChain.link("));
    }

    // ---------------- 工具 ----------------

    /**
     * 取出「音频缓存」段的布局片段（已剥掉 XML 注释）。
     *
     * <p>剥注释是必须的：这一段的下界落在「高级」按钮 id 上，而紧挨着它的
     * 那段中文注释属于高级区、不属于缓存区。不剥就会把高级区的注释算进缓存段，
     * 拿「布局不内联中文」判它违规——判的是别人的注释，不是这一段的属性。
     */
    private String cacheSectionXml() {
        int start = layout.indexOf("android:id=\"@+id/cloud_settings_section_cache\"");
        assertTrue(start >= 0);
        int tagStart = layout.lastIndexOf("<LinearLayout", start);
        int end = layout.indexOf("android:id=\"@+id/btn_cloud_settings_advanced\"", start);
        assertTrue(end > tagStart);
        return withoutXmlComments(layout.substring(tagStart, end));
    }

    private static String withoutXmlComments(String source) {
        return source.replaceAll("(?s)<!--.*?-->", "");
    }

    private static String buttonTagContaining(String text, String id) {
        int pos = text.indexOf(id);
        assertTrue("找不到 " + id, pos >= 0);
        int tagStart = text.lastIndexOf("<Button", pos);
        int tagEnd = text.indexOf("/>", pos);
        assertTrue(tagStart >= 0 && tagEnd > tagStart);
        return text.substring(tagStart, tagEnd + 2);
    }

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
