package com.lykeke.launcher.loggate;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 门禁两个分支的落盘行为：崩溃必须抛异常 + 报告带堆栈；干净必须写明通过。 */
public class LogGateTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static final String VIN = "LSJA24U68MS123456";

    private static String tt(String level, String tag, String message) {
        return "11-04 17:30:41.812 27242 27242 " + level + " " + tag + ": " + message;
    }

    private static final List<String> CRASH_LINES = Arrays.asList(
            tt("I", "ActivityManager", "Start proc com.lykeke.launcher for activity"),
            tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
            "    java.lang.IllegalStateException: 卡装配失败 VIN=" + VIN + " 定位 121.4737,31.2304",
            "        at com.lykeke.launcher.desktop.LauncherActivity.onCreate(LauncherActivity.java:42)");

    @Test
    public void crashFailsGateAndWritesTrace() throws Exception {
        File report = new File(folder.getRoot(), "crash_report.txt");
        try {
            LogGate.judge(LogGate.captureOf(CRASH_LINES), report, "/tmp/app-debug.apk");
            fail("发现崩溃时门禁必须失败");
        } catch (CrashDetectedException expected) {
            assertTrue(expected.getMessage().contains("日志门禁发现崩溃"));
            assertEquals(report.getAbsolutePath(), expected.getReportFile().getAbsolutePath());
        }
        assertTrue(report.isFile());
        String text = new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8);
        assertTrue(text.contains("结论: 失败"));
        assertFalse(text.contains("日志采集未能完成"));
        assertTrue(text.contains("LauncherActivity.java:42"));
        assertFalse(text.contains(VIN));
        assertFalse(text.contains("121.4737"));
    }

    @Test
    public void cleanRunPassesAndWritesPassVerdict() throws Exception {
        File report = new File(folder.getRoot(), "crash_report.txt");
        List<String> clean = Arrays.asList(
                tt("I", "ActivityManager", "Start proc com.lykeke.launcher for activity"),
                tt("I", "AppLog", "首屏已就绪"));
        File result = LogGate.judge(LogGate.captureOf(clean), report, "/tmp/app-debug.apk");
        assertNotNull(result);
        String text = new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8);
        assertTrue(text.contains("通过"));
        assertFalse(text.contains("结论: 失败"));
    }

    @Test
    public void captureFailureWritesExplainableReport() throws Exception {
        File report = new File(folder.getRoot(), "crash_report.txt");
        LogGate.writeFailure(report, "没有任何设备在线");
        String text = new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8);
        assertTrue(text.contains("日志采集未能完成"));
        assertTrue(text.contains("没有任何设备在线"));
        assertTrue(text.contains("这不是「没有崩溃」的证据"));
    }
}
