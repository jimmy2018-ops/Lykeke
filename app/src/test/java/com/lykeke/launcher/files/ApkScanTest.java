package com.lykeke.launcher.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 *
 * <p>守的是「只扫一层 / 只收 .apk / 去重 / 解析失败也进清单 / 目录不可读照样返回空表」
 * 这五件事，全部用<b>临时目录里的真文件</b>验——mock 出来的「扫到了」证明不了
 * 递归到底停没停。
 */
public class ApkScanTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 一份假的版本探针：按文件名给结果，不解析任何真 APK。 */
    private static final class FakeProbe implements ArchiveProbe {

        String versionName = "1.2.3";
        long versionCode = 45L;
        final List<String> asked = new ArrayList<String>();

        @Override
        public Version probe(File apk) {
            asked.add(apk.getName());
            if (apk.getName().contains("broken")) {
                return Version.UNKNOWN;
            }
            return new Version("com.example.app", versionName, versionCode);
        }
    }

    // ---------------- 1. 只收 .apk，且大小写不敏感 ----------------

    @Test
    public void onlyApkFilesAreCollected() throws IOException {
        File root = tmp.newFolder("download");
        touch(root, "a.apk");
        touch(root, "B.APK");
        touch(root, "c.apk.zip");
        touch(root, "readme.txt");
        touch(root, "apk");
        touch(root, ".apk");

        ApkScanner scanner = new ApkScanner(new FakeProbe());
        List<ApkEntry> found = scanner.scan(single(root));

        assertEquals("只认 a.apk 与 B.APK 两个", 2, found.size());
        assertTrue(containsName(found, "a.apk"));
        assertTrue(containsName(found, "B.APK"));
        assertFalse("c.apk.zip 不是安装包", containsName(found, "c.apk.zip"));
        assertFalse("空扩展名不算", containsName(found, ".apk"));
    }

    // ---------------- 2. 只扫一层，不进子目录 ----------------

    @Test
    public void doesNotRecurseIntoSubdirectories() throws IOException {
        File root = tmp.newFolder("download");
        touch(root, "top.apk");
        File nested = new File(root, "sub");
        assertTrue(nested.mkdirs());
        touch(nested, "deep.apk");

        List<ApkEntry> found = new ApkScanner(new FakeProbe()).scan(single(root));

        assertEquals("子目录里的包不该被扫到", 1, found.size());
        assertTrue(containsName(found, "top.apk"));
        assertFalse("递归就会扫到 deep.apk", containsName(found, "deep.apk"));
    }

    // ---------------- 3. 多根去重（同一物理路径只出现一次） ----------------

    @Test
    public void duplicateRootsAreCollapsedByPath() throws IOException {
        File root = tmp.newFolder("download");
        touch(root, "x.apk");

        List<File> roots = new ArrayList<File>();
        roots.add(root);
        roots.add(root);
        roots.add(new File(root.getAbsolutePath()));
        List<ApkEntry> found = new ApkScanner(new FakeProbe()).scan(roots);

        assertEquals("同一个目录传三次也只收一个条目", 1, found.size());
    }

    // ---------------- 4. 解析失败照样进清单，版本标「读不到」 ----------------

    @Test
    public void unparseableArchiveStillAppearsWithUnknownVersion() throws IOException {
        File root = tmp.newFolder("download");
        touch(root, "broken.apk");

        List<ApkEntry> found = new ApkScanner(new FakeProbe()).scan(single(root));

        assertEquals("解析失败也要列出来，不能静默丢掉", 1, found.size());
        ApkEntry entry = found.get(0);
        assertFalse("版本读不到", entry.versionKnown());
        assertEquals("", entry.versionLabel());
    }

    // ---------------- 5. 不可读 / 不存在的根不崩 ----------------

    @Test
    public void missingOrUnreadableRootsAreSkippedQuietly() {
        ApkScanner scanner = new ApkScanner(new FakeProbe());
        List<File> roots = new ArrayList<File>();
        roots.add(null);
        roots.add(new File(tmp.getRoot(), "根本不存在"));
        assertEquals(0, scanner.scan(roots).size());
        assertEquals("null 入参返回空表，不抛", 0, scanner.scan(null).size());
    }

    // ---------------- 6. 探针为 null 时仍能列文件 ----------------

    @Test
    public void nullProbeStillListsFiles() throws IOException {
        File root = tmp.newFolder("download");
        touch(root, "y.apk");

        List<ApkEntry> found = new ApkScanner(null).scan(single(root));

        assertEquals(1, found.size());
        assertFalse("没有探针就没有版本", found.get(0).versionKnown());
    }

    // ---------------- 扩展名判定是纯函数 ----------------

    @Test
    public void isApkNameEdgeCases() {
        assertTrue(ApkScanner.isApkName("a.apk"));
        assertTrue(ApkScanner.isApkName("A.APK"));
        assertTrue("中间有 apk 不影响", ApkScanner.isApkName("my.apk.file.apk"));
        assertFalse(ApkScanner.isApkName("a.apk.zip"));
        assertFalse(ApkScanner.isApkName(".apk"));
        assertFalse(ApkScanner.isApkName("apk"));
        assertFalse(ApkScanner.isApkName(""));
        assertFalse(ApkScanner.isApkName(null));
    }

    // ---------------- 版本标签拼法 ----------------

    @Test
    public void versionLabelPicksOnlyWhatIsKnown() {
        assertEquals("v1.2.3 (45)", entry("a", "1.2.3", 45L).versionLabel());
        assertEquals("v1.2.3", entry("a", "1.2.3", 0L).versionLabel());
        assertEquals("(45)", entry("a", "", 45L).versionLabel());
        assertEquals("", entry("a", "", 0L).versionLabel());
        assertNull("空路径没有文件", entry("", "1.0", 1L).file());
    }

    // ---------------- 工具 ----------------

    private static List<File> single(File root) {
        return new ArrayList<File>(Arrays.asList(root));
    }

    private static File touch(File dir, String name) throws IOException {
        File file = new File(dir, name);
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(new byte[]{'P', 'K', 3, 4});
        } finally {
            out.close();
        }
        return file;
    }

    private static boolean containsName(List<ApkEntry> entries, String name) {
        for (ApkEntry entry : entries) {
            if (entry.name().equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static ApkEntry entry(String path, String versionName, long versionCode) {
        return new ApkEntry(path, "x.apk", 1024L, 0L, "com.example.app", versionName, versionCode);
    }
}
