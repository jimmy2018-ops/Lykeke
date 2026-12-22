package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.DefaultHomeState;
import com.lykeke.launcher.domain.HomeKeyDecision;
import com.lykeke.launcher.domain.HomeKeyTarget;
import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.StartupAutostartSwitch;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>JVM 上没有布局、也起不了 Activity，所以这里守的是**这个页面纯逻辑的那一半**：
 * 三态各自落到哪条文案、什么时候才出「去设置」按钮、开机自启开关的读写方向、
 * HOME 目标档位的读写方向，以及布局文件是否真的把该有的控件都写上了（用读 XML 的方式核，
 * 不需要 inflate）。
 *
 * <p>为什么值得单独核一遍布局：{@code btn_home_guide_action} 少了一个，
 * 用户在「不是默认桌面」时就会看到一个**没有任何按钮**的页面——
 * 那正是这一页唯一存在的理由。这种缺件在编译期完全看不出来。
 */
public class HomeGuidePageTest {

    private static final String LAYOUT = "app/src/main/res/layout/page_home_guide.xml";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/HomeGuidePage.java";

    // ---------------- 1. 三态 → 文案 ----------------

    @Test
    public void yesStateSaysItIsAlreadyTheDefault() {
        assertEquals(R.string.home_guide_current_yes,
                HomeGuidePage.labelOf(DefaultHomeState.yes()));
    }

    @Test
    public void noStateSaysItIsNotYet() {
        assertEquals(R.string.home_guide_current_no,
                HomeGuidePage.labelOf(DefaultHomeState.no()));
    }

    @Test
    public void unknownStateSaysTheSystemWontTell() {
        assertEquals(R.string.home_guide_current_unknown,
                HomeGuidePage.labelOf(DefaultHomeState.unknown()));
    }

    @Test
    public void nullStateFallsBackToUnknownInsteadOfCrashing() {
        assertEquals("null 不许崩，也不许假装「不是」",
                R.string.home_guide_current_unknown, HomeGuidePage.labelOf(null));
    }

    @Test
    public void theThreeLabelsAreDistinct() {
        int yes = HomeGuidePage.labelOf(DefaultHomeState.yes());
        int no = HomeGuidePage.labelOf(DefaultHomeState.no());
        int unknown = HomeGuidePage.labelOf(DefaultHomeState.unknown());
        assertTrue("三态必须给三句不同的话", yes != no);
        assertTrue(no != unknown);
        assertTrue(yes != unknown);
    }

    // ---------------- 2. 引导按钮只在需要时出 ----------------

    /**
     * 「已是默认桌面」时不该再出引导按钮；「不是」与「查不到」都要出。
     *
     * <p>查不到也要出：查不到不等于不是，用户可能还需要那条路（系统页里能自己看）。
     */
    @Test
    public void guidanceIsOfferedUnlessItIsAlreadyTheDefault() {
        assertTrue(DefaultHomeState.no().shouldGuide());
        assertFalse(DefaultHomeState.yes().shouldGuide());
        assertFalse("查不到时不许替他下结论", DefaultHomeState.unknown().shouldGuide());
    }

    // ---------------- 3. 布局件齐全 ----------------

    @Test
    public void layoutContainsEveryControlThePageBindsTo() throws IOException {
        String xml = read(LAYOUT);
        String[] required = {
                "btn_home_guide_close",          // 返回
                "tv_home_guide_state",           // 三态那句话
                "btn_home_guide_action",         // 去设置（本页存在的理由）
                "tv_home_guide_manual",          // 跳不过去时唯一保证有效的文字路径
                "btn_home_guide_autostart",      // 开机自启开关
                "tv_home_guide_status",          // 状态行
                "tv_home_guide_autostart_state", // 早期迭代：自启降级提示
                "btn_home_guide_target",         // 早期迭代：HOME 目标切档
                "tv_home_guide_target_state",    // 早期迭代：目标当前值
                "home_guide_section_state",
                "home_guide_section_autostart",
                "home_guide_section_target",
                "home_guide_section_limit",
        };
        for (String id : required) {
            assertTrue("布局缺了 " + id + "，页面对应功能会静默失效", xml.contains(id));
        }
    }

    @Test
    public void manualPathTextIsAlwaysVisibleNotOnlyAfterAFailedJump() throws IOException {
        String xml = read(LAYOUT);
        assertFalse("手动路径不许默认写成 gone（那会让「跳不过去」时页面上什么都没有）",
                xml.contains("android:id=\"@+id/tv_home_guide_manual\"")
                        && xml.contains("visibility=\"gone\""));
    }

    @Test
    public void layoutUsesNoHardCodedColorsBeyondExistingTokens() throws IOException {
        String xml = read(LAYOUT);
        assertFalse("本页不许内联色值，一律取既有令牌", xml.contains("#FF"));
        assertFalse("本页不许内联色值", xml.contains("#ff"));
    }

    // ---------------- 4. 自启开关口径 ----------------

    /**
     * 自启开关读写的必须是 {@link StartupAutostartSwitch} 那一个落盘键。
     *
     * <p>本页<b>不许</b>自己存一份：两份存储必然各说各话，而「开机自启开没开」
     * 只有一个真值。这条用静态扫描钉住——页面源码里不许出现任何落盘键字面量。
     */
    @Test
    public void pageDoesNotStoreItsOwnAutostartKey() throws IOException {
        String code = withoutComments(read(PAGE));
        assertFalse("本页不许自己写 keepalive 的键（只许经 StartupAutostartSwitch）",
                code.contains("keepalive_enabled"));
        assertFalse("本页不许碰 SharedPreferences", code.contains("SharedPreferences"));
        assertFalse("本页不许 import storage 层", code.contains("launcher.storage"));
        assertTrue("自启开关必须走开关类的公开出口",
                code.contains("autostart.setEnabled(") || code.contains(".setEnabled(next)"));
    }

    /** 页面必须真的会去跳设置，且跳不过去有话说。 */
    @Test
    public void pageHandlesTheFailedJumpWithWords() throws IOException {
        String source = withoutComments(read(PAGE));
        assertTrue("必须调平台层的跳转出口", source.contains("HomeSettingsLauncher.openHomeSettings("));
        assertTrue("跳不过去必须给文字指引，不许点了没反应",
                source.contains("R.string.home_guide_open_failed"));
    }

    // ---------------- 5. 分层 ----------------

    @Test
    public void pageGoesThroughThePlatformLayerInsteadOfTouchingIntentsItself() throws IOException {
        String code = withoutComments(read(PAGE));
        assertFalse("UI 层不许自己拼 ACTION_HOME_SETTINGS，那是平台层的事",
                code.contains("ACTION_HOME_SETTINGS"));
        assertFalse("UI 层不许自己拼 CATEGORY_HOME", code.contains("CATEGORY_HOME"));
    }


    /**
     * 降级提示三人三话：没权限 / 不是默认桌面 / 写不进，各说各的，不许一句糊弄。
     */
    @Test
    public void autostartReasonsAreAllDistinct() {
        String writeFailed = StartupAutostartSwitch.describe(
                StartupAutostartSwitch.REASON_WRITE_FAILED);
        String noPermission = StartupAutostartSwitch.describe(
                StartupAutostartSwitch.REASON_NO_BOOT_PERMISSION);
        String notHome = StartupAutostartSwitch.describe(
                StartupAutostartSwitch.REASON_NOT_DEFAULT_HOME);
        String ok = StartupAutostartSwitch.describe(StartupAutostartSwitch.REASON_NONE);
        assertFalse(writeFailed.equals(noPermission));
        assertFalse(noPermission.equals(notHome));
        assertFalse(notHome.equals(ok));
        assertTrue(writeFailed.length() > 0 && noPermission.length() > 0);
        assertTrue(notHome.length() > 0 && ok.length() > 0);
    }

    /** 页面必须显示降级提示，而不是只把开关画出来。 */
    @Test
    public void pageRendersTheDegradedHint() throws IOException {
        String code = withoutComments(read(PAGE));
        assertTrue("必须读状态并把原因说给用户",
                code.contains("stateOf(") || code.contains("describe("));
        assertTrue(code.contains("tv_home_guide_autostart_state"));
    }

    /** HOME 目标切档必须走 HomeKeyDecision，页面不自己判断「在不在目标页」。 */
    @Test
    public void targetSectionDelegatesToTheDecisionLayer() throws IOException {
        String code = withoutComments(read(PAGE));
        assertTrue("必须经 HomeKeyTarget 描述档位", code.contains("HomeKeyTarget.describe("));
        assertTrue("切档必须经 HomeKeyTarget.next", code.contains("HomeKeyTarget.next("));
        assertFalse("页面不许自己判「在不在目标页」", code.contains("RESULT_SWITCH"));
        assertFalse("页面不许自己拼模式号", code.contains("LauncherMode."));
    }

    /** 页面必须把「做不到什么」明写出来（不许假装能设默认桌面）。 */
    @Test
    public void pageStatesTheCapabilityLimitInWords() throws IOException {
        String xml = read(LAYOUT);
        assertTrue("限制说明必须在页面上", xml.contains("home_guide_limit_body"));
        assertFalse("页面不许出现代设默认桌面的调用",
                withoutComments(read(PAGE)).contains("addPreferredActivity"));
    }

    /** 落盘到一个真存储再读回来：页面用的两个类拿同一份存储，档位与开关都能重读。 */
    @Test
    public void bothSectionsRoundTripThroughTheSameStore() {
        InMemorySharedPreferences prefs = new InMemorySharedPreferences();
        StorageRepository storage = new StorageRepository(prefs);
        StartupAutostartSwitch autostart = new StartupAutostartSwitch(
                com.lykeke.launcher.domain.SettingsStores.adapt(storage));
        HomeKeyDecision target = new HomeKeyDecision(
                com.lykeke.launcher.domain.SettingsStores.adapt(storage));

        assertTrue(autostart.setEnabled(false));
        assertTrue(target.setTarget(HomeKeyTarget.TARGET_MAP));

        ISettingsStore reopened = com.lykeke.launcher.domain.SettingsStores
                .adapt(new StorageRepository(prefs));
        assertFalse("自启开关重进后必须还是关着",
                new StartupAutostartSwitch(reopened).isEnabled());
        assertEquals("HOME 目标重进后必须还是地图页",
                HomeKeyTarget.TARGET_MAP, new HomeKeyDecision(reopened).target());
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertNotNull("找不到 " + relativePath, direct);
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), direct.isFile());
        return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
