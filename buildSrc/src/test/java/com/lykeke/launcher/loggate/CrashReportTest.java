package com.lykeke.launcher.loggate;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 报告正文：通过分支写明通过，崩溃分支附完整堆栈，且任何分支都不许漏敏感字段。 */
public class CrashReportTest {

    private static String tt(String level, String tag, String message) {
        return "11-04 17:15:35.832 27020 27020 " + level + " " + tag + ": " + message;
    }

    @Test
    public void passBranchStatesPassed() {
        List<String> lines = Arrays.asList(
                tt("I", "ActivityManager", "Start proc com.lykeke.launcher for activity"),
                tt("I", "AppLog", "首屏已就绪"));
        String report = LogGate.renderForLines(lines, "/tmp/app-debug.apk");
        assertTrue(report.contains("通过"));
        assertFalse(report.contains("结论: 失败"));
        assertTrue(report.contains("本次采集的日志前段"));
    }

    @Test
    public void failBranchAttachesFullTrace() {
        List<String> lines = Arrays.asList(
                tt("I", "ActivityManager", "Start proc com.lykeke.launcher for activity"),
                tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
                tt("E", "AndroidRuntime", "java.lang.IllegalStateException: 卡片装配失败"),
                "    at com.lykeke.launcher.desktop.LauncherActivity.onCreate(LauncherActivity.java:42)",
                "    at android.app.Activity.performCreate(Activity.java:5008)");
        String report = LogGate.renderForLines(lines, "/tmp/app-debug.apk");
        assertTrue(report.contains("结论: 失败"));
        assertTrue(report.contains("FATAL EXCEPTION: main"));
        assertTrue(report.contains("IllegalStateException"));
        assertTrue(report.contains("LauncherActivity.java:42"));
        assertTrue(report.contains("performCreate"));
    }

    @Test
    public void reportNeverLeaksSensitiveValues() {
        String vin = "LSJA24U68MS123456";
        List<String> lines = Arrays.asList(
                tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
                tt("E", "AndroidRuntime", "java.lang.IllegalStateException: 定位 121.4737,31.2304"),
                tt("I", "AppLog", "车架号=" + vin + " 账号=driver01 手机=13812345678 邮箱=a@b.com"),
                "    at com.lykeke.launcher.desktop.LauncherActivity.onCreate(LauncherActivity.java:42)");
        String report = LogGate.renderForLines(lines, "/tmp/app-debug.apk");
        assertFalse(report.contains(vin));
        assertFalse(report.contains("121.4737"));
        assertFalse(report.contains("31.2304"));
        assertFalse(report.contains("driver01"));
        assertFalse(report.contains("13812345678"));
        assertFalse(report.contains("a@b.com"));
        assertTrue(report.contains("LauncherActivity.java:42"));
    }

    @Test
    public void emptyCaptureStillRendersVerdict() {
        String report = LogGate.renderForLines(Arrays.asList(), "/tmp/app-debug.apk");
        assertTrue(report.contains("通过"));
        assertTrue(report.contains("（无本应用日志行）"));
    }

    @Test
    public void countsEveryKindInVerdict() {
        List<String> lines = Arrays.asList(
                tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
                tt("E", "ActivityManager", "ANR in com.lykeke.launcher"),
                tt("I", "am_crash", "[0,1,com.lykeke.launcher,java.lang.Error,1]"));
        String report = LogGate.renderForLines(lines, "/tmp/app-debug.apk");
        assertTrue(report.contains("FATAL 1"));
        assertTrue(report.contains("CRASH 1"));
        assertTrue(report.contains("ANR 1"));
    }
}
