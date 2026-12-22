package com.lykeke.launcher.loggate;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 崩溃判定：只认真实形态，别把报告自己写的话判成崩溃。 */
public class CrashDetectorTest {

    private static String tt(String level, String tag, String message) {
        return "11-04 17:15:35.832 27020 27020 " + level + " " + tag + ": " + message;
    }

    @Test
    public void fatalExceptionIsFatal() {
        assertEquals(CrashDetector.Kind.FATAL, CrashDetector.classify(tt("E", "AndroidRuntime", "FATAL EXCEPTION: main")));
    }

    @Test
    public void anrIsAnr() {
        assertEquals(CrashDetector.Kind.ANR, CrashDetector.classify(tt("E", "ActivityManager", "ANR in com.lykeke.launcher")));
        assertEquals(CrashDetector.Kind.ANR, CrashDetector.classify(tt("I", "am_anr", " [0,27020,com.lykeke.launcher]")));
    }

    @Test
    public void amCrashIsCrash() {
        assertEquals(CrashDetector.Kind.CRASH, CrashDetector.classify(
                tt("I", "am_crash", "[0,27020,com.lykeke.launcher,java.lang.NullPointerException,1]")));
    }

    @Test
    public void exceptionTypeDeclarationIsException() {
        assertEquals(CrashDetector.Kind.EXCEPTION, CrashDetector.classify(tt("E", "AndroidRuntime",
                "java.lang.NullPointerException: Attempt to invoke virtual method")));
    }

    @Test
    public void stackFrameAloneIsException() {
        assertEquals(CrashDetector.Kind.EXCEPTION, CrashDetector.classify(
                "    at com.lykeke.launcher.desktop.LauncherActivity.onCreate(LauncherActivity.java:42)"));
    }

    @Test
    public void plainErrorLevelLogIsNotCrash() {
        assertNull(CrashDetector.classify(tt("E", "dalvikvm", "Could not find class 'android.os.LocaleList'")));
        assertNull(CrashDetector.classify(tt("E", "EGL_emulation", "eglSurfaceAttrib(1199): error 0x3009")));
    }

    @Test
    public void reportWordingIsNotCrash() {
        assertNull(CrashDetector.classify("结论: 通过 —— 本次采集未发现 FATAL / CRASH / ANR / Exception。"));
        assertNull(CrashDetector.classify("FATAL_COUNT=0 CRASH_COUNT=0"));
    }

    @Test
    public void proseWithExceptionWordIsNotCrash() {
        assertNull(CrashDetector.classify(tt("I", "AppLog", "no exception happened during launch")));
    }

    @Test
    public void traceCollectsStackFramesOfSameSource() {
        List<String> lines = Arrays.asList(
                tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
                tt("E", "AndroidRuntime", "java.lang.IllegalStateException: boom"),
                "    at com.lykeke.launcher.desktop.LauncherActivity.onCreate(LauncherActivity.java:42)",
                "    at android.app.Activity.performCreate(Activity.java:5008)",
                tt("I", "other", "unrelated"));
        CrashDetector.Report report = CrashDetector.scan(lines);
        assertTrue(report.crashed());
        assertTrue(report.findings.size() >= 1);
        List<String> trace = report.findings.get(0).trace;
        assertTrue(trace.get(0).contains("FATAL EXCEPTION"));
        assertTrue(trace.stream().anyMatch(l -> l.contains("IllegalStateException")));
        assertTrue(trace.stream().anyMatch(l -> l.contains("LauncherActivity.java:42")));
        assertTrue(trace.stream().noneMatch(l -> l.contains("unrelated")));
        assertEquals(4, trace.size());
    }

    @Test
    public void traceStopsWhenSourceChanges() {
        List<String> lines = Arrays.asList(
                tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
                tt("E", "OtherTag", "    at com.other.Thing.run(Thing.java:1)"));
        assertEquals(1, CrashDetector.scan(lines).findings.get(0).trace.size());
    }

    @Test
    public void cleanLogPasses() {
        List<String> lines = Arrays.asList(
                tt("I", "ActivityManager", "Start proc com.lykeke.launcher for activity"),
                tt("D", "dalvikvm", "GC_CONCURRENT freed 304K"),
                tt("I", "AppLog", "首屏已就绪"));
        CrashDetector.Report report = CrashDetector.scan(lines);
        assertFalse(report.crashed());
        assertNotNull(report.findings);
        assertEquals(3, report.scanned);
    }

    @Test
    public void countsByKind() {
        List<String> lines = Arrays.asList(
                tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
                tt("E", "ActivityManager", "ANR in com.lykeke.launcher"),
                tt("I", "am_crash", "[0,1,com.lykeke.launcher,java.lang.Error,1]"));
        CrashDetector.Report report = CrashDetector.scan(lines);
        assertEquals(1, report.count(CrashDetector.Kind.FATAL));
        assertEquals(1, report.count(CrashDetector.Kind.ANR));
        assertEquals(1, report.count(CrashDetector.Kind.CRASH));
    }

    @Test
    public void realAndroidStackIsRecognizedEndToEnd() {
        List<String> lines = Arrays.asList(
                tt("I", "ActivityManager", "Start proc com.lykeke.launcher for activity"),
                tt("E", "AndroidRuntime", "FATAL EXCEPTION: main"),
                "Process: com.lykeke.launcher, PID: 27020",
                "    java.lang.IllegalStateException: 故意抛出的异常",
                "        at com.lykeke.launcher.desktop.CrashProbeActivity.onCreate(CrashProbeActivity.java:15)",
                "        at android.app.Activity.performCreate(Activity.java:5008)",
                "        at android.app.Instrumentation.callActivityOnCreate(Instrumentation.java:1049)",
                tt("I", "ActivityManager", "Force finishing activity com.lykeke.launcher/.desktop.CrashProbeActivity"));
        CrashDetector.Report report = CrashDetector.scan(lines);
        assertTrue(report.crashed());
        assertTrue(report.count(CrashDetector.Kind.FATAL) >= 1);
        assertTrue(report.findings.get(0).trace.stream()
                .anyMatch(l -> l.contains("CrashProbeActivity.java:15")));
    }

    @Test
    public void exceptionTypeNameIsExtracted() {
        assertEquals("java.lang.IllegalStateException", CrashDetector.exceptionTypeOf(
                tt("E", "AndroidRuntime", "java.lang.IllegalStateException: boom")));
        assertEquals("java.lang.RuntimeException", CrashDetector.exceptionTypeOf(
                "    java.lang.RuntimeException: wrapped"));
        assertNull(CrashDetector.exceptionTypeOf(tt("I", "AppLog", "no stack here")));
    }
}
