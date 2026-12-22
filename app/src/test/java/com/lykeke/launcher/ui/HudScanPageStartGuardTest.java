package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>弹层要真的 View 才能跑，JVM 上不实例化（同 {@link HudSettingsPageTest} 的口径）；
 * 这里用源码守卫把两条修复钉住，免得以后又被「顺手重构」改回去：
 *
 * <ol>
 *   <li><b>起扫不能拿 {@code state.isSearching()} 当判据</b>：{@code HudScanState}
 *       的初始态就是 {@code SEARCHING}（{@code HudScanStateTest.freshStateIsSearchingAndEmpty}），
 *       于是第一次 {@code start()} 会直接 return——扫描器与计时链都没挂，界面永远
 *       「正在找…」，30 秒超时也永不触发。</li>
 *   <li><b>关扫描层不能先 cancel 再置空</b>：{@code HudScanPage.cancel()} 会回调
 *       onCancel（宿主 {@code closeScanLayer}），那时 {@code scanLayer} 仍非空
 *       → 无限递归 → 点「关闭」直接 {@code StackOverflowError}。</li>
 * </ol>
 */
public class HudScanPageStartGuardTest {

    private static final String SCAN =
            "app/src/main/java/com/lykeke/launcher/ui/HudScanPage.java";
    private static final String SETTINGS =
            "app/src/main/java/com/lykeke/launcher/ui/HudSettingsPage.java";

    // ---------------- 1. 起扫判据是页面自己的 scanStarted ----------------

    @Test
    public void startDoesNotUseStateIsSearchingAsTheGuard() throws IOException {
        String src = read(SCAN);
        int start = src.indexOf("public void start()");
        assertTrue("start() 必须还在", start > 0);
        String body = src.substring(start, Math.min(src.length(), start + 900));
        assertFalse("起扫不能拿 state.isSearching() 当判据（初始态就是 SEARCHING）",
                body.contains("if (state.isSearching())"));
        assertTrue("起扫要判页面自己的 scanStarted", body.contains("if (scanStarted)"));
    }

    /** 起扫之前先把 scanStarted 置真，失败/停止/取消/超时都要能复位。 */
    @Test
    public void scanStartedIsSetAndClearedInEveryTerminalPath() throws IOException {
        String src = read(SCAN);
        int start = src.indexOf("public void start()");
        String body = src.substring(start, Math.min(src.length(), start + 900));
        assertTrue("起扫要置 scanStarted = true", body.contains("scanStarted = true;"));
        String stop = src.substring(src.indexOf("private void stopScanner()"));
        assertTrue("stopScanner 要复位 scanStarted",
                stop.substring(0, Math.min(stop.length(), 300)).contains("scanStarted = false;"));
    }

    // ---------------- 2. 关扫描层先摘引用再 cancel ----------------

    @Test
    public void closeScanLayerDetachesBeforeCancel() throws IOException {
        String src = read(SETTINGS);
        int close = src.indexOf("void closeScanLayer()");
        assertTrue("closeScanLayer() 必须还在", close > 0);
        String body = src.substring(close, Math.min(src.length(), close + 1200));
        int detach = body.indexOf("scanLayer = null;");
        int call = body.indexOf("page.cancel();");
        assertTrue("必须先 scanLayer = null", detach > 0);
        assertTrue("必须调 page.cancel()", call > 0);
        assertTrue("先摘引用再 cancel（否则 onCancel 回调进来无限递归）", detach < call);
    }

    /** 靠局部变量 page 收尾，不能再用已经被置空的 scanLayer 字段。 */
    @Test
    public void closeScanLayerUsesTheLocalPageAfterDetaching() throws IOException {
        String src = read(SETTINGS);
        int close = src.indexOf("void closeScanLayer()");
        String body = src.substring(close, Math.min(src.length(), close + 1200));
        int call = body.indexOf("page.cancel();");
        String after = body.substring(call);
        assertTrue("移除视图要用局部 page，不能再碰被置空的 scanLayer",
                after.contains("removeView(page)") || after.contains("removeView(scanLayerHost)"));
        assertFalse("cancel 之后不许再引用 scanLayer 字段", after.contains("scanLayer.cancel()"));
    }

    private static String read(String relativePath) throws IOException {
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
