package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>它防什么</b>：{@code TYPE_APPLICATION_OVERLAY} / {@code TYPE_SYSTEM_ALERT} 这对分支
 * 原本在工程里被逐字写了七遍。抽成 {@link OverlayWindowType} 之后，第八个浮窗出现时
 * 最容易发生的事就是「再抄一遍」。本类扫全仓源码，把每一个出现这两个常量名的
 * {@code .java} 都列出来比对：<b>除了唯一实现类，一处都不许有</b>。
 *
 * <p><b>为什么按「常量的名字串」扫而不是解析 AST</b>：名字串足够独特
 * （只有窗口类型这么写），而且纯文本扫描在 JVM 单测里零依赖就能跑。
 *
 * <p><b>为什么允许出现在注释里</b>：解释性注释要能写出这两个名字，否则
 * 「这里以前写过一遍」这句历史记录就没法落笔。所以扫描前先剥掉注释与字符串字面量。
 */
public class OverlayWindowTypeGuardTest {

    private static final String MAIN_JAVA = "app/src/main/java";

    /** 唯一允许提到这两个常量的实现类（相对 {@link #MAIN_JAVA} 的路径后缀）。 */
    private static final String ONLY_IMPLEMENTATION =
            "com/lykeke/launcher/domain/OverlayWindowType.java";

    /** 两个只该在实现类里出现的常量名。 */
    private static final String[] FORBIDDEN = {
            "TYPE_APPLICATION_OVERLAY", "TYPE_SYSTEM_ALERT",
    };

    @Test
    public void noEighthHardCodedWindowTypeBranchExists() throws IOException {
        List<String> offenders = new ArrayList<String>();
        File root = new File(repoRoot(), MAIN_JAVA);
        assertTrue("找不到 " + MAIN_JAVA + "，当前目录 " + new File(".").getAbsolutePath(),
                root.isDirectory());
        for (File file : javaFiles(root)) {
            String relative = relativeOf(root, file);
            if (relative.endsWith(ONLY_IMPLEMENTATION)) {
                continue;
            }
            String code = stripCommentsAndStrings(read(file));
            for (String name : FORBIDDEN) {
                if (code.contains(name)) {
                    offenders.add(relative + " 提到 " + name);
                }
            }
        }
        assertEquals("窗口类型分支必须只在 OverlayWindowType 里判；"
                + "再加浮窗请调 OverlayWindowType.of(...)，不要再抄一遍。违规文件：" + offenders,
                0, offenders.size());
    }

    @Test
    public void theImplementationItselfIsWhereTheConstantsLive() throws IOException {
        File impl = new File(repoRoot(), MAIN_JAVA + "/" + ONLY_IMPLEMENTATION);
        assertTrue("唯一实现类不见了：" + impl.getAbsolutePath(), impl.isFile());
        String code = read(impl);
        for (String name : FORBIDDEN) {
            assertTrue("实现类里必须真的用到 " + name + "（否则本守卫扫的是空串）",
                    code.contains(name));
        }
    }

    // ---------------- 扫描工具 ----------------

    /** 从工作目录往上找含 {@code settings.gradle} 的那一级。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null) {
            if (new File(dir, "settings.gradle").isFile()) {
                return dir;
            }
            dir = dir.getParentFile();
        }
        fail("找不到仓库根（settings.gradle 所在目录），当前目录 "
                + new File(".").getAbsolutePath());
        return null;
    }

    private static List<File> javaFiles(File root) {
        List<File> out = new ArrayList<File>();
        collect(root, out);
        return out;
    }

    private static void collect(File dir, List<File> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collect(child, out);
            } else if (child.getName().endsWith(".java")) {
                out.add(child);
            }
        }
    }

    private static String relativeOf(File root, File file) {
        return file.getAbsolutePath().substring(root.getAbsolutePath().length() + 1)
                .replace('\\', '/');
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * 剥掉注释与字符串 / 字符字面量的内容，只留代码。
     *
     * <p>逐字符扫而不是正则替换：块注释跨行、字符串里可能含 {@code //}，
     * 正则在这两处都会跑偏（与 {@code 仓库校验闸门} 同一套口径）。
     */
    static String stripCommentsAndStrings(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                while (i < n && source.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    i++;
                }
                i = Math.min(n, i + 2);
                continue;
            }
            if (c == '"' || c == '\'') {
                char quote = c;
                out.append(' ');
                i++;
                while (i < n && source.charAt(i) != quote) {
                    if (source.charAt(i) == '\\') {
                        i++;
                    }
                    i++;
                }
                i++;
                continue;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
