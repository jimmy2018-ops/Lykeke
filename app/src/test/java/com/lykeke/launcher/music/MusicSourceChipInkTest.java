package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * 不是按日夜档取。
 *
 * 日档配夜景壁纸时，「云盘」2.43:1、「收音机」2.42:1；夜档同理会反（1.39:1 / 1.45:1）。
 * 根因是未选中片直接取 {@code SoftGlassScheme.ROLE_TEXT_PRIMARY}（日档纯黑 / 夜档纯白）——
 * 那等于假设「日档的壁纸是浅的」，而这片是 10% 玻璃底，
 * 字真正压着的是<b>用户自选的那张图</b>。
 *
 * <p><b>修法</b>（界面规范 §8.9.2.1）：与曲库页分类片
 * （{@code MusicLibraryTabChips}）同一套 {@code ui/GlassTextInk} 链——
 * 按实测面亮度在纯黑 / 纯白里挑；且因为造片时视图还没有宽高，必须<b>等布局回来补刷</b>。
 *
 * <p><b>为什么用源码断言而不是 JVM 实例断言</b>：工程没有 Robolectric，
 * 造不出 {@code TextView} / 壁纸位图。像素结论由本轮实拍兜。
 */
public class MusicSourceChipInkTest {

    private static final String CHIP =
            "app/src/main/java/com/lykeke/launcher/music/SourceChip.java";
    private static final String BAR =
            "app/src/main/java/com/lykeke/launcher/music/MusicSourceBar.java";

    /**
     * 未选中片的字不许再按档取 {@code ROLE_TEXT_PRIMARY}。
     *
     * <p><b>变异自证</b>：把 {@code chip.setTextColor(glassInk(...))} 换回
     * {@code chip.setTextColor(primary)}，本断言红。
     */
    @Test
    public void theUnselectedChipUsesTheAdaptiveInkChainNotTheTierColor() throws Exception {
        String code = codeOnly(read(CHIP));
        assertTrue("未选中片必须走 `glassInk`（按实测面亮度挑）",
                code.contains("chip.setTextColor(glassInk("));
        assertFalse("不许再按档取主文字色——日档配夜景壁纸就是黑字压深底",
                code.contains("chip.setTextColor(primary)"));
        assertTrue("挑色必须交给 GlassTextInk.primaryOnGlass（全站同一条链）",
                code.contains("GlassTextInk.primaryOnGlass("));
        assertFalse("不许自己在新片里写一个色值或阈值",
                code.contains("contrastRatio"));
    }

    /**
     * 层序必须把<b>整页那层 MAIN 玻璃</b>算进去（少算一层就把面算暗、墨色偏亮）。
     *
     * <p><b>变异自证</b>：把层序从「MAIN + MAIN」改成只有一层，本断言红。
     */
    @Test
    public void bothGlassLayersAreComposed() throws Exception {
        String code = codeOnly(read(CHIP));
        assertTrue("片自己的底是 MAIN 玻璃（与造片时同一支）",
                code.contains("GlassArea.MAIN"));
        assertTrue("层序要自下而上两层：整页那层 + 片自己那层",
                code.contains("GlassArea.MAIN,\n                com.lykeke.launcher.ui.GlassArea.MAIN")
                        || code.contains("GlassArea.MAIN, com.lykeke.launcher.ui.GlassArea.MAIN"));
    }

    /**
     * 必须<b>等布局回来补刷</b>——造片那一刻视图还没有宽高，采样恒为 NaN。
     *
     * <p><b>变异自证</b>：把 {@code watchChipsAfterLayout()} 那一处删掉（本断言红）——
     * 那时补刷永远跑不到，屏上仍是按档兜底的黑字。
     */
    @Test
    public void theChipInkIsRepickedAfterLayout() throws Exception {
        String code = codeOnly(read(BAR));
        assertTrue("重铺之后要挂一次「布局回来再补刷」",
                code.contains("watchChipsAfterLayout()"));
        assertTrue("补刷要真的重挑墨色", code.contains("refreshChipInk()"));
        assertTrue("重挑交给 SourceChip（口径只在那一处）",
                code.contains("SourceChip.refreshInk(bar)"));
        assertTrue("补刷只做一次就摘监听，不攒监听",
                code.contains("removeOnLayoutChangeListener(this)"));
    }

    /**
     * 选中片<b>不参与</b>壁纸采样（它是墨底反相字，字色与底成对）。
     *
     * <p><b>变异自证</b>：把 {@code if (chip.getCurrentTextColor() == pageBg)} 删掉，
     * 本断言红——选中片的字会被当成未选中片重挑，变成黑字压黑底。
     */
    @Test
    public void theSelectedChipIsSkipped() throws Exception {
        String code = codeOnly(read(CHIP));
        assertTrue("选中片按「字色 == 当档页底色」认出来并跳过",
                code.contains("chip.getCurrentTextColor() == pageBg"));
        assertEquals("选中片只该有一处判据", 1, count(code, "getCurrentTextColor() == pageBg"));
    }

    // ---------------- 工具 ----------------

    private static String codeOnly(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            if (source.startsWith("/*", i)) {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? source.length() : end + 2;
                continue;
            }
            if (source.startsWith("//", i)) {
                int end = source.indexOf('\n', i);
                i = end < 0 ? source.length() : end;
                continue;
            }
            out.append(source.charAt(i));
            i++;
        }
        return out.toString();
    }

    private static int count(String haystack, String needle) {
        int total = 0;
        int at = haystack.indexOf(needle);
        while (at >= 0) {
            total++;
            at = haystack.indexOf(needle, at + needle.length());
        }
        return total;
    }

    private static String read(String relativePath) throws Exception {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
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
}
