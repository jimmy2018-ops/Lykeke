package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * 顶部那条「上次连续两次刚启动就退出…」与底部那条首启「还不是默认桌面」。
 * 时钟 {@code [16,12][151,82]} 被顶部横条文字 {@code [0,12][1184,31]} 压住。
 *
 * <p><b>根因</b>：两个入口「没传的那一轴」被当成 <b>0（撤掉）</b>——
 * {@code apply(container, top)} 走的是 {@code apply(container, top, 0)}，
 * {@code applyBottom(container, bottom)} 走的是 {@code apply(container, 0, bottom)}。
 * 于是谁最后写谁赢：顶部让位把时钟推到 y=56（实测），
 * 底部提示条随后把它改回 0，时钟回到 y=12，正压在横条那一条上。
 *
 * <p><b>为什么用源码断言而不是 JVM 实例断言</b>：工程没有 Robolectric，
 * 造不出 View 与 {@code FrameLayout} 的测量/布局。但这条缺陷的成因完全是
 * 「一个轴被另一轴的调用清零」，是<b>入口语义</b>，读源码即可钉死；
 * 真正的像素结论由 {@code build-tmp/r301b_*} 那组 dump 与本轮实拍兜。
 */
public class ModeContentInsetAxesTest {

    private static final String SOURCE =
            "app/src/main/java/com/lykeke/launcher/desktop/ModeContentInset.java";

    /**
     * 两个单轴入口<b>不许</b>把自己不负责的那一轴写成 0。
     *
     * <p><b>变异自证</b>：把 {@code applyBottom} 的 {@code applyAxes(container, null, …)}
     * 换回 {@code applyAxes(container, 0, …)}（本断言红），
     * 或把 {@code apply} 的 {@code applyAxes(container, …, null)} 换回 0（本断言红）。
     *
     * <p>判据用的是 {@code null} 这个「这一轴不动」的语义：
     * 上轴入口传的下轴必须是 {@code null}，下轴入口传的上轴必须是 {@code null}。
     */
    @Test
    public void eachSingleAxisEntryLeavesTheOtherAxisAlone() {
        String code = codeOf(SOURCE);
        assertTrue("上轴入口必须只写上轴：applyAxes(container, Math.max(0, topPx), null)",
                code.contains("applyAxes(container, Math.max(0, topPx), null)"));
        assertTrue("下轴入口必须只写下轴：applyAxes(container, null, Math.max(0, bottomPx))",
                code.contains("applyAxes(container, null, Math.max(0, bottomPx))"));
        assertTrue("两轴已生效的让位量必须逐视图各记一份（不是共用一个数）",
                code.contains("APPLIED_INSETS"));
    }

    /**
     * {@code null} 表示「这一轴不动」，非 null 才写入。
     *
     * <p><b>变异自证</b>：把 {@code if (topPx != null)} 改成无条件写入，本断言红——
     * 那样下轴入口又会把上轴清零，回到本轮修掉的坏态。
     */
    @Test
    public void aNullAxisKeepsThePreviousValue() {
        String code = codeOf(SOURCE);
        assertTrue("上轴只在给了值时才写", code.contains("if (topPx != null)"));
        assertTrue("下轴只在给了值时才写", code.contains("if (bottomPx != null)"));
    }

    /**
     *
     * <p>壁纸底座也是容器的子视图：给容器加内边距等于把壁纸一起推下去，
     * 屏幕顶部露出来的是主题根背景，玻璃底下就没东西可透。
     */
    @Test
    public void insetsStillGoToTheContentLayerOnly() {
        String code = codeOf(SOURCE);
        assertTrue("必须跳过「底」那一层", code.contains("isBackdrop("));
        assertTrue("两轴都记在 APPLIED_INSETS 里再叠加到原值上",
                code.contains("rememberedTop + applied[0]"));
        assertEquals("原值只记一次，第二次起不再读 padding", 1, count(code, "ORIGINAL_TOP.get(view)"));
    }

    // ---------------- 工具 ----------------

    /** 去掉块注释与行注释——要数的是真代码，不是 javadoc 里的 {@code @link}。 */
    private static String codeOf(String relativePath) {
        String source;
        try {
            java.io.File file = new java.io.File(repoRoot(), relativePath);
            source = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.Charset.forName("UTF-8"));
        } catch (java.io.IOException e) {
            throw new AssertionError("读不到 " + relativePath, e);
        }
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

    private static java.io.File repoRoot() {
        java.io.File dir = new java.io.File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new java.io.File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new java.io.File(".").getAbsoluteFile();
    }
}
