package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 *
 * {@code StackOverflowError} 崩掉进程（{@code KeyMapPage.java:356}）。原因不是业务逻辑错，
 * 而是一行 Java 名字解析：
 *
 * <pre>
 * new KeyMapTriggerSection.Host() {
 *     &#64;Override public boolean immediateSingle() {
 *         return immediateSingle();      // ← 解析到「本匿名类的这个方法」
 *     }                                  //   于是自己调自己，栈溢出
 * }
 * </pre>
 *
 * 外层 {@code KeyMapPage} 当时**有一个同名私有方法**，作者以为调到的是它；但 Java 的
 * 成员查找先看最近的词法作用域——匿名类里已经声明了同名方法，内层声明把外层遮住了。
 * 编译期不报错、单测不覆盖（页面靠 View 才能建，纯 JVM 跑不到），只有真机点一次才炸。
 *
 * <p><b>本守卫查什么</b>：扫 {@code app/src/main/java} 下全部 {@code .java}，找形如
 * {@code 方法签名 { return <同名>(...); }} —— 方法体只有一条裸 {@code return} 调用自己名字。
 * 命中即失败，并打印文件与行号，让修的人直接跳过去。误报边界在 §{@link #SCAN_ROOT} 的注释里。
 *
 * <p><b>为什么不用反射</b>：这类错在 JVM 单测里跑不到（要 Android View 才能触发那条路径），
 * 只能做成「读源码断言」。同一手法在 {@code SigningSchemeGuardTest} 里已经用了两轮。
 */
public class AnonymousHostSelfCallGuardTest {

    /** 扫描根：main 源集。相对 cwd=app/ 与 cwd=仓库根 两种起法都兼容。 */
    private static final String SCAN_ROOT = "src/main/java";

    /**
     * 方法体只有一条 {@code return 同名(} 的形态。
     *
     * <p>只认「方法体第一句就是 return 自己的名字」，再把<b>形参个数与实参个数</b>比一遍：
     * 个数不同的说明调的是另一个重载（如 {@code resolve(View) { return resolve(a, b, c); }}
     * 这类合法转发），不算自调；个数相同的才可能解析到自己。
     *
     * <p>因此：
     * <ul>
     *   <li>正常转发（{@code return KeyMapPage.this.immediateSingle();}）带限定前缀，不命中；</li>
     *   <li>同名同参的自调（本轮这个 bug 的形态）命中；</li>
     *   <li>同名同参但类型不同的转发会命中——那种写法极少，报出来让人看一眼也是对的。</li>
     * </ul>
     */
    private static final Pattern SELF_CALL = Pattern.compile(
            "\\b(?:public|protected|private)\\s+(?:static\\s+)?[\\w.<>\\[\\]]+\\s+(\\w+)\\s*\\(([^)]*)\\)"
                    + "\\s*\\{\\s*(?://[^\\n]*\\n\\s*)*return\\s+(\\w+)\\s*\\(([^;]*)\\)\\s*;");

    @Test
    public void noMethodReturnsItsOwnNameWithoutQualifier() {
        List<File> sources = new ArrayList<File>();
        collect(sourceRoot(), sources);
        assertFalse("main 源集里一个 .java 都没找到，扫描根不对", sources.isEmpty());

        List<String> hits = new ArrayList<String>();
        for (File source : sources) {
            String code = stripComments(read(source));
            Matcher matcher = SELF_CALL.matcher(code);
            while (matcher.find()) {
                String declared = matcher.group(1);
                String called = matcher.group(3);
                if (declared.equals(called)
                        && arity(matcher.group(2)) == arity(matcher.group(4))
                        && allBareNames(matcher.group(4))) {
                    hits.add(source.getPath() + "  " + declared + "()");
                }
            }
        }
        assertEquals("发现「方法里裸调自己的名字」——会无限递归，必须加 KeyMapPage.this. 之类的限定前缀：\n"
                + join(hits), 0, hits.size());
    }

    @Test
    public void theKeyMapPageHostForwardsToTheOuterPage() {
        // 钉住本轮这个具体落点：修法必须是把调用限定到外层页面，不是把方法改名绕过去
        String page = stripComments(read(new File(sourceRoot(),
                "com/lykeke/launcher/ui/KeyMapPage.java")));
        assertTrue("Host.immediateSingle 必须显式限定到 KeyMapPage.this",
                page.contains("return KeyMapPage.this.immediateSingle();"));
    }

    // ---------------- 工具 ----------------

    /** 源集根目录：cwd 先在模块目录（app/）试，找不到就退到仓库根。 */
    private static File sourceRoot() {
        File module = new File(SCAN_ROOT);
        if (module.isDirectory()) {
            return module;
        }
        return new File("app", SCAN_ROOT);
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

    /** 去掉注释，避免注释里贴的错误示例被当成真代码。 */
    private static String stripComments(String code) {
        return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    /** 逗号分隔的形参 / 实参个数；空串算 0 个。 */
    private static int arity(String list) {
        String trimmed = list == null ? "" : list.trim();
        if (trimmed.isEmpty()) {
            return 0;
        }
        return trimmed.split(",", -1).length;
    }

    /**
     * 实参全是「裸名字」（{@code a} 或 {@code a, b}），没有一个方法调用 / 字面量 / 运算。
     *
     * <p>这是区分「自调」与「同参个数的重载转发」的最后一道尺：
     * {@code resolve(sourceOf(context), packageName)} 实参是<b>表达式</b>，只可能是另一个重载；
     * 而本轮那个 bug 的形态是 {@code immediateSingle()} 一个实参都没有，正是「裸」到底。
     * 一旦实参里出现 {@code (} / 引号 / 数字 / 运算符，就当作转发放过。
     */
    private static boolean allBareNames(String args) {
        String body = args == null ? "" : args.trim();
        if (body.isEmpty()) {
            return true;
        }
        for (String arg : body.split(",", -1)) {
            if (!arg.trim().matches("[A-Za-z_$][\\w$]*")) {
                return false;
            }
        }
        return true;
    }

    private static String join(List<String> lines) {
        StringBuilder text = new StringBuilder();
        for (String line : lines) {
            text.append("  ").append(line).append('\n');
        }
        return text.toString();
    }

    private static String read(File file) {
        assertTrue("找不到 " + file.getPath(), file.isFile());
        try {
            byte[] bytes = new byte[(int) file.length()];
            FileInputStream in = new FileInputStream(file);
            try {
                assertEquals("整份读进来", bytes.length, in.read(bytes));
            } finally {
                in.close();
            }
            return new String(bytes, Charset.forName("UTF-8"));
        } catch (Exception e) {
            throw new AssertionError("读取 " + file.getPath() + " 失败", e);
        }
    }
}
