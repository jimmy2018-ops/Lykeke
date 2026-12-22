package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p>本文件守两件事：
 * <ol>
 *   <li><b>四种结局各有各的话</b>：成功 / 没授权 / 系统拒绝 / 形态不支持，三种失败都被允许，
 *       但必须都退回引导页（{@link DefaultHomeGrant#needsGuideFallback(int)}）；</li>
 *   <li><b>两条硬红线一条都不许踩</b>：全仓（生产 + 测试）不许出现
 *       {@code COMPONENT_ENABLED_STATE_DISABLED} 与 {@code clearPackagePreferredActivities}。
 *       这是本轮最要紧的一条——「原来的桌面没了、我们的也没设上」是可能出现的最坏结果，
 *       而这两次调用正是造成它的手段。</li>
 * </ol>
 *
 * <p><b>为什么红线用扫源码而不是反射</b>：红线是「不许写」，不是「不许跑到」。
 * 反射只能验已加载的方法，而一个藏在某条分支里的 {@code clearPackagePreferredActivities}
 * 恰恰是永远不会被反射探到的那一种。
 */
public class DefaultHomeGrantTest {

    private static final String MAIN = "app/src/main/java/com/lykeke/launcher/";

    // ---------------- 1. 四种结局 ----------------

    /** 没授权时一步都不试：即便「系统调用发出去了且复核也指到自己」也判没授权。 */
    @Test
    public void noPrivilegeWinsEvenIfEverythingElseLooksFine() {
        assertEquals(DefaultHomeGrant.OUTCOME_NO_PRIVILEGE,
                DefaultHomeGrant.outcomeOf(false, true, true));
        assertEquals(DefaultHomeGrant.OUTCOME_NO_PRIVILEGE,
                DefaultHomeGrant.outcomeOf(false, false, false));
    }

    /** 有授权 + 调用发出去了 + 复核指到自己 = 成功。三个条件缺一不可。 */
    @Test
    public void successRequiresCallAndVerification() {
        assertEquals(DefaultHomeGrant.OUTCOME_OK,
                DefaultHomeGrant.outcomeOf(true, true, true));
    }

    /**
     * 调用发出去了但复核指到别人：判「系统拒绝」，<b>不许当成成功</b>。
     *
     * <p>这是本文件最要紧的一条：{@code addPreferredActivity} 返回 void，
     * 没有任何成功信号。只凭「没抛异常」就报成功，会出现「界面说已设为默认桌面、
     * 按 HOME 还是进原来的桌面」——那是比失败更糟的结局。
     */
    @Test
    public void callWithoutEffectiveChangeIsRefusedNotSuccess() {
        assertEquals(DefaultHomeGrant.OUTCOME_REFUSED,
                DefaultHomeGrant.outcomeOf(true, true, false));
    }

    /** 有授权但调用压根没发出去（反射形态对不上）：判「形态不支持」，不是「权限不够」。 */
    @Test
    public void unfiredCallIsUnsupportedNotRefused() {
        assertEquals(DefaultHomeGrant.OUTCOME_UNSUPPORTED,
                DefaultHomeGrant.outcomeOf(true, false, false));
        assertEquals("没发出去时复核结果不该影响结论",
                DefaultHomeGrant.OUTCOME_UNSUPPORTED,
                DefaultHomeGrant.outcomeOf(true, false, true));
    }

    // ---------------- 2. 退回引导页 ----------------

    /**
     * 只有成功不用退；三种失败一律退。
     *
     * <p>穷举所有 {@code outcomeOf} 能产生的值，确保将来加结局时这条会红。
     */
    @Test
    public void everyFailureFallsBackToTheGuidePage() {
        assertFalse("成功不用退引导页",
                DefaultHomeGrant.needsGuideFallback(DefaultHomeGrant.OUTCOME_OK));
        assertTrue(DefaultHomeGrant.needsGuideFallback(DefaultHomeGrant.OUTCOME_NO_PRIVILEGE));
        assertTrue(DefaultHomeGrant.needsGuideFallback(DefaultHomeGrant.OUTCOME_REFUSED));
        assertTrue(DefaultHomeGrant.needsGuideFallback(DefaultHomeGrant.OUTCOME_UNSUPPORTED));
        assertTrue("未知结局也按失败处理，宁可多退一次引导页",
                DefaultHomeGrant.needsGuideFallback(999));
    }

    /** 成功那句为空串（成功不需要解释），三种失败各说各话且互不相同。 */
    @Test
    public void failureReasonsAreDistinctAndActionable() {
        assertEquals("成功不该有解释", "", DefaultHomeGrant.reasonOf(DefaultHomeGrant.OUTCOME_OK));

        String noPrivilege = DefaultHomeGrant.reasonOf(DefaultHomeGrant.OUTCOME_NO_PRIVILEGE);
        String refused = DefaultHomeGrant.reasonOf(DefaultHomeGrant.OUTCOME_REFUSED);
        String unsupported = DefaultHomeGrant.reasonOf(DefaultHomeGrant.OUTCOME_UNSUPPORTED);

        assertTrue("三句失败说明不许一样", !noPrivilege.equals(refused));
        assertTrue("三句失败说明不许一样", !refused.equals(unsupported));
        assertTrue("三句失败说明不许一样", !noPrivilege.equals(unsupported));

        for (String reason : new String[]{noPrivilege, refused, unsupported}) {
            assertTrue("每句都要给出下一步（手动/路径/设置）：" + reason,
                    reason.contains("手动") || reason.contains("路径") || reason.contains("设置"));
            assertFalse("文案不许出现 API 字样：" + reason, reason.contains("API"));
            assertFalse("文案不许出现 SDK 字样：" + reason, reason.contains("SDK"));
        }
        assertTrue("没授权那句要点明是平台签名的事：" + noPrivilege,
                noPrivilege.contains("平台签名"));
    }

    /** 结局码不许撞号。 */
    @Test
    public void outcomeCodesAreDistinct() {
        int[] all = {DefaultHomeGrant.OUTCOME_OK, DefaultHomeGrant.OUTCOME_NO_PRIVILEGE,
                DefaultHomeGrant.OUTCOME_REFUSED, DefaultHomeGrant.OUTCOME_UNSUPPORTED};
        for (int i = 0; i < all.length; i++) {
            for (int j = i + 1; j < all.length; j++) {
                assertTrue("结局码撞号：" + all[i] + " / " + all[j], all[i] != all[j]);
            }
        }
    }

    // ---------------- 3. 两条硬红线的源码守卫 ----------------

    /**
     * 全仓（生产 + 测试源码）不许出现 {@code setComponentEnabledSetting(} 这个<b>写</b>调用。
     *
     * <p><b>为什么守的是这个方法名，而不是那个常量</b>：{@code data/BootAutostartProbe}
     * 用 {@code getComponentEnabledSetting} <b>读</b>本应用自己那个接收器的状态（判断开机自启
     * 还能不能收广播），那是合法的只读查询，不属于红线。红线是「改」——
     * 唯一能把别的桌面禁用的手段就是 {@code setComponentEnabledSetting(..., DISABLED, ...)}。
     *
     * <p><b>为什么连测试也不许</b>：一条被注释掉的调用在下次「整理代码」时很容易被放回来，
     * 而这条禁令的代价是不可逆的——用户原来的桌面被持久禁用，我们这次又没设上，
     * 车机上等于按 HOME 没反应。
     */
    @Test
    public void nothingInTheRepoWritesComponentEnabledState() throws IOException {
        assertNoOccurrence("setComponentEnabledSetting(",
                "不许禁用别的桌面：那是全局持久的，一旦我们没设上，用户就落到「一个桌面都没有」");
    }

    /**
     * 全仓不许调用 {@code clearPackagePreferredActivities}。
     *
     * <p>那是「先把用户原来的选择清掉、再指望我们补上」，同一个不可逆类。
     * 本工程只做加法：把自己加成首选，别的桌面保持原样。
     */
    @Test
    public void nothingInTheRepoClearsOthersPreferences() throws IOException {
        assertNoOccurrence("clearPackagePreferredActivities",
                "不许清掉用户原来的首选：那是先砸掉再补，同样不可逆");
    }

    /**
     * 代设的实现确实只调「加法」的那一条。
     *
     * <p>正面证据：{@link HomeSettingsLauncher} 里既有 {@code addPreferredActivity}
     * 也有 {@code replacePreferredActivity} 两个方法名（两条候选），
     * 而没有上面那两个减法调用（由上两条保证）。
     */
    @Test
    public void launcherOnlyAddsPreferredActivity() throws IOException {
        String source = withoutComments(read(MAIN + "data/HomeSettingsLauncher.java"));
        assertTrue("代设必须有加法入口 addPreferredActivity",
                source.contains("addPreferredActivity"));
        assertTrue("新版 ROM 走 replacePreferredActivity（反射）",
                source.contains("replacePreferredActivity"));
        assertFalse("不许出现 setComponentEnabledSetting",
                source.contains("setComponentEnabledSetting"));
        assertFalse("不许出现 setApplicationEnabledSetting",
                source.contains("setApplicationEnabledSetting"));
    }

    /** 代设入口必须先问能力门：源码里 {@code FEATURE_DEFAULT_HOME} 是它唯一的判据来源。 */
    @Test
    public void launcherAsksTheGateInsteadOfCheckingPermissionItself() throws IOException {
        String source = withoutComments(read(MAIN + "data/HomeSettingsLauncher.java"));
        assertTrue("必须问能力门 110", source.contains("FEATURE_DEFAULT_HOME"));
        assertFalse("数据层不许自己查权限（判据只该在探针一处）",
                source.contains("checkCallingOrSelfPermission"));
        assertTrue("代设之后必须复核（resolve 是唯一的成功证据）",
                source.contains("resolve(context).isYes()"));
    }

    // ---------------- 工具 ----------------

    /**
     * 扫全仓生产 + 测试源码里有没有 forbidden 这个<b>代码</b>字符串。
     *
     * <p><b>先剥注释再判</b>：本轮的类注释里到处在解释「为什么不许禁用别的桌面」，
     * 那是正当文档，拿它当违规就等于惩罚写注释的人（与
     */
    private static void assertNoOccurrence(String forbidden, String why) throws IOException {
        File root = new File(repoRoot(), "app/src");
        StringBuilder hits = new StringBuilder();
        scan(root, forbidden, hits);
        assertTrue(why + "；命中位置：" + hits, hits.length() == 0);
    }

    private static void scan(File dir, String forbidden, StringBuilder hits) throws IOException {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                scan(child, forbidden, hits);
            } else if (child.getName().endsWith(".java")
                    && !child.getName().equals("DefaultHomeGrantTest.java")) {
                if (withoutComments(read(child.getPath())).contains(forbidden)) {
                    hits.append(child.getPath()).append(' ');
                }
            }
        }
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (!direct.isFile()) {
            direct = new File("..", relativePath);
        }
        assertTrue("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), direct.isFile());
        return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
    }

    /** 去掉注释后的源码：注释里解释「为什么不做那两件事」是正当文档，不算违规。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /** 仓库根：单测的工作目录是 module 目录，兜一层父目录。 */
    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }
}
