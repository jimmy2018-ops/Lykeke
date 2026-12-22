package com.lykeke.launcher.loggate;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 日志门禁的唯一入口：采集 → 判定 → 落盘 → 定成败。
 *
 * <p>Gradle 任务与宿主机单元测试都只调 {@link #judge}，于是「任务里跑的那条路径」和
 * 「测试里跑的那条路径」是同一条，不存在只在测试里成立的分支。</p>
 *
 * <p>成/败口径：发现崩溃 → 报告落盘后抛 {@link LogGateException}（Gradle 报红，报告里留完整堆栈）；
 * 没发现 → 报告写明通过并正常返回。采集环境不对（无设备 / adb 不存在 / APK 缺失 / 命令超时）
 * 同样抛异常，绝不静默通过。</p>
 */
final class LogGate {

    private LogGate() {
    }

    /** 跑一次完整门禁（会连设备采集），返回落盘的报告文件。 */
    static File run(LogCollector.Settings settings, File reportFile) {
        return judge(new LogCollector(settings).capture(), reportFile, settings.apk.getAbsolutePath());
    }

    /** 判定 + 落盘：与采集解耦，好在没有设备时也能把两个分支都验到。 */
    static File judge(LogCollector.Capture capture, File reportFile, String apkPath) {
        CrashDetector.Report report = CrashDetector.scan(capture.lines);
        writeReport(reportFile, CrashReport.render(capture, report, apkPath));
        if (report.crashed()) {
            throw new CrashDetectedException(failureMessage(report, reportFile), reportFile);
        }
        return reportFile;
    }

    /** 采集过程中的任何失败：把提示也落盘一份，报告文件不会因为异常而凭空消失。 */
    static File writeFailure(File reportFile, String reason) {
        writeReport(reportFile, "结论: 失败 —— 日志采集未能完成\n原因: " + reason + "\n"
                + "说明: 采集失败同样让本次构建报红；这不是「没有崩溃」的证据。\n");
        return reportFile;
    }

    private static String failureMessage(CrashDetector.Report report, File reportFile) {
        CrashDetector.Finding first = report.findings.get(0);
        return "日志门禁发现崩溃：命中 " + report.findings.size() + " 条（首条 " + first.kind
                + "：" + first.headline + "）。完整堆栈见 " + reportFile.getAbsolutePath();
    }

    private static void writeReport(File reportFile, String content) {
        File dir = reportFile.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            throw new LogGateException("报告目录创建失败：" + dir.getAbsolutePath());
        }
        try {
            Files.write(reportFile.toPath(), content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new LogGateException("报告写入失败：" + reportFile.getAbsolutePath(), e);
        }
    }

    /** 宿主侧测试用：只对给定行跑判定 + 渲染（同样脱敏），不碰设备。 */
    static String renderForLines(List<String> lines, String apkPath) {
        LogCollector.Capture capture = captureOf(lines);
        return CrashReport.render(capture, CrashDetector.scan(capture.lines), apkPath);
    }

    /** 用给定行拼一份采集结果，脱敏规则与真采集一致。 */
    static LogCollector.Capture captureOf(List<String> lines) {
        List<String> redacted = new ArrayList<String>(lines.size());
        for (String line : lines) {
            redacted.add(LogRedactor.redact(line));
        }
        return new LogCollector.Capture("test-serial", "19", redacted, lines.size(), false);
    }
}
