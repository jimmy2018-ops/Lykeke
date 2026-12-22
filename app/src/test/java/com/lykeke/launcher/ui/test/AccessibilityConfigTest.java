package com.lykeke.launcher.ui.test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 无障碍配置静态守卫（读源文件，不起 Android 框架）。
 *
 * <p>守的是 {@code 架构文档 §7 R2} 那个<b>致命且静默</b>的失败：
 * XML 漏写 {@code canRequestFilterKeyEvents} 时服务能起来、能授权、
 * {@code onKeyEvent} 永不回调、无任何报错——真机上极难定位。
 * 这里直接解析 XML 与 manifest，缺任一属性即红。
 *
 * <p>另一条守卫：{@code accessibilityEventTypes} 不能写 {@code keyObserver}。
 * AOSP 该属性是枚举 flags，没有这个值，写进去 AAPT 编译期即报
 * {@code incompatible with attribute}，装不进包。
 */
public class AccessibilityConfigTest {

    private static final String XML_PATH =
            "app/src/main/res/xml/key_capture_accessibility.xml";
    private static final String NAV_XML_PATH =
            "app/src/main/res/xml/global_action_accessibility.xml";
    private static final String MANIFEST_PATH = "app/src/main/AndroidManifest.xml";

    private static String accessibilityXml;
    private static String navXml;
    private static String manifest;

    @BeforeClass
    public static void loadSources() throws IOException {
        accessibilityXml = stripComments(read(XML_PATH));
        navXml = stripComments(read(NAV_XML_PATH));
        manifest = read(MANIFEST_PATH);
    }

    /**
     * 抹掉 XML 注释。
     *
     * <p>能力声明的注释里会写明「不写 canRequestFilterKeyEvents」，不抹掉的话
     * 「这个属性不存在」的断言会被注释本身命中，报出一条假失败。
     */
    private static String stripComments(String xml) {
        return xml.replaceAll("(?s)<!--.*?-->", "");
    }

    // ---------------- 无障碍 XML ----------------

    @Test
    public void canRequestFilterKeyEventsIsTrue() {
        assertTrue("漏写这条是致命且静默的失败：服务能起来、onKeyEvent 永不回调、无报错",
                accessibilityXml.contains("android:canRequestFilterKeyEvents=\"true\""));
    }

    @Test
    public void filterKeyFlagIsDeclared() {
        assertTrue("没有 flagRequestFilterKeyEvents，服务收到事件流但收不到按键",
                accessibilityXml.contains("android:accessibilityFlags=\"flagRequestFilterKeyEvents\""));
    }

    @Test
    public void eventTypesIsNotKeyObserver() {
        assertFalse("AOSP 没有 keyObserver 这个枚举值，写进去 AAPT 编译期即报错",
                accessibilityXml.contains("keyObserver"));
        assertTrue("取最大集 typeAllMask",
                accessibilityXml.contains("android:accessibilityEventTypes=\"typeAllMask\""));
    }

    @Test
    public void windowContentIsNotRequested() {
        assertTrue("明示不读屏幕内容，授权页才不会出现吓人的描述",
                accessibilityXml.contains("android:canRetrieveWindowContent=\"false\""));
    }

    @Test
    public void descriptionComesFromStringResource() {
        assertTrue("描述必须是资源引用，便于随语言/文案调整",
                accessibilityXml.contains("android:description=\"@string/accessibility_key_capture_desc\""));
    }

    // ---------------- manifest ----------------

    @Test
    public void serviceIsRegisteredWithBindPermission() {
        assertTrue("必须受 BIND_ACCESSIBILITY_SERVICE 保护：系统用它绑定，别的 App 拿不到",
                manifest.contains("android:permission=\"android.permission.BIND_ACCESSIBILITY_SERVICE\""));
        assertTrue(manifest.contains("android:name=\".ui.KeyCaptureService\""));
    }

    @Test
    public void serviceIsExported() {
        assertTrue("必须导出，否则系统绑不上；安全性由上面的权限保证",
                manifest.contains("android:exported=\"true\""));
    }

    @Test
    public void serviceDeclaresAccessibilityIntentFilter() {
        assertTrue(manifest.contains(
                "<action android:name=\"android.accessibilityservice.AccessibilityService\" />"));
    }

    @Test
    public void servicePointsAtTheConfigXml() {
        assertTrue(manifest.contains(
                "android:resource=\"@xml/key_capture_accessibility\""));
        assertTrue(manifest.contains(
                "android:name=\"android.accessibilityservice\""));
    }

    @Test
    public void noUsesPermissionForAccessibility() {
        assertFalse("BIND_ACCESSIBILITY_SERVICE 是 signature 级，App 申请也拿不到；"
                        + "它只出现在 service 的 android:permission 上",
                manifest.contains("<uses-permission android:name=\"android.permission.BIND_ACCESSIBILITY_SERVICE\""));
    }


    @Test
    public void navServiceDeclaresNoGestureAndNoWindowContent() {
        assertTrue("canPerformGestures 必须显式写 false：三个导航动作走 performGlobalAction，"
                        + "与手势无关，写 true 会让授权页展示用不到的能力面",
                navXml.contains("android:canPerformGestures=\"false\""));
        assertTrue(navXml.contains("android:canRetrieveWindowContent=\"false\""));
        assertTrue(navXml.contains("android:accessibilityFeedbackType=\"feedbackGeneric\""));
    }

    @Test
    public void navServiceDoesNotShareKeyFilterCapability() {
        assertFalse("导航服务不抓、不拦按键——键过滤是 ui/KeyCaptureService 的职责，"
                        + "两份能力面刻意不重叠",
                navXml.contains("canRequestFilterKeyEvents"));
        assertFalse(navXml.contains("flagRequestFilterKeyEvents"));
    }

    @Test
    public void navServiceDescriptionComesFromStringResource() {
        assertTrue("描述必须是资源引用，便于随语言 / 文案调整",
                navXml.contains("android:description=\"@string/accessibility_global_action_desc\""));
    }

    @Test
    public void navServiceIsRegisteredWithBindPermission() {
        assertTrue("manifest 必须声明导航动作服务",
                manifest.contains("android:name=\".floatball.GlobalActionService\""));
        assertTrue("必须指向它自己的能力声明，不能复用抓码那份",
                manifest.contains("android:resource=\"@xml/global_action_accessibility\""));
        assertTrue("未导出系统绑不上；受 BIND_ACCESSIBILITY_SERVICE 保护",
                manifest.contains("android:permission=\"android.permission.BIND_ACCESSIBILITY_SERVICE\""));
        assertTrue(manifest.contains("android:label=\"@string/global_action_title\""));
    }

    // ---------------- 工具 ----------------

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
        Path cwd = Paths.get("").toAbsolutePath();
        fail("找不到 " + relativePath + "，当前目录 " + cwd);
        return "";
    }
}
