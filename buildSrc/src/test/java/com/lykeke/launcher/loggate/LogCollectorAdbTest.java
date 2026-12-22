package com.lykeke.launcher.loggate;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * adb 位置的取值链：环境变量 {@code LYNKCO_LOG_ADB} 优先，取不到时回落到 PATH 上的命令名。
 *
 * <p>这些用例只验证「选哪个值」与「选的这个值会不会被真的拿去执行」，
 * 不去起真 adb，也不依赖跑测试的机器上装没装 android-sdk。</p>
 */
public class LogCollectorAdbTest {

    /** 本机 platform-tools 的常见绝对路径，只在断言里当「配置值」用，不与任何用户名绑定。 */
    private static final String EXPLICIT = "C:/opt/platform-tools/adb.exe";

    @Test
    public void environmentVariableWins() {
        assertEquals(EXPLICIT, LogCollector.pickAdb(EXPLICIT));
    }

    @Test
    public void surroundingWhitespaceIsTrimmed() {
        assertEquals(EXPLICIT, LogCollector.pickAdb("  " + EXPLICIT + "\t\n"));
    }

    @Test
    public void unsetEnvironmentFallsBackToCommandName() {
        assertEquals(LogCollector.DEFAULT_ADB, LogCollector.pickAdb(null));
    }

    @Test
    public void blankEnvironmentFallsBackToCommandName() {
        assertEquals(LogCollector.DEFAULT_ADB, LogCollector.pickAdb(""));
        assertEquals(LogCollector.DEFAULT_ADB, LogCollector.pickAdb("   "));
        assertEquals(LogCollector.DEFAULT_ADB, LogCollector.pickAdb("\t\r\n"));
    }

    /** 兜底值必须是裸命令名：带路径就等于又写死了一台机器。 */
    @Test
    public void fallbackIsBareCommandName() {
        assertEquals("adb", LogCollector.DEFAULT_ADB);
        assertFalse(LogCollector.DEFAULT_ADB.contains("/"));
        assertFalse(LogCollector.DEFAULT_ADB.contains("\\"));
        assertFalse(LogCollector.DEFAULT_ADB.contains(":"));
    }

    /** 没设环境变量时，{@link LogCollector.Builder} 拿到的就是可移植兜底值。 */
    @Test
    public void builderDefaultsToPortableValue() {
        String adbPath = LogCollector.Settings.builder().build().adbPath;
        assertEquals(LogCollector.pickAdb(System.getenv(LogCollector.ADB_ENV)), adbPath);
        if (System.getenv(LogCollector.ADB_ENV) == null) {
            assertEquals("adb", adbPath);
        }
    }

    /** 显式配置值原样进 Settings，不被兜底值顶掉。 */
    @Test
    public void explicitPathSurvivesBuild() {
        LogCollector.Settings settings = LogCollector.Settings.builder().adbPath(EXPLICIT).build();
        assertEquals(EXPLICIT, settings.adbPath);
    }

    /** 取不到 adb 时的文案要指名两条出路，且把实际用的值原样带出来。 */
    @Test
    public void missingAdbMessageNamesBothWaysOut() {
        String message = LogCollector.adbMissingMessage(EXPLICIT);
        assertTrue(message.contains(EXPLICIT));
        assertTrue(message.contains(LogCollector.ADB_ENV));
        assertTrue(message.contains("PATH"));
    }

    /** 配置值为空时不印出个空白，而是说明「按 PATH 解析」。 */
    @Test
    public void missingAdbMessageDescribesBlankConfig() {
        for (String blank : Arrays.asList(null, "", "   ")) {
            String message = LogCollector.adbMissingMessage(blank);
            assertTrue(message.contains("未配置"));
            assertTrue(message.contains(LogCollector.DEFAULT_ADB));
            assertTrue(message.contains(LogCollector.ADB_ENV));
        }
    }

    /** 命令行的第一个元素就是选中的 adb，后面按序跟参数——取值链的最终消费者。 */
    @Test
    public void selectedValueBecomesCommandHead() {
        List<String> args = Arrays.asList("-s", "emulator-5554", "shell", "getprop",
                "ro.build.version.sdk");
        List<String> command = ProcessRunner.command(LogCollector.pickAdb(EXPLICIT),
                args.toArray(new String[0]));
        assertEquals(EXPLICIT, command.get(0));
        assertEquals(args, command.subList(1, command.size()));
    }

    /** 把候选 adb 路径按优先级排序：显式配置在前，可移植兜底在最后。 */
    @Test
    public void candidatesKeepPriorityOrder() {
        List<String> configured = new ArrayList<String>();
        configured.add(LogCollector.pickAdb(EXPLICIT));
        configured.add(LogCollector.pickAdb(null));
        assertEquals(Arrays.asList(EXPLICIT, "adb"), configured);
    }

    /** 兜底值的语义是「由 PATH 解析」，因此它不能是一个已存在的绝对文件路径。 */
    @Test
    public void fallbackIsNotAnAbsolutePath() {
        assertFalse(new File(LogCollector.DEFAULT_ADB).isAbsolute());
        assertTrue(new File(EXPLICIT).isAbsolute());
    }
}
