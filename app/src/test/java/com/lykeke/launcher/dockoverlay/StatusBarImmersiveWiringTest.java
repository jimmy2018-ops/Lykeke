package com.lykeke.launcher.dockoverlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>为什么与 {@link NavImmersiveWiringTest} 分开</b>：那一组守的是导航栏那半的判定与
 * 三条退出路径；本组守的是<b>本轮新增的第二条条目</b>，以及它与第一条之间的两条硬关系：
 * <ol>
 *   <li><b>还是只有一处碰这个系统键</b>——本轮加了第二个写它的业务，
 *       但落点必须仍是唯一那个数据层实现，不许出现第二套读写；</li>
 *   <li><b>两条条目各有各的账</b>——账本键名必须分开，否则恢复时拿错本钱，
 *       状态栏或导航栏会永久留着我们写过的值。</li>
 * </ol>
 *
 * <p>另外三条是本轮派单的红线，靠人工评审守不住，必须由机器钉住：
 * 写入走的串由 {@code NavImmersivePolicy} 拼（不许第二套字符串逻辑）；
 * 恢复必须排在所有清理之前；不许留 TODO。
 *
 * <p><b>为什么扫源码而不是反射</b>：与 {@code DockOverlayLayeringTest} 同一理由——
 * 反射只看得到「运行期加载了什么」，一条写错但从没执行到的恢复语句是查不出来的。
 */
public class StatusBarImmersiveWiringTest {

    private static final String PACKAGE_DIR = "app/src/main/java/com/lykeke/launcher";

    private static final String STORE_FILE = PACKAGE_DIR + "/data/NavPolicySettings.java";

    private static final String SERVICE_FILE = PACKAGE_DIR + "/dockoverlay/DockOverlayService.java";

    private static final String WIRING_FILE =
            PACKAGE_DIR + "/dockoverlay/StatusBarImmersiveWiring.java";

    private static final String BINDER_FILE =
            PACKAGE_DIR + "/dockoverlay/StatusBarHideSectionBinder.java";

    private static final String PAGE_FILE =
            PACKAGE_DIR + "/dockoverlay/DockOverlaySettingsPage.java";

    private static final String APP_FILE = PACKAGE_DIR + "/LauncherApp.java";

    private static final String SWITCH_FILE =
            PACKAGE_DIR + "/domain/StatusBarImmersiveSwitch.java";

    private static final String SETTINGS_FILE =
            PACKAGE_DIR + "/domain/StatusBarHideSettings.java";

    private static final String PREFIX_FILE = PACKAGE_DIR + "/domain/KeyPrefixedStore.java";

    private static final String POLICY_FILE = PACKAGE_DIR + "/domain/NavImmersivePolicy.java";

    /** 设置页与它的两个 include 所在目录（守 include 覆盖根 id 那个坑用）。 */
    private static final String LAYOUT_DIR = "app/src/main/res/layout";

    /** {@code <include …/>} 整块、它上面的 {@code android:id}、它引用的布局名。 */
    private static final java.util.regex.Pattern LAYOUT_INCLUDE =
            java.util.regex.Pattern.compile("<include\\b[^>]*?/>", java.util.regex.Pattern.DOTALL);

    private static final java.util.regex.Pattern LAYOUT_ID =
            java.util.regex.Pattern.compile("android:id=\"([^\"]+)\"");

    private static final java.util.regex.Pattern LAYOUT_REF =
            java.util.regex.Pattern.compile("layout=\"@layout/([^\"]+)\"");

    /** 这个系统键的字面量仍然只许出现在唯一那个数据层实现里。 */
    private static final String KEY_NAME = "policy_control";

    // ---------------- 1. 系统键仍然只有一处读写 ----------------

    /**
     * 加了第二条条目之后，这个键的字面量<b>仍然只在一处</b>。
     *
     * <p>本轮新增的五个类都不许自己碰 {@code Settings.Global}：它们用的都是
     * {@code data/NavPolicySettings} 的新实例。这条一旦松掉，写入路径就会被绕过一次。
     */
    @Test
    public void theGlobalKeyStillLivesInExactlyOneFile() throws IOException {
        List<File> sources = new ArrayList<File>();
        collect(new File(repoRoot(), PACKAGE_DIR), sources);
        assertFalse("源码树扫不到 .java 文件，说明路径判断错了", sources.isEmpty());

        File allowed = new File(repoRoot(), STORE_FILE);
        assertTrue("数据层实现不存在：" + allowed, allowed.isFile());

        List<String> offenders = new ArrayList<String>();
        boolean hit = false;
        for (File java : sources) {
            if (!withoutComments(read(java)).contains(KEY_NAME)) {
                continue;
            }
            if (java.getCanonicalFile().equals(allowed.getCanonicalFile())) {
                hit = true;
            } else {
                offenders.add(java.getName());
            }
        }
        assertTrue("这个系统键的字面量散到了唯一实现之外（写入路径会被绕过一次）：" + offenders,
                offenders.isEmpty());
        assertTrue("数据层实现里必须真的出现这个键，否则这条守卫是假绿", hit);
    }

    /** 本轮新增的类都不许直接碰 {@code Settings.Global}，也不许 import 它。 */
    @Test
    public void theNewFilesNeverReachSettingsGlobalDirectly() throws IOException {
        String[] files = {WIRING_FILE, BINDER_FILE, SWITCH_FILE, SETTINGS_FILE, PREFIX_FILE};
        for (String path : files) {
            String code = withoutComments(read(new File(repoRoot(), path)));
            assertFalse(path + " 不许直接碰 Settings.Global（写入只许在 data 层一处）",
                    code.contains("Settings.Global."));
            assertFalse(path + " 不许 import android.provider.Settings",
                    code.contains("import android.provider.Settings"));
        }
    }

    /** domain 层的三个新文件必须零 android import：它们要能在 JVM 单测里跑。 */
    @Test
    public void theNewDomainFilesStayPureJava() throws IOException {
        String[] files = {SWITCH_FILE, SETTINGS_FILE, PREFIX_FILE};
        for (String path : files) {
            String source = read(new File(repoRoot(), path));
            assertFalse(path + " 不许 import 任何 android.*（要能在 JVM 单测里跑）",
                    source.contains("import android."));
        }
    }

    // ---------------- 2. 两条条目各有各的账 ----------------

    /**
     * 状态栏那半的账本必须带非空前缀。
     *
     * <p>共用一套键名的话，后写的一份会把前一份覆盖掉，于是恢复时拿错本钱——
     * 最坏的结果是其中一条永久留着我们写过的值。
     */
    @Test
    public void theStatusHalfGetsItsOwnJournalNamespace() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SWITCH_FILE)));

        assertTrue("必须有一个具名的前缀常量（不许在别处现拼）",
                code.contains("JOURNAL_PREFIX"));
        assertTrue("账本必须经 KeyPrefixedStore 加前缀，不许与导航栏那半共用键名",
                code.contains("new KeyPrefixedStore(storage,"));
        assertTrue("前缀必须真的被用在 journal 的构造上",
                code.contains("KEY_STATUS"));
    }

    /** 前缀不许落在字符串字面量为空的表现上（那等于没加前缀）。 */
    @Test
    public void thePrefixIsNotAnEmptyString() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SWITCH_FILE)));
        assertTrue("前缀必须写成非空字面量：JOURNAL_PREFIX = \"…\"",
                code.contains("JOURNAL_PREFIX = \""));
        assertFalse("前缀不许是空串（空串＝又和导航栏共用一套键名）",
                code.contains("JOURNAL_PREFIX = \"\""));
    }

    /**
     * 前缀适配层的 {@code putAll} 必须<b>一次</b>转发。
     *
     * <p>{@code PolicyControlJournal} 靠「一组键一次 commit」防断电；这里若退化成
     * 逐个键转调，那个窗口就又回来了。判据是代码里确实只有一处 {@code delegate.putAll}。
     */
    @Test
    public void thePrefixAdapterForwardsPutAllInOneShot() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), PREFIX_FILE)));
        String body = bodyOf(code, "public boolean putAll(");
        assertFalse("前缀适配层必须有 putAll(Map)", body.isEmpty());

        assertTrue("必须把加好前缀的整表交给下游一次写完",
                body.contains("delegate.putAll(renamed)"));
        assertEquals("不许在 putAll 里逐个键调用下游（那就退化成多次落盘）",
                1, count(body, "delegate.put"));
    }

    // ---------------- 3. 写入走同一套拼装 ----------------

    /**
     * 写入的策略串必须由 {@code NavImmersivePolicy} 拼，不许出现第二套字符串逻辑。
     *
     * <p>判据：本轮的类里不许出现 {@code "immersive.status=} 这种手拼字面量，
     * 也不许自己碰 {@code ":"} 拼块——那些规则只在 {@code NavImmersivePolicy} 一处。
     */
    @Test
    public void theStatusEntryIsBuiltByTheExistingPolicyClass() throws IOException {
        String switchCode = withoutComments(read(new File(repoRoot(), SWITCH_FILE)));
        assertTrue("状态栏键必须取具名常量", switchCode.contains("NavImmersivePolicy.KEY_STATUS"));
        assertFalse("不许手拼「immersive.status=」这种字面量（拼装只许在 NavImmersivePolicy）",
                switchCode.contains("\"immersive.status"));

        String wiring = withoutComments(read(new File(repoRoot(), WIRING_FILE)));
        assertFalse("接线层同样不许手拼策略串", wiring.contains("\"immersive.status"));
        assertFalse("接线层不许自己拼冒号分块", wiring.contains("+ \":\"") || wiring.contains("\":\" +"));
    }

    /** 状态栏的条目拼装必须与导航栏共用同一个 {@code buildEntry}，不许各写一份。 */
    @Test
    public void bothHalvesShareTheSameEntryBuilder() throws IOException {
        String policy = withoutComments(read(new File(repoRoot(), POLICY_FILE)));
        String statusBody = bodyOf(policy, "public static String buildStatusEntry(");
        String navBody = bodyOf(policy, "public static String buildNavigationEntry(");
        assertFalse("必须有 buildStatusEntry", statusBody.isEmpty());
        assertFalse("必须有 buildNavigationEntry", navBody.isEmpty());

        assertTrue("两条条目必须走同一个 buildEntry（清洗与夹上限不许有两份实现）",
                statusBody.contains("buildEntry(KEY_STATUS")
                        && navBody.contains("buildEntry(KEY_NAVIGATION"));
    }

    // ---------------- 4. 四条恢复路径 ----------------

    /** 服务 {@code onDestroy} 必须同步状态栏那一条，且排在所有清理之前。 */
    @Test
    public void theServiceSyncsTheStatusBarBeforeCleaningUp() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));
        String body = bodyOf(code, "public void onDestroy()");
        assertFalse("服务必须有 onDestroy()", body.isEmpty());

        int syncAt = body.indexOf("StatusBarImmersiveWiring.sync(");
        assertTrue("onDestroy 必须同步状态栏那一条（否则它会留在我们写过的状态里）",
                syncAt >= 0);
        assertTrue("这一步必须排在所有清理之前：后面每一步都可能抛",
                syncAt < body.indexOf("DockOverlayForeground.removeListener("));
    }

    /**
     * 服务 {@code onCreate} 的每一条提前退出都要同步状态栏那一条。
     *
     * <p>与导航栏那一半同一口径：开关关着被拉起、没有悬浮窗权限，这两条都直接
     * {@code stopSelf()}，不会走到任何业务代码。它们若不还账，盘上那笔 pending 就没人认领。
     */
    @Test
    public void everyEarlyExitAlsoSettlesTheStatusAccount() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));
        String body = bodyOf(code, "public void onCreate()");
        assertFalse(body.isEmpty());

        int stopCount = count(body, "stopSelf()");
        int syncCount = count(body, "StatusBarImmersiveWiring.sync(this)");
        assertTrue("onCreate 里必须至少有一条 stopSelf", stopCount >= 2);
        assertEquals("每一条提前退出前都要结算状态栏那一笔（stopSelf 几次就要结几次）",
                stopCount, syncCount);
    }

    /**
     * 进程启动必须补账，而且<b>自己一个 try</b>。
     *
     * <p>上面那段（导航栏）一旦抛，下一句就永远走不到；而它兜的正是
     * 「进程被杀 / 熄火断电时 onDestroy 不会来」这条路。
     */
    @Test
    public void processStartSettlesTheStatusAccountInItsOwnTry() throws IOException {
        String app = withoutComments(read(new File(repoRoot(), APP_FILE)));
        assertTrue("LauncherApp 启动时必须同步状态栏那一条",
                app.contains("StatusBarImmersiveWiring.sync("));

        String body = bodyOf(app, "private void syncDockOverlayLater()");
        assertFalse(body.isEmpty());
        assertTrue("状态栏那一步必须挂在它自己的 catch 上（否则前一段抛了就永远走不到）",
                count(body, "catch (RuntimeException") >= 2);
    }

    /** 设置页改完开关必须推一次：写盘 → 同步系统设置，顺序不能反。 */
    @Test
    public void theSwitchWritesThenSyncsInThatOrder() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), BINDER_FILE)));
        String body = bodyOf(code, "private void bindSwitch()");
        assertFalse(body.isEmpty());

        int setAt = body.indexOf("StatusBarImmersiveWiring.setEnabled(");
        int syncAt = body.indexOf("StatusBarImmersiveWiring.sync(");
        assertTrue("必须先落盘用户的选择", setAt >= 0);
        assertTrue("再同步系统设置", syncAt >= 0);
        assertTrue("顺序不能反：反了断电时「用户关掉了」这件事就丢了", setAt < syncAt);
        assertTrue("写盘失败时必须放弃（界面不许给假绿灯）",
                body.contains("if (!StatusBarImmersiveWiring.setEnabled("));
    }

    /** 同步/恢复必须从不抛异常：它们跑在 onDestroy 与进程启动路径上。 */
    @Test
    public void theWiringNeverThrows() throws IOException {
        String wiring = withoutComments(read(new File(repoRoot(), WIRING_FILE)));

        String syncBody = bodyOf(wiring, "public static int sync(");
        String restoreBody = bodyOf(wiring, "public static int restore(");
        assertFalse(syncBody.isEmpty());
        assertFalse(restoreBody.isEmpty());
        assertTrue("sync 里抛一次就是「用户关掉 Dock 反而崩一次」",
                syncBody.contains("catch (RuntimeException"));
        assertTrue("restore 同样不许抛", restoreBody.contains("catch (RuntimeException"));
    }

    // ---------------- 5. 能力门与开关三态 ----------------

    /**
     *
     * <p>理由：{@code immersive.status} 与 {@code immersive.navigation} 是<b>同一根因</b>
     * （系统有没有 {@code policy_control} 这套机制），两个开关共用一个业务号
     * {@code FeatureFlags.FEATURE_DOCK_IMMERSE_HIDE}。判定必须经既有
     * {@code FeatureAccess}，不许在接线层自己 import {@code Build} 散写 {@code SDK_INT}。
     */
    @Test
    public void theCapabilityGateUsesTheImmersivePolicyFeature() throws IOException {
        String wiring = withoutComments(read(new File(repoRoot(), WIRING_FILE)));
        assertTrue("必须走 policy_control 机制门 1045",
                wiring.contains("FeatureFlags.FEATURE_DOCK_IMMERSE_HIDE"));
        assertTrue("门禁判定必须经既有 FeatureAccess",
                wiring.contains("FeatureAccess.canOpen("));
        assertTrue("门没开时要说原因，文案走既有通道",
                wiring.contains("FeatureAccess.reasonOf("));
    }

    /** 开关关着时不许重新武装，只许还原。 */
    @Test
    public void disabledMeansRestoreNeverWrite() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SWITCH_FILE)));
        String body = bodyOf(code, "public int sync()");
        assertFalse(body.isEmpty());

        int disabledAt = body.indexOf("if (!settings.isEnabled())");
        int applyAt = body.indexOf("journal.apply()");
        assertTrue("必须显式判「开关关着」", disabledAt >= 0);
        assertTrue("关着那一档只许还原", body.contains("journal.restore()"));
        assertTrue("关着就不许走到写入", applyAt > disabledAt);
    }

    /** 结局必须由真实的写入结局落盘，不许按权限查询推断。 */
    @Test
    public void theOutcomeComesFromTheRealWriteNotFromAPermissionQuery() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SWITCH_FILE)));
        assertTrue("必须按 journal 的写入结局落盘",
                code.contains("outcome == PolicyControlJournal.APPLY_APPLIED"));
        assertFalse("不许在域层查权限名单来判断成没成",
                code.contains("hasSecureSettingsPrivilege"));
    }

    /** 设置页必须把这一段挂上，且四句状态文案各走各的分支。 */
    @Test
    public void theSettingsPageBindsTheNewSection() throws IOException {
        String page = withoutComments(read(new File(repoRoot(), PAGE_FILE)));
        assertTrue("设置页必须接线这一段",
                page.contains("new StatusBarHideSectionBinder("));
        assertTrue("必须绑到那一段的根布局（被包含布局自己的 id）",
                page.contains("R.id.status_hide_section"));
        assertTrue("段间距必须走 PagePanelStyle 统一给（本页不写死边距）",
                page.contains("PagePanelStyle.applySectionGap("));
    }

    /**
     * {@code <include>} 不许带 {@code android:id}——它会把被包含布局根节点的 id 覆盖掉。
     *
     * {@code android:id="@+id/dock_overlay_section_hide"} /
     * {@code …_status_hide}，于是被包含布局根节点的 {@code dock_hide_section} /
     * {@code status_hide_section} <b>在视图树里根本不存在</b>：
     * {@code DockOverlaySettingsPage#bindHideSection} 与 {@code #bindStatusHideSection}
     * 拿到的都是 null，两个 binder 直接 return。界面看着完好，但「按应用隐藏」与
     * 「隐藏状态栏」两个开关点下去一点反应都没有——整两段是死的。
     *
     * <p><b>为什么机器守而不是靠人看</b>：这个错在 XML 里读起来完全合理
     * （「给这一段起个名字」），而且所有既有单测都是绿的——它们只断言源码里有
     * {@code findViewById(R.id.status_hide_section)}，不知道那个 id 会不会被覆盖。
     * 只有真机点一次才发现。
     *
     * <p>判据：每个 include 的 {@code android:id}（若有）必须<b>逐字等于</b>被包含布局
     * 根节点自己的 id。不相等就意味着有一方在骗另一方。
     */
    @Test
    public void includesNeverShadowTheIncludedRootId() throws IOException {
        File layoutDir = new File(repoRoot(), LAYOUT_DIR);
        assertTrue("布局目录不存在：" + layoutDir, layoutDir.isDirectory());
        File[] files = layoutDir.listFiles();
        assertTrue("布局目录读不到", files != null);

        List<String> offenders = new ArrayList<String>();
        for (File xml : files) {
            if (!xml.getName().endsWith(".xml")) {
                continue;
            }
            String text = read(xml);
            java.util.regex.Matcher tag =
                    LAYOUT_INCLUDE.matcher(text);
            while (tag.find()) {
                String block = tag.group();
                java.util.regex.Matcher idm = LAYOUT_ID.matcher(block);
                if (!idm.find()) {
                    continue;           // 不写 id = 用被包含布局自己的 id，正确
                }
                java.util.regex.Matcher lay = LAYOUT_REF.matcher(block);
                if (!lay.find()) {
                    continue;
                }
                File included = new File(layoutDir, lay.group(1) + ".xml");
                if (!included.isFile()) {
                    offenders.add(xml.getName() + " 引用了不存在的布局 " + lay.group(1));
                    continue;
                }
                String innerBody = withoutComments(read(included));
                java.util.regex.Matcher inner = LAYOUT_ID.matcher(innerBody);
                String innerId = inner.find() ? inner.group(1) : "(根节点没有 id)";
                if (!innerId.equals(idm.group(1))) {
                    offenders.add(xml.getName() + " 的 <include> 写了 " + idm.group(1)
                            + "，会把 " + lay.group(1) + " 根节点的 " + innerId
                            + " 覆盖掉——那段 findViewById 会拿到 null");
                }
            }
        }
        assertTrue("这些 include 用 id 覆盖了被包含布局的根 id（早期迭代实测会导致整段不响应）：\n"
                + offenders, offenders.isEmpty());
    }

    // ---------------- 6. 合规与下限 ----------------

    /** 不抄来源项目：本轮代码里不许出现来源的标识符。 */
    @Test
    public void theImplementationDoesNotMentionTheSourceProject() throws IOException {
        String[] files = {WIRING_FILE, BINDER_FILE, SWITCH_FILE, SETTINGS_FILE, PREFIX_FILE};
        for (String path : files) {
            String code = withoutComments(read(new File(repoRoot(), path))).toLowerCase();
            assertFalse(path + " 不许出现来源项目的类名",
                    code.contains("oemdockpolicy")
                            || code.contains("navinsets") || code.contains("globaldockpolicygate")
                            || code.contains("systemnavigationpolicy"));
        }
    }

    /** 老车机下限：本轮代码里不许出现 API 21+ 才有的接口。 */
    @Test
    public void noApi21OnlyCallsInTheNewFiles() throws IOException {
        String[] files = {WIRING_FILE, BINDER_FILE, SWITCH_FILE, SETTINGS_FILE, PREFIX_FILE};
        String[] forbidden = {"Settings.Global.remove(", "Settings.Global.getDefault(",
                "Objects.requireNonNull(", "java.util.function.", "Build.VERSION.SDK_INT >=",
                "getApplicationContext().getMainExecutor("};
        for (String path : files) {
            String code = withoutComments(read(new File(repoRoot(), path)));
            for (String needle : forbidden) {
                assertFalse(path + " 不许用 " + needle + "（API 19 车机上会炸或不需要）",
                        code.contains(needle));
            }
        }
    }

    /** 不许留 TODO / FIXME。 */
    @Test
    public void noTodoLeftBehind() throws IOException {
        String[] files = {WIRING_FILE, BINDER_FILE, SWITCH_FILE, SETTINGS_FILE, PREFIX_FILE};
        for (String path : files) {
            String source = read(new File(repoRoot(), path));
            assertFalse(path + " 不许留 TODO", source.contains("TODO"));
            assertFalse(path + " 不许留 FIXME", source.contains("FIXME"));
        }
    }

    // ---------------- 工具 ----------------

    /** 按大括号配平取出一段函数体（与 {@code NavImmersiveWiringTest} 同一实现）。 */
    private static String bodyOf(String code, String signature) {
        int at = code.indexOf(signature);
        if (at < 0) {
            return "";
        }
        int open = code.indexOf('{', at);
        if (open < 0) {
            return "";
        }
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(at, i + 1);
                }
            }
        }
        return "";
    }

    private static int count(String haystack, String needle) {
        int hits = 0;
        int from = 0;
        while (true) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                return hits;
            }
            hits++;
            from = at + needle.length();
        }
    }

    private static String read(File file) throws IOException {
        assertTrue("源码文件不存在：" + file, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 去掉注释后的源码：只守代码，不惩罚写说明的人。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    private static void collect(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collect(child, out);
            } else if (child.getName().endsWith(".java")) {
                out.add(child);
            }
        }
    }

    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }
}
