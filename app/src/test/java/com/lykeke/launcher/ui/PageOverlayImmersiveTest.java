package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.desktop.DockBarController;
import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 *
 * <p>缺口长什么样：{@code PageOverlay} 的弹层是 {@code new Dialog(host)} —— <b>独立的一个窗口</b>。
 * 宿主 {@code ImmersiveActivity} 只把自己的 decorView 标志位写好，管不到这块新窗口；
 * 弹层一获得焦点，系统按弹层的标志位（没有）重新评估，底部三键就回来了。
 * 这个 bug 编译得过、单测跑得过（JVM 里没有窗口），只有真机看得见——
 * 所以把「弹层必须自己贴一次」钉成源码级断言。
 *
 * <p>四条锁定：
 * <ol>
 *   <li>弹层在 {@code dialog.show()} 之前给自己的窗口贴了标志位；</li>
 *   <li>贴的标志位与宿主的<b>同一套</b>（复用 {@code DockBarWindowApplier}，不复制常量）；</li>
 *   <li>能力门照用，没有绕过 {@code canHideSystemBars}；</li>
 *   <li>关闭路径不许调 {@code showSystemBars}——那会把宿主的沉浸式一起拆掉。</li>
 * </ol>
 */
public class PageOverlayImmersiveTest {

    private static final String MAIN_JAVA = "app/src/main/java";
    private static final String OVERLAY = MAIN_JAVA + "/com/lykeke/launcher/ui/PageOverlay.java";
    private static final String APPLIER =
            MAIN_JAVA + "/com/lykeke/launcher/desktop/DockBarWindowApplier.java";

    private static String overlay;
    private static String applier;

    @BeforeClass
    public static void loadSources() throws IOException {
        overlay = read(OVERLAY);
        applier = read(APPLIER);
    }

    // ---------------- 调用点在位 ----------------

    @Test
    public void overlayPaintsItsOwnDialogWindow() {
        assertTrue("弹层必须把自己的窗口也贴成沉浸式，否则弹层一开三键就回来",
                overlay.contains("DockBarWindowApplier.applyToWindow(window)"));
        // 断言的是 show() 里的调用点，不是方法体在哪：助手方法定义在 show() 之后很正常，
        // 真正要锁死的是「贴标志位发生在 dialog.show() 之前」这个顺序。
        int paint = indexOf(overlay, "keepSystemBarsHidden(window);");
        int show = indexOf(overlay, "dialog.show();");
        assertTrue("贴标志位的调用点必须存在", paint >= 0);
        assertTrue("贴标志位必须发生在 dialog.show() 之前，展示后再贴会闪一下三键", paint < show);
    }

    @Test
    public void overlayDoesNotCopyTheFlagConstants() {
        assertFalse("标志位组合只许有一份，落在 DockBarWindowApplier",
                overlay.contains("SYSTEM_UI_FLAG"));
        assertFalse("弹层不许自己写 setSystemUiVisibility（那是第二处实现）",
                overlay.contains("setSystemUiVisibility("));
    }

    // ---------------- 能力门不绕过 ----------------

    @Test
    public void overlayAsksTheCapabilityGateFirst() {
        assertTrue("贴标志位之前必须过能力门，不自己比版本",
                overlay.contains("DockBarController.canHideSystemBars(gate)"));
        assertFalse("UI 层不许 import Build 自己判版本",
                overlay.contains("Build.VERSION.SDK_INT"));
    }

    @Test
    public void capabilityGateIsUsableWithoutAnActivity() {
        // 静态判定是弹层路径与 Activity 路径的唯一判定，必须能在没有窗口对象时给出答案
        assertTrue("API 19 起 FEATURE_BASE 恒可用", canHide(19));
        assertTrue("API 34 同样可用", canHide(34));
        assertFalse("能力门缺失时一律不放行，宁可露出系统栏也不误判",
                DockBarController.canHideSystemBars(null));
    }

    // ---------------- 关闭路径无副作用 ----------------

    @Test
    public void dismissPathNeverRestoresTheHostSystemBars() {
        assertFalse("弹层关闭不许调 showSystemBars，那会把宿主的沉浸式一起拆掉",
                overlay.contains("showSystemBars("));
        assertFalse("也不许去 clearImmersive",
                overlay.contains("clearImmersive("));
    }

    // ---------------- 唯一实现仍然只有一处 ----------------

    @Test
    public void applierExposesTheWindowEntryOnTheSameFlags() {
        assertTrue("新增的窗口入口必须复用既有 applyImmersiveTo，不复制常量",
                applier.contains("applyImmersiveTo(window.getDecorView())"));
        assertEquals("setSystemUiVisibility 全工程只此一处",
                2, countOccurrences(applier, "setSystemUiVisibility("));
    }

    // ---------------- 工具 ----------------

    private static boolean canHide(int sdkInt) {
        ICapabilityGate gate = CapabilityGate.forTest(sdkInt);
        return DockBarController.canHideSystemBars(gate);
    }

    private static int indexOf(String text, String needle) {
        return text.indexOf(needle);
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int hit = text.indexOf(needle, from);
            if (hit < 0) {
                return count;
            }
            count++;
            from = hit + needle.length();
        }
    }

    /** 从仓库根读文件；Gradle 单测的 user.dir 是模块目录，两种起点都试。 */
    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return new String(Files.readAllBytes(fromModule.toPath()), Charset.forName("UTF-8"));
        }
        fail("找不到 " + relativePath + "，当前目录 " + Paths.get("").toAbsolutePath());
        return "";
    }
}
