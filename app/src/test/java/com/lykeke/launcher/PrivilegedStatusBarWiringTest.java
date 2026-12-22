package com.lykeke.launcher;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 *
 * {@code UnavailableStatusBarHost}，告诉用户「本机不可用」；而同一功能在 Dock 设置页
 * 走的是真实现 {@code StatusBarImmersiveWiring}。于是界面上那句「本机不可用」是假信息。
 *
 * <p>本组断言三件事：
 * <ol>
 *   <li>{@code PrivilegedEntry#statusBarHostOf} 接的是 {@code ImmersiveStatusBarHost}，
 *       不是恒不可用的降级实现；</li>
 *   <li>{@code ImmersiveStatusBarHost} 真的实现 {@code IStatusBarHost}，并把四件事
 *       委托给既有 {@code StatusBarImmersiveWiring}（不另写一套读写）；</li>
 *   <li>不可用原因分两步说清（能力门 / 写系统权限），不混成一句。</li>
 * </ol>
 */
public class PrivilegedStatusBarWiringTest {

    private static final String PKG = "app/src/main/java/com/lykeke/launcher";
    private static final String ENTRY = PKG + "/PrivilegedEntry.java";
    private static final String HOST = PKG + "/dockoverlay/ImmersiveStatusBarHost.java";

    @Test
    public void privilegedEntryWiresTheRealStatusBarHost() throws IOException {
        String entry = withoutComments(read(ENTRY));
        String body = bodyOf(entry, "static IStatusBarHost statusBarHostOf(");

        assertFalse("statusBarHostOf 的函数体不能是空的", body.isEmpty());
        assertTrue("必须接真实实现 ImmersiveStatusBarHost，不许再恒返降级实现",
                body.contains("new ImmersiveStatusBarHost(activity)"));
        // 降级实现只允许出现在「宿主为 null」那道前置守卫里。判据取的是守卫之后的真实分支：
        // 拿整段函数体去查，会把 null 守卫里那一句合法的降级也判成违规（那是 B 的原版断言，误杀）。
        String realPath = afterNullGuard(body);
        assertFalse("宿主非 null 时不许再走恒不可用的 UnavailableStatusBarHost",
                realPath.contains("UnavailableStatusBarHost"));
    }

    @Test
    public void theHostImplementsThePortAndDelegatesToTheWiring() throws IOException {
        String host = withoutComments(read(HOST));

        assertTrue("必须实现业务领域层的 IStatusBarHost 端口",
                host.contains("implements IStatusBarHost"));
        assertTrue("能不能用必须问能力门 entryOpen()",
                host.contains("StatusBarImmersiveWiring.entryOpen()"));
        assertTrue("改状态必须走既有 sync（不另写一套写系统设置）",
                host.contains("StatusBarImmersiveWiring.sync(context)"));
        assertTrue("落盘必须走既有 setEnabled（与 Dock 设置页同一个键）",
                host.contains("StatusBarImmersiveWiring.setEnabled(context, hidden)"));
        assertTrue("读状态必须走既有 isEnabled",
                host.contains("StatusBarImmersiveWiring.isEnabled(context)"));
    }

    @Test
    public void unavailableReasonSeparatesGateFromPrivilege() throws IOException {
        String host = withoutComments(read(HOST));
        String body = bodyOf(host, "public String unavailableReason()");

        assertFalse("unavailableReason 的函数体不能是空的", body.isEmpty());
        assertTrue("门没开时要说门（entryReason）",
                body.contains("StatusBarImmersiveWiring.entryReason()"));
        assertTrue("门开了但写不进系统时要说权限（privilegeReason）",
                body.contains("StatusBarImmersiveWiring.privilegeReason()"));
    }

    // ---------------- 工具 ----------------

    private static String read(String relative) throws IOException {
        File file = new File(repoRoot(), relative);
        assertTrue("找不到文件（本测试需在工程根目录下跑）: " + file.getAbsolutePath(),
                file.isFile());
        return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
    }

    private static String withoutComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        for (String line : source.split("\n", -1)) {
            int cut = line.indexOf("//");
            out.append(cut >= 0 ? line.substring(0, cut) : line).append('\n');
        }
        return out.toString().replaceAll("(?s)/\\*.*?\\*/", "");
    }

    /** 按大括号配平取出一段函数体（与既有静态守卫同一实现）。 */
    private static String bodyOf(String code, String signature) {
        int at = code.indexOf(signature);
        if (at < 0) {
            return "";
        }
        int open = code.indexOf('{', at);
        if (open < 0) {
            return "";
        }
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return code.substring(at, i + 1);
                }
            }
        }
        return "";
    }

    /** 跳过「宿主为 null」那道前置守卫，取它之后的真实分支。 */
    private static String afterNullGuard(String body) {
        int guard = body.indexOf("activity == null");
        if (guard < 0) {
            return body;
        }
        int close = body.indexOf('}', guard);
        return close < 0 ? body : body.substring(close + 1);
    }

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
