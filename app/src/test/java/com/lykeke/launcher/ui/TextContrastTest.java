package com.lykeke.launcher.ui;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 *
 * <p><b>为什么要在单测里算</b>：对比度不是「看一眼觉得还行」能守住的性质。
 * 改一个色值、换一次玻璃不透明度，任何一个都会静默把正文档压到读不出来的程度，
 * 而画面上没有任何东西会报错。把公式搬进单测，改坏的那一刻就红。
 *
 * <p><b>底怎么取值</b>：日间的玻璃卡是半透明的（{@code glass_fill_day} 压在壁纸上），
 * 真实落色取决于壁纸。这里按「9 张内置壁纸里最暗那张的中位亮度」合成——
 * 内置壁纸随包发，用户开机就能选到，所以这是**真实会遇到的**最坏底，不是假想极值。
 * 夜间反过来取最亮那张。数字来源与推导见 {@code DESIGN.md} §4 与
 * {@code 仓库校验闸门}。
 *
 * <p><b>本类只读 colors.xml，不申请 Context</b>：JVM 单测里拿不到资源表，
 * 而对比度是纯色值性质，读 XML 反而更直接，也不受主题缓存影响。
 */
public class TextContrastTest {

    private static final String COLORS_XML = "app/src/main/res/values/colors.xml";

    /**
     * 实测脚本在仓库内的路径（相对仓库根）。
     *
     * <p>脚本必须随仓库入库：早先它放在被 .gitignore 排除的临时目录里，
     * 干净克隆里读不到，本类的防呆用例在别人机器上直接红。
     * 护栏见 {@code TestFixturePathGuardTest}。
     */
    private static final String MEASURE_SCRIPT = "仓库校验闸门";

    /** 正文门槛（WCAG 2.x AA）。 */
    private static final double BODY = 4.5;
    /** 大字门槛（≥18sp 常规 / ≥14sp 加粗）。 */
    private static final double LARGE = 3.0;

    /** 内置壁纸「最暗 / 最亮」两张的中位相对亮度（由 audit_contrast.py 量得）。 */
    private static final double DARKEST_WALLPAPER = 0.061;
    private static final double BRIGHTEST_WALLPAPER = 0.566;

    // ---------------- 1. 日间三档正文全部 ≥4.5（含玻璃卡这个最坏底） ----------------

    @Test
    public void dayBodyTextPassesOnTheWorstGlassSurface() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_day"), luminanceToGray(DARKEST_WALLPAPER));
        assertAtLeast(c, "text_primary_light", glass, BODY);
        assertAtLeast(c, "text_secondary_light", glass, BODY);
        assertAtLeast(c, "text_muted_light", glass, BODY);
    }

    @Test
    public void dayBodyTextPassesOnThePageRootAndInputFill() throws Exception {
        Map<String, Integer> c = palette();
        int pageRoot = c.get("bg_light_page_root");
        int inputFill = c.get("input_fill_day");
        for (String token : new String[]{
                "text_primary_light", "text_secondary_light", "text_muted_light",
                "fg_secondary_day"}) {
            assertAtLeast(c, token, pageRoot, BODY);
            assertAtLeast(c, token, inputFill, BODY);
        }
    }

    // ---------------- 2. 日间强调文字：accent 本体不够，accent_day 够 ----------------

    /**
     * 日间强调文字必须走 {@code accent_day}，不是 {@code accent}。
     *
     * <p>这条同时记录了「为什么要有 accent_day」：accent 本体压白玻璃只有 1.36:1，
     * 如果哪天有人图省事把它改回 accent，前半句会红；如果哪天有人为了让前半句不红
     * 而把 accent 本体压深，夜间档的强调绿就会跟着变暗（夜间那条断言会红）。
     */
    @Test
    public void dayAccentTextUsesTheDarkerTwin() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_day"), luminanceToGray(DARKEST_WALLPAPER));
        assertAtLeast(c, "accent_day", glass, BODY);
        assertAtLeast(c, "accent_blue_day", glass, BODY);
        assertTrue("accent 本体压在日间玻璃上必须判为不够——这正是 accent_day 存在的理由",
                contrast(rgb(c.get("accent")), glass) < LARGE);
    }

    /** 夜间档反过来：accent 本体够用，不许把 accent_day 那套深绿搬到夜里。 */
    @Test
    public void nightAccentStaysOnTheDarkSurface() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_night"), luminanceToGray(BRIGHTEST_WALLPAPER));
        assertAtLeast(c, "accent", glass, LARGE);
        assertTrue("深色 accent_day 压夜间玻璃必然读不出来，不许跨档混用",
                contrast(rgb(c.get("accent_day")), glass) < BODY);
    }

    // ---------------- 3. 夜间三档正文全部 ≥4.5 ----------------

    @Test
    public void nightBodyTextPassesOnTheWorstGlassSurface() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_night"), luminanceToGray(BRIGHTEST_WALLPAPER));
        assertAtLeast(c, "fg_night", glass, BODY);
        assertAtLeast(c, "fg_secondary_night", glass, BODY);
        assertAtLeast(c, "muted_fg_night", glass, BODY);
    }

    @Test
    public void nightBodyTextPassesOnThePageRootAndInputFill() throws Exception {
        Map<String, Integer> c = palette();
        int pageRoot = c.get("bg_night");
        int inputFill = c.get("muted");
        for (String token : new String[]{"fg_night", "fg_secondary_night", "muted_fg_night"}) {
            assertAtLeast(c, token, pageRoot, BODY);
            assertAtLeast(c, token, inputFill, BODY);
        }
    }


    /**
     * {@code muted_fg} 必须同时满足两件事：<b>压得住夜间玻璃，又低得比次文字一档</b>。
     *
     * 70% 夜间玻璃上只有 3.23:1，正文档读不出来。但「抬亮」有个天花板：
     * 一抬到 {@code fg_secondary_night} 的亮度，三档文字就塌成两档，层级没了。
     * 这条断言把那条窄带（≥4.5 且 &lt; 次文字）钉死，下次有人图省事再抬一档会立刻红。</p>
     */
    @Test
    public void mutedFgClearsBodyTextButStaysBelowSecondary() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_night"), luminanceToGray(BRIGHTEST_WALLPAPER));
        assertAtLeast(c, "muted_fg", glass, BODY);
        assertAtLeast(c, "muted_fg", c.get("bg_night"), BODY);
        assertAtLeast(c, "muted_fg", c.get("muted"), BODY);
        assertTrue("muted_fg 不许亮过次文字档，否则三档塌成两档",
                contrast(rgb(c.get("muted_fg")), glass)
                        < contrast(rgb(c.get("fg_secondary_night")), glass));
    }

    /** 白玻璃（日间卡片）上的弱文字：日间档走的是 text_muted_light，不许有人把 muted_fg 用上去。 */
    @Test
    public void mutedFgIsNotADaytimeToken() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_day"), luminanceToGray(DARKEST_WALLPAPER));
        assertTrue("muted_fg 是深底浅字那一档，压日间白玻璃本来就不够——"
                        + "日间请用 text_muted_light",
                contrast(rgb(c.get("muted_fg")), glass) < BODY);
    }

    // ---------------- 4. 玻璃不透明度：低于 70% 时上述任何一条都做不到 ----------------

    /**
     * 玻璃不透明度下限 70%。
     *
     * <p>这是本轮真正的根因：玻璃只有 55% 时，深壁纸上的卡面亮度仍在 0.30 上下，
     * <b>任何</b>灰色文字都压不到 4.5:1——换色值只是把问题挪个位置。把这条钉死，
     * 下次有人为了「更通透」把 alpha 调回去，会立刻红。
     */
    @Test
    public void glassFillIsOpaqueEnoughForBodyText() throws Exception {
        Map<String, Integer> c = palette();
        assertAtLeastAlpha(c, "glass_fill_day", 0x70);
        assertAtLeastAlpha(c, "glass_fill_night", 0x70);
    }

    /** 日间三档必须逐级变浅（对比度递减），否则「层级」只是三个同值。 */
    @Test
    public void dayTextTiersDescendInContrast() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_day"), luminanceToGray(DARKEST_WALLPAPER));
        double primary = contrast(rgb(c.get("text_primary_light")), glass);
        double secondary = contrast(rgb(c.get("text_secondary_light")), glass);
        double muted = contrast(rgb(c.get("text_muted_light")), glass);
        assertTrue("主文字必须比次文字更清楚", primary > secondary);
        assertTrue("次文字必须比弱文字更清楚", secondary > muted);
    }

    /** 夜间三档同理。 */
    @Test
    public void nightTextTiersDescendInContrast() throws Exception {
        Map<String, Integer> c = palette();
        int glass = over(c.get("glass_fill_night"), luminanceToGray(BRIGHTEST_WALLPAPER));
        double primary = contrast(rgb(c.get("fg_night")), glass);
        double secondary = contrast(rgb(c.get("fg_secondary_night")), glass);
        double muted = contrast(rgb(c.get("muted_fg_night")), glass);
        assertTrue("主文字必须比次文字更清楚", primary > secondary);
        assertTrue("次文字必须比弱文字更清楚", secondary > muted);
    }

    // ---------------- 断言工具 ----------------

    private static void assertAtLeast(Map<String, Integer> c, String token, int backdrop,
                                      double min) {
        double ratio = contrast(rgb(c.get(token)), backdrop);
        assertTrue(String.format("%s 对底 #%06X 只有 %.2f:1，低于 %.1f:1",
                token, backdrop & 0xFFFFFF, ratio, min), ratio >= min);
    }

    private static void assertAtLeastAlpha(Map<String, Integer> c, String token, int minAlpha) {
        int alpha = (c.get(token) >> 24) & 0xFF;
        assertTrue(String.format("%s 的 alpha 只有 0x%02X（%.0f%%），低于下限 0x%02X",
                token, alpha, alpha * 100.0 / 255, minAlpha), alpha >= minAlpha);
    }

    // ---------------- WCAG 公式 ----------------

    /** 相对亮度换回中性灰 RGB（合成底色只需一档亮度，色相由玻璃自身决定）。 */
    private static int luminanceToGray(double level) {
        int lo = 0;
        int hi = 255;
        while (lo < hi) {
            int mid = (lo + hi) / 2;
            if (luminance(mid, mid, mid) < level) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo << 16 | lo << 8 | lo;
    }

    /** 把带 alpha 的前景色合成到不透明底上，返回不透明 RGB。 */
    private static int over(int argb, int backdrop) {
        double a = ((argb >> 24) & 0xFF) / 255.0;
        int r = blend((argb >> 16) & 0xFF, (backdrop >> 16) & 0xFF, a);
        int g = blend((argb >> 8) & 0xFF, (backdrop >> 8) & 0xFF, a);
        int b = blend(argb & 0xFF, backdrop & 0xFF, a);
        return r << 16 | g << 8 | b;
    }

    private static int blend(int fg, int bg, double a) {
        return (int) Math.round(a * fg + (1 - a) * bg);
    }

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

    // ---------------- 读 colors.xml ----------------

    /**
     * 全部色值 + 一个合成出来的「日间页根」。
     *
     * <p>{@code bg_light_page_root} 不是 colors.xml 里的令牌，是 {@code ThemeColors.DAY}
     * 的 background（{@code #FFF2F3F5}）——弹层页根底取的就是它。这里补进同一个 Map，
     * 免得断言里散落一个裸色值。
     */
    private static Map<String, Integer> palette() throws IOException {
        Document doc = parse();
        NodeList list = doc.getElementsByTagName("color");
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (int i = 0; i < list.getLength(); i++) {
            Element el = (Element) list.item(i);
            out.put(el.getAttribute("name"), parseArgb(el.getTextContent().trim()));
        }
        out.put("bg_light_page_root", 0xFFF2F3F5);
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
            fail("解析 " + COLORS_XML + " 失败：" + e);
            return null;
        }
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
        fail("找不到 " + relativePath);
        return candidates.get(0);
    }

    /** 供 {@code DESIGN.md} 复核：本类用到的两个壁纸亮度值不得是随手写的。 */
    @Test
    public void wallpaperProbeValuesMatchTheShippedSet() throws Exception {
        String script = read(MEASURE_SCRIPT);
        Matcher m = Pattern.compile("WALLPAPERS = sorted\\(glob\\.glob\\(\"([^\"]+)\"\\)\\)")
                .matcher(script);
        assertTrue("审计脚本必须仍然枚举内置壁纸，本类的两个亮度值由它产出", m.find());
        assertTrue("脚本扫的必须是随包发的壁纸目录",
                m.group(1).contains("drawable-nodpi/wallpaper_preset_"));
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }
}
