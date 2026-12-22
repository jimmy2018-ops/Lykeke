package com.lykeke.launcher.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
 * <p>这是本页唯一<b>不可逆地毁掉用户数据</b>的动作，所以三条性质必须逐格钉死：
 * <ol>
 *   <li>只删外面传进来的那几个（不按名字重扫、不通配）；</li>
 *   <li>只删文件、不删目录（用户勾的是一个 {@code .apk}，不是整个文件夹）；</li>
 *   <li>逐条记结果，一条失败不牵连其余（车机上删到一半断电是常态）。</li>
 * </ol>
 * 全部用<b>临时目录里的真文件</b>验——mock 出来的「删除成功」证明不了别的文件真的还在。
 */
public class ApkDeleteTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    // ---------------- 1. 删掉传进来的，别的文件不碰 ----------------

    @Test
    public void deletesOnlyTheGivenFiles() throws IOException {
        File root = tmp.newFolder("download");
        File target = touch(root, "gone.apk");
        File bystander = touch(root, "keep.apk");

        List<ApkDelete.Result> results = ApkDelete.delete(files(target));

        assertEquals(1, results.size());
        assertEquals(ApkDelete.DELETED, results.get(0).outcome());
        assertFalse("传进来的那个没了", target.exists());
        assertTrue("没传进来的那个一个字节都没动", bystander.exists());
    }

    // ---------------- 2. 目录一律不删 ----------------

    @Test
    public void directoryIsNeverDeleted() throws IOException {
        File root = tmp.newFolder("download");
        File dir = new File(root, "somedir.apk");
        assertTrue(dir.mkdirs());
        touch(dir, "inner.apk");

        List<ApkDelete.Result> results = ApkDelete.delete(files(dir));

        assertEquals("目录判失败，不递归删", ApkDelete.FAILED, results.get(0).outcome());
        assertTrue("目录还在", dir.isDirectory());
        assertTrue("目录里的文件也还在", new File(dir, "inner.apk").exists());
    }

    // ---------------- 3. 已经不在了 → GONE，不算失败 ----------------

    @Test
    public void alreadyMissingFileIsGoneNotFailed() {
        List<ApkDelete.Result> results = ApkDelete.delete(
                files(new File(tmp.getRoot(), "从来就不存在.apk")));

        assertEquals("上次已删 / 被别人删了都不该报警", ApkDelete.GONE,
                results.get(0).outcome());
    }

    // ---------------- 4. 一条失败不牵连其余 ----------------

    @Test
    public void oneFailureDoesNotAbortTheBatch() throws IOException {
        File root = tmp.newFolder("download");
        File first = touch(root, "1.apk");
        File missing = new File(root, "2-missing.apk");
        File third = touch(root, "3.apk");

        List<ApkDelete.Result> results = ApkDelete.delete(files(first, missing, third));

        assertEquals("三条都有结果", 3, results.size());
        assertEquals(ApkDelete.DELETED, results.get(0).outcome());
        assertEquals(ApkDelete.GONE, results.get(1).outcome());
        assertEquals("第三条照样删了", ApkDelete.DELETED, results.get(2).outcome());
        assertFalse(first.exists());
        assertFalse(third.exists());
    }

    // ---------------- 5. 计数与字节数 ----------------

    @Test
    public void countsAndBytesMatchTheBatch() throws IOException {
        File root = tmp.newFolder("download");
        File one = touch(root, "1.apk", 100);
        File two = touch(root, "2.apk", 200);

        long bytes = ApkDelete.bytesOf(files(one, two));
        List<ApkDelete.Result> results = ApkDelete.delete(files(one, two));

        assertEquals("删前统计的字节数", 300L, bytes);
        assertEquals(2, ApkDelete.count(results, ApkDelete.DELETED));
        assertEquals(0, ApkDelete.count(results, ApkDelete.FAILED));
        assertEquals("删完再统计是 0（文件已经没了）", 0L, ApkDelete.bytesOf(files(one, two)));
    }

    // ---------------- 6. 空批次 / null 不抛 ----------------

    @Test
    public void emptyBatchReturnsEmptyList() {
        assertEquals(0, ApkDelete.delete(null).size());
        assertEquals(0, ApkDelete.delete(new ArrayList<File>()).size());
        assertEquals(0L, ApkDelete.bytesOf(null));
        assertEquals(0, ApkDelete.count(null, ApkDelete.DELETED));
    }

    // ---------------- 工具 ----------------

    private static List<File> files(File... items) {
        return new ArrayList<File>(Arrays.asList(items));
    }

    private static File touch(File dir, String name) throws IOException {
        return touch(dir, name, 4);
    }

    private static File touch(File dir, String name, int bytes) throws IOException {
        File file = new File(dir, name);
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(new byte[bytes]);
        } finally {
            out.close();
        }
        return file;
    }
}
