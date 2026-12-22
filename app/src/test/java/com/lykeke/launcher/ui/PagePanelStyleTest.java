package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.R;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/**
 *
 * <p>派单要求：五个页读到的圆角 / 间距 / 透明度<b>全部相等</b>，锁住
 * 「{@link PagePanelStyle} 是唯一来源」。JVM 上拿不到真的 {@code Resources}，
 * 也就 new 不出 View，所以核对分三层，逐层逼近真机口径：</p>
 *
 * <ol>
 *   <li><b>资源层</b>——直接解析 {@code res/values/dimens.xml}，确认
 *       {@code card_radius} / {@code card_padding} / {@code card_spacing} /
 *       {@code page_inset} / {@code page_inset_vertical} / {@code page_row_height}
 *       / {@code page_row_gap} 各只定义一次，且与 {@link PagePanelStyle} 的取数方法一一对应；</li>
 *   <li><b>取数层</b>——{@link PagePanelStyle} 的每个方法都只认一个资源名，
 *       没有第二个来源；无 Resources 时全部返回 0 而不是抛异常；</li>
 *   <li><b>页面层</b>——五个页的布局文件里<b>不再出现</b> {@code 14dp} 面板内边距、
 *       {@code @drawable/card} 面板底、{@code 10dp} 段间距这些写死的数字，
 *       而是由代码按 {@code PagePanelStyle} 刷上去。</li>
 * </ol>
 *
 * <p>第 3 层是这轮最容易回退的地方：下次有人「顺手加个 android:padding="14dp"」，
 * 这条断言会立刻红。</p>
 */
public class PagePanelStyleTest {

    private static final String DIMENS = "app/src/main/res/values/dimens.xml";
    private static final String LAYOUT_DIR = "app/src/main/res/layout/";

    /** 五个全屏页的布局文件与页内必须存在的分段 id（证明那页确实按段套规格）。 */
    private static final String[][] PAGES = {
            {"page_about.xml", "about_section_version", "about_section_licenses"},
            {"page_daynight.xml", "daynight_section_mode", "daynight_section_time"},
            {"page_hud_settings.xml", "hud_settings_section_channel", "hud_settings_section_auto"},
            {"page_key_capture.xml", "key_capture_section_hint", "key_capture_section_records"},
            {"page_lan_transfer.xml", "lan_section_switch", "lan_section_files"},
    };

    // ---------------- 第 1 层：资源只定义一次 ----------------

    @Test
    public void everyPanelDimensionIsDeclaredExactlyOnce() throws Exception {
        String dimens = read(DIMENS);
        for (String name : new String[]{"card_radius", "card_padding", "card_spacing",
                "page_inset", "page_inset_vertical", "page_row_height", "page_row_gap"}) {
            int count = countOccurrences(dimens, "name=\"" + name + "\"");
            assertEquals(name + " 必须且只能定义一次（多一份就多一个真相）", 1, count);
        }
    }

    @Test
    public void everyPanelDimensionIsReadByPagePanelStyle() throws Exception {
        String style = read("app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java");
        // card_radius 不在其中：圆角由 bg_page_panel_*.xml 的 @dimen/card_radius 直接决定，
        // PagePanelStyle 只返回那张 drawable，不再另设一个 Java 取数出口（否则就是第二份来源）。
        for (String name : new String[]{"card_padding", "card_spacing",
                "page_inset", "page_inset_vertical", "page_row_height", "page_row_gap"}) {
            assertTrue("PagePanelStyle 必须读 " + name,
                    style.contains("R.dimen." + name));
        }
    }

    // ---------------- 第 2 层：取数方法单一来源 ----------------

    @Test
    public void nullResourcesDegradesToZeroInsteadOfThrowing() {
        assertEquals(0, PagePanelStyle.panelPaddingPx(null));
        assertEquals(0, PagePanelStyle.sectionGapPx(null));
        assertEquals(0, PagePanelStyle.pageInsetHorizontalPx(null));
        assertEquals(0, PagePanelStyle.pageInsetVerticalPx(null));
        assertEquals(0, PagePanelStyle.rowHeightPx(null));
        assertEquals(0, PagePanelStyle.rowGapPx(null));
        assertEquals(0f, PagePanelStyle.panelAlpha(null), 0.0001f);
    }

    @Test
    public void dayAndNightBackgroundsAreTwoDistinctResources() {
        int day = PagePanelStyle.panelBackgroundRes(false);
        int night = PagePanelStyle.panelBackgroundRes(true);
        assertEquals("日间档", R.drawable.bg_page_panel_day, day);
        assertEquals("夜间档", R.drawable.bg_page_panel_night, night);
        assertTrue("两档必须是两个不同的 drawable，不能拿同一张图充数", day != night);
    }

    @Test
    public void applyMethodsTolerateNullViews() {
        PagePanelStyle.applyPanel(null, false);              // 不抛即通过
        PagePanelStyle.applySection(null, true, false);
        PagePanelStyle.applySectionGap(null, false);
        PagePanelStyle.applyPageInset(null);
    }

    @Test
    public void nightModeJudgementMatchesTheSharedDayNightHelper() {
        assertFalse("日间档", PagePanelStyle.isNightMode(0));
        assertTrue("夜间档", PagePanelStyle.isNightMode(1));
        assertFalse("未判定按日间处理", PagePanelStyle.isNightMode(-1));
    }

    // ---------------- 第 3 层：五个页的布局不再写死版面数字 ----------------

    @Test
    public void everyFullScreenPageHasItsSectionIds() throws Exception {
        for (String[] page : PAGES) {
            Document doc = parse(LAYOUT_DIR + page[0]);
            for (int i = 1; i < page.length; i++) {
                assertNotNull(page[0] + " 缺少分段 id：" + page[i],
                        idOf(doc, page[i]));
            }
        }
    }

    @Test
    public void everyFullScreenPageLetsPagePanelStyleOwnThePanelLook() throws Exception {
        List<String> offenders = new ArrayList<String>();
        for (String[] page : PAGES) {
            Document doc = parse(LAYOUT_DIR + page[0]);
            NodeList all = doc.getElementsByTagName("*");
            for (int i = 0; i < all.getLength(); i++) {
                Element el = (Element) all.item(i);
                String id = el.getAttribute("android:id");
                if (id == null || !isSectionId(id, page)) {
                    continue;
                }
                // 段落容器不许自带背景与内边距：那两样只有 PagePanelStyle 能决定
                if (!el.getAttribute("android:background").isEmpty()) {
                    offenders.add(page[0] + " / " + id + " 写死了 background");
                }
                if (!el.getAttribute("android:padding").isEmpty()) {
                    offenders.add(page[0] + " / " + id + " 写死了 padding");
                }
                if (!el.getAttribute("android:layout_marginTop").isEmpty()) {
                    offenders.add(page[0] + " / " + id + " 写死了 layout_marginTop");
                }
            }
        }
        if (!offenders.isEmpty()) {
            fail("段落版面必须由 PagePanelStyle 统一刷，页内不许写死：\n"
                    + join(offenders));
        }
    }

    @Test
    public void everyFullScreenPageDropsTheRootPadding() throws Exception {
        for (String[] page : PAGES) {
            Document doc = parse(LAYOUT_DIR + page[0]);
            Element root = doc.getDocumentElement();
            for (String attr : new String[]{"android:paddingLeft", "android:paddingRight",
                    "android:paddingTop", "android:paddingBottom", "android:padding"}) {
                assertTrue(page[0] + " 根容器还写死了 " + attr
                                + "，页边距只能来自 PagePanelStyle.pageInset*",
                        root.getAttribute(attr).isEmpty());
            }
        }
    }

    @Test
    public void everyFullScreenPageAppliesTheStyleFromCode() throws Exception {
        String[] sources = {
                "app/src/main/java/com/lykeke/launcher/ui/AboutPage.java",
                "app/src/main/java/com/lykeke/launcher/ui/DayNightSettingsPage.java",
                "app/src/main/java/com/lykeke/launcher/ui/HudSettingsPage.java",
                "app/src/main/java/com/lykeke/launcher/ui/KeyCapturePage.java",
                "app/src/main/java/com/lykeke/launcher/desktop/LanTransferPageView.java",
        };
        for (String source : sources) {
            String code = read(source);
            assertTrue(source + " 必须调 PagePanelStyle.applyPageInset",
                    code.contains("PagePanelStyle.applyPageInset("));
            assertTrue(source + " 必须调 PagePanelStyle.applySection",
                    code.contains("PagePanelStyle.applySection("));
        }
    }

    // ---------------- 工具 ----------------

    /** {@code @+id/xxx} 是否属于这一页声明的分段 id。 */
    private static boolean isSectionId(String rawId, String[] page) {
        for (int i = 1; i < page.length; i++) {
            if (rawId.endsWith("/" + page[i])) {
                return true;
            }
        }
        return false;
    }

    private static Element idOf(Document doc, String id) {
        NodeList all = doc.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element el = (Element) all.item(i);
            if (el.getAttribute("android:id").endsWith("/" + id)) {
                return el;
            }
        }
        return null;
    }

    private static Document parse(String relativePath) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(file(relativePath));
    }

    private static File file(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        fail("找不到 " + relativePath + "，当前目录 " + new File(".").getAbsolutePath());
        return direct;
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private static String join(List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String item : items) {
            sb.append("  · ").append(item).append('\n');
        }
        return sb.toString();
    }
}
