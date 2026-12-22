package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么用源码断言而不是跑起来</b>：本工程没有 Robolectric，也没有设备。
 * 这条链跨了四个文件（系统广播接收器 / 落盘账 / 管理器的结果查询 / 页面渲染），
 * 每一段单独都测过了，但「有没有人把它们接起来」只能靠结构核对——
 * 接了线却没接上，功能等于没做，而编译期完全看不出来。
 *
 * <p>守四条：
 * <ol>
 *   <li>系统广播 {@code MY_PACKAGE_REPLACED} 真的记了账；</li>
 *   <li>记账失败只影响那句话，不影响保活与定时任务恢复；</li>
 *   <li>更新页真的把结论画出来了，且失败给了下一步；</li>
 *   <li>布局里有那两行的落点。</li>
 * </ol>
 */
public class UpdateOutcomeWiringTest {

    private static final String RECEIVER =
            "app/src/main/java/com/lykeke/launcher/keepalive/PackageReplacedReceiver.java";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/desktop/UpdatePageView.java";
    private static final String LAYOUT = "app/src/main/res/layout/page_update.xml";
    private static final String STRINGS = "app/src/main/res/values/strings_update.xml";

    private String receiver;
    private String page;
    private String layout;
    private String strings;

    @Before
    public void load() throws IOException {
        receiver = read(RECEIVER);
        page = read(PAGE);
        layout = read(LAYOUT);
        strings = read(STRINGS);
    }

    // ---------------- 1. 系统广播真的记账 ----------------

    /** {@code MY_PACKAGE_REPLACED} 收到之后要写一笔落盘账——那是唯一可靠的成功证据。 */
    @Test
    public void thePackageReplacedBroadcastRecordsAnInstallReceipt() {
        assertTrue("receipt 记账要接在 MY_PACKAGE_REPLACED 这条路上",
                receiver.contains("InstallReceiptStore"));
        assertTrue("要有 markInstalled 调用", receiver.contains("markInstalled("));
        assertTrue("onReceive 里要真的调到它",
                receiver.contains("recordInstallReceipt(context)"));
    }

    /**
     * <b>记账失败不许影响保活恢复。</b>
     *
     * <p>升级之后「还能不能用」靠保活与定时任务恢复；「更新页多一句说明」
     * 只是锦上添花。两者必须各兜各的异常，否则一次写盘失败会把整个升级后
     * 的重应用一起带走。
     */
    @Test
    public void aReceiptFailureCannotBreakTheRestOfTheUpgradePath() {
        int recordAt = receiver.indexOf("private static void recordInstallReceipt(");
        assertTrue("找不到记账方法", recordAt > 0);
        String body = receiver.substring(recordAt,
                Math.min(receiver.length(), recordAt + 600));
        assertTrue("记账必须自己兜异常", body.contains("catch (RuntimeException"));

        int reapplyAt = receiver.indexOf("private static void reapply(");
        assertTrue("找不到重应用方法", reapplyAt > 0);
        // reapply 的方法体到「下一个方法声明」为止：这里下一个就是 recordInstallReceipt，
        // 用它的起点当右边界，比按字符数截断更准（否则会把下一个方法的 catch 也算进来）。
        String reapply = receiver.substring(reapplyAt,
                recordAt > reapplyAt ? recordAt : receiver.length());
        assertTrue("保活恢复必须仍在", reapply.contains("KeepAliveController"));
        assertTrue("定时任务重排必须仍在", reapply.contains("TaskScheduler"));
        assertFalse("记账不该被塞进 reapply 里与保活共命运",
                reapply.contains("InstallReceiptStore"));
    }

    /** 版本名读不到时不许记一条空记录（不记假成功）。 */
    @Test
    public void unreadableVersionNameDoesNotRecordAFakeReceipt() {
        int at = receiver.indexOf("private static String versionNameOf(");
        assertTrue("找不到版本读取方法", at > 0);
        String body = receiver.substring(at, Math.min(receiver.length(), at + 500));
        assertTrue("读不到要返回 null，让 markInstalled 拒写", body.contains("return null"));
    }

    // ---------------- 2. 界面真的画出来 ----------------

    /** 更新页要有安装结果段的渲染入口，且失败会给下一步。 */
    @Test
    public void thePageRendersTheOutcomeAndItsNextStep() {
        assertTrue("要有 renderOutcome", page.contains("private void renderOutcome()"));
        assertTrue("要按结果取标题", page.contains("InstallOutcome.titleRes("));
        assertTrue("失败要带下一步建议", page.contains("InstallOutcome.suggestionRes("));
        assertTrue("有落盘记录时要能退到「上次更新已装好」",
                page.contains("renderReceipt()"));
        assertTrue("落盘记录要经 InstallReceiptStore 读",
                page.contains("InstallReceiptStore.create("));
    }

    /**
     * <b>落盘记录必须与当前版本对得上才说。</b>
     *
     * <p>记录版本对不上说明那一笔是老的（用户换过发布源 / 手动换过包），
     * 拿它出来说「上次更新已装好」会误导。
     */
    @Test
    public void theReceiptIsOnlyShownWhenItMatchesTheRunningVersion() {
        int at = page.indexOf("private void renderReceipt()");
        assertTrue("找不到 renderReceipt", at > 0);
        String body = page.substring(at, Math.min(page.length(), at + 900));
        assertTrue("要与 currentVersion 比对", body.contains("equals(currentVersion)"));
    }

    /** 安装动作之后要立刻重画结论：不接受「点了安装界面没变化」。 */
    @Test
    public void installingRefreshesTheOutcomeImmediately() {
        int at = page.indexOf("private void install()");
        assertTrue("找不到 install", at > 0);
        String body = page.substring(at, Math.min(page.length(), at + 700));
        assertTrue("安装之后要重画结果段", body.contains("renderOutcome()"));
    }

    /** 进页面就要判一次：用户常常是「从系统安装器切回来看结果」。 */
    @Test
    public void enteringThePageRechecksTheOutcome() {
        int at = page.indexOf("protected void onAttachedToWindow()");
        assertTrue("找不到 onAttachedToWindow", at > 0);
        String body = page.substring(at, Math.min(page.length(), at + 700));
        assertTrue("挂到窗口时要重新判一次安装结果",
                body.contains("refreshInstallOutcome()"));
    }

    // ---------------- 3. 布局与文案 ----------------

    /** 两行的落点必须真的在布局里，否则界面代码找不到控件、整段静默不显示。 */
    @Test
    public void theLayoutHasBothOutcomeLines() {
        assertTrue("缺结果容器", layout.contains("@+id/update_outcome_box"));
        assertTrue("缺结论行", layout.contains("@+id/tv_update_outcome"));
        assertTrue("缺建议行", layout.contains("@+id/tv_update_outcome_hint"));
    }

    /** 失败的两条建议文案必须各自存在，且不是同一句。 */
    @Test
    public void bothFailureAdvicesExist() {
        assertTrue(strings.contains("name=\"update_outcome_not_completed_hint\""));
        assertTrue(strings.contains("name=\"update_outcome_rejected_hint\""));
        assertTrue("没装成要提到可以改用 U 盘",
                strings.contains("U 盘") || strings.contains("U盘"));
        assertTrue("被拦下要提到去放行未知来源", strings.contains("未知应用"));
    }

    /** 「上次更新已装好」这句要能带出版本号。 */
    @Test
    public void theReceiptLineCarriesTheVersion() {
        assertTrue(strings.contains("name=\"update_outcome_installed_format\""));
        assertTrue("要带版本号占位符", strings.contains("%1$s"));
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
}
