package com.lykeke.launcher.ui;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.NoForceStopPolicy;
import com.lykeke.launcher.domain.SteeringKeySettings;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

/**
 *
 * <hr>
 * <p><b>它守的五条，每一条都对应派单里一句硬要求</b>：
 * <ol>
 *   <li>五份契约都在，且每份都有<b>真实实现</b>（不是空接口）；</li>
 *   <li>两条入口经 {@code PageOverlay} 绑能力门，不直接 {@code startActivity}；</li>
 *   <li><b>零新增权限</b>：manifest 里不许出现 {@code KILL_BACKGROUND_PROCESSES} /
 *       {@code STATUS_BAR} / {@code EXPAND_STATUS_BAR}；</li>
 *   <li><b>零厂商私有数据</b>：新代码里不许出现 {@code com.ecarx}；</li>
 *   <li>置灰项一律 {@code setEnabled(false)} + {@code setFocusable(false)} 两条一起做。</li>
 * </ol>
 *
 * <p><b>为什么用读源码而不是反射</b>：同 {@code SettingsDirectPageTest}——
 * 一个写错但没被执行到的 import 用反射查不出来；源码扫描能如实拦住。
 */
public class PrivilegedWiringTest {

    private static final String MAIN = "app/src/main/java/com/lykeke/launcher/";
    private static final String LAYOUT = "app/src/main/res/layout/";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String MANIFEST = "app/src/main/AndroidManifest.xml";

    private String entries;
    private String privileged;
    private String advanced;
    private String root;

    @Before
    public void load() throws IOException {
        entries = read(MAIN + "PageEntries.java");
        privileged = read(MAIN + "ui/PrivilegedPage.java");
        advanced = read(MAIN + "ui/AdvancedColorPage.java");
        root = read(MAIN + "PrivilegedEntry.java");
    }

    // ---------------- 1. 五份契约都有真实实现 ----------------

    /**
     * 五份契约文件都在（#45 两份、#39、#101、#153 各一份，外加 #118/#119 的纯函数）。
     *
     * <p>逐条点名，缺一个就红——这是「接口先行」最基础的一条：
     * 契约写在哪、谁实现，必须是可数的。
     */
    @Test
    public void everyContractFileExists() throws IOException {
        String[] contracts = {
                MAIN + "domain/INavBarHost.java",
                MAIN + "domain/UnavailableNavBarHost.java",
                MAIN + "floatball/AccessibilityNavBarHost.java",
                MAIN + "domain/IStatusBarHost.java",
                MAIN + "domain/UnavailableStatusBarHost.java",
                MAIN + "domain/ISteeringKeyPolicy.java",
                MAIN + "domain/NoForceStopPolicy.java",
                MAIN + "domain/SteeringKeySettings.java",
                MAIN + "domain/HsvColor.java",
                MAIN + "domain/ColorPickerGuard.java",
                MAIN + "domain/ColorPickerSettings.java",
                MAIN + "ui/HsvPickerView.java",
                MAIN + "domain/IWindowController.java",
                MAIN + "domain/SystemWindowProbe.java",
                MAIN + "domain/WindowLayerPolicy.java",
                MAIN + "floatball/AndroidWindowController.java",
        };
        for (String relative : contracts) {
            assertNotNull("契约或实现缺失：" + relative, read(relative));
        }
    }

    /**
     * 导航栏动作的真实实现必须走既有的无障碍桥，<b>不新增第二个服务</b>。
     *
     * <p>派单原话：「无障碍服务本工程已声明（悬浮球在用），复用同一个服务，不新增」。
     * 这一条用两个断言钉住：全仓仍只有一个 {@code GlobalActionService} 声明，
     * 且新实现只经 {@code GlobalActionBridge} 转发。
     */
    @Test
    public void navActionsReuseTheExistingAccessibilityService() throws IOException {
        String manifest = read(MANIFEST);
        assertEquals("无障碍服务只能有既有那两个",
                2, countOccurrences(manifest, "BIND_ACCESSIBILITY_SERVICE\""));
        assertTrue("既有导航服务声明不许动",
                manifest.contains("android:name=\".floatball.GlobalActionService\""));

        String host = read(MAIN + "floatball/AccessibilityNavBarHost.java");
        assertTrue("动作要经既有的静态桥转发", host.contains("GlobalActionBridge.deliver("));
        assertFalse("不许自己 new 一个 AccessibilityService",
                host.contains("extends AccessibilityService"));
    }

    /** 转向盘键的默认策略必须在那里，且 {@link ISteeringKeyPolicy} 只有一个默认实现。 */
    @Test
    public void theDefaultSteeringPolicyShips() {
        assertTrue("默认档只能拉起导航",
                new NoForceStopPolicy().onSteeringKey(1) ==
                        com.lykeke.launcher.domain.ISteeringKeyPolicy.Decision.LAUNCH_NAVIGATION);
        assertFalse("出厂必须是关的", SteeringKeySettings.DEFAULT_ENABLED);
    }

    // ---------------- 2. 入口经能力门 ----------------

    /** 两条入口都登记在 {@code PageEntries} 里，且各自的业务功能点与能力门对得上。 */
    @Test
    public void bothEntriesGoThroughThePageOverlay() {
        assertTrue("缺特权功能面板入口", entries.contains("R.id.btnPrivileged"));
        assertTrue("缺高级颜色入口", entries.contains("R.id.btnAdvancedColor"));
        assertTrue("要开真页面", entries.contains("PrivilegedEntry.privilegedPage("));
        assertTrue("要开真页面", entries.contains("PrivilegedEntry.advancedColorPage("));
        assertTrue("要过能力门",
                entries.contains("FeatureFlags.FEATURE_PRIVILEGED_PANEL"));
        assertTrue("要过能力门",
                entries.contains("FeatureFlags.FEATURE_ADVANCED_COLOR"));
    }

    /** 两个业务功能点确实登记在总表与能力映射表里。 */
    @Test
    public void theTwoBusinessFeaturesAreRegistered() {
        Set<Integer> seen = new HashSet<Integer>();
        for (int feature : FeatureFlags.businessFeatures()) {
            seen.add(Integer.valueOf(feature));
        }
        assertTrue("1033 没进总表", seen.contains(FeatureFlags.FEATURE_PRIVILEGED_PANEL));
        assertTrue("1034 没进总表", seen.contains(FeatureFlags.FEATURE_ADVANCED_COLOR));
        assertTrue("1035 没进总表", seen.contains(FeatureFlags.FEATURE_WINDOW_LAYER));
        assertTrue("1032 没进总表", seen.contains(FeatureFlags.FEATURE_NAV_BAR_ACTIONS));
    }

    /** 导航栏动作那个业务功能点必须落到 106 号能力（23+），不许落到 BASE。 */
    @Test
    public void navBarActionsMapToTheNewCapability() {
        assertTrue(FeatureFlags.requires(FeatureFlags.FEATURE_NAV_BAR_ACTIONS,
                ICapabilityGate.FEATURE_NAV_BAR_REPLACE));
        assertFalse("不许落到底座能力（那会让 19~22 也显示可用）",
                FeatureFlags.requires(FeatureFlags.FEATURE_NAV_BAR_ACTIONS,
                        ICapabilityGate.FEATURE_BASE));
    }

    /** 双向键可达：两页都接了 FocusChain，且布局里每个可操作项都是可聚焦按钮。 */
    @Test
    public void bothPagesAreKeyboardReachable() throws IOException {
        assertTrue("特权面板要接 FocusChain", privileged.contains("FocusChain.link("));
        assertTrue("高级颜色页要接 FocusChain", advanced.contains("FocusChain.link("));
        String layout = read(LAYOUT + "page_privileged.xml");
        assertTrue("可滚区外要有常驻关闭按钮", layout.contains("@+id/btn_privileged_close"));
        String colorLayout = read(LAYOUT + "page_advanced_color.xml");
        assertTrue("色条必须是可获焦的自绘控件（无触摸屏时靠方向键）",
                colorLayout.contains("com.lykeke.launcher.ui.HsvPickerView"));
    }

    // ---------------- 3. 零新增权限 ----------------

    /**
     * <b>红线：manifest 一个权限都不许新增。</b>
     *
     * <p>派单原文：「不许新增权限；需权限的那半做成接口 + 置灰」。
     * 本轮涉及的三条权限恰好都是最容易「顺手加上」的那几个，逐个点名挡掉。
     *
     * （派单任务 B「补三条小权限」），所以它从本名单移出——留在名单里会让这条断言
     * 与用户批准的事实相反。移出它的同时，本轮用
     * {@code OfflineCapabilityTest} 把它的行为边界钉住
     * （必须用户确认 / 杀前列清单 / 不许自动杀 / 默认不勾 / 保护名单）。
     * 其余五条仍然一条都不许出现在清单里。
     */
    @Test
    public void noNewPermissionIsDeclared() throws IOException {
        String manifest = read(MANIFEST);
        String[] forbidden = {
                "EXPAND_STATUS_BAR",
                "android.permission.STATUS_BAR\"",
                "MANAGE_APP_TOKENS",
                "INTERNAL_SYSTEM_WINDOW",
                "REORDER_TASKS",
        };
        for (String permission : forbidden) {
            assertFalse("不许新增权限：" + permission, manifest.contains(permission));
        }
        // 那半边由行为门禁钉住，不靠「清单里没有它」这条结构保证。
        assertTrue("释放内存要能申请到这条权限",
                manifest.contains("KILL_BACKGROUND_PROCESSES"));
    }

    /** 页面里也不许出现 {@code checkSelfPermission} 之外的权限查询，更不许申请。 */
    @Test
    public void thePagesNeverRequestPermissions() {
        for (String source : new String[]{privileged, advanced}) {
            assertFalse("UI 层不许申请权限", source.contains("requestPermissions("));
            assertFalse("UI 层不许写权限串", source.contains("android.permission."));
        }
    }

    // ---------------- 4. 零厂商私有数据 ----------------

    /** 新代码里不许出现 {@code com.ecarx}：那是厂商私有包名，属 C 类。 */
    @Test
    public void noVendorPackageLeaksIntoTheNewCode() {
        String[] sources = {privileged, advanced, root,
                read0(MAIN + "domain/INavBarHost.java"),
                read0(MAIN + "domain/IStatusBarHost.java"),
                read0(MAIN + "domain/ISteeringKeyPolicy.java"),
                read0(MAIN + "domain/IWindowController.java")};
        for (String source : sources) {
            assertFalse("不许出现厂商私有包名", source.contains("com.ecarx"));
        }
    }

    /** 契约里不许写死任何具体包名（要停谁由用户选、落盘，不写死在代码里）。 */
    @Test
    public void noHardCodedPackageListInTheSteeringContract() {
        String policy = read0(MAIN + "domain/NoForceStopPolicy.java");
        String settings = read0(MAIN + "domain/SteeringKeySettings.java");
        assertFalse("默认策略里不许出现任何包名清单", policy.contains(".com"));
        assertFalse("落盘类里也不许写死包名", settings.contains("com.tencent")
                || settings.contains("android.auto"));
    }

    // ---------------- 5. 置灰两条一起做 ----------------

    /**
     * 置灰必须同时摘焦点。
     *
     * <p>只 {@code setEnabled(false)} 的话，各家固件的方向键遍历策略不一致，
     * 仍会把焦点停在灰按钮上——用户按确认键没反应，正是差距评价里反复出现的那类问题。
     */
    @Test
    public void greyedOutMeansDisabledAndUnfocusable() {
        String code = withoutComments(privileged);
        assertTrue("要有一个统一的置灰出口", code.contains("private static void applyEnabled("));
        assertTrue("置灰要设 enabled", code.contains("button.setEnabled(usable)"));
        assertTrue("置灰必须同时摘焦点", code.contains("button.setFocusable(usable)"));
    }

    /** 取色页：低于 3:1 时保存按钮也必须置灰 + 摘焦点。 */
    @Test
    public void thePickerGreyesSaveWhenContrastIsBlocked() {
        String code = withoutComments(advanced);
        assertTrue("要按校验档位置灰保存",
                code.contains("level != ColorPickerGuard.LEVEL_BLOCK"));
        assertTrue("置灰要设 enabled", code.contains("saveButton.setEnabled(enabled)"));
        assertTrue("置灰必须同时摘焦点", code.contains("saveButton.setFocusable(enabled)"));
        assertTrue("保存前必须再判一次（置灰项仍可能被确认键打到）",
                code.contains("ColorPickerGuard.LEVEL_BLOCK"));
    }

    // ---------------- 6. 字符串齐备 ----------------

    /** 每条「做不到」都要有文案，且文案里要写清缺什么。 */
    @Test
    public void everyUnavailablePathHasAHumanSentence() throws IOException {
        String strings = read(STRINGS);
        String[] names = {
                "privileged_nav_system_bar", "privileged_statusbar_state",
                "privileged_steering_risk", "privileged_window_no_window",
                "advanced_color_blocked", "advanced_color_restore",
        };
        for (String name : names) {
            assertTrue("缺字符串：" + name,
                    strings.contains("<string name=\"" + name + "\">"));
        }
        // 风险那句必须点名「丢数据」
        assertTrue("风险说明要写到「丢数据」", NoForceStopPolicy.FORCE_STOP_RISK.contains("丢数据"));
    }

    // ---------------- 工具 ----------------

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int at = 0;
        while ((at = text.indexOf(needle, at)) >= 0) {
            count++;
            at += needle.length();
        }
        return count;
    }

    private static String read(String relativePath) throws IOException {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertNotNull("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile() ? file : null);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 读文件但失败时返回空串（用于「不该含某物」这类否定断言，缺文件由另一条断言管）。 */
    private static String read0(String relativePath) {
        try {
            return read(relativePath);
        } catch (IOException e) {
            return "";
        }
    }

    /** 去掉行注释与块注释（只用于「代码里有没有这个东西」这类判定）。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /** 常量核对：能力门编号与派单一致。 */
    @Test
    public void capabilityNumbersMatchTheDispatch() {
        assertEquals(106, ICapabilityGate.FEATURE_NAV_BAR_REPLACE);
        assertEquals(1032, FeatureFlags.FEATURE_NAV_BAR_ACTIONS);
        assertEquals(1033, FeatureFlags.FEATURE_PRIVILEGED_PANEL);
        assertEquals(1034, FeatureFlags.FEATURE_ADVANCED_COLOR);
        assertEquals(1035, FeatureFlags.FEATURE_WINDOW_LAYER);
    }

    private static void assertEquals(String message, int expected, int actual) {
        org.junit.Assert.assertEquals(message, expected, actual);
    }

    private static void assertEquals(int expected, int actual) {
        org.junit.Assert.assertEquals(expected, actual);
    }
}
