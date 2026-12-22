package com.lykeke.launcher.climate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.R;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 *
 * 追下去是同一条链上的两处毛病：
 * <ol>
 *   <li><b>吹风按钮不进任何绘制路径</b>：它的底一直停在 XML 里的
 *       {@code @drawable/input}（深底 {@code #27273B}），日间档别处都换成
 *       {@code input_day}（浅底）了，它没换——底停在夜间档、字却按日间档刷过，
 *       深底压深字 = 1.93:1。</li>
 *   <li><b>开关的亮底配错字</b>：{@code applyEnabledFontColors} 按
 *       {@code isActivated()} 取字色，而全仓<b>没有任何一处</b>调过 {@code setActivated}，
 *       于是它恒为 false，每一枚开关都被刷成「关」的字色。亮底（绿）上压着次文字，
 *       实测日间 3.32:1 / 夜间 1.34:1。</li>
 * </ol>
 *
 * <p><b>本类守四件事</b>：
 * <ol>
 *   <li><b>纯决策</b>：三个角色 × 两档 × 开 / 关，底与字必须成对且固定
 *       （{@link ClimatePanelButtons#style}）。</li>
 *   <li><b>吹风按钮不许画成开关</b>：{@code MODE} 角色在<b>任何</b>档、
 *       <b>任何</b>开关态下都只拿「当档底 + 当档字」，绝不拿亮底。</li>
 *   <li><b>WCAG 读数</b>：每一对「底 + 字」按 {@code colors.xml} 的真值算，
 *       必须 ≥4.5:1（正文门槛，界面规范.md §10.1）。</li>
 *   <li><b>静态守卫</b>：{@code isActivated()} 这条死判据不许再出现；
 *       {@code ClimatePanelView} 的按钮不许再自己 {@code setBackgroundResource}。</li>
 * </ol>
 *
 * <p><b>为什么用纯 JVM</b>：{@link ClimatePanelButtons#style} 是纯函数
 * （角色 + 开关态 + 档位 → 底与字），不需要 Context；
 * 对比度也是纯色值性质，读 {@code colors.xml} 反而更直接
 * （与 {@code ui/TextContrastTest} 同一口径）。
 */
public class ClimatePanelButtonsTest {

    private static final String COLORS_XML = "app/src/main/res/values/colors.xml";
    private static final String SRC = "app/src/main/java/com/lykeke/launcher/climate/";

    /** 正文门槛（WCAG 2.x AA）。 */
    private static final double BODY = 4.5;

    // ---------------- 1. 纯决策：三个角色 × 两档 × 开 / 关 ----------------

    /**
     * 开关的开态：亮底 + 深墨字，<b>两档都一样</b>。
     *
     * <p>亮底是语义底（「这一路开着」），不跟日夜档翻——
     * 与 {@code ui/PageTextPalette} 那条「品牌色 / 语义色原样保留」同一口径。
     */
    @Test
    public void toggleOnUsesTheSemanticFillInBothTiers() {
        ClimatePanelButtons.Style day = ClimatePanelButtons.style(
                ClimatePanelButtons.Role.TOGGLE, true, false);
        ClimatePanelButtons.Style night = ClimatePanelButtons.style(
                ClimatePanelButtons.Role.TOGGLE, true, true);
        assertEquals(R.drawable.btn_primary, day.fill);
        assertEquals(R.drawable.btn_primary, night.fill);
        assertEquals(R.color.bg, day.ink);
        assertEquals(R.color.bg, night.ink);
    }

    /**
     * 开关的关态：底与字都跟档。
     *
     * <p>日间档取 {@code input_day}（浅灰底）+ {@code text_primary_light}（深字），
     * 夜间档取 {@code input}（深底）+ {@code fg}（浅字）。
     */
    @Test
    public void toggleOffFollowsTheTier() {
        ClimatePanelButtons.Style day = ClimatePanelButtons.style(
                ClimatePanelButtons.Role.TOGGLE, false, false);
        ClimatePanelButtons.Style night = ClimatePanelButtons.style(
                ClimatePanelButtons.Role.TOGGLE, false, true);
        assertEquals(R.drawable.input_day, day.fill);
        assertEquals(R.color.text_primary_light, day.ink);
        assertEquals(R.drawable.input, night.fill);
        assertEquals(R.color.fg, night.ink);
    }

    /**
     * 动作按钮：两档都是「当档底 + 当档主文字」，开 / 关这一栏对它没有意义。
     */
    @Test
    public void actionButtonsFollowTheTierAndIgnoreTheOnFlag() {
        ClimatePanelButtons.Style dayOn = ClimatePanelButtons.style(
                ClimatePanelButtons.Role.ACTION, true, false);
        ClimatePanelButtons.Style dayOff = ClimatePanelButtons.style(
                ClimatePanelButtons.Role.ACTION, false, false);
        ClimatePanelButtons.Style night = ClimatePanelButtons.style(
                ClimatePanelButtons.Role.ACTION, false, true);
        assertEquals(R.drawable.input_day, dayOn.fill);
        assertEquals(dayOn.fill, dayOff.fill);
        assertEquals(dayOn.ink, dayOff.ink);
        assertEquals(R.drawable.input, night.fill);
        assertEquals(R.color.fg, night.ink);
    }

    /**
     * <b>吹风按钮不许画成开关</b>（本轮最要紧的一条）。
     *
     * <p>{@code MODE} 是「模式轮换」：点一下在吹面 / 吹面吹脚 / 吹脚 / 吹脚除霜 /
     * 除霜之间换一档，它<b>没有</b>「开 / 关」两态。给它画亮底等于假装它是个开关，
     * 用户会以为按一下能关掉出风。
     *
     * <p>所以不管 {@code on} 传什么、不管哪一档，它都只拿「当档底 + 当档字」。
     */
    @Test
    public void modeButtonsNeverGetTheSemanticFill() {
        for (boolean night : new boolean[]{false, true}) {
            for (boolean on : new boolean[]{false, true}) {
                ClimatePanelButtons.Style style = ClimatePanelButtons.style(
                        ClimatePanelButtons.Role.MODE, on, night);
                assertEquals("吹风按钮被画成了开关（亮底）", ClimatePanelButtons.fillResOf(night),
                        style.fill);
                assertEquals("吹风按钮的字色不跟档", ClimatePanelButtons.inkResOf(night), style.ink);
                assertFalse("吹风按钮拿到了强调底", style.fill == R.drawable.btn_primary);
            }
        }
    }

    /** 角色为 null 时按动作按钮处理（不抛异常、不落进开关分支）。 */
    @Test
    public void nullRoleFallsBackToAction() {
        ClimatePanelButtons.Style style = ClimatePanelButtons.style(null, true, false);
        assertEquals(R.drawable.input_day, style.fill);
        assertEquals(R.color.text_primary_light, style.ink);
    }

    // ---------------- 2. WCAG 读数：每一对「底 + 字」都必须 ≥4.5:1 ----------------

    /**
     * 逐角色逐档算对比度，全部 ≥4.5:1。
     *
     * <p><b>读数从 {@code colors.xml} 取真值</b>，不是手写常量——
     * 令牌改了这里就红，不会拿一份抄错的数当证据。
     *
     * 改前吹风按钮在日间档是「深底（{@code muted #27273B}）+ 深字」= 1.93:1；
     * 改后是「浅底（{@code input_fill_day #F1F3F7}）+ 深字」= 15.67:1。
     */
    @Test
    public void everyTierAndRolePassesBodyContrast() throws Exception {
        Map<String, Integer> c = palette();
        for (boolean night : new boolean[]{false, true}) {
            assertPairAtLeast(c, ClimatePanelButtons.style(
                    ClimatePanelButtons.Role.TOGGLE, true, night), night, "开关·开");
            assertPairAtLeast(c, ClimatePanelButtons.style(
                    ClimatePanelButtons.Role.TOGGLE, false, night), night, "开关·关");
            assertPairAtLeast(c, ClimatePanelButtons.style(
                    ClimatePanelButtons.Role.MODE, false, night), night, "模式轮换");
            assertPairAtLeast(c, ClimatePanelButtons.style(
                    ClimatePanelButtons.Role.ACTION, false, night), night, "动作按钮");
        }
    }

    /**
     * 亮底上那支字必须是深墨：次文字压绿底只有 3.32:1（不达标），
     * 深墨压绿底 8.28:1（达标）。
     *
     */
    @Test
    public void theSemanticFillCarriesDarkInkOnly() throws Exception {
        Map<String, Integer> c = palette();
        int fill = c.get(colorNameOf(R.drawable.btn_primary));
        int darkInk = c.get(colorNameOf(R.color.bg));
        double ratio = contrast(darkInk, fill);
        assertTrue("深墨压强调底只有 %.2f:1，低于 4.5:1".formatted(ratio), ratio >= BODY);
    }

    /**
     * 反例自带：次文字压强调底<b>不</b>达标。
     *
     * <p>写进断言是为了让「亮底为什么必须压深墨」有据可查——
     * 哪天有人把 {@code R.color.bg} 换成次文字，这一条会提醒他读数是多少。
     */
    @Test
    public void secondaryInkOnTheSemanticFillIsStillTooLow() throws Exception {
        Map<String, Integer> c = palette();
        int fill = c.get(colorNameOf(R.drawable.btn_primary));
        int secondary = c.get("text_muted_light");
        double ratio = contrast(secondary, fill);
        assertTrue("反例失效：次文字压强调底现在达标了，"
                + "本测试的结论（亮底必须压深墨）需要重新复核", ratio < BODY);
    }

    /**
     * 日间档那两支字必须<b>浅于</b>夜间档那两支——否则档位就白切了。
     *
     * <p>这是「亮底 / 深底两套字必须分得开」的粗判据：日间档是浅底<b>深</b>字，
     * 夜间档是深底<b>浅</b>字，两支若一样亮，其中一档就必然读不出来。
     *
     * <p><b>判据是「字与底的明暗相反」，不是「字比另一档暗」</b>——
     * 日间档的字（{@code text_primary_light} #1A1A1A）本来就比夜间档的字
     * （{@code fg} #F8FAFC）<b>暗</b>，因为夜间是深底浅字。
     * 所以两条断言分别写：日间「字暗于底」，夜间「字亮于底」。
     */
    @Test
    public void inkAndFillAreAlwaysOnOppositeSidesOfMidGrey() throws Exception {
        Map<String, Integer> c = palette();
        assertTrue("日间档：字必须暗于底", luminance(c.get("text_primary_light"))
                < luminance(c.get("input_fill_day")));
        assertTrue("夜间档：字必须亮于底", luminance(c.get("fg"))
                > luminance(c.get("muted")));
    }

    // ---------------- 3. 静态守卫 ----------------

    /**
     * {@code isActivated()} 这条死判据不许再出现。
     *
     * <p>全仓<b>从来没有</b>调过 {@code setActivated()}，所以 {@code isActivated()}
     * 恒为 false——用它分「开 / 关」等于把每一枚开关都当成关着。
     *
     * <p><b>只看代码、不看注释</b>：{@link ClimatePanelView} 的类注释里要写清
     * 「为什么删掉这条判据」，那句话里本来就有 {@code isActivated()} 这几个字——
     * 连注释一起扫会把「已经改对」判成「还没改」。
     */
    @Test
    public void theDeadActivatedJudgeIsGone() throws Exception {
        String code = stripComments(read(SRC + "ClimatePanelView.java"));
        assertFalse("ClimatePanelView 又开始用 isActivated() 分开关态了——"
                        + "全仓没有任何一处调过 setActivated()，它恒为 false",
                code.contains("isActivated()"));
        assertFalse("ClimatePanelView 又开始用 setActivated() 假装开关态了",
                code.contains("setActivated("));
    }

    /**
     * 面板与它的几段都不许再自己 {@code setBackgroundResource} 按钮底。
     *
     * <p>底与字必须<b>成对</b>由 {@link ClimatePanelButtons} 刷出来。
     */
    @Test
    public void climateViewsDoNotPaintButtonFillsThemselves() throws Exception {
        String[] files = {
                "ClimatePanelView.java",
                "ClimateExtrasView.java",
                "MiniClimateView.java",
                "ClimateQuickModeView.java",
                "ClimatePanelParkExitSection.java",
        };
        List<String> offenders = new ArrayList<>();
        for (String file : files) {
            String source = read(SRC + file);
            for (String line : source.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) {
                    continue;                       // 注释里提到不算
                }
                if (trimmed.contains("setBackgroundResource(")
                        && (trimmed.contains("R.drawable.input")
                        || trimmed.contains("R.drawable.btn_primary"))) {
                    offenders.add(file + " :: " + trimmed);
                }
            }
        }
        assertTrue("这些地方还在自己刷按钮底（底与字必须成对由 ClimatePanelButtons 刷）："
                + offenders, offenders.isEmpty());
    }

    /** 吹风按钮必须显式走 MODE 角色，不许被当成开关。 */
    @Test
    public void theBlowingButtonGoesThroughTheModeRole() throws Exception {
        String source = read(SRC + "ClimatePanelView.java");
        assertTrue("吹风按钮没有走 ClimatePanelButtons.Role.MODE",
                source.contains("ClimatePanelButtons.Role.MODE"));
        assertTrue("吹风按钮被当成开关刷了（MODE 才是对的）",
                !source.contains("paintToggle(blowing"));
    }

    /**
     * 面板必须注册主题回调，否则运行中切档时面板会停在上一档。
     *
     * <p>改前面板只在构造期上色一次，<b>没有任何回调</b>跟着档走——
     * 悬浮窗挂着的时候用户切了档，底与字都停在上一档。
     */
    @Test
    public void thePanelFollowsRuntimeTierChanges() throws Exception {
        String source = read(SRC + "ClimatePanelView.java");
        assertTrue("面板没有注册 ThemeApplier 回调，运行中切档会停在上一档",
                source.contains("ThemeApplier") && source.contains("addListener"));
        assertTrue("面板没有摘掉主题回调",
                source.contains("removeListener"));
        assertTrue("面板没有挂 onAttachedToWindow 接线",
                source.contains("onAttachedToWindow"));
    }

    // ---------------- 读 colors.xml ----------------

    /** 一对「底 + 字」的对比度必须达标。 */
    private void assertPairAtLeast(Map<String, Integer> c,
                                   ClimatePanelButtons.Style style,
                                   boolean night, String label) {
        int fill = c.get(colorNameOf(style.fill));
        int ink = c.get(colorNameOf(style.ink));
        double ratio = contrast(ink, fill);
        assertTrue("%s（%s档）读数 %.2f:1，低于 4.5:1".formatted(label,
                night ? "夜" : "日", ratio), ratio >= BODY);
    }

    /**
     * 资源 id → colors.xml 里的令牌名。
     *
     * <p>只能认本类用到的那几支（底三支 + 字四支），所以用一张显式对照表，
     * 而不是去反射 {@code R.color}——那样拿不到 drawable 那一侧。
     */
    private static String colorNameOf(int resId) {
        if (resId == R.drawable.input) {
            return "muted";
        }
        if (resId == R.drawable.input_day) {
            return "input_fill_day";
        }
        if (resId == R.drawable.btn_primary) {
            return "accent";
        }
        if (resId == R.color.bg) {
            return "bg";
        }
        if (resId == R.color.fg) {
            return "fg";
        }
        if (resId == R.color.text_primary_light) {
            return "text_primary_light";
        }
        fail("未登记的资源 id：" + resId);
        return "";
    }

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
            fail("解析 " + COLORS_XML + " 失败：" + e);
            return null;
        }
    }

    /** 相对仓库根的路径；Gradle 的测试工作目录是模块目录，两种都试一次。 */
    private static File file(String relativePath) {
        File[] candidates = {new File(relativePath), new File("..", relativePath)};
        for (File candidate : candidates) {
            if (candidate.isFile()) {
                return candidate;
            }
        }
        fail("找不到 " + relativePath);
        return candidates[0];
    }

    private static String read(String relativePath) throws IOException {
        return new String(Files.readAllBytes(file(relativePath).toPath()),
                Charset.forName("UTF-8"));
    }

    /**
     * 把源码里的注释抹掉，只留代码。
     *
     * <p><b>为什么需要</b>：这类静态守卫查的是「代码里还有没有那条错判据」，
     * 而<b>注释里恰恰要写清为什么删掉它</b>——那句话里本来就有
     * {@code isActivated()} 这几个字。连注释一起扫就会把「已经改对」判成「还没改」。
     *
     * <p>抹法与 {@code 仓库校验闸门} 同一口径：
     * {@code //} 到行尾、{@code /* … *}{@code /} 成对块，都换成空格（保留换行，行号不变）。
     */
    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source);
        boolean inString = false;
        char quote = 0;
        for (int i = 0; i < out.length(); i++) {
            char ch = out.charAt(i);
            if (inString) {
                if (ch == '\\') {
                    i++;
                } else if (ch == quote) {
                    inString = false;
                }
                continue;
            }
            if (ch == '"' || ch == '\'') {
                inString = true;
                quote = ch;
                continue;
            }
            if (ch == '/' && i + 1 < out.length() && out.charAt(i + 1) == '/') {
                i = blankToEndOfLine(out, i);
                continue;
            }
            if (ch == '/' && i + 1 < out.length() && out.charAt(i + 1) == '*') {
                i = blankBlockComment(out, i);
            }
        }
        return out.toString();
    }

    /** 把 {@code //} 注释那一行抹成空格，返回行尾的下标。 */
    private static int blankToEndOfLine(StringBuilder out, int from) {
        int end = out.indexOf("\n", from);
        if (end < 0) {
            end = out.length();
        }
        for (int k = from; k < end; k++) {
            out.setCharAt(k, ' ');
        }
        return end;
    }

    /** 把 {@code /* … *}{@code /} 那一块抹成空格，返回块尾的下标。 */
    private static int blankBlockComment(StringBuilder out, int from) {
        int end = out.indexOf("*/", from + 2);
        end = (end < 0) ? out.length() : end + 2;
        for (int k = from; k < end; k++) {
            if (out.charAt(k) != '\n') {
                out.setCharAt(k, ' ');
            }
        }
        return end - 1;
    }

    // ---------------- WCAG 2.x ----------------

    private static double contrast(int a, int b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int argb) {
        return 0.2126 * channel((argb >> 16) & 0xFF)
                + 0.7152 * channel((argb >> 8) & 0xFF)
                + 0.0722 * channel(argb & 0xFF);
    }

    private static double channel(int value) {
        double c = value / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
