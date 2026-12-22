package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.SettingsDestination;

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
 * <p><b>守五件事</b>：
 * <ol>
 *   <li><b>六项都在，顺序与按钮 id 对得上</b>：动态建行的页最容易出现「第 3 项按到了第 2 项」；</li>
 *   <li><b>每项都有手动路径</b>：这是「不能点了没反应」的最后一道保险；</li>
 *   <li><b>打不开就置灰并退出焦点链</b>：方向键不该停在死按钮上；</li>
 *   <li><b>探测判错时按「可点」处理</b>：探测抛异常不代表这一页不存在；</li>
 *       这条是「没钥匙时行为不变」的结构性保证（判据只有一处）。</li>
 * </ol>
 *
 * <p>不 inflate 布局也不建 View：JVM 上只验纯映射与源码结构。
 */
public class SettingsDirectPageTest {

    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/SettingsDirectPage.java";
    private static final String LAUNCHER =
            "app/src/main/java/com/lykeke/launcher/data/SettingsDestinationLauncher.java";
    private static final String LAYOUT = "app/src/main/res/layout/page_settings_direct.xml";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String ENTRIES =
            "app/src/main/java/com/lykeke/launcher/PageEntries.java";
    private static final String MAIN_LAYOUT = "app/src/main/res/layout/activity_main.xml";

    private String page;
    private String launcher;
    private String layout;
    private String strings;

    @Before
    public void load() throws IOException {
        page = read(PAGE);
        launcher = read(LAUNCHER);
        layout = read(LAYOUT);
        strings = read(STRINGS);
    }

    // ---------------- 1. 六项与顺序 ----------------

    /** 页面里的目的地顺序必须与 domain 登记的六项一一对齐，不多不少。 */
    @Test
    public void thePageListsExactlyTheRegisteredDestinations() {
        SettingsDestination[] dests = SettingsDirectPage.destinations();
        assertEquals("早期迭代起是六项（五项 + ADB）", 6, dests.length);
        assertEquals(SettingsDestination.HOME, dests[0]);
        assertEquals(SettingsDestination.ACCESSIBILITY, dests[1]);
        assertEquals(SettingsDestination.UNKNOWN_SOURCES, dests[2]);
        assertEquals(SettingsDestination.NOTIFICATIONS, dests[3]);
        assertEquals(SettingsDestination.STORAGE, dests[4]);
        assertEquals("ADB 排在最后，不动前五项的焦点顺序",
                SettingsDestination.ADB, dests[5]);
    }

    /** 六个按钮 id 两两不同：重复就等于两项按到同一个按钮上。 */
    @Test
    public void everyDestinationHasItsOwnButtonId() {
        Set<Integer> seen = new HashSet<Integer>();
        for (int i = 0; i < 6; i++) {
            int id = SettingsDirectPage.buttonIdOf(i);
            assertTrue("第 " + i + " 项没有按钮 id", id != 0);
            assertTrue("第 " + i + " 项的按钮 id 与别项重复", seen.add(id));
        }
    }

    /** 越界下标返回 0，不许抛数组越界。 */
    @Test
    public void outOfRangeIndexIsSafe() {
        assertEquals(0, SettingsDirectPage.buttonIdOf(-1));
        assertEquals(0, SettingsDirectPage.buttonIdOf(99));
    }

    /** 五项名字各不相同。 */
    @Test
    public void everyDestinationHasADistinctLabel() {        Set<Integer> seen = new HashSet<Integer>();
        for (SettingsDestination dest : SettingsDirectPage.destinations()) {
            int label = SettingsDirectPage.labelResOf(dest);
            assertTrue("目的地 " + dest + " 没有名字", label != 0);
            assertTrue("目的地 " + dest + " 的名字与别项重复", seen.add(label));
        }
    }

    // ---------------- 2. 手动路径 ----------------

    /**
     * <b>每一项都必须有一档手动路径。</b>
     *
     * <p>这是「不能点了没反应」的底线：探测判错、系统页被固件裁掉、
     * 用户点开发现不是他要的那一页——三种情况下唯一还成立的东西就是这行字。
     */
    @Test
    public void everyDestinationCarriesAManualPath() {
        for (SettingsDestination dest : SettingsDirectPage.destinations()) {
            int manual = SettingsDirectPage.manualResOf(dest);
            assertTrue("目的地 " + dest + " 没有手动路径文案", manual != 0);
        }
    }

    /** 手动路径文案里要真的写「手动路径」四个字，而不是一句模糊的提示。 */
    @Test
    public void theManualPathsReadAsSteps() {
        int count = 0;
        int at = 0;
        while ((at = strings.indexOf("手动路径：", at + 1)) > 0) {
            count++;
        }
        assertTrue("至少要有六条「手动路径：……」，实际 " + count, count >= 6);
    }

    // ---------------- 3. 探测与置灰 ----------------

    /**
     * <b>探测判「没有」时按钮必须置灰并退出焦点链。</b>
     *
     * <p>{@code setFocusable(false)} 这一条尤其关键：只 {@code setEnabled(false)} 的话，
     * 各家固件的方向键遍历策略不一致，部分固件仍会把焦点停在灰按钮上——
     * 用户按了确认键没反应，正是差距表 #154 要修的那种体验。
     *
     * 跳转那一项看探测，两处同源。断言因此钉「有没有按 usable 设」，而不是钉变量名。
     */
    @Test
    public void unavailableButtonsLeaveTheFocusChain() {
        assertTrue("要按可用性设 enabled", page.contains("open.setEnabled(usable)"));
        assertTrue("要按可用性设 focusable（否则方向键会停在死按钮上）",
                page.contains("open.setFocusable(usable)"));
        assertTrue("可用性要一次算好再落到两个 setter（两处不同源就会出现灰着还能按）",
                page.contains("boolean usable ="));
    }

    /** 探测抛异常（PROBE_ERROR）按可点处理：探测失败不等于这一页不存在。 */
    @Test
    public void probeErrorsStayClickable() {
        assertTrue("只把 PROBE_MISSING 当不可用",
                page.contains("probe != SettingsDestinationLauncher.PROBE_MISSING"));
    }

    /** 打不开时界面要当场说实话，不许静默。 */
    @Test
    public void aFailedOpenIsReportedOnTheSpot() {
        assertTrue(page.contains("R.string.settings_direct_open_failed"));
        assertTrue(page.contains("R.string.settings_direct_opened"));
    }

    /** 探测与打开必须共用同一份 Intent 构造：两处各写一遍迟早错位。 */
    @Test
    public void probeAndOpenShareTheSameIntentBuilder() {
        assertTrue("打开与探测都要经 intentFor",
                launcher.contains("intentFor("));
        int probeAt = launcher.indexOf("public static int probe(");
        int openAt = launcher.indexOf("public static boolean open(");
        assertTrue(probeAt > 0 && openAt > probeAt);
        assertTrue("probe 要用 intentFor",
                launcher.substring(probeAt, openAt).contains("intentFor("));
        assertTrue("open 也要用 intentFor",
                launcher.substring(openAt).contains("intentFor("));
    }

    /** 打开前必须 resolveActivity 探一次，不许盲目 startActivity 后吞异常。 */
    @Test
    public void openResolvesBeforeStarting() {
        int openAt = launcher.indexOf("public static boolean open(");
        String body = launcher.substring(openAt);
        assertTrue("打开前要 resolveActivity",
                body.contains("resolveActivity("));
        assertTrue("要 startActivity", body.contains("startActivity(intent)"));
    }

    // ---------------- 4. 入口与版面 ----------------

    /** 入口在既有「系统设置」内容块里（红线：不新增磁贴、不碰 ToolboxWiring）。 */
    @Test
    public void theEntryLivesInTheExistingSystemTile() throws IOException {
        String main = read(MAIN_LAYOUT);
        assertTrue("工具箱布局里缺直达入口", main.contains("@+id/btnSettingsDirect"));
        int systemBlock = main.indexOf("toolbox_content_system");
        int entry = main.indexOf("btnSettingsDirect");
        assertTrue("入口必须落在既有「系统设置」块内",
                systemBlock > 0 && entry > systemBlock);
        int blockEnd = main.indexOf("toolbox_content_dock_overlay");
        assertTrue("入口必须在该块结束之前（不是被塞进下一块）",
                blockEnd < 0 || entry < blockEnd);
    }

    /** 入口要经 PageOverlay 绑能力门，不直接 startActivity。 */
    @Test
    public void theEntryGoesThroughThePageOverlay() throws IOException {
        String entries = read(ENTRIES);
        assertTrue("缺入口登记", entries.contains("R.id.btnSettingsDirect"));
        assertTrue("要开真页面", entries.contains("new SettingsDirectPage("));
        assertTrue("要过能力门",
                entries.contains("FeatureFlags.FEATURE_SYSTEM_SETTINGS_DIRECT"));
    }

    /** 布局要有列表落点与状态行；两样缺一，页面都会静默不显示。 */
    @Test
    public void theLayoutHasItsListAndStatusLine() {
        assertTrue(layout.contains("@+id/settings_direct_list"));
        assertTrue(layout.contains("@+id/tv_settings_direct_status"));
        assertTrue(layout.contains("@+id/btn_settings_direct_close"));
    }

    /** 方向键要能走完：页面接了 FocusChain。 */
    @Test
    public void thePageLinksItsFocusChain() {
        assertTrue("要接 FocusChain（中间是 focusable=false 的 ScrollView）",
                page.contains("FocusChain.link("));
    }

    /**
     * 页内不许出现裸的 {@code Settings.ACTION_*}：跳转全部在平台层。
     *
     * <p>只看<b>非注释行</b>：类注释里为了说明「本类不 import 什么」会提到那个类名，
     * 那是文档而不是依赖；把它算成违规会逼着人删掉解释。
     */
    @Test
    public void thePageDoesNotKnowSystemActionStrings() {
        String code = withoutComments(page);
        assertFalse("UI 层不许写 Settings.ACTION_*", code.contains("Settings.ACTION_"));
        assertFalse("UI 层不许 import Settings",
                code.contains("import android.provider.Settings"));
    }


    /**
     * <b>走哪条路只由 {@code SystemSwitch.modeOf} 判，本类不自判。</b>
     *
     * <p>这条是「无特权时行为一字不变」的结构性证据：只要页面里没有第二处
     * 「有没有权限 → 走哪条」的判断，权限拿不到时就只可能走
     *
     * <p>反过来说，若页面自己写一个 {@code if (hasWriteKey) ...}，
     * 就会出现「有一处能直改、另一处还在跳页面」的分叉，而那种分叉在
     * 真机上表现为「同一个按钮时而改开关、时而只开页面」——最难查的一类。
     */
    @Test
    public void theRouteIsDecidedOnlyByThePurePolicy() {
        assertTrue("走哪条路由 SystemSwitch.modeOf 判",
                page.contains("SystemSwitch.modeOf("));
        assertTrue("要有两种模式的常量引用（否则「直改」那一半没接上）",
                page.contains("SystemSwitch.MODE_WRITE"));
        assertTrue("要有两种模式的常量引用（否则「跳页面」那一半没接上）",
                page.contains("SystemSwitch.MODE_OPEN_PAGE"));
    }

    /** 直改必须走「写 + 回读」那个唯一出口，且只认 ADB 一项。 */
    @Test
    public void directWriteGoesThroughTheSingleWriterForAdbOnly() {
        assertTrue("写系统开关只许走 SettingsSwitchWriter",
                page.contains("SettingsSwitchWriter.setAdbEnabled("));
        assertTrue("目标值要先回读现状再取反（不能写死一个 true）",
                page.contains("SettingsSwitchWriter.readAdbEnabled("));
        assertTrue("只认 ADB 一项，别的一律转回跳页面",
                page.contains("DESTS[index] != SettingsDestination.ADB"));
    }

    /**
     * <b>改失败必须给原因，而且手动路径不许被藏起来。</b>
     *
     * <p>三档失败各一句话（拒绝 / 被改回去 / 出错），一句都不许共用「没成功」——
     * 用户得知道是「系统不让」还是「改了又被改回去」，两者的下一步不一样。
     * 另外手动路径那一行是本页常驻视图（{@code buildRow} 里无条件 addView），
     * 这里顺手钉住它仍在，防后人改成「失败才显示」。
     */
    @Test
    public void everyFailureExplainsItselfAndKeepsTheManualPath() {
        assertTrue(page.contains("R.string.settings_direct_adb_refused"));
        assertTrue(page.contains("R.string.settings_direct_adb_reverted"));
        assertTrue(page.contains("R.string.settings_direct_adb_failed"));
        assertTrue("成功也要说话", page.contains("R.string.settings_direct_adb_on"));
        assertTrue("成功也要说话", page.contains("R.string.settings_direct_adb_off"));
        assertTrue("手动路径必须常驻（不是失败才出现）",
                page.contains("row.addView(manualOf(MANUAL_RES[index]))"));
        // 三句失败文案必须各不相同
        String refused = stringValue("settings_direct_adb_refused");
        String reverted = stringValue("settings_direct_adb_reverted");
        String failed = stringValue("settings_direct_adb_failed");
        assertFalse("「被拒绝」与「被改回去」不许共用一句", refused.equals(reverted));
        assertFalse("「被改回去」与「出错」不许共用一句", reverted.equals(failed));
        assertFalse("「被拒绝」与「出错」不许共用一句", refused.equals(failed));
        for (String text : new String[]{refused, reverted, failed}) {
            assertTrue("失败文案要指向手动路径：" + text, text.contains("手动路径"));
        }
    }

    /**
     * <b>本页不 import {@code android.provider.Settings}，也不认任何系统键名。</b>
     *
     * {@code ADB_ENABLED} 或 {@code Settings.Global} 就说明分层被穿透了，
     * 而且那种写法没法单测。
     */
    @Test
    public void thePageKnowsNoSystemKeyNames() {
        String code = withoutComments(page);
        assertFalse("UI 层不许认系统键名", code.contains("ADB_ENABLED"));
        assertFalse("UI 层不许碰 Settings.Global", code.contains("Settings.Global"));
        assertFalse("UI 层不许碰 ContentResolver", code.contains("ContentResolver"));
    }

    /** 读一个 {@code <string name="...">} 的值（用来比对三句失败文案）。 */
    private String stringValue(String name) {
        String key = "name=\"" + name + "\"";
        int at = strings.indexOf(key);
        assertTrue("strings.xml 缺 " + name, at > 0);
        int open = strings.indexOf('>', at);
        int close = strings.indexOf("</string>", open);
        assertTrue("strings.xml 里 " + name + " 没有闭合", close > open);
        return strings.substring(open + 1, close);
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertNotNull("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile() ? file : null);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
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
}
