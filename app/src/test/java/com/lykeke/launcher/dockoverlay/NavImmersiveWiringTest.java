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
 * <p><b>为什么要有这一组</b>：本轮写的是<b>系统级全局设置</b>。写错了不会报错，
 * 只会表现为「导航栏再也不出现」——那是要把用户逼到 4S 店的故障。
 * 三条纪律靠人工评审守不住，必须由机器钉住：
 *
 * <ol>
 *   <li><b>只有一个地方碰这个键</b>。散到第二处，「快照 → 写 → 恢复」就会被绕过一次；</li>
 *   <li><b>三条退出路径都在</b>。服务销毁、重新接线、进程启动——少一条都会留下永久改动；</li>
 *   <li><b>不抄来源代码 / 不碰 API 21+ 接口</b>。前者是许可证红线，后者是老车机下限。</li>
 * </ol>
 *
 * <p><b>为什么扫源码而不是反射</b>：与 {@code DockOverlayLayeringTest} 同一理由——
 * 反射只看得到「运行期加载了什么」，一条写错但从没执行的恢复语句是查不出来的。
 */
public class NavImmersiveWiringTest {

    private static final String PACKAGE_DIR =
            "app/src/main/java/com/lykeke/launcher";

    private static final String STORE_FILE = PACKAGE_DIR + "/data/NavPolicySettings.java";

    private static final String SERVICE_FILE =
            PACKAGE_DIR + "/dockoverlay/DockOverlayService.java";

    private static final String WIRING_FILE =
            PACKAGE_DIR + "/dockoverlay/NavImmersiveWiring.java";

    private static final String APP_FILE = PACKAGE_DIR + "/LauncherApp.java";

    private static final String JOURNAL_FILE =
            PACKAGE_DIR + "/domain/PolicyControlJournal.java";

    private static final String POLICY_FILE =
            PACKAGE_DIR + "/domain/NavImmersivePolicy.java";

    /** 这个字符串只许出现在唯一的数据层实现里（注释也算，因为扫的是原始文本）。 */
    private static final String KEY_NAME = "policy_control";

    // ---------------- 1. 系统键只有一处读写 ----------------

    /**
     * 这个键的<b>字面量</b>只许出现在唯一的数据层实现里。
     *
     * <p>判据是<b>代码</b>不是注释：本轮的类注释里到处在解释「为什么只能有一处写它」
     * 等于惩罚写文档的人，最后会有人靠删注释让闸门变绿。
     */
    @Test
    public void onlyOneFileTouchesTheGlobalKey() throws IOException {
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

    /**
     * 新代码里不许出现直接读写 {@code Settings.Global} 的常量。
     *
     * <p>与上一条不同：这里管的是「用不用这套 API」，不是「写不写这个键」。
     * 本轮新增的四个文件（接线 / 记账 / 拼装 / 契约）都不该碰系统设置——
     * 真正碰的只有 {@code data/NavPolicySettings}。工程里既有的那些读系统设置的文件
     * 不在本轮范围（那是历史账，由各自的守卫管），所以只扫本轮的四个文件。
     */
    @Test
    public void newFilesDoNotReachSettingsGlobalDirectly() throws IOException {
        String[] files = {WIRING_FILE, JOURNAL_FILE, POLICY_FILE,
                PACKAGE_DIR + "/domain/INavPolicyStore.java"};
        for (String path : files) {
            String code = withoutComments(read(new File(repoRoot(), path)));
            assertFalse(path + " 不许直接碰 Settings.Global（写入只许在 data 层一处）",
                    code.contains("Settings.Global."));
            assertFalse(path + " 不许 import android.provider.Settings",
                    code.contains("import android.provider.Settings"));
        }
    }

    @Test
    public void domainLayerStaysPureJava() throws IOException {
        String[] files = {POLICY_FILE, JOURNAL_FILE,
                PACKAGE_DIR + "/domain/INavPolicyStore.java"};
        for (String path : files) {
            String source = read(new File(repoRoot(), path));
            assertFalse(path + " 不许 import 任何 android.*（要能在 JVM 单测里跑）",
                    source.contains("import android."));
        }
    }

    // ---------------- 2. 三条退出路径都在 ----------------

    /**
     * 服务 {@code onDestroy} 必须无条件恢复。
     *
     * <p>而且这一步要排在清理之前：后面的每一步都可能抛，
     * 那时 {@code policy_control} 就留在我们写过的状态里了。
     */
    @Test
    public void serviceRestoresUnconditionallyInOnDestroy() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));

        String body = bodyOf(code, "public void onDestroy()");
        assertFalse("服务必须有 onDestroy()", body.isEmpty());

        int detachAt = body.indexOf("navWiring.detach()");
        assertTrue("onDestroy 必须无条件恢复 policy_control（否则导航栏会永久消失）",
                detachAt >= 0);
        assertTrue("恢复必须排在所有清理之前：后面每一步都可能抛",
                detachAt < body.indexOf("DockOverlayForeground.removeListener("));
        assertTrue("恢复之后要清掉引用，避免下次误用已恢复的实例",
                body.contains("navWiring = null"));
    }

    /** 服务挂上时必须先接线（补账 → 写），而不是直接起探测节拍。 */
    @Test
    public void serviceWiresTheGlobalPathBeforeFallingBack() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));

        String body = bodyOf(code, "private void wirePackageHide()");
        assertFalse("服务必须有 wirePackageHide()", body.isEmpty());

        assertTrue("必须先走全局隐藏", body.contains("navWiring.attach("));
        assertTrue("全局隐藏生效时不许再起探测节拍（那就是回到了自己猜前台）",
                body.contains("if (navWiring.attach(wanted))")
                        && body.contains("return;"));
    }

    /** 探测路径不许在全局生效时反手把 Dock 藏掉。 */
    @Test
    public void packageHideTickIsDisabledWhileGlobalHides() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));
        String body = bodyOf(code, "private boolean applyPackageHide()");
        assertFalse(body.isEmpty());

        assertTrue("全局隐藏生效时必须把探测结论清零（两条路互斥只有一处实现）",
                body.contains("navWiring.isGlobalHideActive()")
                        && body.contains("controller.setHiddenByPackage(false)"));
    }

    /** 进程启动必须补账：用户关掉 Dock 后服务不会再起，这条是最后一道兜底。 */
    @Test
    public void processStartFinishesThePendingRestore() throws IOException {
        String app = withoutComments(read(new File(repoRoot(), APP_FILE)));
        assertTrue("LauncherApp 启动时必须补上一次没恢复干净的账",
                app.contains("NavImmersiveWiring.restoreOnProcessStart("));

        String wiring = withoutComments(read(new File(repoRoot(), WIRING_FILE)));
        String body = bodyOf(wiring, "public static int restoreOnProcessStart(");
        assertFalse(body.isEmpty());
        assertTrue("补账必须真的调 restoreIfPending", body.contains("restoreIfPending()"));
        assertTrue("补账失败不许把进程启动拖垮", body.contains("catch (RuntimeException"));
    }

    /** 接线层的 detach 自己不许抛：它跑在 onDestroy 上。 */
    @Test
    public void detachNeverThrows() throws IOException {
        String wiring = withoutComments(read(new File(repoRoot(), WIRING_FILE)));
        String body = bodyOf(wiring, "void detach()");
        assertFalse(body.isEmpty());
        assertTrue("onDestroy 里再抛一次就是「用户关掉 Dock 反而崩一次」",
                body.contains("catch (RuntimeException"));
    }

    /**
     * 服务<b>每一条提前退出</b>的路径都要先还账。
     *
     * <p>开关关着被拉起、没有悬浮窗权限——这两条都直接 {@code stopSelf()}，
     * 不会走到任何业务代码。它们若不还账，盘上那笔 pending 就没人认领了。
     */
    @Test
    public void everyEarlyExitInOnCreateRestoresFirst() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));
        String body = bodyOf(code, "public void onCreate()");
        assertFalse(body.isEmpty());

        int stopCount = count(body, "stopSelf()");
        int restoreCount = count(body, "NavImmersiveWiring.restoreOnProcessStart(this)");
        assertTrue("onCreate 里必须至少有一条 stopSelf（开关关着 / 没权限）", stopCount >= 2);
        assertEquals("每一条提前退出前都要还账（stopSelf 几次就要还几次）",
                stopCount, restoreCount);
    }

    /**
     * 设置页改完开关 / 名单必须推一次给活服务。
     *
     * <p>全局隐藏生效时服务不起节拍（那是设计），于是「用户关掉隐藏」没有任何人会发现——
     * 那条系统设置会一直留到服务销毁。这个入口就是补这个洞的。
     */
    @Test
    public void settingsChangesPushToTheLiveService() throws IOException {
        String binder = withoutComments(read(
                new File(repoRoot(), PACKAGE_DIR + "/dockoverlay/DockHideSectionBinder.java")));
        assertEquals("开关与名单两处改动都要推（少一处就有一半改不动）",
                2, count(binder, "DockOverlayService.refreshPackageHide("));

        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));
        String body = bodyOf(code, "public static void refreshPackageHide(");
        assertFalse("服务必须暴露 refreshPackageHide(Context)", body.isEmpty());
        assertTrue("服务没在跑时要走补账这条路（关了 Dock 之后服务根本不会再起）",
                body.contains("restoreOnProcessStart("));
    }

    /** 重新接线必须先还账再快照，否则原值会记成我们自己写的那个。 */
    @Test
    public void rewireDetachesBeforeSnapshottingAgain() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));
        String body = bodyOf(code, "private void rewirePackageHide()");
        assertFalse(body.isEmpty());

        int detachAt = body.indexOf("navWiring.detach()");
        // 匹配**调用语句**而不是方法名：body 里第一行是函数头
        // "private void rewirePackageHide()"，它本身就含 "wirePackageHide()" 这个子串。
        int wireAt = body.indexOf("        wirePackageHide();");
        assertTrue("必须先 detach", detachAt >= 0);
        assertTrue("再重新接线", wireAt >= 0);
        assertTrue("顺序不能反：反了新一次快照会把「我们自己写的值」当成原值",
                detachAt < wireAt);
    }

    /** 探测节拍不许无条件自我续命：不判了就要停表。 */
    @Test
    public void packageHideTickStopsWhenNothingLeftToJudge() throws IOException {
        String code = withoutComments(read(new File(repoRoot(), SERVICE_FILE)));
        String body = bodyOf(code, "private final Runnable hideTick");
        assertFalse(body.isEmpty());

        assertTrue("节拍续命必须由「还要不要判」决定，不许无条件 postDelayed",
                body.contains("if (applyPackageHide())"));
    }


    /**
     * 机制不在（API 19）时，Dock 隐藏那一段的<b>所有能改变行为的入口</b>都要关掉。
     *
     * <p><b>为什么这条必须钉住</b>：只灰开关、留「选择应用」能点，用户会勾完一屏应用、
     * 以为配好了，其实一次都不会生效——那是比报错更难发现的一种假绿灯。
     * 「整段置灰」在代码上的判据是：两个按钮的可用性都从同一个 {@code supported} 推出来。
     */
    @Test
    public void theDockHideSectionGreysOutEveryEntryWhenTheMechanismIsAbsent() throws IOException {
        String binder = withoutComments(read(
                new File(repoRoot(), PACKAGE_DIR + "/dockoverlay/DockHideSectionBinder.java")));

        assertTrue("开关点不动", binder.contains("switchButton.setEnabled(supported)"));
        assertTrue("「选择应用」同样点不动", binder.contains("pickButton.setEnabled(supported)"));
        assertTrue("点了也不许执行（置灰不等于不可点）",
                binder.contains("if (!supported())") && binder.contains("return;"));

        String mechanism = bodyOf(binder, "private boolean mechanismOpen()");
        assertFalse("机制判定必须收在一处", mechanism.isEmpty());
        assertTrue("机制判定走能力门", mechanism.contains("FeatureAccess.canOpen("));

        String supported = bodyOf(binder, "private boolean supported()");
        assertTrue("supported 必须把机制算进去", supported.contains("mechanismOpen()"));
    }

    // ---------------- 3. 合规与版本下限 ----------------

    /**
     * 不抄来源代码：本轮的类里不许出现来源项目的<b>代码标识符</b>。
     *
     * <p>口径与包内其余守卫一致：
     * 剥掉注释再判。类注释里必须能写清「机制来自哪份取证文档、许可边界在哪」
     * （那是合规证据，删掉反而更可疑），但代码里不许出现来源项目的类名。
     */
    @Test
    public void implementationDoesNotMentionTheSourceProject() throws IOException {
        String[] files = {WIRING_FILE, JOURNAL_FILE, POLICY_FILE, STORE_FILE};
        for (String path : files) {
            String code = withoutComments(read(new File(repoRoot(), path))).toLowerCase();
            assertFalse(path + " 不许出现来源项目的类名",
                    code.contains("oemdockpolicy")
                            || code.contains("navinsets") || code.contains("globaldockpolicygate")
                            || code.contains("systemnavigationpolicy"));
        }
    }

    /**
     * 老车机下限：本轮代码里不许出现 API 21+ 才有的接口。
     *
     * <p>{@code Settings.Global} 自 API 17 起存在，{@code getString} / {@code putString}
     * 全是 API 1 的签名；{@code remove} 这类「更好用但更高版本」的替代品一律不用。
     */
    @Test
    public void noApi21OnlyCallsInTheNewFiles() throws IOException {
        String[] files = {WIRING_FILE, JOURNAL_FILE, POLICY_FILE, STORE_FILE};
        String[] forbidden = {"Settings.Global.remove(", "Settings.Global.getDefault(",
                "Objects.requireNonNull(", "java.util.function.", "Build.VERSION.SDK_INT >=" };
        for (String path : files) {
            String code = withoutComments(read(new File(repoRoot(), path)));
            for (String needle : forbidden) {
                assertFalse(path + " 不许用 " + needle + "（API 19 车机上会炸或不需要）",
                        code.contains(needle));
            }
        }
    }

    /**
     * 状态栏那一半的扩展点必须是一个具名常量而不是散落的字面量。
     *
     * <b>已经过期</b>——它现在会因为功能被实现而报红，红的不是缺陷，是它自己过时了。
     *
     * <p>改成守真正还成立的两件事：①键名仍是具名常量；②状态栏的条目拼装仍走
     * <b>同一个</b> {@link NavImmersivePolicy#buildEntry}（不许出现第二套字符串逻辑）。
     * 实现细节与恢复路径由 {@code StatusBarImmersiveWiringTest} 那一组守。
     */
    @Test
    public void statusBarHalfIsAnExplicitExtensionPoint() throws IOException {
        String policy = read(new File(repoRoot(), POLICY_FILE));
        assertTrue("状态栏的区域键必须具名保留（早期迭代起是真的在用）",
                policy.contains("KEY_STATUS"));
        assertTrue("写死成 immersive.status 是不行的：区域键要是常量",
                policy.contains("immersive.status"));

        String code = withoutComments(policy);
        assertTrue("状态栏的条目也必须走同一个 buildEntry（清洗与夹上限不许有两份实现）",
                code.contains("buildEntry(KEY_STATUS"));
        assertFalse("不许出现第二套策略串拼装：全程只该有一个 replaceInto 实现",
                code.contains("private static String replaceInto("));
    }

    /** 不许留 TODO / FIXME：本轮派单明令。 */
    @Test
    public void noTodoLeftBehind() throws IOException {
        String[] files = {WIRING_FILE, JOURNAL_FILE, POLICY_FILE, STORE_FILE};
        for (String path : files) {
            String source = read(new File(repoRoot(), path));
            assertFalse(path + " 不许留 TODO", source.contains("TODO"));
            assertFalse(path + " 不许留 FIXME", source.contains("FIXME"));
        }
    }

    // ---------------- 工具 ----------------

    /**
     * 按<b>大括号配平</b>取出一段函数体。
     *
     * <p><b>为什么不能靠 {@code indexOf("\n    }")}</b>：本类先把注释剥掉再扫，
     * 剥块注释会把其中的换行一起删掉，于是「缩进 4 空格的右括号」这个位置判据会错位。
     * 配平只认括号，与注释、缩进、换行风格都无关。
     *
     * @param code      去掉注释后的源码
     * @param signature 函数签名的一段（要能唯一定位到函数头）
     * @return 从函数头到匹配的右括号（含）之间的文本；找不到返回空串
     */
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

    /** 数一段源码里某个子串出现的次数（静态守卫用）。 */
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
