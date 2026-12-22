package com.lykeke.launcher.loggate;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** adb 输出的解析：设备选择、pid 认领、am start 失败判定、行过滤与截断。 */
public class LogCollectorParseTest {

    @Test
    public void picksFirstOnlineDevice() {
        String devices = "List of devices attached\n"
                + "emulator-5554\tunauthorized\n"
                + "emulator-5556\tdevice\n"
                + "0123456789ABCDEF\tdevice\n";
        assertEquals("emulator-5556", LogCollector.parseSerial(devices));
    }

    @Test
    public void reportsUnauthorizedDevice() {
        String devices = "List of devices attached\nemulator-5554\tunauthorized\n";
        assertEquals("emulator-5554", LogCollector.parseUnauthorized(devices));
        assertNull(LogCollector.parseSerial(devices));
    }

    @Test
    public void noDeviceGivesNull() {
        assertNull(LogCollector.parseSerial("List of devices attached\n\n"));
        assertNull(LogCollector.parseSerial(null));
    }

    @Test
    public void parsesPidFromAndroid19Ps() {
        String ps = "USER     PID   PPID  VSIZE  RSS     WCHAN    PC         NAME\n"
                + "u0_a52    27020 1179  890168 56112 ffffffff b76e1f1b S com.lykeke.launcher\n"
                + "root      1     0     1234   567   ffffffff 00000000 S /init\n";
        assertEquals("27020", LogCollector.parsePid(ps, "com.lykeke.launcher"));
    }

    @Test
    public void parsesPidFromModernPsA() {
        String ps = "USER PID PPID VSZ RSS WCHAN ADDR S NAME\n"
                + "u0_a120 4321 800 1234567 89012 0 0 S com.lykeke.launcher\n";
        assertEquals("4321", LogCollector.parsePid(ps, "com.lykeke.launcher"));
    }

    @Test
    public void missingProcessGivesNull() {
        assertNull(LogCollector.parsePid("USER PID PPID VSIZE RSS WCHAN PC NAME\n", "com.lykeke.launcher"));
    }

    @Test
    public void amStartErrorIsDetected() {
        String bad = "Starting: Intent { cmp=com.lykeke.launcher/.desktop.NoSuchActivity }\n"
                + "Error type 3\n"
                + "Error: Activity class {com.lykeke.launcher/com.lykeke.launcher.desktop.NoSuchActivity} does not exist.\n";
        String failure = LogCollector.startFailure(bad);
        assertTrue(failure != null && failure.startsWith("Error type 3"));
    }

    @Test
    public void amStartSuccessIsAccepted() {
        String ok = "Starting: Intent { cmp=com.lykeke.launcher/.desktop.LauncherActivity }\n"
                + "Warning: Activity not started, its current task has been brought to the front\n"
                + "Status: ok\n";
        assertNull(LogCollector.startFailure(ok));
        assertNull(LogCollector.startFailure("Starting: Intent { cmp=x }\nStatus: ok\nActivity: x\n"));
        assertNull(LogCollector.startFailure(null));
    }

    @Test
    public void filtersToAppPidAndPackageMentions() {
        List<String> lines = Arrays.asList(
                "11-04 17:15:35.832 27020 27020 I AppLog: launcher ready",
                "11-04 17:15:35.842 1594 1680 I ActivityManager: Start proc com.lykeke.launcher for activity",
                "11-04 17:15:35.852 1234 1234 D dalvikvm: unrelated");
        List<String> selected = LogCollector.selectLines(lines, "27020", "com.lykeke.launcher");
        assertEquals(2, selected.size());
        assertTrue(selected.get(0).contains("launcher ready"));
        assertTrue(selected.get(1).contains("Start proc"));
    }

    @Test
    public void fallsBackToPackageWhenPidMissing() {
        List<String> lines = Arrays.asList(
                "11-04 17:15:35.842 1594 1680 I ActivityManager: Start proc com.lykeke.launcher for activity",
                "11-04 17:15:35.852 1234 1234 D dalvikvm: unrelated");
        assertEquals(1, LogCollector.selectLines(lines, null, "com.lykeke.launcher").size());
    }

    @Test
    public void headKeepsFirstLines() {
        List<String> lines = Arrays.asList("1", "2", "3", "4", "5");
        assertEquals(Arrays.asList("1", "2"), LogCollector.head(lines, 2));
        assertEquals(lines, LogCollector.head(lines, 10));
        assertEquals(lines, LogCollector.head(lines, 0));
    }

    @Test
    public void splitLinesDropsChromeAndBlankLines() {
        String dump = "--------- beginning of /dev/log/main\n\r\n"
                + "11-04 17:15:35.832 27020 27020 I AppLog: a\n"
                + "\n"
                + "11-04 17:15:35.842 27020 27020 I AppLog: b\r\n";
        List<String> lines = LogCollector.splitLines(dump);
        assertEquals(2, lines.size());
        assertTrue(lines.get(1).endsWith("b"));
    }

    @Test
    public void firstLineSkipsBlanks() {
        assertEquals("Success", LogCollector.firstLine("\n\n  \nSuccess\nmore"));
        assertEquals("", LogCollector.firstLine(null));
    }
}
