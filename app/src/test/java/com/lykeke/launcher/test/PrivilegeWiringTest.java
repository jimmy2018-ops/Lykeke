package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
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
 * <p><b>为什么要源码级守卫</b>：本工程没有 Robolectric，
 * {@code AndroidForegroundProbe} 构造就要 {@code Build.VERSION.SDK_INT} 与能力门，
 * {@code SettingsSwitchWriter} 要真 {@code ContentResolver}。所以这一轮真正要守的
 * <b>结构性事实</b>只能从源码上验：
 * <ol>
 *   <li><b>写系统开关只有一个出口，且只碰一个键</b>：出现过第二个
 *       {@code Settings.Global.putInt} 调用点，就说明「不许改与本功能无关的系统设置」
 *       这条红线被人顺手破了；</li>
 *   <li><b>写完必回读</b>：写方法里必须出现回读调用，且结局取自
 *       {@code SystemSwitch.outcomeOf}——只凭 {@code putInt} 的返回值报成功是最容易犯的错；</li>
 *   <li><b>前台探测器不许拿自己充数</b>：{@code REAL_GET_TASKS} 拿不到时
 *       {@code getRunningTasks} 只返回自己，必须判掉；</li>
 *   <li><b>探测页两行真的接上了</b>：布局有 id、MainActivity 有绑定、能力门有编号。</li>
 * </ol>
 */
public class PrivilegeWiringTest {

    private static final String MANIFEST = "app/src/main/AndroidManifest.xml";

    private static final String WRITER =
            "app/src/main/java/com/lykeke/launcher/data/SettingsSwitchWriter.java";

    private static final String PROBE =
            "app/src/main/java/com/lykeke/launcher/data/AndroidForegroundProbe.java";

    private static final String MAIN_ACTIVITY =
            "app/src/main/java/com/lykeke/launcher/MainActivity.java";

    private static final String MAIN_LAYOUT = "app/src/main/res/layout/activity_main.xml";

    private static final String STRINGS = "app/src/main/res/values/strings.xml";

    private String writer;
    private String probe;
    private String main;

    @Before
    public void load() throws IOException {
        writer = read(WRITER);
        probe = read(PROBE);
        main = read(MAIN_ACTIVITY);
    }

    // ---------------- 1. 写系统开关只有一个出口 ----------------

    /**
     * <b>全工程只有一个 {@code Settings.Global.putInt} 调用点。</b>
     *
     * <p>派单红线是「不许改与本功能无关的系统设置」。给一个通用写口出去，
     * 下一个人就会顺手拿它改别的设置；所以写通道收在 {@link #WRITER} 一个文件里，
     * 而且那个文件里只有 {@code ADB_ENABLED} 一个键。
     *
     * <p>这条断言扫的是<b>代码行</b>（剥注释）：注释里写「不许在这里写系统设置」
     * 是正当的说明，拿它当违规等于惩罚写文档的人。
     */
    @Test
    public void secureSettingsAreWrittenFromExactlyOnePlace() throws Exception {
        java.util.List<File> sources = new java.util.ArrayList<File>();
        collect(new File(repoRoot(), "app/src/main/java"), sources);
        assertFalse("源码树扫不到 .java 文件，说明路径判断错了", sources.isEmpty());

        String writerPath = new File(repoRoot(), WRITER).getCanonicalPath();
        java.util.List<String> offenders = new java.util.ArrayList<String>();
        int hits = 0;
        for (File java : sources) {
            String code = withoutComments(
                    new String(Files.readAllBytes(java.toPath()), Charset.forName("UTF-8")));
            if (!code.contains("Settings.Global.putInt")) {
                continue;
            }
            if (java.getCanonicalPath().equals(writerPath)) {
                hits++;
            } else {
                offenders.add(java.getName());
            }
        }
        assertEquals("系统设置的写调用只许出现在 SettingsSwitchWriter 里，实际也出现在："
                + offenders, 1, hits);
        assertTrue("写调用不许散到别处：" + offenders, offenders.isEmpty());
    }

    /** 那个唯一的写口只碰 {@code ADB_ENABLED} 一个键。 */
    @Test
    public void theOnlyWriterTouchesOnlyTheAdbKey() {
        String code = withoutComments(writer);
        assertTrue("要写 ADB 开关", code.contains("Settings.Global.ADB_ENABLED"));
        assertFalse("不许碰 Secure 命名空间", code.contains("Settings.Secure"));
        assertFalse("不许碰 System 命名空间", code.contains("Settings.System"));
        assertFalse("不许碰无障碍那两个派生键", code.contains("ACCESSIBILITY_ENABLED"));
        assertFalse("不许碰未知来源那个键（26+ 是 appop 按包授权，Secure 上没有键）",
                code.contains("INSTALL_NON_MARKET_APPS"));
    }

    /**
     * <b>写完必回读，且结局只认回读值。</b>
     *
     * <p>两条缺一不可：① 写方法里要真的再读一次；② 结局要走
     * {@code SystemSwitch.outcomeOf}（它把「回读 == 目标」排在最前）。
     * 只凭 {@code putInt} 的返回值报「已开启」，在 ADB 开关上是最常见的假成功。
     */
    @Test
    public void everyWriteIsReadBackBeforeReportingSuccess() {
        String code = withoutComments(writer);
        int writeAt = code.indexOf("Settings.Global.putInt");
        assertTrue("找不到写调用", writeAt > 0);
        int readAt = code.indexOf("readAdbValue(", writeAt);
        assertTrue("写完之后必须回读一次", readAt > writeAt);
        assertTrue("结局必须由纯函数折出来（它把回读排在第一判据）",
                code.contains("SystemSwitch.outcomeOf("));
    }

    // ---------------- 2. 前台探测器不许拿自己充数 ----------------

    /**
     * <b>{@code REAL_GET_TASKS} 拿不到时不许把「我自己」当成前台应用。</b>
     *
     * <p>{@code getRunningTasks(1)} 在没真拿到 {@code REAL_GET_TASKS} 的机器上只返回
     * 本应用自己的任务。若直接把它当「前台应用」报上去，表现为
     * 「Dock 在导航上不隐藏、在桌面上反而隐藏」——比不做更糟。
     * 所以探测结果要先判一次「是不是自己」。
     */
    @Test
    public void theProbeNeverReportsItselfAsTheForegroundApp() {
        String code = withoutComments(probe);
        assertTrue("要有「这条是不是我自己」的判定", code.contains("isSelf("));
        assertTrue("本类要能拿到自己的包名来比对", code.contains("getPackageName()"));
        assertTrue("钥匙档要先判掉「读到的是自己」", code.contains("!isSelf("));
    }

    /** 钥匙档走的是能力门，不是自己再查一次权限。 */
    @Test
    public void theKeyIsAskedThroughTheCapabilityGate() {
        String code = withoutComments(probe);
        assertTrue("要以能力门为准", code.contains("EffectiveGate.get()"));
        assertTrue("要问前台识别那一位", code.contains("FEATURE_REAL_GET_TASKS"));
        assertFalse("不许自己查权限（那会出现「探测页说没授权、这里却在读」的分叉）",
                code.contains("checkCallingOrSelfPermission"));
    }

    /**
     * <b>拿不到就返回「不知道」，由调用方按现状处理。</b>
     *
     * <p>派单硬要求「不许猜」。所以这一档必须落到 {@code ForegroundApp.unknown()}
     * 或 {@code unsupported()}，不许编一个包名出来。
     */
    @Test
    public void unknownStaysUnknownInsteadOfBecomingAGuess() {
        String code = withoutComments(probe);
        assertTrue("要能说明「不知道」", code.contains("ForegroundApp.unknown()"));
        assertTrue("要能说明「本机这档没有手段」", code.contains("ForegroundApp.unsupported()"));
        assertFalse("不许编一个假包名", code.contains("\"com.android.launcher\""));
    }

    // ---------------- 3. 探测页两行 ----------------

    /**
     * <b>探测页两行真的接上了：布局有 id、MainActivity 有绑定、能力门有编号。</b>
     *
     * <p>格式与第一波三行逐字一致：功能名取 {@code @string}、✓/✗ 两档标签取 {@code @string}、
     * 原因引能力门 {@code reasonOf}——本类不再另写一份判据。
     */
    @Test
    public void theProbePageGainsTwoMoreStatusLines() throws Exception {
        String layout = read(MAIN_LAYOUT);
        assertTrue("布局缺「系统开关」那一行", layout.contains("@+id/tvSecureSettings"));
        assertTrue("布局缺「前台识别」那一行", layout.contains("@+id/tvForegroundIdentity"));
        assertTrue("这两行要落在既有「环境探测」区（tvDefaultHome 之后）",
                layout.indexOf("tvSecureSettings") > layout.indexOf("tvDefaultHome"));

        String strings = read(STRINGS);
        assertTrue("功能名要在资源里", strings.contains("name=\"platform_privilege_secure_settings\""));
        assertTrue("功能名要在资源里",
                strings.contains("name=\"platform_privilege_foreground_identity\""));

        assertTrue("MainActivity 要找到「系统开关」那一行",
                main.contains("R.id.tvSecureSettings"));
        assertTrue("MainActivity 要找到「前台识别」那一行",
                main.contains("R.id.tvForegroundIdentity"));
        assertTrue("两行要复用同一个拼装函数（不新写一份）",
                main.contains("PlatformPrivilegeText.of(")
                        || main.contains("bindPrivilegeLine("));
        assertTrue("要问系统开关那一位", main.contains("FEATURE_SECURE_SETTINGS"));
        assertTrue("要问前台识别那一位", main.contains("FEATURE_REAL_GET_TASKS"));
    }

    /**
     * <b>不许碰 {@code STATUS_BAR}。</b>
     *
     * <p>真机 {@code dumpsys package permissions} 实测它是 {@code internal|role} 级——
     * 平台签名也拿不到。声明它只会让后人误以为状态栏隐藏位有戏。
     */
    @Test
    public void statusBarIsNeverDeclared() throws Exception {
        String manifest = read(MANIFEST);
        assertFalse("不许声明 STATUS_BAR（internal 级，拿不到）",
                manifest.contains("android.permission.STATUS_BAR"));
        assertFalse("也不许声明它的 service 变体",
                manifest.contains("android.permission.STATUS_BAR_SERVICE"));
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

    private static void collect(File dir, java.util.List<File> out) {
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

    /** 仓库根：单测的工作目录是 module 目录（{@code lynkco-android}），兜一层父目录。 */
    private static File repoRoot() {
        File here = new File("app/src/main/java");
        return here.isDirectory() ? new File(".") : new File("..");
    }
}
