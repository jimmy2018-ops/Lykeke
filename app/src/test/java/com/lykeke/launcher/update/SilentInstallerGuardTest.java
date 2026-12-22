package com.lykeke.launcher.update;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>为什么这个文件能守 API 19 的底线</b>：{@code app/build.gradle} 的
 * {@code sourceCompatibility} 是 1.8、{@code minSdk} 是 19，但 <b>编译期用的
 * {@code android.jar} 是 API 34 的</b>——也就是说「API 21 才有的类」在编译时完全不报错，
 * 只有到 API 19 的真机上才会 {@code NoClassDefFoundError} / {@code NoSuchMethodError}。
 * 这类错 {@code catch (RuntimeException)} 接不住（那是 {@link Error}），会直接把更新页带崩。
 *
 * <p>所以这里做两件事：
 * <ol>
 *   <li><b>结构守卫</b>：{@code update/SilentInstaller} 里对 {@code PackageInstaller}
 *       的每一次使用都必须落在 {@code SDK_INT >= 21} 的判断之后，且 API 19 那条
 *       反射分支必须真的存在；</li>
 *   <li><b>路由守卫</b>：静默那条路的失败一律退回系统安装器（由 {@link InstallRouteTest}
 *       逐条验调用序列，本文件只补「用什么码表达失败」这一层）。</li>
 * </ol>
 */
public class SilentInstallerGuardTest {

    private static final String SILENT =
            "app/src/main/java/com/lykeke/launcher/update/SilentInstaller.java";
    private static final String RECEIVER =
            "app/src/main/java/com/lykeke/launcher/update/InstallResultReceiver.java";
    private static final String ROUTE =
            "app/src/main/java/com/lykeke/launcher/update/InstallRoute.java";

    // ---------------- 1. 版本分档：PackageInstaller 只许出现在 21+ 那一段 ----------------

    /**
     * {@code PackageInstaller} 的每一次引用都必须排在 {@code LOLLIPOP} 判断之后。
     *
     * <p>判据是<b>行号</b>：文件里第一个 {@code SDK_INT >= VERSION_CODES.LOLLIPOP}
     * 的判断行必须早于第一次出现 {@code PackageInstaller} 的行。这样 {@code commitSession}
     * 这个「只在 21+ 被调」的私有方法即使写在后面也合规——它的调用点由 {@code install}
     * 里那次判断守着。
     */
    @Test
    public void packageInstallerOnlyReachedAfterTheApi21Check() throws IOException {
        String[] lines = withoutComments(read(SILENT)).split("\n", -1);
        int gate = indexOf(lines, "SDK_INT >= Build.VERSION_CODES.LOLLIPOP");
        int firstUse = indexOfUsage(lines, "PackageInstaller");
        assertTrue("必须有一次 SDK_INT >= LOLLIPOP 的判断（否则 API 19 会 NoClassDefFoundError）",
                gate >= 0);
        assertTrue("必须真的用到 PackageInstaller（否则静默安装是空壳）", firstUse >= 0);
        assertTrue("第一次用 PackageInstaller 必须排在 21 判断之后，实际 gate=" + gate
                + " firstUse=" + firstUse, gate < firstUse);
    }

    /**
     * 第一处<b>使用</b> {@code PackageInstaller} 的行下标。
     *
     * <p>跳过 {@code import} 行：{@code import android.content.pm.PackageInstaller;}
     * 本身不加载类（Java 的 import 是编译期别名，运行时零成本），真正会在 API 19 上
     * 抛 {@code NoClassDefFoundError} 的是<b>字段声明、方法签名与 new/cast</b> 这些解析点。
     * 把它们连同 import 一起算进来，会让这条守卫恒红，守卫也就废了。
     */
    private static int indexOfUsage(String[] lines, String needle) {
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.startsWith("import ")) {
                continue;
            }
            if (line.contains(needle)) {
                return i;
            }
        }
        return -1;
    }

    /** API 19 那条反射分支必须真的存在：{@code installPackage} 是本轮 19 上唯一的入口。 */
    @Test
    public void api19ReflectionPathExists() throws IOException {
        String code = withoutComments(read(SILENT));
        assertTrue("必须反射 installPackage（API 19 上 PackageInstaller 不存在）",
                code.contains("\"installPackage\""));
        assertTrue("必须用 getMethod 拿隐藏方法", code.contains("getMethod("));
        assertTrue("必须把 Uri 与 int 两种参数形态传进去",
                code.contains("android.net.Uri.class"));
    }

    /**
     * 反射分支必须接住 {@code NoSuchMethodException}（这条 ROM 上没这个方法，很常见）。
     *
     * <p>顺带钉住「不许只 catch RuntimeException」：{@code NoSuchMethodError} /
     * {@code NoClassDefFoundError} 是 {@link Error}，接不住就会崩更新页。
     */
    @Test
    public void reflectionFailuresAreSwallowedNotPropagated() throws IOException {
        String code = withoutComments(read(SILENT));
        assertTrue("必须显式处理 NoSuchMethodException", code.contains("NoSuchMethodException"));
        // 反射入口整体包在 try 里，且兜底那一档接的是 Exception
        assertTrue("必须有一个兜底 catch", code.contains("catch (Exception"));
    }

    // ---------------- 2. 会话写入的三个收尾动作 ----------------

    /**
     * 建会话之后必须有 {@code abandonSession}：半截会话会在系统的「正在安装」列表里挂着，
     * 车主下次进来会看到一个自己没发起过的安装。
     */
    @Test
    public void halfBuiltSessionsAreAbandoned() throws IOException {
        String code = withoutComments(read(SILENT));
        assertTrue("失败时必须放弃会话", code.contains("abandonSession("));
        assertTrue("必须写包体（openWrite）", code.contains("openWrite("));
        assertTrue("写完必须 fsync，否则提交时会缺一段", code.contains("fsync("));
        assertTrue("必须关流", code.contains("closeQuietly("));
    }

    /** 会话提交用 {@code Session#commit}——不是已被移出公开 API 的 {@code installer.commitSession}。 */
    @Test
    public void commitGoesThroughTheSessionObject() throws IOException {
        String code = withoutComments(read(SILENT));
        assertTrue("必须调 Session#commit(IntentSender)", code.contains("session.commit("));
        assertFalse("PackageInstaller#commitSession(int,IntentSender) 不在公开 API 里",
                code.contains("installer.commitSession("));
        assertFalse("commitSessionAfterInstallConstraintsAreMet 是 34 才有的，用它会让 21~33 崩",
                code.contains("commitSessionAfterInstallConstraintsAreMet"));
    }

    // ---------------- 3. 结果回调 ----------------

    /**
     * 结果回调必须走<b>广播</b>而不是 Activity：静默安装的前提就是不弹界面，
     * 挂一个 Activity 等于把「静默」又变回「弹窗确认」。
     */
    @Test
    public void resultCallbackIsABroadcastNotAnActivity() throws IOException {
        String code = withoutComments(read(RECEIVER));
        assertTrue("必须用 getBroadcast", code.contains("PendingIntent.getBroadcast("));
        assertFalse("不许用 getActivity（那会弹界面）", code.contains("getActivity("));
        assertTrue("必须带 FLAG_UPDATE_CURRENT，否则旧 extra 会粘在新提交上",
                code.contains("FLAG_UPDATE_CURRENT"));
    }

    /**
     * {@code FLAG_IMMUTABLE} 不许直接引用常量名：API 19~22 上这个字段不存在，
     * 引用它会在类校验期抛 {@code NoSuchFieldError}（{@link Error}，catch 不住）。
     */
    @Test
    public void immutableFlagIsNotReferencedAsAConstant() throws IOException {
        String code = withoutComments(read(RECEIVER));
        assertFalse("不许直接写 PendingIntent.FLAG_IMMUTABLE（API 19~22 没有这个字段）",
                code.contains("PendingIntent.FLAG_IMMUTABLE"));
        assertTrue("必须就地判版本后用字面量", code.contains("0x04000000"));
    }

    /** 结果回调只记状态，不记包路径（日志脱敏）。 */
    @Test
    public void resultReceiverLogsNoPaths() throws IOException {
        String code = withoutComments(read(RECEIVER));
        assertFalse("不许把安装包路径写进日志", code.contains("getAbsolutePath"));
        assertFalse("不许写账号 / 车架号一类字段", code.contains("VIN"));
    }

    // ---------------- 4. 路由：失败必须能退回 ----------------

    /**
     * 路由文件必须是「先静默、失败退回」，且接的是 {@code Throwable} 而不是
     * {@code RuntimeException}——后者接不住 {@code NoSuchMethodError}。
     */
    @Test
    public void routeCatchesThrowableNotJustRuntimeException() throws IOException {
        String code = withoutComments(read(ROUTE));
        assertTrue("必须接 Throwable", code.contains("catch (Throwable"));
        assertFalse("只接 RuntimeException 会让 NoSuchMethodError 把更新页崩掉",
                code.contains("catch (RuntimeException"));
        assertTrue("必须显式比对 OK_SILENT", code.contains("ApkInstaller.OK_SILENT"));
    }

    // ---------------- 5. 装前校验没有被绕过 ----------------

    /**
     * 静默安装<b>不许</b>绕过装前校验：{@link UpdateManager#install()} 里
     * 「先 {@code installGuard.check} 再 {@code installer.install}」的顺序必须还在。
     *
     * <p>判据是行号：校验那一行的行号必须早于调用安装器那一行。若有人把静默分支插到
     * 校验前面，这条立刻红——那是本轮最要紧的一条顺序。
     */
    @Test
    public void preInstallGuardStillRunsBeforeTheInstaller() throws IOException {
        String[] lines = withoutComments(read(
                "app/src/main/java/com/lykeke/launcher/update/UpdateManager.java")).split("\n", -1);
        int guard = indexOf(lines, "installGuard.check(file)");
        int install = indexOf(lines, "installer.install(file)");
        assertTrue("装前校验必须还在", guard >= 0);
        assertTrue("必须真的调安装器", install >= 0);
        assertTrue("校验必须排在安装之前（能静默不等于可以不防篡改），实际 guard=" + guard
                + " install=" + install, guard < install);
    }

    /** 静默安装这两个结果码与既有的不撞号，且 {@code OK_SILENT} 不复用 {@code OK}。 */
    @Test
    public void silentResultCodesAreNewAndDistinct() {
        assertNotEquals("静默成功不许复用 OK", ApkInstaller.OK, ApkInstaller.OK_SILENT);
        assertNotEquals(ApkInstaller.ERR_FILE, ApkInstaller.OK_SILENT);
        assertNotEquals(ApkInstaller.ERR_SILENT_UNSUPPORTED, ApkInstaller.OK_SILENT);
        assertNotEquals(ApkInstaller.ERR_NO_INSTALLER, ApkInstaller.ERR_SILENT_UNSUPPORTED);
        assertEquals("静默成功码口径固定", 5, ApkInstaller.OK_SILENT);
    }

    /**
     * {@link UpdateManager} 必须为静默成功单独开一个状态。
     *
     * <p>复用 {@code STATE_INSTALLING} 会让界面写出「已打开系统安装器」——
     * 静默时根本没有安装器可看，那是假话。
     */
    @Test
    public void managerKeepsSilentSuccessAsItsOwnState() {
        assertNotEquals("静默成功不许复用 STATE_INSTALLING",
                UpdateManager.STATE_INSTALLING, UpdateManager.STATE_INSTALLING_SILENT);
        assertNotEquals(UpdateManager.STATE_ERROR, UpdateManager.STATE_INSTALLING_SILENT);
        String text = UpdateManager.installErrorText(ApkInstaller.OK_SILENT);
        assertTrue("静默成功的说明要提到静默：" + text, text.contains("静默"));
        assertFalse("静默成功的说明不许提安装器：", text.contains("安装器"));
    }

    // ---------------- 工具 ----------------

    /** 第一处包含 needle 的行下标（0-based）；没有返回 -1。 */
    private static int indexOf(String[] lines, String needle) {
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains(needle)) {
                return i;
            }
        }
        return -1;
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

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
