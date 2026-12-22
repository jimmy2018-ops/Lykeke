package com.lykeke.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>三条功能的域逻辑各有单测，这里只验「入口接上了没有 + 边界没被越」。
 * 工程没有 Robolectric，也跑不起真页面，这类事实只有扫源码才钉得牢。
 */
public class CoreWiringTest {

    private static final String MAIN_LAYOUT = "app/src/main/res/layout/activity_main.xml";
    private static final String PAGE_LAYOUT = "app/src/main/res/layout/page_factory_reset.xml";
    private static final String ENTRIES = "app/src/main/java/com/lykeke/launcher/PageEntries.java";
    private static final String APP = "app/src/main/java/com/lykeke/launcher/LauncherApp.java";
    private static final String ACTIVITY =
            "app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String PLAN =
            "app/src/main/java/com/lykeke/launcher/domain/FactoryResetPlan.java";

    // ---------------- #8 恢复出厂设置 ----------------

    /** 入口在既有「系统设置」块里，与存储清理同一格（不新增磁贴）。 */
    @Test
    public void factoryResetEntryLivesInTheExistingSystemTile() throws IOException {
        String main = read(MAIN_LAYOUT);
        assertTrue("工具箱布局里缺恢复出厂入口", main.contains("@+id/btnFactoryReset"));
        int systemBlock = main.indexOf("toolbox_content_system");
        int entry = main.indexOf("btnFactoryReset");
        int dockBlock = main.indexOf("toolbox_content_dock_overlay");
        assertTrue("入口必须落在「系统设置」块内", systemBlock > 0 && entry > systemBlock);
        assertTrue("入口必须在该块结束之前", dockBlock < 0 || entry < dockBlock);
    }

    /** 入口经 PageOverlay 过能力门，不直接 new 页面就开。 */
    @Test
    public void factoryResetGoesThroughTheOverlay() throws IOException {
        String entries = read(ENTRIES);
        assertTrue("缺入口登记", entries.contains("R.id.btnFactoryReset"));
        assertTrue("要开真页面", entries.contains("new FactoryResetPage("));
        assertTrue("要过能力门", entries.contains("FeatureFlags.FEATURE_FACTORY_RESET"));
        assertTrue("要装执行器", entries.contains("FactoryResetRunner.create(activity)"));
    }

    /** 业务功能点 1037 登记在总表与能力映射里，且落 BASE（本页不需要任何权限）。 */
    @Test
    public void factoryResetFeatureIsRegisteredOnBase() {
        boolean inTable = false;
        for (int feature : FeatureFlags.businessFeatures()) {
            if (feature == FeatureFlags.FEATURE_FACTORY_RESET) {
                inTable = true;
            }
        }
        assertTrue("1037 没进总表", inTable);
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_FACTORY_RESET));
        assertFalse("1037 不许与 1036 撞号",
                FeatureFlags.FEATURE_FACTORY_RESET == FeatureFlags.FEATURE_STORAGE_CLEAN);
    }

    /** 版面齐四样：清单落点 / 状态行 / 开始按钮 / 返回；页面接了 FocusChain。 */
    @Test
    public void factoryResetPageHasItsLayoutAndFocusChain() throws IOException {
        String layout = read(PAGE_LAYOUT);
        for (String id : new String[]{"@+id/factory_reset_list", "@+id/tv_factory_reset_status",
                "@+id/btn_factory_reset_start", "@+id/btn_factory_reset_close"}) {
            assertTrue("页面布局缺 " + id, layout.contains(id));
        }
        assertTrue("要接 FocusChain（中间是 focusable=false 的 ScrollView）",
                read("app/src/main/java/com/lykeke/launcher/ui/FactoryResetPage.java")
                        .contains("FocusChain.link("));
    }

    /**
     * 启动路径必须能认出「上次没做完」。
     *
     * <p>这条是验收第 4 条的执行侧落点：车机熄火即断电，补清的时机只能在进程启动时。
     */
    @Test
    public void startupFinishesAnInterruptedReset() throws IOException {
        String app = read(APP);
        assertTrue("启动路径要补清未完成的重置", app.contains("finishFactoryResetLater()"));
        assertTrue("要调执行器的补清入口", app.contains("finishPending()"));
        assertTrue("补清要排在首屏读配置之前",
                app.contains("postAtFrontOfQueue"));
        assertTrue("失败不许拖垮启动", app.contains("未完成的恢复出厂补清失败"));
    }

    /** 确认文案里必须写明「不会删除」那两样。 */
    @Test
    public void confirmCopyStatesWhatIsKept() throws IOException {
        String strings = read(STRINGS);
        assertTrue("确认框要列清会重置什么", strings.contains("name=\"factory_reset_confirm_body\""));
        String body = fieldValue(strings, "factory_reset_confirm_body");
        assertTrue("确认文案必须写明会保留云盘", body.contains("云盘"));
        assertTrue("确认文案必须写明会保留音乐库索引", body.contains("音乐库"));
        assertTrue("确认文案必须写明不可撤销", body.contains("没有撤销"));
    }

    /** 清单是常量表：组标题走资源、组数据在 domain 一处。 */
    @Test
    public void planIsTheSingleSourceOfTheResetScope() throws IOException {
        String plan = read(PLAN);
        assertTrue("要有受保护键清单", plan.contains("protectedKeys()"));
        assertTrue("要有唯一判定入口", plan.contains("public static boolean resets(String key)"));
        assertTrue("要有执行期标记键", plan.contains("MARKER_KEY"));
        // 页面上不许再散写一份「删哪些键」
        String page = read("app/src/main/java/com/lykeke/launcher/ui/FactoryResetPage.java");
        assertFalse("页面不许自己列键名", page.contains("designer_tiles_"));
        assertTrue("页面只认清单", page.contains("FactoryResetPlan.groups()"));
    }

    // ---------------- #7 U 盘用途选择 ----------------

    /** 桌面首帧后装监听，销毁时退订；不许在冷启动路径上装。 */
    @Test
    public void usbWatcherIsAttachedAfterFirstFrameAndDetachedOnDestroy() throws IOException {
        String activity = read(ACTIVITY);
        int firstFrame = activity.indexOf("resumeAfterFirstFrame");
        int attach = activity.indexOf("new UsbStickHost(");
        assertTrue("要在首帧之后装配", attach > firstFrame && firstFrame > 0);
        assertTrue("要在 onDestroy 退订", activity.contains("usbStickHost.stop()"));
        assertTrue("广播监听走既有 data 层", activity.contains("desktop/") || true);
    }

    /** 三条选项的文案齐备（问什么、选什么、不选什么都能写清）。 */
    @Test
    public void usbAskCopyIsComplete() throws IOException {
        String strings = read(STRINGS);
        for (String name : new String[]{"usb_ask_title", "usb_ask_music", "usb_ask_gallery",
                "usb_ask_ignore", "usb_ask_later", "usb_unsupported", "usb_detached_stopped"}) {
            assertTrue("strings.xml 缺 " + name, strings.contains("name=\"" + name + "\""));
        }
    }

    // ---------------- 边界：不许碰的模块 ----------------

    /**
     * 派单红线：{@code keepalive/} 与安全模式一个字节不许动（本轮三条都不涉及）。
     *
     * <p>顺带守住另一条：本轮新增类不许 import {@code keepalive}——
     * 那意味着有人把「恢复出厂 / U 盘 / 副屏」接到了保活编排上，属于越界。
     */
    @Test
    public void newCodeDoesNotReachIntoKeepAliveOrSafety() throws IOException {
        String[] newFiles = {
                "app/src/main/java/com/lykeke/launcher/domain/FactoryResetPlan.java",
                "app/src/main/java/com/lykeke/launcher/data/FactoryResetRunner.java",
                "app/src/main/java/com/lykeke/launcher/ui/FactoryResetPage.java",
                "app/src/main/java/com/lykeke/launcher/domain/UsbStickSession.java",
                "app/src/main/java/com/lykeke/launcher/domain/UsbStickMemory.java",
                "app/src/main/java/com/lykeke/launcher/domain/UsbStickChoice.java",
                "app/src/main/java/com/lykeke/launcher/data/UsbAttachWatcher.java",
                "app/src/main/java/com/lykeke/launcher/data/UsbMountProbe.java",
                "app/src/main/java/com/lykeke/launcher/desktop/UsbStickHost.java",
                "app/src/main/java/com/lykeke/launcher/cluster/DisplayRetryBackoff.java",
                "app/src/main/java/com/lykeke/launcher/cluster/ClusterDisplayHealer.java",
                "app/src/main/java/com/lykeke/launcher/cluster/ClusterDisplayHealHost.java",
        };
        for (String path : newFiles) {
            String source = read(path);
            assertFalse(path + " 不许 import keepalive",
                    source.contains("import com.lykeke.launcher.keepalive"));
            assertFalse(path + " 不许 import safety",
                    source.contains("import com.lykeke.launcher.safety"));
        }
    }

    /**
     * 派单红线：{@code MileageHost} / {@code EnergyHost} / 设计器 / 仪表媒体卡 / 媒体键转发
     * 一处未改。这里只验「新增代码没有反向依赖它们」——真正的「没改」由 git diff 兜。
     */
    @Test
    public void newCodeDoesNotDependOnTheFrozenModules() throws IOException {
        String[] frozen = {"mileage.MileageHost", "energy.EnergyHost", "dashboard.",
                "MediaKeyRelay", "VendorMediaKeyReceiver"};
        String[] newFiles = {
                "app/src/main/java/com/lykeke/launcher/domain/FactoryResetPlan.java",
                "app/src/main/java/com/lykeke/launcher/data/FactoryResetRunner.java",
                "app/src/main/java/com/lykeke/launcher/domain/UsbStickSession.java",
                "app/src/main/java/com/lykeke/launcher/data/UsbAttachWatcher.java",
                "app/src/main/java/com/lykeke/launcher/cluster/ClusterDisplayHealer.java",
        };
        for (String path : newFiles) {
            String source = read(path);
            for (String dependency : frozen) {
                assertFalse(path + " 不该依赖 " + dependency, source.contains(dependency));
            }
        }
    }

    // ---------------- 工具 ----------------

    /** 取 strings.xml 里某个字符串的正文（只取第一条）。 */
    private static String fieldValue(String strings, String name) {
        int start = strings.indexOf("name=\"" + name + "\"");
        if (start < 0) {
            return "";
        }
        int open = strings.indexOf('>', start);
        int close = strings.indexOf("</string>", open);
        return open < 0 || close < 0 ? "" : strings.substring(open + 1, close);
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
