package com.lykeke.launcher.test;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * 测试夹具路径守卫：<b>单测源码不许引用被 .gitignore 排除的目录</b>。
 *
 * {@code SoftGlassSchemeDualTierTest} 与 {@code TextContrastTest} 各有一条防呆用例，
 * 运行时去读 <b>实测脚本</b>来核对硬编码的数字（蒙层 alpha、壁纸亮度）。
 * 那两个脚本当时放在本工程一个被 {@code .gitignore} 排除的临时工作目录下，
 * {@code git ls-files} 里一条都没有。
 *
 * <p>于是仓库在<b>干净克隆里永远有两个红灯</b>：主工作区因为本地留着那个目录而全绿，
 * 别人 {@code git clone} 下来一跑就是
 * {@code NoSuchFileException} / {@code AssertionError}。开源出去等于「clone 下来跑测试就是红的」，
 * 而本地完全看不出来——这正是最该用守卫钉住的一类缺陷。
 *
 * <p><b>为什么用「读源码做静态守卫」而不是断言某几个文件存在</b>：
 * 缺陷的形态是「某个测试引用了不该引用的路径」，不是「某两个文件不在」。
 * 逐个钉文件只能挡住已知的两处，下次再有人往测试里写一个被忽略的路径照样溜过去。
 * 所以这里扫全量测试源码，把整类形态一次钉死（同 {@code AmapBridgeStopListeningGuardTest}
 * 读源码钉调用点的做法）。
 *
 * <p><b>本类自身必须排除</b>：要搜这串字符，就得在源码里写出这串字符。
 * 因此扫描时跳过 {@link #SELF}，并另行断言「扫到的文件数足够多」——
 * 否则目录写错、扫了 0 个文件，这个守卫会静默全绿。
 *
 * <p><b>变异验证过</b>：往任一测试里临时加一句含这串字符的注释，本类立刻变红并报出「文件:行号」；
 * 还原后全绿。没有这一步就不算守卫——只写断言、不验它会红，等于没写。
 */
public class TestFixturePathGuardTest {

    /** 测试源码根（相对仓库根）。 */
    private static final String TEST_ROOT = "app/src/test";

    /** 禁止出现在测试源码里的目录名（被 .gitignore 排除，干净克隆里不存在）。 */
    private static final String FORBIDDEN = ".gbtmp";

    /** 本类文件名：搜索串必须在自己的源码里出现，故扫描时跳过自己。 */
    private static final String SELF = "TestFixturePathGuardTest.java";

    /**
     * 扫到的测试源文件数下限。
     *
     * <p>取 300 而不是精确值：新增测试文件不该让守卫红，但目录写错（扫到 0 个、
     * 或只扫到一个子包）必须红。当前实际约 558 个。
     */
    private static final int MIN_SCANNED_FILES = 300;

    @Test
    public void noTestSourceReferencesTheIgnoredScratchDirectory() {
        List<File> files = new ArrayList<File>();
        collect(new File(repoRoot(), TEST_ROOT), files);
        assertTrue("只扫到 " + files.size() + " 个测试源文件（下限 " + MIN_SCANNED_FILES
                + "），守卫扫错了目录，这条断言等于没跑", files.size() >= MIN_SCANNED_FILES);

        List<String> offenders = new ArrayList<String>();
        for (File file : files) {
            if (SELF.equals(file.getName())) {
                continue;
            }
            collectHits(file, read(file), offenders);
        }
        assertTrue("测试源码不得引用 " + FORBIDDEN + "/ —— 该目录被 .gitignore 排除，"
                + "干净克隆里不存在，引用它的测试在别人机器上必红（主工作区看不出来）。"
                + "实测脚本请放 仓库校验闸门 并从那里读。命中：\n" + join(offenders),
                offenders.isEmpty());
    }

    /** 把 {@code file} 里每一处命中记成「文件名:行号」。 */
    private static void collectHits(File file, String src, List<String> offenders) {
        int at = src.indexOf(FORBIDDEN);
        while (at >= 0) {
            offenders.add(file.getName() + ":" + lineOf(src, at));
            at = src.indexOf(FORBIDDEN, at + FORBIDDEN.length());
        }
    }

    /** 字符偏移 → 1 起始的行号。 */
    private static int lineOf(String src, int offset) {
        int line = 1;
        for (int i = 0; i < offset; i++) {
            if (src.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    private static String join(List<String> parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            out.append("  ").append(part).append('\n');
        }
        return out.toString();
    }

    /** 递归收集 {@code dir} 下全部 {@code .java}。 */
    private static void collect(File dir, List<File> out) {
        File[] entries = dir.listFiles();
        if (entries == null) {
            return;
        }
        for (File entry : entries) {
            if (entry.isDirectory()) {
                collect(entry, out);
            } else if (entry.getName().endsWith(".java")) {
                out.add(entry);
            }
        }
    }

    /** 读一个文本文件（UTF-8）。 */
    private static String read(File file) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), Charset.forName("UTF-8"));
        } catch (IOException e) {
            throw new AssertionError("读 " + file.getName() + " 失败: " + e.getClass().getSimpleName());
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                    // 关不掉不影响断言结果
                }
            }
        }
    }

    /** 仓库根（settings.gradle 所在目录）。单测工作目录是模块目录，不能只看 cwd。 */
    private static File repoRoot() {
        File dir = new File(System.getProperty("user.dir", ".")).getAbsoluteFile();
        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }
        assertTrue("找不到仓库根（settings.gradle 所在目录）", dir != null);
        return dir;
    }
}
