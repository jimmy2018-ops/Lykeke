package com.lykeke.launcher.loggate;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 宿主机侧的 ADB 采集器：装包 → 拉起桌面 Activity → 清空并抓 logcat → 只留本应用的行。
 *
 * <p>这条链路只在构建机上跑，不打包进 APK：它依赖 platform-tools 的 adb 可执行文件，
 * 位置由环境变量 {@code LYNKCO_LOG_ADB} 给出；不设则用 PATH 上的 {@code adb}。
 * 所有外部命令都经 {@link ProcessRunner}，带硬超时；任何一步拿不到明确结果都抛
 * {@link LogGateException}，绝不让「没采到日志」被当成「没有崩溃」。</p>
 */
final class LogCollector {

    /** 本机覆盖 adb 位置的环境变量；不设就用 PATH 上的 adb。 */
    static final String ADB_ENV = "LYNKCO_LOG_ADB";
    /** 可移植默认值：只给命令名，由 PATH 解析，不带任何机器相关的绝对路径。 */
    static final String DEFAULT_ADB = "adb";
    static final String DEFAULT_PACKAGE = "com.lykeke.launcher";
    static final String DEFAULT_ACTIVITY = ".desktop.LauncherActivity";
    static final int DEFAULT_LINE_LIMIT = 300;

    private static final int DEFAULT_SETTLE_MS = 5000;
    private static final long INSTALL_TIMEOUT_MS = 240000L;
    private static final long SHELL_TIMEOUT_MS = 60000L;
    private static final int MAX_DUMP_CHARS = 8 * 1024 * 1024;
    private static final int PID_POLL_TRIES = 4;
    private static final int PID_POLL_INTERVAL_MS = 500;
    private static final Pattern DEVICE_ROW = Pattern.compile("^(\\S+)\\s+device$");
    private static final Pattern UNAUTHORIZED_ROW = Pattern.compile("^(\\S+)\\s+unauthorized$");
    private static final Pattern PS_ROW = Pattern.compile("^\\S+\\s+(\\d+)\\s+.*$");
    private static final Pattern AM_FAILURE = Pattern.compile(
            "^\\s*(Error|Exception:|java\\.lang\\.)", Pattern.MULTILINE);

    private final Settings settings;

    LogCollector(Settings settings) {
        this.settings = settings;
    }

    /** 采集结果：脱敏后的行 + 环境信息，报告只读这里的字段。 */
    static final class Capture {

        final String serial;
        final String sdkLevel;
        final List<String> lines;
        final int rawLineCount;
        final boolean pidFiltered;

        Capture(String serial, String sdkLevel, List<String> lines, int rawLineCount, boolean pidFiltered) {
            this.serial = serial;
            this.sdkLevel = sdkLevel;
            this.lines = Collections.unmodifiableList(new ArrayList<String>(lines));
            this.rawLineCount = rawLineCount;
            this.pidFiltered = pidFiltered;
        }
    }

    /** 取 adb 位置：{@code LYNKCO_LOG_ADB} 非空则用它的值，否则用 PATH 上的 {@code adb}。 */
    static String defaultAdbPath() {
        return pickAdb(System.getenv(ADB_ENV));
    }

    /** 优先级判定的纯函数：环境变量去空白后非空则用它，否则回落到命令名 {@link #DEFAULT_ADB}。 */
    static String pickAdb(String envValue) {
        return envValue == null || envValue.trim().isEmpty() ? DEFAULT_ADB : envValue.trim();
    }

    /** 配置：字段在构造时定死，运行期只读。 */
    static final class Settings {

        final String adbPath;
        final String serial;
        final File apk;
        final String packageName;
        final String activity;
        final int lineLimit;
        final int settleMs;

        private Settings(Builder builder) {
            this.adbPath = builder.adbPath;
            this.serial = builder.serial;
            this.apk = builder.apk;
            this.packageName = builder.packageName;
            this.activity = builder.activity;
            this.lineLimit = builder.lineLimit;
            this.settleMs = builder.settleMs;
        }

        static Builder builder() {
            return new Builder();
        }

        String component() {
            return packageName + "/" + activity;
        }
    }

    /** 只给 {@link Settings} 用；每个 setter 只回填一个字段。 */
    static final class Builder {

        private String adbPath = defaultAdbPath();
        private String serial = "";
        private File apk;
        private String packageName = DEFAULT_PACKAGE;
        private String activity = DEFAULT_ACTIVITY;
        private int lineLimit = DEFAULT_LINE_LIMIT;
        private int settleMs = DEFAULT_SETTLE_MS;

        Builder adbPath(String value) {
            this.adbPath = value;
            return this;
        }

        Builder serial(String value) {
            this.serial = value;
            return this;
        }

        Builder apk(File value) {
            this.apk = value;
            return this;
        }

        Builder packageName(String value) {
            this.packageName = value;
            return this;
        }

        Builder activity(String value) {
            this.activity = value;
            return this;
        }

        Builder lineLimit(int value) {
            this.lineLimit = value;
            return this;
        }

        Builder settleMs(int value) {
            this.settleMs = value;
            return this;
        }

        Settings build() {
            return new Settings(this);
        }
    }

    /** 安装 → 启动 → 抓日志；任何一步失败都抛 {@link LogGateException}。 */
    Capture capture() {
        requireApk();
        String serial = resolveSerial();
        String sdk = shellText(serial, "getprop", "ro.build.version.sdk").trim();
        restartApp(serial);
        String appPid = awaitAppPid(serial);
        String dump = dumpLogcat(serial);
        List<String> all = splitLines(dump);
        List<String> appLines = selectLines(all, appPid, settings.packageName);
        List<String> head = head(appLines, settings.lineLimit);
        return new Capture(serial, sdk, redactAll(head), all.size(), appPid != null);
    }

    private void requireApk() {
        if (!ProcessRunner.isExecutable(settings.apk)) {
            throw new LogGateException("找不到构建产物 APK：" + settings.apk
                    + "（先跑 assembleDebug，或用 -PlynkcoApk=<路径> 指到已有 APK）");
        }
    }

    /** 装包 + 清日志 + 拉起 Activity：三步连着做，任一步不留后患。 */
    private void restartApp(String serial) {
        install(serial);
        clearLogcat(serial);
        startActivity(serial);
        sleep(settings.settleMs);
    }

    private void install(String serial) {
        ProcessRunner.Result result = adbOn(serial, INSTALL_TIMEOUT_MS, "install", "-r", "-d",
                settings.apk.getAbsolutePath());
        String output = result.output.trim();
        if (!result.finished() || !output.contains("Success")) {
            throw new LogGateException("安装失败（设备 " + serial + "）：" + firstLine(output)
                    + "。构建产物 APK：" + settings.apk.getAbsolutePath());
        }
    }

    private void clearLogcat(String serial) {
        requireFinish(adbOn(serial, SHELL_TIMEOUT_MS, "logcat", "-c"), "清空 logcat", serial);
    }

    /**
     * 拉起 Activity。刻意不带 {@code -W}（等启动完成再返回）：目标应用若在 onCreate 就崩，
     * 高版本 adb 会一直等下去——那样的挂起会把构建拖死，而「崩了」恰恰是要抓的正题。
     * 启动是否成功由 am 的输出判定，运行状态由随后的 logcat 判定。
     */
    private void startActivity(String serial) {
        ProcessRunner.Result result = adbOn(serial, SHELL_TIMEOUT_MS, "shell", "am", "start",
                "-n", settings.component());
        requireFinish(result, "启动 Activity", serial);
        String failure = startFailure(result.output);
        if (failure != null) {
            throw new LogGateException("启动 " + settings.component() + " 失败：" + failure);
        }
    }

    private void requireFinish(ProcessRunner.Result result, String what, String serial) {
        if (!result.finished()) {
            throw new LogGateException(what + " 超时（设备 " + serial + "），构建不继续。");
        }
    }

    private String dumpLogcat(String serial) {
        ProcessRunner.Result result = adbOn(serial, SHELL_TIMEOUT_MS, "logcat", "-d", "-v", "threadtime");
        requireFinish(result, "抓取 logcat", serial);
        if (result.output.trim().isEmpty()) {
            throw new LogGateException("logcat 输出为空，无法判定运行状态（设备 " + serial + "）。");
        }
        return result.output;
    }

    /** 解析 am start 的输出：出现 Error 行就算启动失败；「Activity not started」只是已在栈顶，算正常。 */
    static String startFailure(String amOutput) {
        if (amOutput == null) {
            return null;
        }
        Matcher matcher = AM_FAILURE.matcher(amOutput);
        return matcher.find() ? firstLineStartingAt(amOutput, matcher.start()) : null;
    }

    /** 从匹配位置所在行开始取整行，用于把失败原因原样带出去。 */
    private static String firstLineStartingAt(String text, int offset) {
        int end = text.indexOf('\n', offset);
        String line = end < 0 ? text.substring(offset) : text.substring(offset, end);
        return line.replace("\r", "").trim();
    }

    /** 取本应用进程 pid；取不到返回 null（调用方降级为按包名过滤）。 */
    private String awaitAppPid(String serial) {
        for (int i = 0; i < PID_POLL_TRIES; i++) {
            String pid = parsePid(shellText(serial, "ps"), settings.packageName);
            if (pid == null) {
                pid = parsePid(shellText(serial, "ps", "-A"), settings.packageName);
            }
            if (pid != null) {
                return pid;
            }
            sleep(PID_POLL_INTERVAL_MS);
        }
        return null;
    }

    /** 选择要采集的设备：显式指定优先，否则取第一台 state=device 的设备。 */
    private String resolveSerial() {
        ProcessRunner.Result result = execAdb(SHELL_TIMEOUT_MS, "devices");
        if (!result.finished()) {
            throw new LogGateException("adb devices 超时，adb 服务可能卡死，构建不继续。");
        }
        if (!settings.serial.isEmpty()) {
            return settings.serial;
        }
        String serial = parseSerial(result.output);
        if (serial == null) {
            throw new LogGateException(noDeviceMessage(result.output));
        }
        return serial;
    }

    /** 提示文案里的 adb 取值：配置值优先，空的配置值如实说明「未配置」。 */
    static String adbMissingMessage(String adbPath) {
        String configured = adbPath == null || adbPath.trim().isEmpty()
                ? "未配置，按 PATH 上的 " + DEFAULT_ADB + " 解析"
                : adbPath;
        return "无法执行 adb（配置值：" + configured + "）。设环境变量 " + ADB_ENV
                + " 指向 platform-tools 的 adb 可执行文件，或把它放进 PATH 后重试。";
    }

    private String noDeviceMessage(String devicesOutput) {
        String unauthorized = parseUnauthorized(devicesOutput);
        String state = unauthorized == null
                ? "没有任何设备在线。"
                : "设备 " + unauthorized + " 未授权：在车机/模拟器上点「允许 USB 调试」后重试。";
        return state + " 无设备时日志门禁不会静默通过——接上设备或先 adb connect，再重跑。"
                + " 本次 adb devices：" + firstLine(devicesOutput);
    }

    private ProcessRunner.Result adbOn(String serial, long timeoutMs, String... args) {
        List<String> command = ProcessRunner.command(settings.adbPath, "-s", serial);
        command.addAll(Arrays.asList(args));
        return exec(command, timeoutMs);
    }

    private ProcessRunner.Result execAdb(long timeoutMs, String... args) {
        return exec(ProcessRunner.command(settings.adbPath, args), timeoutMs);
    }

    /** adb 本身跑不起来（不在 PATH、路径写错、无执行权）时换成「该设哪个环境变量」的指引。 */
    private ProcessRunner.Result exec(List<String> command, long timeoutMs) {
        try {
            return ProcessRunner.exec(command, timeoutMs, MAX_DUMP_CHARS);
        } catch (LogGateException e) {
            throw new LogGateException(adbMissingMessage(settings.adbPath), e);
        }
    }

    private String shellText(String serial, String... shellArgs) {
        List<String> command = ProcessRunner.command(settings.adbPath, "-s", serial, "shell");
        command.addAll(Arrays.asList(shellArgs));
        ProcessRunner.Result result = exec(command, SHELL_TIMEOUT_MS);
        requireFinish(result, "adb shell " + shellArgs[0], serial);
        return result.output;
    }

    private static void sleep(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LogGateException("等待应用首屏时被中断。", e);
        }
    }

    static String firstLine(String text) {
        if (text == null) {
            return "";
        }
        for (String line : text.split("\n")) {
            String trimmed = line.replace("\r", "").trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        return "";
    }

    /** 去掉 \r、丢弃空行与 logcat 的分区标记行（它们不是日志内容）。 */
    static List<String> splitLines(String text) {
        List<String> lines = new ArrayList<String>();
        if (text == null) {
            return lines;
        }
        for (String raw : text.split("\n")) {
            String line = raw.replace("\r", "").trim();
            if (line.isEmpty() || line.startsWith("--------- beginning of")) {
                continue;
            }
            lines.add(line);
        }
        return lines;
    }

    /** 取第一台在线设备；没有则返回 null。 */
    static String parseSerial(String devicesOutput) {
        Matcher matcher = matchFirst(devicesOutput, DEVICE_ROW);
        return matcher == null ? null : matcher.group(1);
    }

    static String parseUnauthorized(String devicesOutput) {
        Matcher matcher = matchFirst(devicesOutput, UNAUTHORIZED_ROW);
        return matcher == null ? null : matcher.group(1);
    }

    private static Matcher matchFirst(String text, Pattern pattern) {
        for (String line : splitLines(text)) {
            Matcher matcher = pattern.matcher(line);
            if (matcher.matches()) {
                return matcher;
            }
        }
        return null;
    }

    /** 从 ps 输出里按「最后一列等于包名」认行，第二列是 pid。 */
    static String parsePid(String psOutput, String packageName) {
        for (String line : splitLines(psOutput)) {
            String[] fields = line.split("\\s+");
            if (fields.length < 2 || !packageName.equals(fields[fields.length - 1])) {
                continue;
            }
            Matcher matcher = PS_ROW.matcher(line);
            if (matcher.matches()) {
                return matcher.group(1);
            }
        }
        return null;
    }

    /** 只保留本应用相关的行：本进程打的，或其它进程提到本包名的（ANR / force-finish 之类）。 */
    static List<String> selectLines(List<String> lines, String appPid, String packageName) {
        List<String> selected = new ArrayList<String>();
        String pidToken = appPid == null ? null : " " + appPid + " ";
        for (String line : lines) {
            if (line.contains(packageName) || (pidToken != null && line.contains(pidToken))) {
                selected.add(line);
            }
        }
        return selected;
    }

    /** 取前 limit 行（约定「抓取前 300 行」）；limit <= 0 表示不限。 */
    static List<String> head(List<String> lines, int limit) {
        if (limit <= 0 || lines.size() <= limit) {
            return new ArrayList<String>(lines);
        }
        return new ArrayList<String>(lines.subList(0, limit));
    }

    private static List<String> redactAll(List<String> lines) {
        List<String> redacted = new ArrayList<String>(lines.size());
        for (String line : lines) {
            redacted.add(LogRedactor.redact(line));
        }
        return redacted;
    }
}
