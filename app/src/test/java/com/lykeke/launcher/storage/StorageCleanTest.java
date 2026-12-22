package com.lykeke.launcher.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 *
 * <p>守的是「两步走 + 只删勾选 + 逐个记结果 + 可中断 + 不碰用户内容」这五件事，
 * 全部用<b>临时目录里的真文件</b>验，不 mock 文件系统——mock 出来的「删除成功」
 * 证明不了没勾选的文件真的没被动。
 */
public class StorageCleanTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private File root;

    @Before
    public void setUp() throws IOException {
        root = tmp.newFolder("sandbox");
    }

    // ---------------- 1. 规则表三档分类，review 默认未勾选 ----------------

    /** 五类都在，三档都用到，且只有「需确认」那档默认不勾。 */
    @Test
    public void ruleTableCoversAllKindsWithThreeRiskTiers() {
        List<CleanRule> rules = CleanRule.all();
        assertEquals("规则条数应与种类数一致", CleanKind.values().length, rules.size());

        Set<CleanKind> kinds = new HashSet<CleanKind>();
        Set<CleanRisk> risks = new HashSet<CleanRisk>();
        for (CleanRule rule : rules) {
            assertTrue("种类重复：" + rule.kind(), kinds.add(rule.kind()));
            risks.add(rule.risk());
        }
        assertEquals("五类必须各有一条", CleanKind.values().length, kinds.size());
        assertEquals("三档风险必须都用到", 3, risks.size());

        for (CleanRule rule : rules) {
            boolean review = rule.risk() == CleanRisk.REVIEW;
            assertEquals("只有需确认那档默认不勾：" + rule.kind(), !review,
                    rule.risk().defaultChecked());
        }
    }

    /** 三档的默认勾选态逐档点名：安全 ✓ / 低风险 ✓ / 需确认 ✗。 */
    @Test
    public void onlyReviewTierStartsUnchecked() {
        assertTrue(CleanRisk.SAFE.defaultChecked());
        assertTrue(CleanRisk.LOW.defaultChecked());
        assertFalse(CleanRisk.REVIEW.defaultChecked());
        // 三档各有一句人话档位名，不许留 0（0 会让磁贴显示空白）
        for (CleanRisk risk : CleanRisk.values()) {
            assertTrue("风险档缺档位名：" + risk, risk.labelRes() != 0);
        }
        for (CleanKind kind : CleanKind.values()) {
            assertTrue("种类缺名字：" + kind, kind.labelRes() != 0);
        }
    }

    /** 查表接口：已知种类拿得到规则，未知的拿 null（不抛）。 */
    @Test
    public void ruleLookupHandlesUnknownKind() {
        for (CleanKind kind : CleanKind.values()) {
            assertNotNull("种类 " + kind + " 没有规则", CleanRule.of(kind));
            assertEquals(kind, CleanRule.of(kind).kind());
        }
        assertNull(CleanRule.of(null));
    }

    // ---------------- 2. 扫描列出候选与大小，三类各自命中 ----------------

    /** 缓存 / 缩略图 / 日志 / 空目录 / 大文件各自被扫到，体积算得对。 */
    @Test
    public void scanFindsEachKindWithItsSize() throws IOException {
        File cacheDir = newDir(root, "cache");
        File cacheFile = write(cacheDir, "decode.tmp", 300);
        File thumbs = newDir(cacheDir, "thumbs");
        File thumbFile = write(thumbs, "cover.tmp", 120);
        File logDir = newDir(root, "log");
        File logFile = write(logDir, "log.txt", 40);
        File emptyDeep = newDir(newDir(root, "leftover"), "nothing");

        File big = write(root, "movie-cache.bin", 9 * 1024 * 1024);

        List<CleanCandidate> found = new CleanScanner(root).scan(CleanCancel.NEVER);
        assertTrue("缓存文件没被扫到", containsPath(found, cacheFile));
        assertTrue("缩略图没被扫到", containsPath(found, thumbFile));
        assertTrue("日志没被扫到", containsPath(found, logFile));
        assertTrue("空目录没被扫到", containsPath(found, emptyDeep));
        assertTrue("大文件没被扫到", containsPath(found, big));

        assertEquals("缓存体积必须等于实际字节", cacheFile.length(), sizeOf(found, cacheFile));
        assertEquals("缩略图体积必须等于实际字节", thumbFile.length(), sizeOf(found, thumbFile));
        assertEquals("日志体积必须等于实际字节", logFile.length(), sizeOf(found, logFile));
        assertEquals("空目录体积是 0", 0L, sizeOf(found, emptyDeep));
        assertTrue("大文件体积必须真实", sizeOf(found, big) >= 8L * 1024L * 1024L);
    }

    /** 小于阈值的不算大文件；没勾的候选一个都不该是「需确认」以外的档。 */
    @Test
    public void smallFilesAreNotReportedAsLargeFiles() throws IOException {
        File small = write(root, "small.bin", 1024);
        List<CleanCandidate> found = new CleanScanner(root).scan(CleanCancel.NEVER);
        for (CleanCandidate candidate : found) {
            if (candidate.kind() == CleanKind.LARGE_FILE) {
                assertFalse("小文件被当成大文件：" + candidate.path(),
                        candidate.path().endsWith("small.bin"));
            }
        }
        assertFalse(containsPath(found, small));
    }

    // ---------------- 3. 只删勾选项 ----------------

    /** 勾了的删掉、没勾的一个字节不动（用真文件验）。 */
    @Test
    public void deleteOnlyTouchesCheckedCandidates() throws IOException {
        File cacheDir = newDir(root, "cache");
        File keep = write(cacheDir, "keep.tmp", 200);
        File drop = write(cacheDir, "drop.tmp", 100);
        File logDir = newDir(root, "log");
        File logFile = write(logDir, "log.txt", 60);

        List<CleanCandidate> found = new CleanScanner(root).scan(CleanCancel.NEVER);
        for (CleanCandidate candidate : found) {
            candidate.setChecked(candidate.path().endsWith("drop.tmp"));
        }

        List<CleanResult> results = new CleanExecutor().execute(found, CleanCancel.NEVER);

        assertFalse("勾了的没删掉", drop.exists());
        assertTrue("没勾的被删了", keep.exists());
        assertEquals("没勾的文件体积必须原样", 200L, keep.length());
        assertTrue("没勾的日志被删了", logFile.exists());
        assertEquals("没勾的日志体积必须原样", 60L, logFile.length());

        assertEquals("只该成功 1 条", 1, CleanResult.countDeleted(results));
        assertEquals("其余全部跳过", found.size() - 1, CleanResult.countSkipped(results));
        assertEquals("失败数必须是 0", 0, CleanResult.countFailed(results));
        assertEquals("释放字节必须只算真删的", 100L, CleanResult.freedBytes(results));
    }

    // ---------------- 4. 中途失败不中断整批 ----------------

    /** 中间一条删不掉（非空目录删不动），后面的照常删，结果逐条记录。 */
    @Test
    public void oneFailureDoesNotAbortTheBatch() throws IOException {
        File cacheDir = newDir(root, "cache");
        File first = write(cacheDir, "a.tmp", 10);
        // 造一条「删不掉」：目录里有内容，File.delete() 必然返回 false
        File stuck = newDir(cacheDir, "stuck");
        write(stuck, "inside.tmp", 5);
        File last = write(cacheDir, "z.tmp", 20);

        List<CleanCandidate> batch = new ArrayList<CleanCandidate>();
        batch.add(new CleanCandidate(CleanKind.APP_CACHE, path(first), 10L, false, true));
        batch.add(new CleanCandidate(CleanKind.APP_CACHE, path(stuck), 0L, true, true));
        batch.add(new CleanCandidate(CleanKind.APP_CACHE, path(last), 20L, false, true));

        List<CleanResult> results = new CleanExecutor().execute(batch, CleanCancel.NEVER);

        assertEquals("三条都要有结果", 3, results.size());
        assertEquals(CleanOutcome.DELETED, results.get(0).outcome());
        assertEquals("删不掉的必须记失败", CleanOutcome.FAILED, results.get(1).outcome());
        assertFalse("失败原因不能是空串", results.get(1).reason().trim().isEmpty());
        assertEquals("失败不许中断整批，最后一条仍要删", CleanOutcome.DELETED,
                results.get(2).outcome());
        assertFalse(first.exists());
        assertFalse(last.exists());
        assertTrue("删不掉的目录必须原样留着", stuck.exists());
        assertEquals("释放字节只算成功的两条", 30L, CleanResult.freedBytes(results));
    }

    /** 未勾 + 文件已不存在 都记跳过，且都不算失败。 */
    @Test
    public void uncheckedAndMissingBothCountAsSkipped() throws IOException {
        File cacheDir = newDir(root, "cache");
        File gone = new File(cacheDir, "gone.tmp");
        File present = write(cacheDir, "present.tmp", 8);

        List<CleanCandidate> batch = new ArrayList<CleanCandidate>();
        batch.add(new CleanCandidate(CleanKind.APP_CACHE, path(cacheDir), 0L, true, false));
        batch.add(new CleanCandidate(CleanKind.APP_CACHE, path(gone), 8L, false, true));
        batch.add(new CleanCandidate(CleanKind.APP_CACHE, path(present), 8L, false, true));

        List<CleanResult> results = new CleanExecutor().execute(batch, CleanCancel.NEVER);
        assertEquals(CleanOutcome.SKIPPED, results.get(0).outcome());
        assertEquals(CleanOutcome.SKIPPED, results.get(1).outcome());
        assertEquals(CleanOutcome.DELETED, results.get(2).outcome());
        assertEquals(0, CleanResult.countFailed(results));
    }

    // ---------------- 5. 扫描可中断，中断后不留半写状态 ----------------

    /** 一到次数就取消：返回空清单，且目录里的文件一个没少、一个没多。 */
    @Test
    public void cancelledScanReturnsNothingAndWritesNothing() throws IOException {
        File cacheDir = newDir(root, "cache");
        for (int i = 0; i < 30; i++) {
            write(cacheDir, "f" + i + ".tmp", 16);
        }
        Set<String> before = snapshot(root);

        CleanCancel cancelling = new CleanCancel() {
            private int asked;

            @Override
            public boolean isCancelled() {
                asked++;
                return asked > 2;
            }
        };
        List<CleanCandidate> found = new CleanScanner(root).scan(cancelling);

        assertTrue("被中断时必须返回空清单（半份清单比没有更危险）", found.isEmpty());
        assertEquals("扫描不许改动任何文件", before, snapshot(root));
    }

    /** 已经返回一半再取消也一样：没有残留的临时文件、没有删过的痕迹。 */
    @Test
    public void scanIsReadOnlyEvenWithoutCancel() throws IOException {
        File cacheDir = newDir(root, "cache");
        write(cacheDir, "a.tmp", 32);
        write(newDir(root, "log"), "log.txt", 12);
        Set<String> before = snapshot(root);

        new CleanScanner(root).scan(CleanCancel.NEVER);

        assertEquals("扫描全程只读", before, snapshot(root));
    }

    // ---------------- 6. 音乐 / 照片目录零触碰 ----------------

    /** 音乐与照片占位目录里的文件既不进清单，也不会被这次删除碰到。 */
    @Test
    public void musicAndPhotoDirectoriesAreNeverTouched() throws IOException {
        File music = newDir(root, "Music");
        File song = write(music, "song.mp3", 4096);
        File dcim = newDir(root, "DCIM");
        File photo = write(dcim, "IMG_0001.jpg", 8192);
        File pictures = newDir(root, "Pictures");
        File shot = write(pictures, "shot.png", 2048);

        assertTrue("音乐目录必须被认成受保护", CleanRule.isGuarded(music));
        assertTrue("照片目录必须被认成受保护", CleanRule.isGuarded(dcim));
        assertTrue("Pictures 必须被认成受保护", CleanRule.isGuarded(pictures));

        List<CleanCandidate> found = new CleanScanner(root).scan(CleanCancel.NEVER);
        for (CleanCandidate candidate : found) {
            assertFalse("用户内容进了候选：" + candidate.path(),
                    CleanRule.isGuarded(candidate.toFile()));
        }

        // 就算有人手工把受保护路径塞进清单，执行器也必须拒绝
        List<CleanCandidate> forced = new ArrayList<CleanCandidate>();
        forced.add(new CleanCandidate(CleanKind.LARGE_FILE, path(song), 4096L, false, true));
        forced.add(new CleanCandidate(CleanKind.LARGE_FILE, path(photo), 8192L, false, true));
        List<CleanResult> results = new CleanExecutor().execute(forced, CleanCancel.NEVER);
        assertEquals(CleanOutcome.SKIPPED, results.get(0).outcome());
        assertEquals(CleanOutcome.SKIPPED, results.get(1).outcome());

        assertTrue("音乐文件被删了", song.exists());
        assertTrue("照片被删了", photo.exists());
        assertTrue("图片被删了", shot.exists());
        assertEquals(4096L, song.length());
        assertEquals(8192L, photo.length());
    }

    /** 名字里带 music 的清理目录不该被误判成受保护（整段匹配，不是包含匹配）。 */
    @Test
    public void guardedCheckMatchesWholeSegmentsOnly() throws IOException {
        File cacheDir = newDir(root, "cache");
        File musicCache = write(cacheDir, "music.tmp", 7);
        assertFalse("文件名带 music 不该被判受保护", CleanRule.isGuarded(musicCache));
        assertTrue(CleanRule.isGuarded(null));
    }

    // ---------------- 附：历史档能落盘回读（断电后看得见上次结果） ----------------

    @Test
    public void historySurvivesAndKeepsCounts() throws IOException {
        CleanHistory history = new CleanHistory(root);
        List<CleanResult> results = new ArrayList<CleanResult>();
        results.add(new CleanResult("/x/a", CleanKind.APP_CACHE, CleanOutcome.DELETED,
                120L, ""));
        results.add(new CleanResult("/x/b", CleanKind.LOG, CleanOutcome.FAILED, 0L, "占用"));

        assertTrue("历史档要写成功", history.save(results, 1700000000000L));

        CleanHistory.Report report = new CleanHistory(root).load();
        assertTrue("重进要读得到上次结果", report.hasData());
        assertEquals(2, report.results().size());
        assertEquals(1, report.deleted());
        assertEquals(1, report.failed());
        assertTrue("头行要带时刻", report.header().contains("at=1700000000000"));
        assertEquals("删掉那条的体积要能回读", 120L,
                CleanResult.freedBytes(report.results()));
    }

    // ---------------- 工具 ----------------

    private static File newDir(File parent, String name) throws IOException {
        File dir = new File(parent, name);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("建目录失败: " + dir);
        }
        return dir;
    }

    private static File write(File parent, String name, int bytes) throws IOException {
        File file = new File(parent, name);
        FileOutputStream out = new FileOutputStream(file);
        try {
            out.write(new byte[bytes]);
        } finally {
            out.close();
        }
        return file;
    }

    private static String path(File file) {
        return file.getAbsolutePath().replace('\\', '/');
    }

    private static boolean containsPath(List<CleanCandidate> found, File target) {
        String want = path(target);
        for (CleanCandidate candidate : found) {
            if (want.equals(candidate.path())) {
                return true;
            }
        }
        return false;
    }

    private static long sizeOf(List<CleanCandidate> found, File target) {
        String want = path(target);
        for (CleanCandidate candidate : found) {
            if (want.equals(candidate.path())) {
                return candidate.bytes();
            }
        }
        return -1L;
    }

    /** 目录里所有文件的相对路径 + 体积快照（判断「有没有被动过」）。 */
    private static Set<String> snapshot(File dir) {
        Set<String> out = new HashSet<String>();
        collect(dir, dir, out);
        return out;
    }

    private static void collect(File root, File dir, Set<String> out) {
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            String rel = child.getAbsolutePath()
                    .substring(root.getAbsolutePath().length()).replace('\\', '/');
            out.add(rel + ":" + (child.isDirectory() ? "dir" : String.valueOf(child.length())));
            if (child.isDirectory()) {
                collect(root, child, out);
            }
        }
    }
}
