package com.lykeke.launcher.loggate;

import java.util.List;

/**
 * 报告渲染：把采集结果与判定结果拼成 crash_report.txt 的正文。
 *
 * <p>只做字符串拼装，不碰 IO、不碰 adb——这样「报告长什么样」是纯函数，能被单元测试钉住。
 * 崩溃分支把每条命中的完整堆栈原样附上；通过分支明确写出「通过」以及本次采集到多少行、
 * 扫了多少行，避免出现「一份没内容的报告」被当成通过。</p>
 */
final class CrashReport {

    private static final String SEPARATOR = "-------------------------------------------------------------";

    private CrashReport() {
    }

    /** 渲染最终报告文本（已脱敏；调用方负责落盘）。 */
    static String render(LogCollector.Capture capture, CrashDetector.Report report, String apkPath) {
        StringBuilder out = new StringBuilder();
        out.append("LynkCo 日志采集门禁 · crash_report.txt\n");
        out.append(SEPARATOR).append('\n');
        out.append("设备: ").append(capture.serial).append("  API: ").append(capture.sdkLevel).append('\n');
        out.append("APK: ").append(apkPath).append('\n');
        out.append("logcat 原始行数: ").append(capture.rawLineCount)
                .append("  本应用行数: ").append(capture.lines.size())
                .append("  进程过滤: ").append(capture.pidFiltered ? "按 pid" : "按包名（未取到 pid）")
                .append('\n');
        out.append(SEPARATOR).append('\n');
        out.append(report.crashed() ? "" : "结论: 通过 —— 本次采集未发现 FATAL / CRASH / ANR / Exception。\n");
        if (report.crashed()) {
            appendVerdict(out, report);
            appendFindings(out, report.findings);
        }
        out.append(SEPARATOR).append("\n本次采集的日志前段（已脱敏）：\n");
        appendLogTail(out, capture.lines);
        return LogRedactor.redact(out.toString());
    }

    private static void appendVerdict(StringBuilder out, CrashDetector.Report report) {
        out.append("结论: 失败 —— 命中崩溃关键词 ")
                .append(report.findings.size()).append(" 条")
                .append("（FATAL ").append(report.count(CrashDetector.Kind.FATAL))
                .append(" / CRASH ").append(report.count(CrashDetector.Kind.CRASH))
                .append(" / ANR ").append(report.count(CrashDetector.Kind.ANR))
                .append(" / Exception ").append(report.count(CrashDetector.Kind.EXCEPTION))
                .append("），扫描 ").append(report.scanned).append(" 行。\n");
        out.append(SEPARATOR).append('\n');
    }

    private static void appendFindings(StringBuilder out, List<CrashDetector.Finding> findings) {
        int index = 0;
        for (CrashDetector.Finding finding : findings) {
            index++;
            out.append("[命中 ").append(index).append("] ").append(finding.kind).append('\n');
            out.append("判定行: ").append(finding.headline).append('\n');
            out.append("堆栈:\n");
            for (String line : finding.trace) {
                out.append("    ").append(line).append('\n');
            }
        }
        out.append(SEPARATOR).append('\n');
    }

    private static void appendLogTail(StringBuilder out, List<String> lines) {
        if (lines.isEmpty()) {
            out.append("    （无本应用日志行）\n");
            return;
        }
        for (String line : lines) {
            out.append("    ").append(line).append('\n');
        }
    }
}
