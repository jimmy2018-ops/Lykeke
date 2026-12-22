package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * 根因是 Android 6+ 新装默认没有「显示在其他应用上层」，{@code FloatBallService}
 * 判到就静默自杀。修法有两条硬要求，两条都只能靠读源码钉住：
 * <ol>
 *   <li><b>服务不许再静默自杀</b>：无权限分支必须走到「告诉用户 + 给一条路」，
 *       不许只留一条日志然后 {@code stopSelf()}；</li>
 *   <li><b>API 23 的授权页只在独立类里出现</b>：{@code ACTION_MANAGE_OVERLAY_PERMISSION}
 *       是 API 23 常量，写成 <b>字符串常量</b>时低版本 Dalvik 不会去解析（不像
 *       {@code Settings.canDrawOverlays} 那个方法），但「授权页」这件事本身
 *       在 19~22 上不存在——口径必须收在 {@code domain/OverlayPermissionSettingsApi23}
 *       一处，业务类只调 {@code OverlayPermission.openSettings}，
 * </ol>
 *
 * <p><b>为什么是读源码而不是实例化</b>：两条要求在运行时都不可观测——
 * 「服务里有没有那句提示」是一个代码形态，`Settings.canDrawOverlays` 返回什么
 * 与本类无关（那是平台）。这类守卫在本工程已有先例（{@code HintBarHostParamsGuardTest}）。
 */
public class FloatBallOverlayGuardTest {

    private static final String SERVICE =
            "app/src/main/java/com/lykeke/launcher/floatball/FloatBallService.java";
    private static final String PROMPT =
            "app/src/main/java/com/lykeke/launcher/floatball/FloatBallPermissionPrompt.java";
    private static final String PERMISSION = "app/src/main/java/com/lykeke/launcher/domain/"
            + "OverlayPermission.java";
    private static final String PERMISSION_API23 = "app/src/main/java/com/lykeke/launcher/domain/"
            + "OverlayPermissionSettingsApi23.java";

    /** 「只记一条日志」的形态：一行里只有 Log.w(TAG, "…")。 */
    private static final java.util.regex.Pattern BARE_LOG_W =
            java.util.regex.Pattern.compile("Log\\.w\\(TAG\\s*,\\s*\"[^\"]*\"\\);");

    /**
     * 服务无权限时<b>必须提示 + 给出口</b>，不许静默退出。
     *
     * <p>改前那一支是 {@code Log.w(...); stopSelf();}——用户看到的就是「球与桌宠一起消失」。
     */
    @Test
    public void serviceNeverDiesSilentlyWithoutPermission() throws IOException {
        String source = read(SERVICE);
        int branch = source.indexOf("if (!hasOverlayPermission())");
        assertTrue("找不到「无悬浮窗权限」那一支：判定被挪走了？", branch > 0);
        int end = source.indexOf("addBall();", branch);
        assertTrue("必须仍然在权限判断之后才建窗口", end > branch);
        String body = source.substring(branch, end);
        assertTrue("无权限时必须告诉用户（提示走 FloatBallPermissionPrompt）",
                body.contains("FloatBallPermissionPrompt"));
        // 「先提示、后退场」的次序：只留一条日志然后 stopSelf 正是「静默消失」的形态。
        // 允许（也鼓励）同时记一条日志，但日志不能是那一支里唯一做的事。
        int prompt = body.indexOf("FloatBallPermissionPrompt");
        int stop = body.indexOf("stopSelf()");
        assertTrue("这一支必须仍然收掉服务（配置里没窗口就退出）", stop > 0);
        assertTrue("提示必须发生在退出之前——否则用户什么都看不到", prompt < stop);
        assertFalse("不许只留一条日志就退出（要的是「告诉用户 + 给出口」）",
                BARE_LOG_W.matcher(stripComments(body)).find() && stop < prompt);
    }

    /** 提示文案必须同时说到「悬浮球」与「桌宠」：两样共用一个服务，一起消失。 */
    @Test
    public void promptMentionsBothTheBallAndThePet() throws IOException {
        String source = read(PROMPT);
        assertTrue("提示必须点名「悬浮球与桌宠」那个字符串资源",
                source.contains("R.string.float_ball_permission_hint"));
        String strings = read("app/src/main/res/values/strings.xml");
        int start = strings.indexOf("name=\"float_ball_permission_hint\"");
        assertTrue("strings.xml 里找不到那条提示", start > 0);
        String line = strings.substring(start, strings.indexOf('\n', start));
        assertTrue("提示必须说到「悬浮球」：" + line, line.contains("悬浮球"));
        assertTrue("提示必须说到「桌宠」：" + line, line.contains("桌宠"));
        assertTrue("提示必须说清是什么权限：" + line, line.contains("显示在其他应用上层"));
    }

    /**
     * 「打开授权页」只有一处实现，且它必须落在 API 23 独立类里。
     *
     * <p>判定口径：{@code ACTION_MANAGE_OVERLAY_PERMISSION} 这个常量只允许出现在
     * {@code OverlayPermissionSettingsApi23.java} 一处；别的业务类一律经
     * {@link com.lykeke.launcher.domain.OverlayPermission#openSettings}。
     */
    @Test
    public void overlaySettingsActionLivesInTheApi23ClassOnly() throws IOException {
        assertTrue("API 23 独立类里必须有这个常量",
                read(PERMISSION_API23).contains("ACTION_MANAGE_OVERLAY_PERMISSION"));
        String[] others = {
                SERVICE,
                PROMPT,
                PERMISSION,
                "app/src/main/java/com/lykeke/launcher/floatball/FloatBallSwitch.java",
                "app/src/main/java/com/lykeke/launcher/floatball/FloatBallTileBinder.java",
                "app/src/main/java/com/lykeke/launcher/floatball/FloatBallAccess.java",
                "app/src/main/java/com/lykeke/launcher/desktop/FloatBallPermissionHintHost.java",
                "app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java",
                "app/src/main/java/com/lykeke/launcher/MainActivity.java",
                "app/src/main/java/com/lykeke/launcher/PageEntries.java",
        };
        for (String other : others) {
            assertFalse(other + " 不许直接引用 ACTION_MANAGE_OVERLAY_PERMISSION"
                            + "——交给 domain/OverlayPermission.openSettings",
                    stripComments(read(other)).contains("ACTION_MANAGE_OVERLAY_PERMISSION"));
        }
    }

    /**
     * 去掉注释，只留代码。
     *
     * <p>守卫判的是「业务类有没有<b>调用</b>这个常量」，不是「注释里能不能提它」——
     * 把口径、理由与实测写进注释正是本工程的规矩，注释里出现常量名不该被判违约。
     */
    private static String stripComments(String source) {
        String noBlock = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return noBlock.replaceAll("(?m)//[^\\n]*", "");
    }

    /** 授权页那一路必须有版本门：低版本一律不打开（那三档没有可授权的页面）。 */
    @Test
    public void openSettingsIsGuardedByTheSameVersionGate() throws IOException {
        String source = read(PERMISSION);
        int method = source.indexOf("public static boolean openSettings(");
        assertTrue("找不到 openSettings：授权页的唯一入口没了", method > 0);
        int end = source.indexOf("\n    }", method);
        String body = source.substring(method, end > 0 ? end : source.length());
        assertTrue("必须判 SDK_INT（19~22 没有授权模型，不该跳过去）",
                body.contains("Build.VERSION.SDK_INT < Build.VERSION_CODES.M"));
        assertTrue("真跳转必须委托给 API 23 独立类", body.contains("OverlayPermissionSettingsApi23"));
    }

    /**
     * 授权返回后必须有一次「重新拉起球」的落点。
     *
     * <p>服务在无权限时已经自杀过，没有任何组件会再叫它——不同步这一步，
     * 用户授权完看到的仍是「球没了」，会以为授权没用。
     */
    @Test
    public void everyGrantReturnPathRestartsTheBall() throws IOException {
        assertTrue("桌面 onResume 必须重拉一次",
                read("app/src/main/java/com/lykeke/launcher/desktop/LauncherActivity.java")
                        .contains("FloatBallSwitch.restartAfterGrant"));
        assertTrue("工具箱页 onResume 也必须重拉一次",
                read("app/src/main/java/com/lykeke/launcher/MainActivity.java")
                        .contains("FloatBallTileBinder.refreshOnResume"));
        String switchSource =
                read("app/src/main/java/com/lykeke/launcher/floatball/FloatBallSwitch.java");
        int method = switchSource.indexOf("restartAfterGrant(Context context)");
        assertTrue("重启入口必须真的存在于 FloatBallSwitch", method > 0);
        String body = switchSource.substring(method, switchSource.indexOf("\n    }", method));
        assertTrue("重拉前必须判授权——否则服务起来→判无权限→自杀，白跑一轮",
                body.contains("canDrawOverlays"));
        assertTrue("重拉前必须尊重用户的开关", body.contains("isEnabled"));
    }

    // ---------------- 读文件 ----------------

    private static String read(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("工作目录不对，找不到 " + relative, file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    /** 仓库根：从 {@code user.dir} 往上找 {@code settings.gradle}（与既有守卫测试同一口径）。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        return new File(".").getAbsoluteFile();
    }
}
