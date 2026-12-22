package com.lykeke.launcher.ui;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>为什么要静态扫描</b>：辉光是「封面后面那一层」，必须画在
 * {@code super.dispatchDraw(canvas)} <b>之前</b>。写反了不会崩、不会报错，
 * 只是那一圈 30% 不透明的光糊在唱片<b>表面</b>上——观感是「封面发绿」，
 * 而不是「背后有光」。这类错误在单测里无从断言（{@code CoverGlowPainter} 不知道
 * 调用方的时序），只能扫源码把它钉住。
 *
 * <p>扫的是两个真实调用点：{@code desktop/MusicCardView} 与 {@code music/MusicPageView}。
 * 两条都要求 {@code glow.draw} / {@code glowPainter.draw} 出现在
 * {@code super.dispatchDraw} 之前。
 */
public class GlowDrawOrderTest {

    private static final String CARD =
            "app/src/main/java/com/lykeke/launcher/desktop/MusicCardView.java";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/music/MusicPageView.java";

    @Test
    public void cardDrawsGlowBeforeCover() throws Exception {
        String source = codeOnly(read(CARD));
        int glow = source.indexOf("glow.draw(canvas, ivCover");
        int superDraw = source.indexOf("super.dispatchDraw(canvas)");
        assertTrue(CARD + " 里必须调用 glow.draw", glow >= 0);
        assertTrue(CARD + " 里必须有 super.dispatchDraw", superDraw >= 0);
        assertTrue("辉光必须画在 super.dispatchDraw 之前——"
                        + "写在之后就是把光糊在封面上面（早期迭代修的就是这个）",
                glow < superDraw);
    }

    @Test
    public void pageDrawsGlowBeforeCoverButRingAfter() throws Exception {
        String source = codeOnly(read(PAGE));
        int glow = source.indexOf("glowPainter.draw(canvas, art");
        int superDraw = source.indexOf("super.dispatchDraw(canvas)");
        int ring = source.indexOf("ringPainter.drawAround(");
        assertTrue(PAGE + " 里必须调用 glowPainter.draw", glow >= 0);
        assertTrue(PAGE + " 里必须调用 ringPainter.drawAround", ring >= 0);
        assertTrue("辉光在 super 之前", glow < superDraw);
        assertTrue("环形进度在 super 之后（3dp 细环要压在封面边缘之上才看得清）",
                ring > superDraw);
    }

    /**
     * 去掉注释，只留代码。
     *
     * <p><b>为什么必须去注释</b>：两个调用点的类注释里都写着
     * 「原来写在 {@code super.dispatchDraw(canvas)} 之后」这句解释，直接
     * {@code indexOf} 会命中注释里那一处、把顺序判反——本测试第一版就是这么红的。
     * 守卫要守的是<b>代码</b>的顺序，不是解释里的引用。
     */
    private static String codeOnly(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            if (source.startsWith("//", i)) {
                int end = source.indexOf('\n', i);
                i = end < 0 ? source.length() : end;
                continue;
            }
            if (source.startsWith("/*", i)) {
                int end = source.indexOf("*/", i + 2);
                i = end < 0 ? source.length() : end + 2;
                continue;
            }
            out.append(source.charAt(i));
            i++;
        }
        return out.toString();
    }

    /** 相对仓库根的路径；Gradle 的测试工作目录是模块目录，两种都试一次。 */
    private static String read(String relativePath) throws Exception {
        List<File> candidates = new ArrayList<File>();
        candidates.add(new File(relativePath));
        candidates.add(new File("..", relativePath));
        for (File candidate : candidates) {
            if (candidate.isFile()) {
                return new String(Files.readAllBytes(candidate.toPath()),
                        Charset.forName("UTF-8"));
            }
        }
        fail("找不到 " + relativePath);
        return "";
    }
}
