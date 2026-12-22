package com.lykeke.launcher.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * {@link FileLogger} 落盘、脱敏、轮转与断电安全的单元测试。
 *
 * <p>测试口径刻意贴车机现场：不调 {@code flush()} 也要能在文件里看到记录（每条都 flush），
 * 目录不存在要能自建，写盘失败不能抛，阈值到了要轮转。
 */
public class FileLoggerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static FileLogger open(File dir) {
        return new FileLogger(dir);
    }

    /** 读文件全文（不依赖 NIO，和老车机的读法保持一致）。 */
    private static String read(File file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        FileInputStream in = new FileInputStream(file);
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        } finally {
            in.close();
        }
        return new String(out.toByteArray(), "UTF-8");
    }

    private static List<String> lines(File file) throws IOException {
        List<String> out = new ArrayList<String>();
        for (String line : read(file).split("\n")) {
            if (!line.trim().isEmpty()) {
                out.add(line);
            }
        }
        return out;
    }

    /** 不调 flush，轮询等文件出现（验证每条日志自己会落盘）。 */
    private static String awaitContent(File file, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (file.exists() && file.length() > 0) {
                String text = read(file);
                if (!text.isEmpty()) {
                    return text;
                }
            }
            Thread.sleep(10);
        }
        return file.exists() ? read(file) : "";
    }

    @Test
    public void writesLevelTagAndMessage() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = open(dir);
        try {
            logger.w("Demo", "hello");
            logger.e("Demo", "boom", new IllegalStateException("x"));
            logger.flush();
            File log = new File(dir, FileLogger.FILE_NAME);
            String text = read(log);
            assertTrue(text, text.contains("W/Demo: hello"));
            assertTrue(text, text.contains("E/Demo: boom"));
            assertTrue(text, text.contains("IllegalStateException"));
        } finally {
            logger.close();
        }
    }

    @Test
    public void recordReachesDiskWithoutExplicitFlush() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = open(dir);
        try {
            logger.w("Demo", "熄火前也要看到这条");
            String text = awaitContent(new File(dir, FileLogger.FILE_NAME), 2000);
            assertTrue(text, text.contains("熄火前也要看到这条"));
        } finally {
            logger.close();
        }
    }

    @Test
    public void createsMissingDirectory() throws Exception {
        File dir = new File(tmp.getRoot(), "a/b/c");
        assertFalse(dir.exists());
        FileLogger logger = open(dir);
        try {
            logger.w("Demo", "自建目录");
            logger.flush();
            assertTrue(dir.isDirectory());
            assertTrue(read(new File(dir, FileLogger.FILE_NAME)).contains("自建目录"));
        } finally {
            logger.close();
        }
    }

    @Test
    public void sanitizeMasksVin() {
        FileLogger logger = open(tmp.getRoot());
        String out = logger.sanitize("VIN LFV2A21K0H4123456 已读取");
        assertFalse(out, out.contains("LFV2A21K0H4123456"));
        assertTrue(out, out.contains("[车架号已脱敏]"));
    }

    @Test
    public void sanitizeMasksCoordinates() {
        FileLogger logger = open(tmp.getRoot());
        String labeled = logger.sanitize("lat=31.2304, lon=121.4737");
        assertFalse(labeled, labeled.contains("31.2304"));
        assertFalse(labeled, labeled.contains("121.4737"));
        assertTrue(labeled, labeled.contains("[坐标已脱敏]"));

        String pair = logger.sanitize("位置 31.230400,121.473700 附近");
        assertFalse(pair, pair.contains("31.230400"));
        assertTrue(pair, pair.contains("[坐标已脱敏]"));
    }

    @Test
    public void sanitizeMasksAccountAndSecrets() {
        FileLogger logger = open(tmp.getRoot());
        String out = logger.sanitize("user=zhangsan token=abc123 pwd=123456");
        assertFalse(out, out.contains("zhangsan"));
        assertFalse(out, out.contains("abc123"));
        assertFalse(out, out.contains("123456"));
        assertTrue(out, out.contains("user=[已脱敏]"));
    }

    @Test
    public void sanitizeMasksPhoneAndEmail() {
        FileLogger logger = open(tmp.getRoot());
        String out = logger.sanitize("联系 13812345678 或 driver@example.com");
        assertFalse(out, out.contains("13812345678"));
        assertFalse(out, out.contains("driver@example.com"));
        assertTrue(out, out.contains("[手机号已脱敏]"));
        assertTrue(out, out.contains("[邮箱已脱敏]"));
    }

    @Test
    public void sanitizeKeepsNormalLogText() {
        FileLogger logger = open(tmp.getRoot());
        String text = "HUD 通道未连接，已回退到本机目录";
        assertEquals(text, logger.sanitize(text));
        assertEquals("", logger.sanitize(null));
        assertEquals("", logger.sanitize(""));
    }

    @Test
    public void sanitizeAppliesToWrittenRecords() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = open(dir);
        try {
            logger.w("Net", "VIN LFV2A21K0H4123456 lat=31.2304");
            logger.flush();
            String text = read(new File(dir, FileLogger.FILE_NAME));
            assertFalse(text, text.contains("LFV2A21K0H4123456"));
            assertFalse(text, text.contains("31.2304"));
        } finally {
            logger.close();
        }
    }

    @Test
    public void overlongRecordIsTruncated() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = open(dir);
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 20000; i++) {
                sb.append('x');
            }
            logger.w("Demo", sb.toString());
            logger.flush();
            File log = new File(dir, FileLogger.FILE_NAME);
            String text = read(log);
            assertTrue(text, text.contains("...(截断)"));
            assertTrue("单条不应超过上限: " + text.length(),
                    text.length() <= LogRecordFormatter.MAX_RECORD_CHARS + 64);
        } finally {
            logger.close();
        }
    }

    @Test
    public void rotatesToOldFileWhenOverThreshold() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = new FileLogger(dir, 512);
        try {
            for (int i = 0; i < 40; i++) {
                logger.w("Rotate", "第 " + i + " 条日志，用来把文件顶过阈值");
            }
            logger.flush();
            File log = new File(dir, FileLogger.FILE_NAME);
            File old = new File(dir, FileLogger.OLD_FILE_NAME);
            assertTrue("应生成旧档", old.isFile());
            assertTrue("旧档应有内容", old.length() > 0);
            assertTrue("当前文件超阈值: " + log.length(), log.length() <= 512);
        } finally {
            logger.close();
        }
    }

    @Test
    public void bytesOfCountsUtf8BytesNotChars() {
        assertEquals(0L, FileLogger.bytesOf(null));
        assertEquals(0L, FileLogger.bytesOf(""));
        assertEquals(3L, FileLogger.bytesOf("中"));
        assertEquals(5L, FileLogger.bytesOf("ab中"));
        // 与真正写盘用的编码保持一致：算出来的字节数必须等于落盘字节数
        String sample = "领克 01 车机日志 ✓";
        assertEquals(sample.getBytes(Charset.forName("UTF-8")).length,
                FileLogger.bytesOf(sample));
    }

    /**
     * 全中文日志按字节口径轮转（回归：字符口径会让 2 MB 阈值实际放到约 6 MB）。
     *
     * <p>中文 UTF-8 一个字 3 字节，按 {@code String.length()} 的字符口径累加会把阈值放大 3 倍。
     * 用例设计成两种口径结论相反：50 条全中文记录合计约 6.1 KB 字节、约 3.1 K 字符，
     * 阈值取 4 KB —— 字节口径必须轮转，字符口径一次都不会轮转。
     *
     * <p>断言同时卡住两头：不能漏转（旧档必须出现），也不能晚转
     * （当前文件与旧档都必须落在字节阈值以内；字符口径下旧档会涨到约 4 K 字符）。
     */
    @Test
    public void rotatesByBytesForChineseRecords() throws Exception {
        File dir = tmp.newFolder("logs");
        long maxBytes = 4096L;
        FileLogger logger = new FileLogger(dir, maxBytes);
        try {
            for (int i = 0; i < 50; i++) {
                logger.w("中文", "第 " + i + " 条全中文日志记录，用来验证轮转按字节而不是按字符计算");
            }
            logger.flush();
            File log = new File(dir, FileLogger.FILE_NAME);
            File old = new File(dir, FileLogger.OLD_FILE_NAME);
            assertTrue("全中文日志应按字节口径轮转出旧档", old.isFile());
            assertTrue("旧档应有内容", old.length() > 0);
            assertTrue("当前文件超出字节阈值: " + log.length() + " > " + maxBytes,
                    log.length() <= maxBytes);
            assertTrue("旧档超出字节阈值: " + old.length() + " > " + maxBytes,
                    old.length() <= maxBytes);
            // 旧档装的是轮转前的一整轮：字节口径下约 1.3 K 字符，字符口径下会到约 4 K 字符
            assertTrue("旧档按字符口径轮转了: " + read(old).length() + " 字符",
                    read(old).length() < maxBytes);
            // 轮转确实是被写满触发的，不是提前空转
            assertTrue("轮转过早，文件没写满: " + (old.length() + log.length()),
                    old.length() + log.length() > maxBytes);
        } finally {
            logger.close();
        }
    }

    @Test
    public void reopensExistingFileAcrossInstances() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger first = open(dir);
        try {
            first.w("Demo", "第一次进程");
            first.flush();
        } finally {
            first.close();
        }
        FileLogger second = open(dir);
        try {
            second.w("Demo", "第二次进程");
            second.flush();
            String text = read(new File(dir, FileLogger.FILE_NAME));
            assertTrue(text, text.contains("第一次进程"));
            assertTrue(text, text.contains("第二次进程"));
        } finally {
            second.close();
        }
    }

    @Test
    public void closeIsIdempotentAndWritesAfterCloseAreDropped() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = open(dir);
        logger.w("Demo", "关之前");
        logger.close();
        long size = new File(dir, FileLogger.FILE_NAME).length();
        logger.w("Demo", "关之后");
        logger.close();
        logger.flush();
        assertEquals(size, new File(dir, FileLogger.FILE_NAME).length());
    }

    @Test
    public void flushAndCloseOnUnusedLoggerDoNotBlock() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = open(dir);
        long start = System.currentTimeMillis();
        logger.flush();
        logger.close();
        assertTrue("空日志器的收尾应立即返回",
                System.currentTimeMillis() - start < 1000);
        assertNotNull(logger.getLogFile());
    }

    @Test
    public void unwritableDirectoryDoesNotThrow() throws Exception {
        // 用一个「父路径是普通文件」的目录，mkdirs 必然失败
        File blocker = tmp.newFile("blocker");
        File dir = new File(blocker, "logs");
        FileLogger logger = new FileLogger(dir);
        try {
            logger.w("Demo", "写不进去也不能崩");
            logger.e("Demo", "同样不能崩", new RuntimeException("x"));
            logger.flush();
        } finally {
            logger.close();
        }
        assertFalse(new File(dir, FileLogger.FILE_NAME).exists());
    }

    @Test
    public void concurrentWritersLoseNothing() throws Exception {
        File dir = tmp.newFolder("logs");
        final FileLogger logger = new FileLogger(dir, 1024 * 1024);
        final int threads = 4;
        final int perThread = 50;
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(threads);
        try {
            for (int t = 0; t < threads; t++) {
                final int id = t;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            start.await();
                            for (int i = 0; i < perThread; i++) {
                                logger.w("T" + id, "line-" + id + "-" + i);
                            }
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                        } finally {
                            done.countDown();
                        }
                    }
                }).start();
            }
            start.countDown();
            assertTrue(done.await(5, TimeUnit.SECONDS));
            logger.flush();
            List<String> all = lines(new File(dir, FileLogger.FILE_NAME));
            assertEquals(threads * perThread, all.size());
        } finally {
            logger.close();
        }
    }

    @Test
    public void recordFormatHasTimestampAndLevel() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = open(dir);
        try {
            logger.w("Tag", "msg");
            logger.flush();
            String line = lines(new File(dir, FileLogger.FILE_NAME)).get(0);
            assertTrue(line, line.matches("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} W/Tag: msg$"));
        } finally {
            logger.close();
        }
    }
}
