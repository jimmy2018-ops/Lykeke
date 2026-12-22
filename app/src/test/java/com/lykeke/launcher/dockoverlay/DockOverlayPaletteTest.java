package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 *
 * <p><b>为什么要测映射</b>：早期迭代把行内文字写死成夜间令牌，底却按日夜档画，
 * 于是白天档浅字压浅底。映射错一格不会报错，只会在车机上「看不清」——只能靠单测钉住。
 *
 * <p><b>为什么要测对比度</b>：映射对了还不够，换一个令牌也可能把正文档压到读不出来。
 * 这里按 colors.xml 的真实色值算 WCAG 2.x 对比度，口径与 {@code ui/TextContrastTest}
 * 同一算法（相对亮度 → 对比度比），底取该档底的<b>最坏可能落色</b>：
 * 日间取纯白（{@code card_bg_light_alpha} 是 #E6FFFFFF，压在白壁纸上就是白），
 * 夜间取纯黑（{@code card_bg_night_alpha} 是 #E61A202C，压黑壁纸趋近纯黑）。
 *
 * <p><b>还钉住「渲染路径现读」</b>：{@code DockOverlayWindow} 必须在 {@code attach()} 与
 * {@code render()} 都会走到的那一处读 {@code PageNightMode.isNight()}，否则切档后
 */
public class DockOverlayPaletteTest {

    private static final String COLORS_XML = "app/src/main/res/values/colors.xml";
    private static final String WINDOW_JAVA =
            "app/src/main/java/com/lykeke/launcher/dockoverlay/DockOverlayWindow.java";
    private static final String ROW_JAVA =
            "app/src/main/java/com/lykeke/launcher/dockoverlay/DockOverlayRow.java";
    private static final String CLIMATE_VIEW_JAVA =
            "app/src/main/java/com/lykeke/launcher/dockoverlay/DockOverlayClimateView.java";
    private static final String SETTINGS_PAGE_JAVA =
            "app/src/main/java/com/lykeke/launcher/dockoverlay/DockOverlaySettingsPage.java";

    /** 正文门槛（WCAG 2.x AA）。 */
    private static final double BODY = 4.5;

    // ---------------- 1. 三档日夜各选对令牌 ----------------

    @Test
    public void dayPicksTheLightTokens() {
        assertEquals("日间主文字压浅底，必须用深色的 text_primary_light",
                R.color.text_primary_light, DockOverlayPalette.textRes(false));
        assertEquals("日间次文字用 text_secondary_light",
                R.color.text_secondary_light, DockOverlayPalette.secondaryRes(false));
        assertEquals("日间分隔线用 bg_card_stroke_light",
                R.color.bg_card_stroke_light, DockOverlayPalette.dividerRes(false));
    }

    @Test
    public void nightPicksTheDarkTokens() {
        assertEquals("夜间必须与早期迭代像素级一致，仍是 fg_night",
                R.color.fg_night, DockOverlayPalette.textRes(true));
        assertEquals("夜间次文字仍是 fg_secondary_night",
                R.color.fg_secondary_night, DockOverlayPalette.secondaryRes(true));
        assertEquals("夜间分隔线仍是 dock_divider",
                R.color.dock_divider, DockOverlayPalette.dividerRes(true));
    }

    /** 三档各自的日夜两项必须是不同令牌，否则「换档」在某一格上根本没发生。 */
    @Test
    public void everyTokenDiffersBetweenDayAndNight() {
        assertTrue(DockOverlayPalette.textRes(false) != DockOverlayPalette.textRes(true));
        assertTrue(DockOverlayPalette.secondaryRes(false) != DockOverlayPalette.secondaryRes(true));
        assertTrue(DockOverlayPalette.dividerRes(false) != DockOverlayPalette.dividerRes(true));
    }

    /** 主 / 次两档不能同值：同值会让「主次」塌成一层，也说明有人复制了上一行。 */
    @Test
    public void primaryAndSecondaryAreDifferentInBothModes() {
        assertTrue(DockOverlayPalette.textRes(false) != DockOverlayPalette.secondaryRes(false));
        assertTrue(DockOverlayPalette.textRes(true) != DockOverlayPalette.secondaryRes(true));
    }

    // ---------------- 2. WCAG 对比度（底取该档最坏落色） ----------------

    /**
     * 日间：主 / 次文字压纯白底都 ≥4.5:1。
     *
     * <p>白色是日间档的最坏底——{@code card_bg_light_alpha} 本身是 #E6FFFFFF，
     * 压在任何壁纸上的合成结果只会比纯白更暗一点点，纯白是最保守的那一端。
     */
    @Test
    public void dayTextPassesOnWhite() throws Exception {
        Map<String, Integer> c = palette();
        assertAtLeast(c, DAY_TEXT, 0xFFFFFF, BODY);
        assertAtLeast(c, DAY_SECONDARY, 0xFFFFFF, BODY);
        assertAtLeast(c, DAY_DIVIDER, 0xFFFFFF, 1.0);   // 隔线是装饰：只要在白底上看得见
    }

    /** 夜间：主 / 次文字压纯黑底都 ≥4.5:1（{@code card_bg_night_alpha} 压黑壁纸即趋近纯黑）。 */
    @Test
    public void nightTextPassesOnBlack() throws Exception {
        Map<String, Integer> c = palette();
        assertAtLeast(c, NIGHT_TEXT, 0x000000, BODY);
        assertAtLeast(c, NIGHT_SECONDARY, 0x000000, BODY);
        assertAtLeast(c, NIGHT_DIVIDER, 0x000000, 1.0);
    }

    /**
     * 这条把问题本身钉死在单测里：夜间那对深底浅字压在<b>日间</b>近白底上一定不够。
     *
     * <p>如果哪天有人把日间映射改回 {@code fg_night}，`dayPicksTheLightTokens` 会先红；
     * 本条则说明「为什么必须红」，而不是可以顺手放宽的门槛。
     */
    @Test
    public void nightTokensWouldFailOnTheDaySurface() throws Exception {
        Map<String, Integer> c = palette();
        assertTrue("这正是不许在日间档继续用 fg_night 的理由",
                contrast(rgb(c.get(NIGHT_TEXT)), 0xFFFFFF) < BODY);
        assertTrue("次文字同理",
                contrast(rgb(c.get(NIGHT_SECONDARY)), 0xFFFFFF) < BODY);
    }

    // ---------------- 3. 渲染路径现读日夜档（静态守卫） ----------------

    /**
     * 切档必须不重开窗口就生效。
     *
     * <p>判据是源码形状：{@code DockOverlayWindow#applyCurrentStyle()} 里必须现读
     * {@code PageNightMode.isNight()} 并调 {@code row.applyNight(...)}，而这个方法
     * 在 {@code attach()} 与 {@code render()} 两处都被调用。禁止在构造里读一次了事。
     */
    @Test
    public void windowRereadsNightModeOnEveryRenderPath() throws Exception {
        String source = read(WINDOW_JAVA);
        String applyCurrentStyle = methodBody(source, "private void applyCurrentStyle()");
        assertTrue("applyCurrentStyle 必须现读 PageNightMode.isNight()",
                applyCurrentStyle.contains("PageNightMode.isNight()"));
        assertTrue("applyCurrentStyle 必须把档位传给行视图",
                applyCurrentStyle.contains("row.applyNight("));

        String attach = methodBody(source, "public boolean attach()");
        assertTrue("挂窗路径必须先按当前档画好", attach.contains("applyCurrentStyle()"));
        String render = methodBody(source, "public void render(boolean expanded)");
        assertTrue("重画路径必须重读档位", render.contains("applyCurrentStyle()"));

        String constructor = methodBody(source, "DockOverlayWindow(Context context");
        assertTrue("构造里不许缓存日夜档（切档会不生效）",
                !constructor.contains("PageNightMode"));
    }

    /** 行视图必须真的把「时间 / 播放 / 应用名 / 三格读数 / 隔线」都换一遍。 */
    @Test
    public void rowAppliesNightToEveryTextAndDivider() throws Exception {
        String applyNight = methodBody(read(ROW_JAVA), "void applyNight(boolean night)");
        for (String field : new String[]{"timeView", "mediaView", "mediaIdle", "slotLabels",
                "dividers", "climateView"}) {
            assertTrue("applyNight 漏了 " + field, applyNight.contains(field));
        }
    }

    /** 行与读数段都不许再写死夜间令牌——写死一处就等于白天档漏一处。 */
    @Test
    public void rowAndClimateViewNoLongerHardcodeNightTokens() throws Exception {
        for (String path : new String[]{ROW_JAVA, CLIMATE_VIEW_JAVA}) {
            String source = read(path);
            assertTrue(path + " 仍在写死 fg_night", !source.contains("R.color.fg_night"));
            assertTrue(path + " 仍在写死 fg_secondary_night",
                    !source.contains("R.color.fg_secondary_night"));
            assertTrue(path + " 仍在写死 dock_divider", !source.contains("R.color.dock_divider"));
        }
        String climateApplyNight =
                methodBody(read(CLIMATE_VIEW_JAVA), "void applyNight(boolean night)");
        assertTrue("三格读数必须跟着换色", climateApplyNight.contains("cells[i].setTextColor"));
        assertTrue("读数段自带那条隔线必须跟着换色",
                climateApplyNight.contains("divider.setBackgroundColor"));
    }

    /**
     *
     * <p><b>为什么单独钉这一条</b>：{@code DockOverlaySettingsPage} 用的是与悬浮窗
     * <b>同一个</b> {@link DockOverlayRow}，但它的底由自己的
     * {@code previewPlate.applyStyle(current, night)} 按档画——两条取色路径互不相干。
     * 日间档打开设置页，预览段仍是浅字压近白底（实测对比度 1.19:1）。
     * 这类「同一个视图类、两个宿主、只补了一个」的缺陷只能靠源码形状钉住。
     */
    @Test
    public void settingsPagePreviewAppliesNightToo() throws Exception {
        String source = read(SETTINGS_PAGE_JAVA);
        String bindPreview = methodBody(source, "private void bindPreviewSlots(List<AppItem> slots)");
        assertTrue("预览行建好后必须按当前档换色，否则日间档是浅字压浅底",
                bindPreview.contains("previewRow.applyNight(night)"));
        assertTrue("预览行必须真的挂进预览底板",
                bindPreview.contains("previewPlate.addView(previewRow"));

        // 字与底必须是同一个值：renderStyles 里给底的 night 就是本类字段 night，
        // 预览行拿到的也必须是这一个，不许另读一次 PageNightMode。
        String renderStyles = methodBody(source, "private void renderStyles()");
        assertTrue("底按 night 画", renderStyles.contains("previewPlate.applyStyle(current, night)"));
        assertTrue("构造里的档位字段必须来自 PageNightMode",
                source.contains("this.night = PageNightMode.isNight()"));
        // 只认「真调用」，不认注释里提到的类名：注释里写「不另读一次 PageNightMode」是允许的。
        assertTrue("bindPreviewSlots 不许自己再读一次 PageNightMode.isNight()（会与底不同档）",
                !bindPreview.contains("PageNightMode.isNight()"));

        assertTrue("设置页预览不许绑 climate（早期迭代裁决：预览只放应用槽位 / 时间 / 播放）",
                !source.contains("bindClimate"));
    }

    // ---------------- 断言工具 ----------------

    private static void assertAtLeast(Map<String, Integer> c, String token, int backdrop,
                                      double min) {
        double ratio = contrast(rgb(c.get(token)), backdrop);
        assertTrue(String.format("%s 对底 #%06X 只有 %.2f:1，低于 %.1f:1",
                token, backdrop & 0xFFFFFF, ratio, min), ratio >= min);
    }

    // ---------------- WCAG 公式（与 ui/TextContrastTest 同一算法） ----------------

    private static int rgb(int argb) {
        return argb & 0xFFFFFF;
    }

    private static double contrast(int a, int b) {
        double la = luminance((a >> 16) & 0xFF, (a >> 8) & 0xFF, a & 0xFF);
        double lb = luminance((b >> 16) & 0xFF, (b >> 8) & 0xFF, b & 0xFF);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int r, int g, int b) {
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    // ---------------- 读 colors.xml / 源码 ----------------

    private static final String DAY_TEXT = "text_primary_light";
    private static final String DAY_SECONDARY = "text_secondary_light";
    private static final String DAY_DIVIDER = "bg_card_stroke_light";
    private static final String NIGHT_TEXT = "fg_night";
    private static final String NIGHT_SECONDARY = "fg_secondary_night";
    private static final String NIGHT_DIVIDER = "dock_divider";

    private static Map<String, Integer> palette() throws IOException {
        Document doc = parse();
        NodeList list = doc.getElementsByTagName("color");
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < list.getLength(); i++) {
            Element el = (Element) list.item(i);
            out.put(el.getAttribute("name"), parseArgb(el.getTextContent().trim()));
        }
        return out;
    }

    private static int parseArgb(String text) {
        String hex = text.startsWith("#") ? text.substring(1) : text;
        if (hex.length() == 6) {
            hex = "FF" + hex;
        }
        return (int) Long.parseLong(hex, 16);
    }

    private static Document parse() throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            return factory.newDocumentBuilder().parse(file(COLORS_XML));
        } catch (Exception e) {
            throw new AssertionError("解析 " + COLORS_XML + " 失败：" + e, e);
        }
    }

    /** 切出某个方法（或构造器）的源码体：从签名到第一个顶格 {@code }}。 */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue("源码里找不到 " + signature, start >= 0);
        int end = source.indexOf("\n    }", start);
        assertTrue("方法没闭合：" + signature, end > start);
        return source.substring(start, end);
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    /** 相对仓库根的路径；Gradle 的测试工作目录是模块目录，两种都试一次。 */
    private static File file(String relativePath) {
        List<File> candidates = new ArrayList<File>();
        candidates.add(new File(relativePath));
        candidates.add(new File("..", relativePath));
        for (File candidate : candidates) {
            if (candidate.isFile()) {
                return candidate;
            }
        }
        throw new AssertionError("找不到 " + relativePath);
    }
}
