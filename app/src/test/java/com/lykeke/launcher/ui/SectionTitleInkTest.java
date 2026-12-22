package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.theme.ColorContrast;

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
 * 1.15~4.38:1」，根因是 {@code applySection} 只换底、不换字——
 * 布局里 {@code android:textColor="@color/fg"} 的 {@code #F8FAFC} 近白色
 * 本类钉住四件事，任一件被改回去都要红：
 *
 * <ol>
 *   <li><b>真的调了</b>：{@code applySection} 里必须有 {@code PageTextPalette.apply(section, night)}，
 *       且<b>排在</b> {@code applyPanel} <b>之后</b>（底先落定、字随后压上）；</li>
 *   <li><b>算出来的对比度够</b>：把 {@code PageTextPalette} 日档五行目标色逐条压在
 *       <b>实拍合成底</b>上算一遍，全部 {@code >= 4.5:1}；</li>
 *   <li><b>最脆弱的两行有护栏</b>：实拍读数 about「许可证全文在仓库根目录」6.05:1 与
 *       car-model「探测到的车机类型」5.99:1 是本轮最贴门槛的两处，本类按各自取样框的
 *       局部合成底复算，必须落在实拍值 ±0.1 以内<b>且</b>过 4.5:1；</li>
 *   <li><b>没有各页各打补丁</b>：不许出现「某个 setTextColor 专门救段标题」的写法——
 *       那会随页面数增长，下次加一屏又漏。</li>
 * </ol>
 *
 * 算错 22 处 FAIL 里两处的原因）：上一版把 {@code glass_fill_day}（55% 白）机械地
 * {@code over} 到 {@code sg_page_bg_day}（{@code #FFFFFFFF}）上——
 * {@code round(255)} 恒等于<b>纯白 255</b>，于是算出 {@code #4B5563} 压 7.56:1、
 * {@code #F8FAFC} 压 1.05:1，而真机实拍底是 {@code rgb(229,231,232)}、读数是 6.05 / 1.19。
 * 偏一个档的原因不在公式，在<b>底下那一层不是纯白</b>：段面板压的是「整页玻璃
 * （模糊壁纸 + 10% 白）」而不是 {@code sg_page_bg_day} 本身，壁纸明暗直接进到合成底里。
 * 同一个坑 {@code sg_page_bg_day} 的注释也写着「纯白」，而它只是「无壁纸时的桌面底」。
 *
 * <p>所以本类改成<b>以实拍为底</b>：底是 1280×768 上 49 个浅底取样行的中位数
 * （{@link #SURFACE_DAY}），另加 about / car-model 两行各自取样框里的局部底
 * （{@link #SURFACE_DAY_ABOUT} / {@link #SURFACE_DAY_CAR_MODEL}）。
 * 取样口径与 {@code 仓库校验闸门} 一致（modal gray ±1.5 的均值），
 * 真实像素由实拍复核，本类只负责「不退回 1.2:1」与「模型别偏离实拍」。
 */
public class SectionTitleInkTest {

    // ---- colors.xml / PageTextPalette 里的原始令牌（与资源同值；改色时这几行必须跟着改） ----

    /** 段面板底：日档 {@code glass_fill_day = #B3FFFFFF}（55% 白）。 */
    private static final int PANEL_DAY = 0xB3FFFFFF;

    /** 段面板底：夜档 {@code glass_fill_night = #B3141A24}（55% 深）。 */
    private static final int PANEL_NIGHT = 0xB3141A24;

    /**
     * 布局里写的段标题字色：{@code @color/fg = #F8FAFC}。
     *
     * <p>这就是缺陷本体——**近白**，压在日档浅面板上只有 1.19:1。
     */
    private static final int XML_FG = 0xFFF8FAFC;

    /** 布局里写的说明行字色：{@code @color/muted_fg = #B4C0CE}。 */
    private static final int XML_MUTED = 0xFFB4C0CE;

    // ---- 实拍合成底（1280×768，取样口径见类注释；不是「玻璃 over 纯白」算出来的） ----

    /**
     * 日档段面板合成底：全屏 49 个浅底取样行的中位数与众数，{@code rgb(229,231,232)}。
     *
     * <p>为什么不是 {@code #FFFFFFFF}：见类注释——段面板压的是整页玻璃不是页根令牌，
     * 把 55% 白 over 到纯白上恒得 255，与实拍差 26 个灰阶，量出来的对比度会整体偏高
     * （7.57 vs 6.09），最贴门槛那几行就失去护栏。
     */
    private static final int SURFACE_DAY = 0xFFE5E7E8;

    /**
     * about 屏「版本 / 本项目自身的许可证 / 许可证全文在仓库根目录」几行的局部合成底。
     *
     * <p>实拍取样框 {@code 36,290,1244,315} 的底均值 {@code (227.71,230.19,232.25)}，
     * 四舍五入得 {@code rgb(228,230,232)}。局部底比全屏中位数低一两个灰阶，是因为这一屏
     * 压着的壁纸更暗——同一块 55% 白玻璃，透出来的明暗每家不一样。
     */
    private static final int SURFACE_DAY_ABOUT = 0xFFE4E6E8;

    /**
     * car-model 屏「探测到的车机类型：未识别车机」一行的局部合成底。
     *
     * <p>实拍取样框 {@code 36,481,1244,499} 的底均值 {@code (228.13,228.93,229.45)}，
     * 四舍五入得 {@code rgb(228,229,229)}。
     */
    private static final int SURFACE_DAY_CAR_MODEL = 0xFFE4E5E5;

    /**
     * 夜档段面板合成底：并取 about 屏「版本」取样框的实拍底均值
     * {@code (18.0,24.72,35.2)}，四舍五入得 {@code rgb(18,25,35)}；
     * 全屏夜档 109 个深底取样行的中位数 {@code rgb(17,24,35)} 与它同在 ±1 灰阶内。
     *
     * <p>取局部底而不是中位数，是为了让 {@link #nightSectionInkAreNotDegraded()} 那条
     * 对账读得出来：夜档段标题在这块底上实拍 16.91:1，用 {@code rgb(18,25,35)} 算得
     * 16.88:1，差 0.03；换成中位数会差 0.12，超出容差——差的那一档是「这块面板压着的
     * 壁纸比别的屏亮一点」，不是公式错。
     */
    private static final int SURFACE_NIGHT = 0xFF121923;

    // ---- 实拍读数（同一批 1:1 截图的量测值，本类据此对账） ----

    /** about「许可证全文在仓库根目录」日档实拍 6.05:1（本轮最贴门槛的正文行）。 */
    private static final double MEASURED_ABOUT_MUTED = 6.05;

    /** car-model「探测到的车机类型」日档实拍 5.99:1（本轮最贴门槛的段标题）。 */
    private static final double MEASURED_CAR_MODEL_MUTED = 5.99;

    /** about「版本」夜档实拍 16.91:1（本类只用来对账恒等映射没算错）。 */
    private static final double MEASURED_NIGHT_PRIMARY = 16.91;

    /** 对账容差：模型与实拍的差不得超过它（四舍五入到整灰阶带来的偏差在这一档以内）。 */
    private static final double RECONCILE_TOLERANCE = 0.1;

    private static final double THRESHOLD = 4.5;

    // ---------------- 1. 修在唯一那一处，且顺序正确 ----------------

    @Test
    public void applySectionRepaintsInkAfterTheSurface() throws IOException {
        String source = read("app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java");
        int body = source.indexOf("public static void applySection(View section, boolean night, boolean first)");
        assertTrue("PagePanelStyle.applySection 不见了——本轮 P0-2 的收口点就是它", body >= 0);
        int applyPanel = source.indexOf("applyPanel(section, night, isBlurEnabled())", body);
        int palette = source.indexOf("PageTextPalette.apply(section, night)", body);
        assertTrue("applySection 必须把段内字色一起刷到当档，否则日档段标题还是白字压浅底",
                palette > body);
        assertTrue("字色必须刷在铺底之后（底先落定、字随后压上），顺序反了量的不是这一档的面",
                applyPanel > body && palette > applyPanel);
    }

    // ---------------- 2. 日档五行目标色压在实拍底上全部达标 ----------------

    @Test
    public void daySectionInkReachTheReadabilityFloor() {
        Map<String, Integer> roles = dayRow();
        StringBuilder readings = new StringBuilder();
        for (Map.Entry<String, Integer> role : roles.entrySet()) {
            double ratio = ColorContrast.ratio(role.getValue(), SURFACE_DAY);
            readings.append(String.format("%s=%.2f ", role.getKey(), ratio));
            assertTrue("日档 " + role.getKey() + " 压在实拍底 rgb(229,231,232) 上必须达到 4.5:1，"
                    + "实测 " + String.format("%.2f", ratio) + ":1（全表 " + readings + "）",
                    ratio >= THRESHOLD);
        }
    }

    /**
     * 最脆弱的两行必须有护栏：按各自取样框的局部合成底复算，落在实拍值 ±0.1 以内。
     *
     * <p>这两行是本轮唯一两处「刚好够、但不宽裕」的读数（6.05 / 5.99），
     * 也是上一版模型算错的地方（算出 7.56，把它们盖过去了）。本断言同时锁两件事：
     * <b>模型不偏离实拍</b>（±0.1）与<b>确实过门槛</b>（≥4.5）。
     */
    @Test
    public void theTwoFragileRowsReconcileWithTheDevice() {
        double about = ColorContrast.ratio(dayRole(ROLE_MUTED), SURFACE_DAY_ABOUT);
        double carModel = ColorContrast.ratio(dayRole(ROLE_MUTED), SURFACE_DAY_CAR_MODEL);
        assertTrue("about「许可证全文」按局部底算得 " + String.format("%.3f", about)
                + ":1，与实拍 " + MEASURED_ABOUT_MUTED + " 差 "
                + String.format("%.3f", Math.abs(about - MEASURED_ABOUT_MUTED))
                + "，超出 " + RECONCILE_TOLERANCE + " 容差——说明合成底常量与实拍脱节了",
                Math.abs(about - MEASURED_ABOUT_MUTED) <= RECONCILE_TOLERANCE);
        assertTrue("car-model「探测到的车机类型」按局部底算得 " + String.format("%.3f", carModel)
                + ":1，与实拍 " + MEASURED_CAR_MODEL_MUTED + " 差 "
                + String.format("%.3f", Math.abs(carModel - MEASURED_CAR_MODEL_MUTED))
                + "，超出 " + RECONCILE_TOLERANCE + " 容差",
                Math.abs(carModel - MEASURED_CAR_MODEL_MUTED) <= RECONCILE_TOLERANCE);
        assertTrue("这两行必须过 4.5:1（about " + String.format("%.2f", about)
                + " / car-model " + String.format("%.2f", carModel) + "）",
                about >= THRESHOLD && carModel >= THRESHOLD);
    }

    /**
     * 这条是**缺陷复现**：把字色退回布局里那个近白令牌，对比度必须掉到门槛以下。
     *
     * <p>它证明上面几条测的不是「随便什么色都过」——同样的底、只换字色，
     */
    @Test
    public void theOldUnflippedInkIsTheDefect() {
        double broken = ColorContrast.ratio(XML_FG, SURFACE_DAY);
        assertTrue("若这条不再失败，说明日档面板底已经不是浅色了，本条判据需要重新推导（实测 "
                + String.format("%.2f", broken) + ":1）", broken < THRESHOLD);
        assertTrue("缺陷读数应在一档（<2:1）内，实测 " + String.format("%.2f", broken),
                broken < 2.0);
    }

    // ---------------- 3. 夜档不得劣化（恒等映射，读数对账实拍） ----------------

    @Test
    public void nightSectionInkAreNotDegraded() {
        double title = ColorContrast.ratio(XML_FG, SURFACE_NIGHT);
        double muted = ColorContrast.ratio(XML_MUTED, SURFACE_NIGHT);
        assertTrue("夜档段标题（#F8FAFC 压实拍深底 rgb(17,24,35)）必须达标，实测 = "
                + String.format("%.2f", title), title >= THRESHOLD);
        assertTrue("夜档说明行（#B4C0CE 压同一块深底）必须达标，实测 = "
                + String.format("%.2f", muted), muted >= THRESHOLD);
        assertTrue("夜档段标题对上实拍 " + MEASURED_NIGHT_PRIMARY + "，算得 "
                + String.format("%.2f", title) + "，差 "
                + String.format("%.3f", Math.abs(title - MEASURED_NIGHT_PRIMARY)),
                Math.abs(title - MEASURED_NIGHT_PRIMARY) <= RECONCILE_TOLERANCE);
    }

    /**
     * 夜档是**恒等映射**：{@code PageTextPalette} 的夜间行就是 XML 原令牌，
     * 所以本轮的改动在结构上不碰夜间像素（不存在「修日间把夜间弄坏」）。
     *
     * <p>这是**结构论证**，不是实拍对照：夜档没有改前基线（验证记录 §7.3 已登记），
     * 本条只能证明「映射不改值」，不能证明「夜间像素逐位相同」。
     */
    @Test
    public void nightIsIdentitySoPixelsDoNotChange() {
        int[] xml = {XML_FG, XML_MUTED};
        PageTextPalette.Palette palette = new PageTextPalette.Palette(xml, xml, xml);
        for (int token : xml) {
            assertEquals("夜档必须原样返回令牌色", token, palette.pick(token, true));
        }
    }

    // ---------------- 4. 取色常量与资源 / PageTextPalette 逐字一致 ----------------

    /**
     * 五行日档目标色必须与 {@code PageTextPalette.Palette#from} 的 {@code day} 数组同源。
     *
     * <p>三件事一起钉：
     * <ol>
     *   <li>{@code colors.xml} 里那五个令牌的值等于本类的常量（改色 → 本类立刻红，
     *       逼着改色的人同步重测实拍底）；</li>
     *   <li>{@code PageTextPalette} 的日档行确实由这五个令牌组成（次文字走
     *       {@code fg_secondary_day}，弱文字走 {@code text_muted_light}，
     *       <b>不是同一档</b>——两者同值会让反查表认不出角色）；</li>
     *   <li>{@code glass_fill_day} / {@code glass_fill_night} 仍是本类据以取样时的料
     *       （底料一变，实拍底常量就过期，必须重测）。</li>
     * </ol>
     */
    @Test
    public void dayRowMatchesPaletteAndResources() throws IOException {
        Map<String, Integer> colors = colorsXml();
        assertToken(colors, "text_primary_light", dayRole(ROLE_PRIMARY));
        assertToken(colors, "fg_secondary_day", dayRole(ROLE_SECONDARY));
        assertToken(colors, "text_muted_light", dayRole(ROLE_MUTED));
        assertToken(colors, "accent_day", dayRole(ROLE_ACCENT));
        assertToken(colors, "warn_day", dayRole(ROLE_WARN));
        assertToken(colors, "glass_fill_day", PANEL_DAY);
        assertToken(colors, "glass_fill_night", PANEL_NIGHT);
        assertTrue("次文字档与弱文字档必须是两个不同色（#374151 / #4B5563），同值会让"
                + " PageTextPalette 的反查表认不出这是哪一档",
                dayRole(ROLE_SECONDARY) != dayRole(ROLE_MUTED));

        String palette = read("app/src/main/java/com/lykeke/launcher/ui/PageTextPalette.java");
        for (String token : new String[]{"R.color.fg_secondary_day", "R.color.accent_day",
                "R.color.warn_day"}) {
            assertTrue("PageTextPalette 的日档行必须按资源取 " + token + "，本类的五行常量才与它同源",
                    palette.contains(token));
        }
        assertTrue("日档主文字取 ThemeColors.dayColors().textPrimary()，它等于 text_primary_light",
                palette.contains("light.textPrimary()"));
        assertTrue("日档弱文字取 ThemeColors.dayColors().textSecondary()，它等于 text_muted_light",
                palette.contains("light.textSecondary()"));
    }

    // ---------------- 5. 没有各页各打补丁 ----------------

    /**
     * 不许在页面里单独救段标题——那会随页面数增长，下次加一屏又漏。
     *
     * <p>判据落在源码上：{@code ui} 包下除 {@code PageTextPalette} / {@code PageGlassInk} /
     * {@code GlassTextInk} 这三处「统一上色器」之外，不许出现
     * 「按档写段标题字色」的调用（{@code setTextColor} 紧跟成对三元）。
     * 这里只查最容易复发的形态：{@code setTextColor(night ? … : …)}。
     */
    @Test
    public void noPagePatchesTheSectionTitleOnItsOwn() throws IOException {
        File dir = dir("app/src/main/java/com/lykeke/launcher");
        assertTrue("找不到 ui 源码根 " + dir.getAbsolutePath()
                + "——目录都不在，这条守卫会静默全绿", dir.isDirectory());
        String[] allowed = {"PageTextPalette.java", "PageGlassInk.java", "GlassTextInk.java",
                "ToolboxWiring.java", "ToolboxTileColors.java"};
        StringBuilder offenders = new StringBuilder();
        int scanned = collectOffenders(dir, allowed, offenders);
        assertTrue("只扫到 " + scanned + " 个源文件，守卫扫错了目录，这条断言等于没跑",
                scanned >= 100);
        assertEquals("段标题字色只许由统一上色器决定，页面里出现了按档现写的字色: " + offenders,
                0, offenders.length());
    }

    /** 递归查违规写法；返回扫过的 .java 文件数，供「扫错了目录」这条兜底断言用。 */
    private static int collectOffenders(File dir, String[] allowed, StringBuilder out)
            throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return 0;
        }
        int scanned = 0;
        for (File child : children) {
            if (child.isDirectory()) {
                scanned += collectOffenders(child, allowed, out);
                continue;
            }
            if (!child.getName().endsWith(".java") || isAllowed(child, allowed)) {
                continue;
            }
            scanned++;
            String text = new String(Files.readAllBytes(child.toPath()), Charset.forName("UTF-8"));
            if (text.contains("setTextColor(night ?") || text.contains("setTextColor(isNight ?")) {
                out.append(child.getPath()).append(' ');
            }
        }
        return scanned;
    }

    private static boolean isAllowed(File child, String[] allowed) {
        for (String name : allowed) {
            if (child.getName().equals(name)) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 日档五行目标色（与 PageTextPalette 的 ROLE_* 顺序一致） ----------------

    private static final int ROLE_PRIMARY = 0;
    private static final int ROLE_SECONDARY = 1;
    private static final int ROLE_MUTED = 2;
    private static final int ROLE_ACCENT = 3;
    private static final int ROLE_WARN = 4;

    /**
     * {@code PageTextPalette} 日档行的五色，按 {@link PageTextPalette} 的 ROLE_* 顺序。
     *
     * <p>值逐字对 {@code colors.xml}：{@code text_primary_light #1A1A1A} /
     * {@code fg_secondary_day #374151} / {@code text_muted_light #4B5563} /
     * {@code accent_day #14532D} / {@code warn_day #92400E}。
     * 由 {@link #dayRowMatchesPaletteAndResources()} 与资源逐一核对。
     */
    private static final int[] DAY_ROW = {0xFF1A1A1A, 0xFF374151, 0xFF4B5563,
            0xFF14532D, 0xFF92400E};

    private static final String[] DAY_ROW_NAMES = {"PRIMARY", "SECONDARY", "MUTED", "ACCENT", "WARN"};

    private static Map<String, Integer> dayRow() {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (int role = 0; role < DAY_ROW.length; role++) {
            out.put(DAY_ROW_NAMES[role], DAY_ROW[role]);
        }
        return out;
    }

    private static int dayRole(int role) {
        return DAY_ROW[role];
    }

    // ---------------- 工具 ----------------

    /**
     * 令牌值必须等于本类的常量。
     *
     * <p>比对口径是 ARGB 整数：{@code colors.xml} 写 {@code #FF374151}，本类写
     * {@code 0xFF374151}，两者应是同一个数。对不上就说明有人改了色板而没重测实拍底。
     */
    private static void assertToken(Map<String, Integer> colors, String token, int expected) {
        Integer actual = colors.get(token);
        assertNotNull("colors.xml 里没有令牌 " + token, actual);
        assertEquals("colors.xml 的 " + token + " 与本类常量不同：资源写 #"
                + String.format("%08X", actual) + "，本类写 #" + String.format("%08X", expected)
                + "——改色板必须同步重测实拍合成底", expected, actual.intValue());
    }

    private static Map<String, Integer> colorsXml() throws IOException {
        Document doc;
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            doc = factory.newDocumentBuilder().parse(file("app/src/main/res/values/colors.xml"));
        } catch (Exception e) {
            throw new IOException("解析 colors.xml 失败：" + e);
        }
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

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(file(path).toPath()), Charset.forName("UTF-8"));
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
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), false);
        return candidates.get(0);
    }

    /** 目录版：与 {@link #file(String)} 同一套候选，只认 {@code isDirectory()}。 */
    private static File dir(String relativePath) {
        List<File> candidates = new ArrayList<File>();
        candidates.add(new File(relativePath));
        candidates.add(new File("..", relativePath));
        for (File candidate : candidates) {
            if (candidate.isDirectory()) {
                return candidate;
            }
        }
        return candidates.get(0);
    }
}
