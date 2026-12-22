package com.lykeke.launcher.loggate;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;

import java.io.File;

/**
 * Gradle 任务壳：test 之后自动跑一次日志采集门禁。
 *
 * <p>输入全部走 {@code -P} 属性或环境变量，任务本身不持有可变状态：属性在构造时读一次，
 * 之后只读。真实工作全在 {@link LogGate}，这里只负责把 Gradle 的配置翻译成它的参数、
 * 把失败翻译成构建报红。</p>
 *
 * <p>可覆盖项（默认值见 {@link LogCollector}）：
 * <ul>
 *   <li>{@code -PlynkcoAdb} 或环境变量 {@code LYNKCO_LOG_ADB}：adb 可执行文件路径</li>
 *   <li>{@code -PlynkcoSerial} 或环境变量 {@code LYNKCO_LOG_SERIAL}：指定设备序列号</li>
 *   <li>{@code -PlynkcoApk}：要用已有 APK 时指定；默认取 assembleDebug 的产物</li>
 *   <li>{@code -PlynkcoLogLines}：采集行数上限，默认 300</li>
 *   <li>{@code -PlynkcoLogSettleMs}：启动后等待首屏的毫秒数，默认 5000</li>
 * </ul>
 */
public class LogCollectTask extends DefaultTask {

    /** 日志行数上限：约定「抓取前 300 行」的默认值。 */
    static final int DEFAULT_LINE_LIMIT = LogCollector.DEFAULT_LINE_LIMIT;

    private final String adbPath;
    private final String serial;
    private final String apkPath;
    private final String activity;
    private final int lineLimit;
    private final int settleMs;
    private File reportFile;

    public LogCollectTask() {
        this.adbPath = str("lynkcoAdb", "LYNKCO_LOG_ADB", LogCollector.DEFAULT_ADB);
        this.serial = str("lynkcoSerial", "LYNKCO_LOG_SERIAL", "");
        this.apkPath = str("lynkcoApk", "LYNKCO_LOG_APK", "");
        this.activity = str("lynkcoActivity", "LYNKCO_LOG_ACTIVITY", LogCollector.DEFAULT_ACTIVITY);
        this.lineLimit = intValue("lynkcoLogLines", DEFAULT_LINE_LIMIT);
        this.settleMs = intValue("lynkcoLogSettleMs", 5000);
        setGroup("verification");
        setDescription("装包 → 起桌面 → 抓 logcat 前 N 行 → 判崩溃；报告落 build-tmp/logs/crash_report.txt");
    }

    /** 报告位置由注册方（app/build.gradle）指定，任务自己不改路径。 */
    public void setReportFile(File file) {
        this.reportFile = file;
    }

    @Internal
    public File getReportFile() {
        return reportFile;
    }

    @TaskAction
    public void collect() {
        File report = reportFile;
        try {
            LogGate.run(settings(), report);
            getLogger().lifecycle("[日志门禁] 通过：未发现崩溃，报告 {}", report.getAbsolutePath());
        } catch (CrashDetectedException crash) {
            // 报告已由判定环节写好并保留完整堆栈，这里只负责让构建报红。
            throw new GradleException("[日志门禁] " + crash.getMessage(), crash);
        } catch (LogGateException e) {
            LogGate.writeFailure(report, e.getMessage());
            throw new GradleException("[日志门禁] " + e.getMessage(), e);
        }
    }

    private LogCollector.Settings settings() {
        File apk = apkPath.isEmpty() ? defaultApk() : getProject().file(apkPath);
        return LogCollector.Settings.builder()
                .adbPath(adbPath)
                .serial(serial)
                .apk(apk)
                .activity(activity)
                .lineLimit(lineLimit)
                .settleMs(settleMs)
                .build();
    }

    private File defaultApk() {
        return getProject().file("build/outputs/apk/debug/app-debug.apk");
    }

    private String str(String property, String env, String fallback) {
        Object value = getProject().findProperty(property);
        if (value != null && !value.toString().trim().isEmpty()) {
            return value.toString().trim();
        }
        String fromEnv = System.getenv(env);
        if (fromEnv != null && !fromEnv.trim().isEmpty()) {
            return fromEnv.trim();
        }
        return fallback;
    }

    private int intValue(String property, int fallback) {
        Object value = getProject().findProperty(property);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.toString().trim());
        } catch (NumberFormatException e) {
            throw new GradleException("[日志门禁] -P" + property + " 必须是整数，当前值：" + value);
        }
    }
}
