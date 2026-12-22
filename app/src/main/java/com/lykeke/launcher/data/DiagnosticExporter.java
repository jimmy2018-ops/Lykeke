package com.lykeke.launcher.data;

import android.content.Context;
import android.os.Build;

import com.lykeke.launcher.domain.AboutInfo;
import com.lykeke.launcher.domain.DiagnosticPackage;
import com.lykeke.launcher.domain.DiagnosticReport;
import com.lykeke.launcher.domain.IDiagnosticExporter;
import com.lykeke.launcher.domain.InstallIdStore;
import com.lykeke.launcher.domain.InterfaceReadings;
import com.lykeke.launcher.domain.SelfCheckReadings;
import com.lykeke.launcher.lan.LanTransferService;
import com.lykeke.launcher.log.AppLog;
import com.lykeke.launcher.log.FileLogger;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 诊断包生成器（data 层）：读本机日志 / 探针快照 / 设备信息，打成一个 zip。
 *
 * <p><b>放在 data 层的理由</b>：这里要读系统属性、读应用私有目录、写闪存——全是平台接触面。
 * 「放什么、叫什么、怎么写」在 {@link DiagnosticPackage}（纯逻辑、可单测），
 * 本类只做 IO 与平台取值，两层各归各的。
 *
 * <p><b>零外联</b>：本类只往本机目录写文件，<b>没有任何网络调用</b>，也不接收任何地址参数。
 * 包出车机只能靠车主手动导出（局域网下载页 / U 盘 / 文件管理器）。
 *
 * <p><b>落在哪</b>：优先落在局域网传输的收件目录（{@link LanTransferService#resolveStorageDir}，
 * 与「局域网传输」页同一个目录、同一套降级策略），这样车主开局域网下载页就能在手机浏览器里
 * 直接点下载；那个目录不可写时退回应用私有目录 {@code <filesDir>/diagnostic/}。
 * <b>不新开 HTTP 路由、不改局域网页</b>——复用它既有的清单与下载。
 *
 * <p><b>脱敏</b>：所有进包的文本都经 {@link DiagnosticPackage#readScrubbed}（内部委托
 * {@code LogSanitizer}），与 {@link FileLogger} 写盘时跑的是同一份规则。
 *
 * <p><b>VIN 不进包</b>：身份五段按白名单从只读属性里挑（机型 / 系统版本 / 应用版本 /
 * 随机安装号），<b>不读任何 {@code *vin*} 属性</b>；{@link DiagnosticPackage.Identity} 再加一道守卫，
 * 像车架号的串直接退化成 {@code unknown}。
 *
 * <p><b>熄火安全</b>：写完 {@code flush} 后再 {@code getFD().sync()} 写穿；中途任何异常
 * 都把半截文件删掉，绝不留一个打不开的坏包。
 *
 * {@code app_version_name} 与 {@code app_version_code}，取材口是
 * {@link AboutInfo}（本工程版本信息的唯一读取点），<b>不新起第二份版本读取</b>。
 * 维护者拿到包第一眼就要知道「这是哪个版本跑出来的」。
 *
 * （正文来自 {@code data/SelfCheckSource}），让车主打一次包就把「这台车的环境」一起交上来，
 * 不必再被追问一遍系统版本 / 屏幕 / 签名。这一条<b>取不到就不带</b>：
 * 装配失败的异常在 {@link #selfCheckText()} 里吃掉，其余条目照旧成功。
 * （正文来自 {@code data/InterfaceSnapshotSource}），把「这台车机开放了哪些接口」一起
 * 交上来：键位厂商通道 / 媒体会话 API / adaptapi 三核心类 / 车辆信号绑定器 /
 * 车控能力门 / 导航广播。这一条<b>取不到就不带</b>：失败在 {@link #vehicleText()} 里吃掉。
 */
public final class DiagnosticExporter implements IDiagnosticExporter {

    private static final String TAG = "LykekeDiag";

    /** 退回应用私有目录时的子目录名。 */
    static final String FALLBACK_DIR = "diagnostic";

    /** 设备属性白名单：只读这两项，一条 VIN 相关属性都不碰。 */
    private static final String PROP_MODEL = "ro.product.model";
    private static final String PROP_DISPLAY = "ro.build.display.id";

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /**
     * 打包专用的单线程执行器（进程级，懒建）。
     *
     * <p><b>为什么不能借宿主的 IO 池</b>：宿主那口池是<b>单线程</b>，里面排着天气、歌词、
     * {@code getResponseCode()} 直到超时，一个 14 KB 的诊断包排在它后面要等 <b>16~30 秒</b>，
     * 车主看到的就是「按了没反应」。打包是纯本地 IO，跟网络没有任何关系，
     * 必须有自己的线程。
     *
     * <p><b>为什么不每次 new 一个线程</b>：页面每开一次就是新实例，自己 new 线程没人回收；
     * 收在本类里只建一个、由进程托管，线程名与 {@code FileLogger} 的 {@code lykeke-log}
     * 同一个范式（守护线程、最低优先级），进程退出即消失。
     */
    private static volatile ExecutorService worker;

    private final Context appContext;
    private final File filesDir;
    private final InstallIdStore installIds;

    /**
     * @param context    任意 Context；内部只取应用上下文
     * @param filesDir   应用私有目录（宿主传 {@code getFilesDir()}）；null 时取 Context 里的那个
     * @param installIds 随机安装号来源；null 时安装号写 {@code unknown}
     */
    public DiagnosticExporter(Context context, File filesDir, InstallIdStore installIds) {
        this.appContext = context == null ? null : context.getApplicationContext();
        this.filesDir = filesDir;
        this.installIds = installIds;
    }

    /**
     * 生产工厂：目录、安装号都从应用上下文取。
     *
     * @param context 任意 Context
     * @return 生成器，永不为 null
     */
    public static DiagnosticExporter create(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        Context safe = app != null ? app : context;
        if (safe == null) {
            return new DiagnosticExporter(null, null, null);
        }
        return new DiagnosticExporter(safe, safe.getFilesDir(), InstallIdStore.getInstance(safe));
    }

    @Override
    public DiagnosticReport generate() {
        long now = System.currentTimeMillis();
        File dir = outputDir();
        if (dir == null) {
            return DiagnosticReport.failure("没有可写的目录");
        }
        File target = new File(dir, DiagnosticPackage.fileNameOf(now));
        Plan plan = planOf(now);
        try {
            return write(target, plan, now);
        } catch (IOException e) {
            deleteQuietly(target);
            AppLog.w(TAG, "生成诊断包失败: " + e.getClass().getSimpleName());
            return DiagnosticReport.failure("写包失败：" + e.getClass().getSimpleName());
        } catch (RuntimeException e) {
            deleteQuietly(target);
            AppLog.w(TAG, "生成诊断包异常: " + e.getClass().getSimpleName());
            return DiagnosticReport.failure("写包异常：" + e.getClass().getSimpleName());
        }
    }

    /**
     * 输出目录：局域网收件目录优先（下载页能直接列出来），不可写退回应用私有目录。
     *
     * <p>降级策略不自己写第二份——直接调 {@link LanTransferService#resolveStorageDir}，
     * 保证「包落在哪」与「局域网页从哪读」永远是同一个答案。
     *
     * @return 可写目录；两处都不行时返回 null
     */
    File outputDir() {
        File shared = appContext == null ? null : LanTransferService.resolveStorageDir(appContext);
        if (isWritableDir(shared)) {
            return shared;
        }
        if (filesDir == null) {
            return null;
        }
        File fallback = new File(filesDir, FALLBACK_DIR);
        return isWritableDir(fallback) || (fallback.mkdirs() && fallback.isDirectory())
                ? fallback : null;
    }

    private static boolean isWritableDir(File dir) {
        return dir != null && (dir.isDirectory() || dir.mkdirs()) && dir.canWrite();
    }

    /**
     * 打包专用的后台执行器（进程级单线程守护线程）。
     *
     * <p><b>宿主必须用这一口，不能借自己的 IO 池</b>：那口池是单线程，里面排着会挂住的
     * HTTPS 请求；诊断包排在后面要等十几秒，车主以为按钮坏了。原因与取舍见
     * {@link #worker} 的字段注释。
     *
     * <p>返回的执行器由进程托管，<b>调用方不要 shutdown</b>：页面可能开第二次。
     *
     * @return 打包执行器，永不返回 null
     */
    public static ExecutorService worker() {
        ExecutorService current = worker;
        if (current != null) {
            return current;
        }
        synchronized (DiagnosticExporter.class) {
            if (worker == null) {
                worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable runnable) {
                        Thread thread = new Thread(runnable, "lykeke-diag");
                        thread.setDaemon(true);
                        thread.setPriority(Thread.MIN_PRIORITY);
                        return thread;
                    }
                });
            }
            return worker;
        }
    }

    // ---------------- 取材 ----------------

    /** 一次打包的全部素材：身份 + 条目名 + 每条的正文来源。 */
    private static final class Plan {
        DiagnosticPackage.Identity identity;
        List<String> names = new ArrayList<String>();
        File log;
        File oldLog;
        /** 环境自检正文；空串 = 这次没带上自检（写失败或装配失败），其余条目照旧。 */
        String envText = "";
        /**
         *
         * <p>包含键位 / 媒体会话 / adaptapi 三核心类 / 车辆信号绑定器 / 车控能力门。
         * 写入前已经过 {@link DiagnosticPackage#scrub} 脱敏。
         */
        String vehicleText = "";
        /** 与 {@code names} 里 {@code probe/} 开头的条目一一对应。 */
        List<File> probes = new ArrayList<File>();
    }

    /** 收集这次要打进包的东西；缺什么就少带什么，不因为缺一项整包失败。 */
    private Plan planOf(long now) {
        Plan plan = new Plan();
        plan.identity = readIdentity();
        File log = AppLog.logFile();
        plan.log = log;
        plan.oldLog = log == null || log.getParentFile() == null
                ? null : new File(log.getParentFile(), FileLogger.OLD_FILE_NAME);
        plan.probes = probeFilesOf(filesDir == null ? null : new File(filesDir, "probe"));
        plan.envText = selfCheckText();
        plan.vehicleText = vehicleText();
        List<String> probeNames = new ArrayList<String>(plan.probes.size());
        for (File file : plan.probes) {
            probeNames.add(file.getName());
        }
        plan.names = DiagnosticPackage.entryNames(hasContent(plan.oldLog), probeNames,
                !plan.envText.isEmpty(), !plan.vehicleText.isEmpty());
        return plan;
    }

    /**
     * 环境自检正文：{@code data/SelfCheckSource} 装配 → {@link SelfCheckReadings#toText()} → 脱敏。
     *
     * <p><b>失败就少带这一条</b>：装配或拼文本的任何异常都在这里吃掉并返回空串，
     * 调用方据此把 {@link DiagnosticPackage#ENV_NAME} 从条目表里去掉。
     * 一个「读不到环境」的诊断包仍然比没有包有用得多——所以<b>绝不</b>让它把整包打挂。
     *
     * <p><b>脱敏走既有那一份</b>：与日志同一个 {@link DiagnosticPackage#scrub}。
     * 源头本来就不写坐标 / SSID / IP（见 {@code SelfCheckSource} 的类注释），
     * 这里只是照旧再兜一道，不新加第二个规则源。
     */
    private String selfCheckText() {
        if (appContext == null) {
            return "";
        }
        try {
            SelfCheckReadings readings = SelfCheckSource.read(appContext);
            if (readings == null) {
                return "";
            }
            return DiagnosticPackage.scrub(readings.toText());
        } catch (Throwable t) {
            AppLog.w(TAG, "环境自检读数取不到，本包不带这一条: " + t.getClass().getSimpleName());
            return "";
        }
    }

    /**
     *
     * <p><b>失败就少带这一条</b>：与 {@link #selfCheckText()} 同一口径——装配或拼文本的
     * 任何异常都在这里吃掉，返回空串，调用方据此把 {@link DiagnosticPackage#VEHICLE_NAME}
     * 从条目表里去掉。
     *
     * <p>Probe.run 本身可能耗时 1-2 s（扫 binder 服务），但本方法在后台线程调用，
     * 不影响主线程响应。
     */
    private String vehicleText() {
        if (appContext == null) {
            return "";
        }
        try {
            InterfaceReadings readings = InterfaceSnapshotSource.assemble(appContext);
            return DiagnosticPackage.scrub(readings.toText());
        } catch (Throwable t) {
            AppLog.w(TAG, "接口探测读数取不到，本包不带这一条: " + t.getClass().getSimpleName());
            return "";
        }
    }

    /** 探针目录里最新的几份快照（新的在前）；目录不存在时返回空表。 */
    private static List<File> probeFilesOf(File dir) {
        String[] all = dir != null && dir.isDirectory() ? dir.list() : null;
        List<String> picked = DiagnosticPackage.pickProbeNames(all);
        List<File> files = new ArrayList<File>(picked.size());
        for (String name : picked) {
            files.add(new File(dir, name));
        }
        return files;
    }

    private static boolean hasContent(File file) {
        return file != null && file.isFile() && file.length() > 0L;
    }

    /**
     * 身份五段：机型 / 系统版本 / 应用版本名 / 应用版本号 / 随机安装号。
     *
     * <p><b>为什么不读 VIN</b>：车架号在各家车机上的属性名五花八门，本项目一律不按名字去找；
     * 白名单里只出现上面两个 {@code ro.*} 键，取不到就退回 {@link Build} 的公开字段，
     * 再取不到写 {@code unknown}。
     *
     * <p><b>应用版本走 {@link AboutInfo} 这一个取材口</b>：它是本工程版本名与版本号的
     * 唯一读取点（关于页、本诊断包都问它），背后是 {@code UpdateChecker.currentVersionName}
     * 与 {@code PackageInfo.versionCode}。诊断包自己再读一遍 {@code PackageManager}，
     * 就出现了第二份「本机是哪个版本」的判据——两份迟早漂移，而维护者拿到的包里
     * 写的版本恰恰是最不能错的那个数。
     */
    private DiagnosticPackage.Identity readIdentity() {
        String model = readSystemProperty(PROP_MODEL);
        if (isEmpty(model)) {
            model = Build.MODEL;
        }
        String version = readSystemProperty(PROP_DISPLAY);
        if (isEmpty(version)) {
            version = Build.VERSION.RELEASE;
        }
        AboutInfo about = aboutInfo();
        return new DiagnosticPackage.Identity(model, version,
                about == null ? null : about.versionName(),
                versionCodeText(about),
                installIds == null ? null : installIds.installId());
    }

    /**
     * 应用版本信息；取不到返回 null（各字段会退化成 {@code unknown}）。
     *
     * <p>{@link AboutInfo#getInstance} 读的是本机包信息，失败时它自身返回
     * {@code ""} 与 {@code -1}，不会抛异常；这里仍兜一道，避免任何 Throwable
     * 把整包打挂（与 {@link #selfCheckText()} 同一口径）。
     */
    private AboutInfo aboutInfo() {
        if (appContext == null) {
            return null;
        }
        try {
            return AboutInfo.getInstance(appContext);
        } catch (Throwable t) {
            AppLog.w(TAG, "应用版本取不到，manifest 里写 unknown: "
                    + t.getClass().getSimpleName());
            return null;
        }
    }

    /** 版本号折成文本；{@code AboutInfo} 用 {@code -1} 表示读不到，这里折成 null → unknown。 */
    private static String versionCodeText(AboutInfo about) {
        if (about == null || about.versionCode() < 0) {
            return null;
        }
        return String.valueOf(about.versionCode());
    }

    /**
     * 读一个只读系统属性。
     *
     * <p>{@code SystemProperties} 是隐藏类，只能反射调用；拿不到（隐藏 API 被裁）
     * 就返回空串，由调用方退回 {@link Build} 里的公开字段。
     */
    private static String readSystemProperty(String key) {
        try {
            Object value = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, key);
            return value == null ? "" : String.valueOf(value);
        } catch (Throwable t) {
            return "";
        }
    }

    private static boolean isEmpty(String text) {
        return text == null || text.trim().isEmpty()
                || DiagnosticPackage.Identity.UNKNOWN.equals(text.trim());
    }

    // ---------------- 写包 ----------------

    /** 真正落盘：先写 zip，再 stat 一次回报真实体积。 */
    private DiagnosticReport write(File target, Plan plan, long now) throws IOException {
        int entries;
        ZipOutputStream zip = null;
        try {
            FileOutputStream out = new FileOutputStream(target);
            zip = new ZipOutputStream(new BufferedOutputStream(out, 8192));
            entries = writeAll(zip, plan, now);
            zip.finish();
            zip.flush();
            out.flush();
            out.getFD().sync();              // 熄火即断电：必须写穿，不能只留在页缓存
        } finally {
            closeQuietly(zip);
        }
        return DiagnosticReport.success(target.getAbsolutePath(), target.length(), entries, now);
    }

    /** 按 {@code plan.names} 的顺序逐条写入；返回实际写入的条目数。 */
    private int writeAll(ZipOutputStream zip, Plan plan, long now) throws IOException {
        int written = putText(zip, DiagnosticPackage.MANIFEST_NAME,
                DiagnosticPackage.manifestText(plan.identity, now, plan.names));
        written += putText(zip, DiagnosticPackage.LOG_NAME, textOf(plan.log, NO_LOG_TEXT));
        if (plan.names.contains(DiagnosticPackage.LOG_OLD_NAME)) {
            written += putText(zip, DiagnosticPackage.LOG_OLD_NAME,
                    textOf(plan.oldLog, NO_OLD_LOG_TEXT));
        }
        if (plan.names.contains(DiagnosticPackage.ENV_NAME)) {
            written += putText(zip, DiagnosticPackage.ENV_NAME, plan.envText);
        }
        if (plan.names.contains(DiagnosticPackage.VEHICLE_NAME)) {
            written += putText(zip, DiagnosticPackage.VEHICLE_NAME, plan.vehicleText);
        }
        return written + putProbes(zip, plan);
    }

    /** 探针快照：成对读 {@code plan.names} 与 {@code plan.probes}，不重新排序。 */
    private static int putProbes(ZipOutputStream zip, Plan plan) throws IOException {
        int written = 0;
        int index = 0;
        for (String name : plan.names) {
            if (!name.startsWith(DiagnosticPackage.PROBE_DIR)) {
                continue;
            }
            File source = index < plan.probes.size() ? plan.probes.get(index) : null;
            index++;
            written += putText(zip, name, textOf(source, NO_PROBE_TEXT));
        }
        return written;
    }

    /** 日志一条都没产生时的占位：比空条目更说明问题。 */
    private static final String NO_LOG_TEXT =
            "（这次还没产生日志。刚装好就报错的话，请先复现一次再打点。）\n";
    private static final String NO_OLD_LOG_TEXT = "（没有上一份轮转日志）\n";
    private static final String NO_PROBE_TEXT = "（这份快照已不存在）\n";

    /** 读文件并脱敏；读不到就给一句人话占位，保证条目一定存在。 */
    private static String textOf(File file, String fallback) {
        String text = DiagnosticPackage.readScrubbed(file);
        return text.isEmpty() ? fallback : text;
    }

    /** 写一条文本条目；返回 1（计入条目数）。 */
    private static int putText(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write((text == null ? "" : text).getBytes(UTF8));
        zip.closeEntry();
        return 1;
    }

    private static void closeQuietly(ZipOutputStream zip) {
        if (zip == null) {
            return;
        }
        try {
            zip.close();
        } catch (IOException ignored) {
            // 上面已经抛出来了，收尾再抛会盖掉真正的原因
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists() && !file.delete()) {
            AppLog.w(TAG, "半成品诊断包删不掉，下次生成会另起一个文件名");
        }
    }
}
