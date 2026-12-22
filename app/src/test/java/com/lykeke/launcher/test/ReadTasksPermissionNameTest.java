package com.lykeke.launcher.test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * <p><b>修的是什么</b>：{@code android.permission.REAL_GET_TASKS} 是 API 21 才启用的
 * 权限名，19~20 的框架里没有这一条——那一档读别人任务栈靠的是
 * {@code MANAGE_ACTIVITY_STACKS}，{@code hasRealGetTasksPrivilege()} 却恒为 false，
 * 于是「环境明细」把一条实际可用的能力报成「✗ 没有平台签名授权」。
 *
 * <p><b>为什么用源码守卫而不是单测调用</b>：本工程没有 Robolectric，
 * {@code checkCallingOrSelfPermission} 需要真 {@code Context}；
 * {@code Build.VERSION.SDK_INT} 在 JVM 上也改不动。这一轮要守的是
 * <b>结构性事实</b>——判据收到一处、按版本换名字、别的地方不许自己查权限。
 *
 * <p><b>守三条</b>：
 * <ol>
 *   <li>只有 {@code PlatformProbeImpl} 一个地方查读任务栈那条权限；</li>
 *   <li>那一处按 {@code SDK_INT} 在 {@code REAL_GET_TASKS} 与
 *       {@code MANAGE_ACTIVITY_STACKS} 之间换名字，两档门槛是 21；</li>
 *   <li>能力门 {@code CapabilityGate} 只管问探针，自己不许查权限。</li>
 * </ol>
 */
public class ReadTasksPermissionNameTest {

    private static final String PROBE =
            "app/src/main/java/com/lykeke/launcher/data/PlatformProbeImpl.java";

    private static final String GATE =
            "app/src/main/java/com/lykeke/launcher/domain/CapabilityGate.java";

    private String probe;

    @Before
    public void load() throws IOException {
        probe = read(PROBE);
    }

    /**
     * <b>两档权限名都在。</b>
     *
     * <p>只写 {@code REAL_GET_TASKS} 就是这一轮修掉的那个 bug；
     * 只写 {@code MANAGE_ACTIVITY_STACKS} 会让 21+ 的包在真车机上读不到——
     * 两个名字缺一不可。
     */
    @Test
    public void bothNamesAreDeclared() {
        assertTrue("API 21+ 的名字在",
                probe.contains("PERM_REAL_GET_TASKS = \"android.permission.REAL_GET_TASKS\""));
        assertTrue("19~20 的旧名字在",
                probe.contains("\"android.permission.MANAGE_ACTIVITY_STACKS\""));
    }

    /**
     * <b>按版本换名字的唯一判据。</b>
     *
     * <p>读任务栈的权限名只在 {@code grantedReadTasks} 里挑；门槛是 API 21
     * （{@code MIN_REAL_GET_TASKS_NAME}）——21 起新名字才存在。
     * 别处再写一份 {@code SDK_INT >= XX ? REAL_GET_TASKS : ...} 就等于两个真源。
     */
    @Test
    public void theVersionSwitchLivesInExactlyOneMethod() {
        String code = withoutComments(probe);
        assertTrue("要有一个按版本挑权限名的方法", code.contains("grantedReadTasks"));
        assertTrue("门槛常量是 21", code.contains("MIN_REAL_GET_TASKS_NAME"));

        int methodAt = code.indexOf("private static boolean grantedReadTasks");
        assertTrue("grantedReadTasks 必须存在", methodAt >= 0);

        int sdkCompareAt = code.indexOf("SDK_INT", methodAt);
        assertTrue("grantedReadTasks 里要按 SDK_INT 分支", sdkCompareAt > methodAt);

        int nextMethodAt = code.indexOf("\n    private static ", methodAt + 1);
        if (nextMethodAt < 0) {
            nextMethodAt = code.indexOf("\n    //", methodAt + 1);
        }
        assertTrue("要在同一方法体内（不跨方法）",
                nextMethodAt < 0 || sdkCompareAt < nextMethodAt);
    }

    /**
     * <b>只有一处把权限名传进 {@code granted}。</b>
     *
     * 是存在的（创建实例时写死新名字）。改成 {@code grantedReadTasks} 后，
     * 直传再出现一次就说明有人把版本分支绕回去了。
     */
    @Test
    public void theProbeNeverChecksTheNewNameDirectly() {
        String code = withoutComments(probe);
        assertFalse("不许再直接 granted(context, PERM_REAL_GET_TASKS)",
                code.contains("granted(context, PERM_REAL_GET_TASKS)"));
    }

    /**
     * <b>能力门自己不许查权限。</b>
     *
     * <p>{@link com.lykeke.launcher.domain.CapabilityGate} 是纯版本 + 探针布尔的分档层，
     * 判据必须来自 {@code IPlatformProbe}。它自己去 {@code checkCallingOrSelfPermission}
     * 就等于在 domain 层碰了系统服务，分层破了。
     */
    @Test
    public void theGateNeverQueriesPermissionsItself() throws IOException {
        String gate = withoutComments(read(GATE));
        assertFalse("能力门不许自己查权限",
                gate.contains("checkCallingOrSelfPermission"));
        assertFalse("能力门不许自己查权限", gate.contains("checkPermission("));
    }

    // ---------------- 工具 ----------------

    private static String read(String relativePath) throws IOException {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertNotNull("找不到 " + relativePath + "，当前目录 "
                + new File(".").getAbsolutePath(), file.isFile() ? file : null);
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 去掉行注释与块注释（只用于「代码里有没有这个东西」这类判定）。 */
    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }
}
