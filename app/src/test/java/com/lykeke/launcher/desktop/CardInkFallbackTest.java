package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.daynight.InkOnBackdrop;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <b>视频壁纸态</b>的日档桌面上，天气卡 / 胎压卡 / 桌面小部件三张卡的
 * <b>卡面亮度中位只有 24~35</b>，而卡内字是深色 → 字底对比度
 * <b>1.02:1 / 1.03:1 / 1.34:1</b>（夜档同屏全部达标 13.62~21.00:1）。
 *
 * <p><b>根因与壁纸那条链同源，但兜底位置不同</b>：
 * <ul>
 *   <li>D-2 是「压在<b>壁纸</b>上的字」（{@code daynight/DayNightText} → {@code WallpaperInk}）；</li>
 *   <li>D-9 是「压在<b>卡片</b>上的字」（{@code desktop/CardBackdropHost#applyInkFallback}）。</li>
 * </ul>
 * <b>只改壁纸那条链并不会让卡片上的字变可读</b>——所以两条链要分别改。
 *
 * <p><b>改法</b>：卡片侧原先是「采不到就<b>什么都不做</b>」，
 * 于是字留在<b>上一档刷的色</b>上（日间档 = 深字），压在黑卡面上 1.02~1.34:1。
 * 现在采不到时<b>按纯黑面</b>算，两档都取<b>浅字</b>——
 * 白字压纯黑底是 <b>21:1</b>，黑字压纯黑底是 <b>1:1</b>，
 * 「两种错法里选错得少的那一种」。
 *
 * <p><b>为什么用源码断言</b>：这一条的本质是「采不到时有没有真的取那一支」，
 * 是一个<b>分支</b>问题——JVM 上没有真 View 与真 Resources，
 * 只能钉住源码里的那一支与它算的面亮度。
 */
public class CardInkFallbackTest {

    /** 卡片侧兜底那一支的源码。 */
    private static final String HOST =
            "app/src/main/java/com/lykeke/launcher/desktop/CardBackdropHost.java";

    /** 主文字档 · 日间：纯黑（{@code sg_text_primary_day}）。 */
    private static final int DARK = 0xFF000000;

    /** 主文字档 · 夜间：纯白（{@code sg_text_primary_night}）。 */
    private static final int LIGHT = 0xFFFFFFFF;

    /** 兜底面：采不到卡面时按纯黑面（相对亮度 0）算。 */
    private static final double BLACK_SURFACE = 0.0;

    /** 采不到时按纯黑面算，两档都取浅字。 */
    @Test
    public void unknownCardSurfaceTakesTheLightInk() {
        int ink = InkOnBackdrop.inkFor(BLACK_SURFACE, DARK, LIGHT);
        assertEquals("纯黑卡面上必须取浅字（白字 21:1，黑字 1:1）",
                InkOnBackdrop.LIGHT, ink);
        assertEquals("浅字必须是纯白", LIGHT,
                ink == InkOnBackdrop.DARK ? DARK : LIGHT);
    }

    /** 那一支必须过正文门槛——不然改完还是读不清。 */
    @Test
    public void theFallbackMeetsTheBodyThreshold() {
        double ratio = InkOnBackdrop.contrastRatio(
                InkOnBackdrop.relativeLuminance(LIGHT), BLACK_SURFACE);
        assertTrue("兜底字压纯黑底必须 ≥ 4.5:1，实际 " + ratio, ratio >= 4.5);
    }

    /**
     * 源码上：采不到时<b>不许再「什么都不做」</b>。
     *
     * <p>改前那一支是 {@code if (Double.isNaN(composed)) { return; }}——
     * 字留在上一档刷的色上，日间档 = 深字，压黑卡面 1.02~1.34:1。
     */
    @Test
    public void theSourceNoLongerReturnsEarlyOnAnUnknownSurface() throws IOException {
        String code = stripComments(read(HOST));
        assertFalse("采不到卡面时不许再原样保留字色（那是 1.02~1.34:1 的那一支）",
                code.contains("if (Double.isNaN(composed)) {\n            return;\n        }"));
    }

    /** 源码上：采不到时按<b>纯黑面</b>算，不是按中性灰。 */
    @Test
    public void theSourceTreatsAnUnknownSurfaceAsBlack() throws IOException {
        String code = stripComments(read(HOST));
        assertTrue("采不到卡面时必须按纯黑面（0.0）算",
                code.contains("Double.isNaN(composed) ? 0.0 : composed"));
    }

    /** 源码上：那次重刷必须把<b>次文字</b>也带上（次文字够不着会升级到主文字那一档）。 */
    @Test
    public void theSecondaryTextIsRepaintedWithTheSameSurface() throws IOException {
        String code = stripComments(read(HOST));
        assertTrue("次文字兜底必须吃同一个面亮度（不许仍吃采不到的那一支）",
                code.contains("applySecondaryFallback(res, surface, dark, light)"));
    }

    // ---------------- 工具 ----------------

    /** 去掉注释：断言看的是<b>代码</b>，类注释里提到某个词不算「用了那个词」。 */
    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    private static String read(String relativePath) throws IOException {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        if (dir == null) {
            throw new IllegalStateException("找不到仓库根（settings.gradle 所在目录）");
        }
        return new String(Files.readAllBytes(new File(dir, relativePath).toPath()),
                Charset.forName("UTF-8"));
    }
}
