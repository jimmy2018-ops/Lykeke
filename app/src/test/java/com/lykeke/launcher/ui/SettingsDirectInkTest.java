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
import java.util.Locale;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 *
 * <b>4.50:1</b>——字 {@code rgb(248,250,252)} 压的是壁纸那辆橙色车
 * {@code rgb(182,88,49)}，四舍五入刚好卡在 4.5 门槛上、没有余量。根因两条叠在一起：
 * <ol>
 *   <li>这一屏走 {@code applyOpaqueGlassPanel}，本该有一块<b>不透明规范底</b>
 *       （§12B.1「浮层 / 面板：底层是不透明规范底……可读性由规范底保证，不靠壁纸明暗」），
 *       那句「卡面中央仍然是规范底」从来没成立过；</li>
 *   <li>这一屏<b>一次都没按档刷过字色</b>：行内字直接取布局里的 {@code @color/fg}
 *       （#F8FAFC 近白）/ {@code @color/muted_fg}，夜间对、日间就是白字压浅底。</li>
 * </ol>
 *
 * <p><b>本类锁三处修复，任一处被改回去都要红</b>：
 * <ol>
 *   <li>{@code buildOpaqueGlassPanel} 的折射分支必须在折射层<b>之上</b>再铺一层不透明规范底，
 *       且按这一屏<b>自己的页边距</b>（内容区）内缩——不是按折射带宽内缩（带宽 56px 比页边距宽，
 *       按带宽内缩会把段标题又压回最左那一圈壁纸上）；</li>
 *   <li>{@code applyOpaqueGlassPanel} 换底时必须<b>保住页边距</b>（§12B.2 第 3 条那个
 *       {@code setBackground} 抹 padding 的坑），否则内容贴回屏边、字又压到折射带上；</li>
 *   <li>{@code SettingsDirectPage} 必须在建行之后把行内字色<b>按档刷一遍</b>
 *       （{@code PageTextPalette}，与「带底的那一段不归自适应墨色管」§12B.3 同一口径）。</li>
 * </ol>
 *
 * 日 / 夜两档的<b>底</b>取的是本轮 1280×768 实拍在「通知使用权」取样框里量到的合成底
 * （日 {@code rgb(254,254,254)}、夜 {@code rgb(0,0,0)}），不是 {@code sg_page_bg_*} 令牌本体——
 * 令牌是纯白 / 纯黑，实拍那几格上还压着顶高光，差 1 个灰阶。读数逐条与实拍对账。
 *
 * 三组实拍读数各配一对笔与底，{@code measuredConstantsMatchTheirOwnInkBasesAtTwoDecimals}
 * 逐组复核「常量写的数 == 按这对笔与底算出来的数」——底取 254 就按 254 出读数（17.26），
 * 不会出现「底 254、读数却按纯白 255 算成 17.40」这种两套口径并存的写法。
 */
public class SettingsDirectInkTest {

    // ---- 实拍底与实拍读数（内部实拍留档 仓库校验闸门） ----

    /** 改前「通知使用权」的实拍底：壁纸橙色车身 {@code rgb(182,88,49)}。 */
    private static final int OLD_WALLPAPER_BASE = 0xFFB65831;

    /** 改前那一行的字色：布局 {@code @color/fg = #F8FAFC}（近白，没按档翻）。 */
    private static final int OLD_INK = 0xFFF8FAFC;

    /** 改前实拍读数：笔 {@code #F8FAFC} 压 {@link #OLD_WALLPAPER_BASE} 算得 4.53:1。 */
    private static final double OLD_MEASURED = 4.53;

    /** 改后日档实拍底：规范底压顶高光后的取样均值 {@code rgb(254,254,254)}（不是令牌纯白 255）。 */
    private static final int DAY_BASE = 0xFFFEFEFE;

    /** 改后夜档实拍底：规范底 {@code rgb(0,0,0)}。 */
    private static final int NIGHT_BASE = 0xFF000000;

    /** 改后日档读数：笔 {@link #DAY_INK} 压实拍合成底 {@link #DAY_BASE}（底取实拍 254）算得 17.26:1。 */
    private static final double DAY_MEASURED = 17.26;

    /** 改后夜档读数：笔 {@link #NIGHT_INK} 压实拍深底 {@link #NIGHT_BASE} 算得 20.07:1。 */
    private static final double NIGHT_MEASURED = 20.07;

    // ---- 令牌（与 colors.xml 同源；改色必须同步重测实拍底） ----

    /** 日档主文字：{@code text_primary_light = #1A1A1A}（PageTextPalette 把 fg 翻成的那一支）。 */
    private static final int DAY_INK = 0xFF1A1A1A;

    /** 夜档主文字：{@code fg = #F8FAFC}（恒等映射，夜档原样）。 */
    private static final int NIGHT_INK = 0xFFF8FAFC;

    /** 规范底日档令牌：{@code sg_page_bg_day = #FFFFFFFF}（不透明）。 */
    private static final int PAGE_BG_DAY = 0xFFFFFFFF;

    /** 规范底夜档令牌：{@code sg_page_bg_night = #FF000000}（不透明）。 */
    private static final int PAGE_BG_NIGHT = 0xFF000000;

    /** 本轮要求的余量门槛：≥ 5.0（派单：≥4.5 并留余量）。 */
    private static final double MARGIN = 5.0;

    /**
     * 读数常量与「按它自己那对笔与底算出来的数」的对账容差：{@code 0.2}。
     *
     * <p><b>为什么是 0.2 而不是 0.1</b>：实拍取样与令牌之间最多差一个灰阶——
     * 底取实拍合成值 254、笔取完整令牌 26 就是本类的口径，而实拍那几格上的笔
     * 抗锯齿后约 25（25 / 254 算得 17.43，26 / 254 算得 17.26，差 <b>0.18</b>）；
     * 夜档底从 0 跳到众数灰 1，读数就少 0.12。0.1 会把这种一个灰阶的正常取样差
     * 判成「常量与实拍脱节」，0.2 正好罩住又不放水。
     *
     * <p><b>0.2 罩不住什么</b>：口径写错整整一档——底 254 却按纯白 255 出读数（差 0.14）、
     * 改前按 4.50 记而常量算得 4.53（差 0.03）——这两种错都在 0.2 之内，
     * 靠容差抓不到，由 {@code measuredConstantsMatchTheirOwnInkBasesAtTwoDecimals}
     * 按两位小数逐组复核兜住。要抓「退回 4.5 卡线」那种真回退（差 12 以上）更是绰绰有余。
     */
    private static final double RECONCILE_TOLERANCE = 0.2;

    // ---------------- 1. 折射分支：规范底盖住内容区（按页边距内缩） ----------------

    @Test
    public void refractionBranchCoversContentBoxWithOpaqueBase() throws IOException {
        String s = read("app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java");
        int body = s.indexOf(
                "static android.graphics.drawable.Drawable buildOpaqueGlassPanel");
        assertTrue("buildOpaqueGlassPanel 不见了——这一叠是 6 屏浮层的唯一铺底点", body >= 0);
        assertTrue("规范底那一层必须按这一屏自己的页边距取内缩量（内容区），不是按折射带宽",
                s.indexOf("int insetLeft = panel.getPaddingLeft();", body) > body
                        && s.indexOf("layers.setLayerInset(2, insetLeft, insetTop, insetRight, insetBottom);",
                        body) > body);
        int refraction = s.indexOf("refraction,", body);
        int innerBase = s.indexOf("solid(pageBg, innerRadius, 0, 0)", body);
        assertTrue("不透明规范底必须排在折射层之后（画在折射之上），否则盖不住壁纸、中央还是透出车身",
                refraction > body && innerBase > refraction);
        assertTrue("这一叠不能再按 rimWidth 内缩规范底（带宽 56px 比页边距宽，会把段标题压回壁纸）",
                s.indexOf("setLayerInset(2, rim", body) < 0);
    }

    // ---------------- 2. 换底要保住页边距（§12B.2 第 3 条） ----------------

    @Test
    public void applyOpaqueGlassPanelPreservesPadding() throws IOException {
        String s = read("app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java");
        int body = s.indexOf("public static void applyOpaqueGlassPanel(View panel, boolean night)");
        assertTrue("applyOpaqueGlassPanel 不见了", body >= 0);
        int save = s.indexOf("int padLeft = panel.getPaddingLeft();", body);
        int set = s.indexOf("panel.setBackground(buildOpaqueGlassPanel", body);
        int restore = s.indexOf("panel.setPadding(padLeft, padTop, padRight, padBottom);", body);
        assertTrue("换底前必须先存页边距", save > body);
        assertTrue("换底后必须写回页边距（setBackground 会把 padding 重置成 drawable 的 0）",
                set > save && restore > set);
    }

    // ---------------- 3. 这一屏的字必须按档刷，且排在建行之后 ----------------

    @Test
    public void rowsAreRepaintedByTier() throws IOException {
        String s = read("app/src/main/java/com/lykeke/launcher/ui/SettingsDirectPage.java");
        int buildRows = s.indexOf("buildRows();");
        int palette = s.indexOf("PageTextPalette.apply(this, night);");
        assertTrue("这一屏必须把行内字色按档刷一遍（PageTextPalette），否则日档还是白字压浅底",
                palette >= 0);
        assertTrue("字色必须刷在建行之后（行都建出来才刷得到）", buildRows >= 0 && palette > buildRows);
    }

    // ---------------- 4. 改后日档：主文字压实拍规范底，达标且与实拍对账 ----------------

    @Test
    public void dayInkOverOpaqueBaseHasMargin() {
        double ratio = ColorContrast.ratio(DAY_INK, DAY_BASE);
        assertTrue("日档主文字 #1A1A1A 压实拍规范底 rgb(254,254,254) 必须 ≥ 5.0，实测 "
                + fmt(ratio) + ":1", ratio >= MARGIN);
        assertTrue("日档模型对账实拍 " + DAY_MEASURED + "，算得 " + fmt(ratio) + "，差 "
                + fmt(Math.abs(ratio - DAY_MEASURED)) + "，超出 " + RECONCILE_TOLERANCE
                + " 容差——说明合成底常量与实拍脱节了",
                Math.abs(ratio - DAY_MEASURED) <= RECONCILE_TOLERANCE);
    }

    // ---------------- 5. 夜档不得劣化 ----------------

    @Test
    public void nightInkNotDegraded() {
        double ratio = ColorContrast.ratio(NIGHT_INK, NIGHT_BASE);
        assertTrue("夜档主文字 #F8FAFC 压实拍深底 rgb(0,0,0) 必须 ≥ 5.0，实测 " + fmt(ratio) + ":1",
                ratio >= MARGIN);
        assertTrue("夜档对账实拍 " + NIGHT_MEASURED + "，算得 " + fmt(ratio) + "，差 "
                + fmt(Math.abs(ratio - NIGHT_MEASURED)),
                Math.abs(ratio - NIGHT_MEASURED) <= RECONCILE_TOLERANCE);
    }

    // ---------------- 6. 缺陷复现：近白字压橙色壁纸底就是卡线（证明门槛不是「什么色都过」） ----------------

    @Test
    public void oldInkOverWallpaperWasTheDefect() {
        double broken = ColorContrast.ratio(OLD_INK, OLD_WALLPAPER_BASE);
        assertTrue("改前近白字压橙色壁纸应落在卡线一档（< 5.0），实测 " + fmt(broken) + ":1",
                broken < MARGIN);
        assertTrue("改前读数对账实拍 " + OLD_MEASURED + "，算得 " + fmt(broken) + "，差 "
                + fmt(Math.abs(broken - OLD_MEASURED)),
                Math.abs(broken - OLD_MEASURED) <= RECONCILE_TOLERANCE);
    }


    @Test
    public void measuredConstantsMatchTheirOwnInkBasesAtTwoDecimals() {
        assertMeasured("改前", OLD_INK, OLD_WALLPAPER_BASE, OLD_MEASURED);
        assertMeasured("改后日档", DAY_INK, DAY_BASE, DAY_MEASURED);
        assertMeasured("改后夜档", NIGHT_INK, NIGHT_BASE, NIGHT_MEASURED);
    }

    // ---------------- 8. 令牌同源 + 规范底必须不透明 ----------------

    @Test
    public void tokensMatchColorsXmlAndBaseIsOpaque() throws IOException {
        Map<String, Integer> colors = colorsXml();
        assertToken(colors, "text_primary_light", DAY_INK);
        assertToken(colors, "fg", NIGHT_INK);
        assertToken(colors, "sg_page_bg_day", PAGE_BG_DAY);
        assertToken(colors, "sg_page_bg_night", PAGE_BG_NIGHT);
        assertTrue("规范底必须不透明（alpha=255），否则挡不住折射层透出的壁纸",
                alpha(PAGE_BG_DAY) == 0xFF && alpha(PAGE_BG_NIGHT) == 0xFF);
        // 实拍底比令牌低一档（顶高光压在规范底上），本类据以取的是实拍值而不是令牌本体——
        // 这正是「别又算成纯白」那条纪律：拿令牌 255 去算，读数会虚高、失去护栏。
        assertTrue("日档实拍底必须来自实拍（rgb 254），不等于令牌纯白 255",
                DAY_BASE != PAGE_BG_DAY);
    }

    // ---------------- 工具 ----------------

    private static int alpha(int argb) {
        return (argb >>> 24) & 0xFF;
    }

    private static String fmt(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    /**
     * 一组「笔 / 底 / 读数」必须自洽：读数就是按这对笔与底算出来、{@code %.2f} 打印的那个数。
     *
     * （差 0.14，在 0.2 容差里抓不到）。容差是给实拍取样留的余量，不是给口径挪位的余地——
     * 常量与断言各说各话时，这里按两位小数当场红。
     */
    private static void assertMeasured(String tier, int ink, int base, double measured) {
        double actual = ColorContrast.ratio(ink, base);
        assertEquals(tier + "读数常量 " + fmt(measured) + " 与它自己那对笔 / 底（笔 #"
                + String.format("%08X", ink) + " 压底 #" + String.format("%08X", base)
                + "）算得的 " + fmt(actual) + " 不是同一个口径——常量跟着底走，别把纯白 255 的读数"
                + "留在 254 的底上", fmt(actual), fmt(measured));
    }

    private static void assertToken(Map<String, Integer> colors, String token, int expected) {
        Integer actual = colors.get(token);
        assertNotNull("colors.xml 里没有令牌 " + token, actual);
        assertEquals("colors.xml 的 " + token + " 与本类常量不同：资源写 #"
                + String.format("%08X", actual) + "，本类写 #" + String.format("%08X", expected)
                + "——改色板必须同步重测实拍底", expected, actual.intValue());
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
}
