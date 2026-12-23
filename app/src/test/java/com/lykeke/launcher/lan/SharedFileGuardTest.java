package com.lykeke.launcher.lan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

/**
 *
 * <p>派单 §4.0 列的每一条拒绝情况各 1 条用例，外加「正常文件」与「目录」两条正样本。
 * 下载与删除是破坏性动作，这条守卫是它们唯一的把关点：只要有一条拒绝情况漏了，
 * 手机端一句 {@code name=../../foo} 就能读到或删掉收件目录以外的文件。
 *
 * <p>正样本同样重要：过度保守（把合法文件也拒掉）会让下载/删除整体失效，
 * 而失效比出错更难被发现——界面上什么也不报，用户只会以为「这功能不好用」。
 */
public class SharedFileGuardTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File dir;

    private File root() throws IOException {
        if (dir == null) {
            dir = folder.getRoot();
        }
        return dir;
    }

    // ---------------- 正样本 ----------------

    @Test
    public void resolvesAnExistingRegularFile() throws IOException {
        File file = folder.newFile("song.mp3");
        File resolved = SharedFileGuard.resolve(root(), "song.mp3");
        assertNotNull("已存在的普通文件必须能解析出来", resolved);
        assertEquals("解析结果必须指向同一个文件", file.getCanonicalFile(), resolved);
    }

    @Test
    public void resolvesFileNameWithSpacesAndChinese() throws IOException {
        folder.newFile("车载音乐 01.mp3");
        assertNotNull("中文与空格都是合法文件名，不许误拒",
                SharedFileGuard.resolve(root(), "车载音乐 01.mp3"));
    }

    @Test
    public void trimsSurroundingWhitespaceBeforeResolving() throws IOException {
        File file = folder.newFile("song.mp3");
        File resolved = SharedFileGuard.resolve(root(), "  song.mp3\t");
        assertNotNull("前后空白 trim 掉之后就是合法名字，校验与拼路径必须用同一个 trim 后的串",
                resolved);
        assertEquals("解析结果必须指向 trim 后的那个文件，而不是一条带空白的路径",
                file.getCanonicalFile(), resolved);
    }

    // ---------------- 名字形态：一律拒绝 ----------------

    @Test
    public void rejectsNullName() throws IOException {
        assertNull(SharedFileGuard.resolve(root(), null));
    }

    @Test
    public void rejectsEmptyName() throws IOException {
        assertNull(SharedFileGuard.resolve(root(), ""));
    }

    @Test
    public void rejectsBlankName() throws IOException {
        assertNull("全空白等于没传名字", SharedFileGuard.resolve(root(), "   \t "));
    }

    @Test
    public void rejectsCurrentDirectory() throws IOException {
        assertNull("`.` 指向目录本身，不是可下载/可删的文件",
                SharedFileGuard.resolve(root(), "."));
    }

    @Test
    public void rejectsParentDirectory() throws IOException {
        assertNull("`..` 是目录穿越的最短写法", SharedFileGuard.resolve(root(), ".."));
    }

    @Test
    public void rejectsForwardSlash() throws IOException {
        folder.newFile("inner.txt");
        assertNull("含 `/` 说明客户端在指定路径，不是收件目录里的一个名字",
                SharedFileGuard.resolve(root(), "../inner.txt"));
        assertNull(SharedFileGuard.resolve(root(), "a/b.txt"));
    }

    @Test
    public void rejectsBackslash() throws IOException {
        assertNull("Windows 风格分隔符同样不许",
                SharedFileGuard.resolve(root(), "..\\..\\evil.bin"));
    }

    @Test
    public void rejectsControlCharacters() throws IOException {
        assertNull("NUL 截断是经典绕过手法", SharedFileGuard.resolve(root(), "a\u0000b.txt"));
        assertNull("换行会把头部拆成两行", SharedFileGuard.resolve(root(), "a\nb.txt"));
        assertNull(SharedFileGuard.resolve(root(), "a\rb.txt"));
        assertNull(SharedFileGuard.resolve(root(), "a\tb.txt"));
    }

    @Test
    public void rejectsAbsolutePath() throws IOException {
        File outside = folder.newFile("outside.bin");
        assertNull("绝对路径一律拒绝，哪怕它恰好存在",
                SharedFileGuard.resolve(root(), outside.getAbsolutePath()));
        assertNull(SharedFileGuard.resolve(root(), "/etc/passwd"));
    }

    // ---------------- 目标形态：一律拒绝 ----------------

    @Test
    public void rejectsMissingFile() throws IOException {
        assertNull("不存在的文件没有可服务的字节", SharedFileGuard.resolve(root(), "nope.bin"));
    }

    @Test
    public void rejectsDirectoryTarget() throws IOException {
        File sub = folder.newFolder("sub");
        assertNotNull(sub);
        assertNull("目录不能被下载，更不能被 delete() 误删掉",
                SharedFileGuard.resolve(root(), "sub"));
    }

    @Test
    public void rejectsUnfinishedPartFile() throws IOException {
        folder.newFile("half.bin.part");
        assertNull("正在用的 .part 是半成品，不许下载也不许删",
                SharedFileGuard.resolve(root(), "half.bin.part"));
    }

    // ---------------- 收件目录本身不可用 ----------------

    @Test
    public void rejectsNullDirectory() {
        assertNull(SharedFileGuard.resolve(null, "song.mp3"));
    }

    @Test
    public void rejectsNonDirectoryRoot() throws IOException {
        File plain = folder.newFile("plain.txt");
        assertNull("收件目录不是目录，整个服务都不成立",
                SharedFileGuard.resolve(plain, "plain.txt"));
    }

    @Test
    public void rejectsSymlinkEscapingTheDirectory() throws IOException {
        // 收件目录为子目录 inbox：secret 放在收件目录之外（TemporaryFolder 根），
        // 符号链接从 inbox 内指向外部目标，guard 的 canonical 前缀校验必须拒绝。
        File inbox = folder.newFolder("inbox");
        File outside = folder.newFile("secret.txt");
        File link = new File(inbox, "link.txt");
        if (!createSymbolicLink(link, outside)) {
            return;     // 平台不支持建符号链接（无权限）：跳过，不假装测过
        }
        assertNull("符号链接指到目录外必须被 canonical 前缀校验挡住",
                SharedFileGuard.resolve(inbox, "link.txt"));
    }

    // ---------------- 工具 ----------------

    private static boolean createSymbolicLink(File link, File target) {
        try {
            java.nio.file.Files.createSymbolicLink(link.toPath(), target.toPath());
            return true;
        } catch (Exception e) {
            return false;       // 平台不支持或没有建链权限：跳过，不假装测过
        }
    }

    /** 编译期护栏：守卫是纯 Java，不许引 Android。 */
    @Test
    public void guardHasNoAndroidDependency() throws IOException {
        File source = locate("app/src/main/java/com/lykeke/launcher/lan/SharedFileGuard.java");
        String code = new String(java.nio.file.Files.readAllBytes(source.toPath()),
                java.nio.charset.Charset.forName("UTF-8"));
        assertTrue("读到的必须是真源码", code.contains("class SharedFileGuard"));
        assertFalse("SharedFileGuard 必须零 Android import（派单 §2 第 11 条）",
                code.contains("import android."));
    }

    /** 单测工作目录可能是工程根，也可能是 app 模块目录；两处都找一遍。 */
    private static File locate(String relativePath) {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return direct;
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return fromModule;
        }
        throw new IllegalStateException("找不到 " + relativePath
                + "，当前目录 " + new File(".").getAbsolutePath());
    }
}
