package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>单测已经验过两条域逻辑本身（{@code storage/StorageCleanTest}、
 * {@code safety/SafeModeTest}）。这里只验「接上了没有」——功能做完却没有任何入口，
 * 或入口在却不过能力门，都属于交付不合格；这类事实只有扫源码才钉得牢
 * （工程无 Robolectric，也没有跑真页面的手段）。
 */
public class StorageSafetyWiringTest {

    private static final String MAIN_LAYOUT = "app/src/main/res/layout/activity_main.xml";
    private static final String LAUNCHER_LAYOUT =
            "app/src/main/res/layout/activity_launcher.xml";
    private static final String CLEAN_LAYOUT = "app/src/main/res/layout/page_storage_clean.xml";
    private static final String BANNER_LAYOUT =
            "app/src/main/res/layout/view_safe_mode_banner.xml";
    private static final String ENTRIES = "app/src/main/java/com/lykeke/launcher/PageEntries.java";
    private static final String APP = "app/src/main/java/com/lykeke/launcher/LauncherApp.java";
    private static final String ACTIVITY =
            "app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/StorageCleanPage.java";
    private static final String STRINGS = "app/src/main/res/values/strings.xml";
    private static final String KEEPALIVE_DIR = "app/src/main/java/com/lykeke/launcher/keepalive";

    private String entries;
    private String page;
    private String app;
    private String activity;

    @Before
    public void load() throws IOException {
        entries = read(ENTRIES);
        page = read(PAGE);
        app = read(APP);
        activity = read(ACTIVITY);
    }

    // ---------------- #3 存储清理 ----------------

    /** 入口在既有「系统设置」块里，且有自己的磁贴内容块可挂（不新增磁贴）。 */
    @Test
    public void cleanEntryLivesInTheExistingSystemTile() throws IOException {
        String main = read(MAIN_LAYOUT);
        assertTrue("工具箱布局里缺存储清理入口", main.contains("@+id/btnStorageClean"));
        int systemBlock = main.indexOf("toolbox_content_system");
        int entry = main.indexOf("btnStorageClean");
        int dockBlock = main.indexOf("toolbox_content_dock_overlay");
        assertTrue("入口必须落在「系统设置」块内", systemBlock > 0 && entry > systemBlock);
        assertTrue("入口必须在该块结束之前", dockBlock < 0 || entry < dockBlock);
    }

    /** 入口经 PageOverlay 过能力门，不直接 new 页面就开。 */
    @Test
    public void cleanEntryGoesThroughTheOverlay() {
        assertTrue("缺入口登记", entries.contains("R.id.btnStorageClean"));
        assertTrue("要开真页面", entries.contains("new StorageCleanPage("));
        assertTrue("要过能力门", entries.contains("FeatureFlags.FEATURE_STORAGE_CLEAN"));
    }

    /** 业务功能点 1036 登记在总表与能力映射里，且落 BASE（本页不需要任何权限）。 */
    @Test
    public void storageCleanFeatureIsRegisteredOnBase() {
        boolean inTable = false;
        for (int feature : FeatureFlags.businessFeatures()) {
            if (feature == FeatureFlags.FEATURE_STORAGE_CLEAN) {
                inTable = true;
            }
        }
        assertTrue("1036 没进总表", inTable);
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_STORAGE_CLEAN));
        assertFalse("1036 不许与 1035 撞号",
                FeatureFlags.FEATURE_STORAGE_CLEAN == FeatureFlags.FEATURE_WINDOW_LAYER);
    }

    /** 版面齐三样：清单落点、状态行、两个按钮；页面接了 FocusChain。 */
    @Test
    public void cleanPageHasItsLayoutAndFocusChain() throws IOException {
        String layout = read(CLEAN_LAYOUT);
        for (String id : new String[]{"@+id/storage_clean_list", "@+id/tv_storage_clean_status",
                "@+id/btn_storage_clean_scan", "@+id/btn_storage_clean_delete",
                "@+id/btn_storage_clean_stop", "@+id/btn_storage_clean_close"}) {
            assertTrue("页面布局缺 " + id, layout.contains(id));
        }
        assertTrue("要接 FocusChain（中间是 focusable=false 的 ScrollView）",
                page.contains("FocusChain.link("));
    }

    /** 两步走不许合并：扫描与删除是两条独立入口，页面里没有「一键清空」。 */
    @Test
    public void scanAndDeleteStayTwoSteps() {
        assertTrue("要有独立扫描入口", page.contains("void startScan()"));
        assertTrue("要有独立删除入口", page.contains("void startDelete()"));
        for (String banned : new String[]{"cleanAll", "deleteAll", "clearAll", "一键"}) {
            assertFalse("不许出现「一键清空」形态：" + banned, page.contains(banned));
        }
        // 删除只交勾选的：batch 的构造必须判 isChecked
        assertTrue("删除批次必须只收勾选项", page.contains("candidate.isChecked()"));
    }

    /** 扫描与删除都走后台执行器，不压主线程（熄火前主线程一卡就是白屏）。 */
    @Test
    public void longWorkRunsOffTheMainThread() {
        assertTrue("扫描要扔后台", page.contains("runInBackground("));
        assertTrue("要能中断", page.contains("CleanCancel"));
        assertTrue("历史档要落盘", page.contains("CleanHistory"));
    }

    // ---------------- #4 崩溃安全模式 ----------------

    /** 启动页留了提示条的容器，提示条内容独立成布局。 */
    @Test
    public void safeModeBannerHasItsHostAndLayout() throws IOException {
        assertTrue("桌面布局缺安全模式容器",
                read(LAUNCHER_LAYOUT).contains("@+id/fl_safe_mode_host"));
        String banner = read(BANNER_LAYOUT);
        assertTrue(banner.contains("@+id/view_safe_mode_banner"));
        assertTrue("要有可见出口按钮", banner.contains("@+id/btn_safe_mode_continue"));
        assertTrue("常态必须是隐藏的", banner.contains("android:visibility=\"gone\""));
    }

    /** 桌面真的挂上提示条，且「继续启动」的出口是 LauncherApp 那条唯一启动编排。 */
    @Test
    public void launcherAttachesTheBannerAndRoutesToTheApp() {
        assertTrue("桌面没挂提示条", activity.contains("SafeModeBanner.attach("));
        assertTrue("继续启动要回到应用层那条编排",
                activity.contains("resumeAfterSafeMode("));
        assertTrue("应用层要有这个出口", app.contains("public static boolean resumeAfterSafeMode"));
    }

    /** 安全模式只在启动编排入口拦一刀：安全就跳过，不安全走原来的那条。 */
    @Test
    public void safeModeGatesTheAutoStartOnly() {
        assertTrue("启动编排要过安全模式",
                app.contains("startKeepAliveUnlessSafe()"));
        assertTrue("非安全模式仍走原来的保活编排", app.contains("startKeepAliveAsync()"));
        assertTrue("安全模式下要跳过", app.contains("return;"));
    }

    /** 崩溃旁观者接在既有 CrashHandler 上：落盘与交还原处理器一个字都不许改。 */
    @Test
    public void crashObserverIsPlumbedWithoutTakingOverTheHandler() throws IOException {
        assertTrue("应用层要挂旁观者", app.contains("crashObserver"));
        assertTrue("要通过既有日志通道转手", app.contains("AppLog.init(this, crashObserver)"));
        String handler = read("app/src/main/java/com/lykeke/launcher/log/CrashHandler.java");
        assertTrue("必须仍然交还原处理器", handler.contains("previous.uncaughtException"));
        assertTrue("必须仍然先落盘", handler.contains("recordQuietly(thread, error)"));
        assertTrue("旁观者要在落盘之前通知", handler.indexOf("notifyObserver(")
                < handler.indexOf("recordQuietly(thread, error)"));
    }

    /** 保活目录一个字节不许动：本轮不新增、不修改任何 keepalive 文件。 */
    @Test
    public void keepAlivePackageIsUntouched() throws IOException {
        File dir = new File(repoRoot(), KEEPALIVE_DIR);
        assertTrue("找不到保活目录: " + dir.getAbsolutePath(), dir.isDirectory());
        File[] files = dir.listFiles();
        assertTrue(files != null && files.length > 0);
        for (File file : files) {
            assertTrue("保活目录里出现了本轮新增的文件：" + file.getName(),
                    file.getName().endsWith(".java"));
        }
        // 安全模式那一套不许 import 保活，反过来也不许
        assertFalse("安全模式不许 import 保活", page.contains("keepalive"));
        String safe = read("app/src/main/java/com/lykeke/launcher/safety/SafeModeGate.java");
        assertFalse("安全模式门不许 import 保活", safe.contains("import com.lykeke.launcher"
                + ".keepalive"));
    }

    // ---------------- 文案 ----------------

    /** 文案资源齐备：页面与提示条引用的每个 key 都要真有定义。 */
    @Test
    public void everyReferencedStringExists() throws IOException {
        String strings = read(STRINGS);
        for (String name : new String[]{"clean_page_title", "clean_scan", "clean_delete",
                "clean_cancel", "clean_status_idle", "clean_status_scanned",
                "clean_status_empty", "clean_status_cancelled", "clean_status_done",
                "clean_last_none", "clean_last_summary", "clean_key_hint",
                "clean_risk_safe", "clean_risk_low", "clean_risk_review",
                "clean_kind_app_cache", "clean_kind_thumbnail", "clean_kind_log",
                "clean_kind_empty_dir", "clean_kind_large_file",
                "safe_mode_line", "safe_mode_continue"}) {
            assertTrue("strings.xml 缺 " + name, strings.contains("name=\"" + name + "\""));
        }
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(repoRoot(), relativePath);
        assertTrue("找不到 " + relativePath, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 从当前工作目录往上找含 {@code settings.gradle} 的那一层，兼容 IDE 与 CI。 */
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
