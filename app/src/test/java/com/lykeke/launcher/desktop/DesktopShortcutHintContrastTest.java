package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * <p><b>守的是什么</b>：这一格原来直接压壁纸——{@code bg_item_normal} 是 {@code #00000000}
 * 全透明，日间档字色 {@code text_primary_light}(#1A1A1A) 压在深色街道壁纸上等于看不见。
 * 修法不是换一个更亮的字色（壁纸是用户自选图，亮度不可控，换色只能在某一半壁纸上过），
 * 而是给这一格一块<b>固定玻璃底</b>：字压的是那块底，与壁纸无关。
 *
 * <p><b>为什么在 JVM 上能判</b>：本例不渲染像素，判的是三件可静态核实的事——
 * ①底板不再是全透明的 {@code bg_item_selector}；
 * ②字色令牌按档取、且不是任何「壁纸透色」；
 * ③两档「字压底」的实际合成对比度 ≥ 4.5:1（WCAG AA 正文档）。
 *
 * <p>对比度算法与 {@code 仓库校验闸门} 逐字一致（sRGB 相对亮度 + alpha 合成），
 * 两处口径必须相同，否则单测绿了、闸门还是红。
 */
public class DesktopShortcutHintContrastTest {

    private static final String ROW =
            "app/src/main/java/com/lykeke/launcher/desktop/DesktopShortcutRow.java";
    private static final String COLORS = "app/src/main/res/values/colors.xml";
    private static final String HINT_DAY =
            "app/src/main/res/drawable/bg_shortcut_hint_day.xml";
    private static final String HINT_NIGHT =
            "app/src/main/res/drawable/bg_shortcut_hint_night.xml";

    /** 正文档门槛（WCAG 2.x AA）。 */
    private static final double AA = 4.5;

    // ------------------------------------------------------------ 1. 底板：不许再透壁纸

    /**
     * 非 柔和玻璃 档仍走既有的 {@code bg_shortcut_hint_*} 两个 drawable。
     *
     * <p>「不许回到 bg_item_selector」这一条一个字没改——它的常态分支是全透明。
     */
    @Test
    public void theHintCellPaintsItsOwnBackgroundInsteadOfBeingTransparent() throws IOException {
        String row = read(ROW);
        assertTrue("早期迭代：柔和玻璃 档必须走真玻璃三层（CardGlassBackdrop.plate）",
                row.contains("CardGlassBackdrop.plate("));
        assertTrue("非 柔和玻璃 档的既有底板不许丢",
                row.contains("R.drawable.bg_shortcut_hint_day")
                        && row.contains("R.drawable.bg_shortcut_hint_night"));
        assertFalse("**不许**退回 bg_item_selector：它的常态分支是全透明，这一格会直接压壁纸",
                row.contains("cell.setBackgroundResource(R.drawable.bg_item_selector)"));
    }

    @Test
    public void bothHintBackdropsFillAnOpaqueEnoughSurface() throws IOException {
        for (String path : new String[]{HINT_DAY, HINT_NIGHT}) {
            // 只看标签，不看注释：注释里本来就写着「不像 bg_item_normal 那样是 #00000000」
            String xml = stripComments(read(path));
            assertTrue(path + " 必须有一块实心填充（不是只有描边）", xml.contains("<solid"));
            assertFalse(path + " 的填充不许是 #00000000 这种全透明",
                    xml.contains("#00000000"));
        }
        assertTrue("日间档底板走既有浅玻璃令牌 glass_fill_day",
                read(HINT_DAY).contains("@color/glass_fill_day"));
        assertTrue("夜间档底板走既有深玻璃令牌 card_bg_night_alpha",
                read(HINT_NIGHT).contains("@color/card_bg_night_alpha"));
    }

    // ------------------------------------------------------------ 2. 字色：按档取，且不是壁纸透色

    @Test
    public void theHintTextUsesTheSameTokensAsTheCellBackdrop() throws IOException {
        String row = read(ROW);
        // 但**两支候选色令牌一个字节没变**：仍是日间纯黑 / 夜间纯白。
        assertTrue("空位提示的字色候选必须取自 sg_text_primary_day / _night",
                row.contains("R.color.sg_text_primary_day")
                        && row.contains("R.color.sg_text_primary_night"));
        assertTrue("字色必须经 BackdropLuminance.inkOnGlass 按实测面亮度挑",
                row.contains("BackdropLuminance.inkOnGlass("));
        assertFalse("**不许**把字色写成 alpha 很低的「壁纸透色」（dock_text_tertiary 那套）",
                row.contains("R.color.dock_text_tertiary"));
        assertFalse("**不许**动 dock_icon_secondary 这类半透白——它们压亮壁纸一样读不出来",
                row.contains("R.color.dock_icon_secondary"));
    }

    /**
     *
     * <p>槽位标签压的是<b>壁纸</b>，这一格压的是<b>自己的玻璃面</b>——
     * 两者的「该用多深的字」不同。共用一套时，实拍（浅色壁纸·夜间档）
     * 那一格成了 (253,254,255) 的白底配白字，整行看不见。
     */
    @Test
    public void theHintTextDoesNotBorrowTheSlotLabelColour() throws IOException {
        String row = read(ROW);
        assertTrue("这一格有自己的底，字色必须自己取（不许复用 labelColor）",
                row.contains("int color = inkOnAddCell();"));
        // 只查 paintAddCellText 这一支：槽位标签用 labelColor 是对的（它压的是壁纸），
        // 只有「空位提示这一格」不许借用它。
        int start = row.indexOf("private void paintAddCellText()");
        assertTrue("找不到 paintAddCellText", start > 0);
        String body = row.substring(start, start + 700);
        assertFalse("**不许**用 labelColor（那是槽位标签的字色，压的是壁纸）",
                body.contains("labelColor"));
    }

    // ------------------------------------------------------------ 3. 对比度：两档都要 ≥4.5:1

    /**
     *
     * <p>改前这里算的是「55% 白玻璃压纯黑壁纸」，那是旧底板的口径；
     * 现在底是 {@code 0x1A}，最坏情况仍是纯黑壁纸，面亮度更低——
     * 但因为字色<b>按面亮度挑</b>（深底挑白字），对比度反而更高。
     * 这一条对两支字色都算一遍，取<b>实际会被挑中的那支</b>。
     */
    @Test
    public void dayHintTextReachesAaOnItsOwnGlassSurface() throws IOException {
        assertContrastOnGlass(false);
    }

    @Test
    public void nightHintTextReachesAaOnItsOwnGlassSurface() throws IOException {
        assertContrastOnGlass(true);
    }

    /**
     * 「{@code 0x1A} 玻璃 + 壁纸 → 面亮度 → 挑字色 → 量对比度」整条链，对纯黑 / 纯白壁纸都过 4.5:1。
     *
     * @param night true 表示夜间档（黑玻璃）
     */
    private void assertContrastOnGlass(boolean night) throws IOException {
        String colors = read(COLORS);
        String token = night ? "sg_main_glass_night" : "sg_main_glass_day";
        float glassAlpha = alphaOf(colors, token);
        float[] glass = rgbOf(colors, token);
        float[] dark = rgbOf(colors, "sg_text_primary_day");
        float[] light = rgbOf(colors, "sg_text_primary_night");
        float[][] wallpapers = {{0f, 0f, 0f}, {1f, 1f, 1f}};
        for (float[] wallpaper : wallpapers) {
            float[] surface = {
                    glass[1] * glassAlpha + wallpaper[0] * (1 - glassAlpha),
                    glass[2] * glassAlpha + wallpaper[1] * (1 - glassAlpha),
                    glass[3] * glassAlpha + wallpaper[2] * (1 - glassAlpha)};
            float[] surfaceArgb = {1f, surface[0], surface[1], surface[2]};
            float[] ink = contrast(dark, surfaceArgb) >= contrast(light, surfaceArgb)
                    ? dark : light;
            double ratio = contrast(ink, surfaceArgb);
            assertTrue("档 night=" + night + " 压壁纸 " + wallpaper[0]
                            + " 时挑出来的字色只有 " + String.format("%.2f", ratio)
                            + ":1，必须 ≥ " + AA, ratio >= AA);
        }
    }

    // ------------------------------------------------------------ 工具（与 check_contrast.py 同算法）

    /** 从 colors.xml 取一个令牌的 [a,r,g,b]（0~1）；缺令牌直接失败，不当通过。 */
    private static float[] argb(String colorsXml, String name) {
        Matcher m = Pattern.compile(
                "<color\\s+name=\"" + Pattern.quote(name) + "\"\\s*>#([0-9A-Fa-f]{6,8})</color>")
                .matcher(colorsXml);
        assertTrue("colors.xml 里找不到令牌 " + name, m.find());
        String hex = m.group(1);
        if (hex.length() == 6) {
            return new float[]{1f, ch(hex, 0), ch(hex, 2), ch(hex, 4)};
        }
        return new float[]{ch(hex, 0), ch(hex, 2), ch(hex, 4), ch(hex, 6)};
    }

    /** 令牌的 RGB（丢掉 alpha，补一个满 alpha 以便直接进 {@link #composite}）。 */
    private static float[] rgbOf(String colorsXml, String name) {
        float[] argb = argb(colorsXml, name);
        return new float[]{1f, argb[1], argb[2], argb[3]};
    }

    /** 令牌的 alpha（0~1）；六位十六进制的令牌恒为 1。 */
    private static float alphaOf(String colorsXml, String name) {
        return argb(colorsXml, name)[0];
    }

    private static float ch(String hex, int at) {
        return Integer.parseInt(hex.substring(at, at + 2), 16) / 255f;
    }

    /** 半透明前景压到不透明背景上的合成色。 */
    private static float[] composite(float[] argb, float[] backdrop) {
        float a = argb[0];
        return new float[]{
                argb[1] * a + backdrop[0] * (1 - a),
                argb[2] * a + backdrop[1] * (1 - a),
                argb[3] * a + backdrop[2] * (1 - a)};
    }

    /** WCAG 对比度：前景可能带 alpha，这里先合成到不透明底上再比。 */
    private static double contrast(float[] fgArgb, float[] opaqueBackdrop) {
        float[] fg = composite(fgArgb, opaqueBackdrop);
        double lf = luminance(fg);
        double lb = luminance(opaqueBackdrop);
        double hi = Math.max(lf, lb);
        double lo = Math.min(lf, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double luminance(float[] rgb) {
        return 0.2126 * channel(rgb[0]) + 0.7152 * channel(rgb[1]) + 0.0722 * channel(rgb[2]);
    }

    private static double channel(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static String read(String path) throws IOException {
        File direct = new File(path);
        File file = direct.isFile() ? direct : new File("..", path);
        assertTrue("找不到 " + path + "，当前目录 " + new File(".").getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 去掉 XML 注释：本类判的是「文件真的写了什么」，注释里举例说明的色值不该被判中。 */
    private static String stripComments(String xml) {
        return xml.replaceAll("(?s)<!--.*?-->", "");
    }
}
