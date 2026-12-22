package com.lykeke.launcher.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * {@link CrashHandler} 崩溃落盘与交还原处理器的单元测试。
 * 崩溃路径不能抛异常、不能吞掉原处理器、不能重复写同一次崩溃。
 */
public class CrashHandlerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** 记录是否被调用，模拟系统默认处理器。 */
    private static final class RecordingHandler implements Thread.UncaughtExceptionHandler {
        int calls;
        Thread thread;
        Throwable error;

        @Override
        public void uncaughtException(Thread t, Throwable e) {
            calls++;
            thread = t;
            error = e;
        }
    }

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

    @Test
    public void describeCarriesThreadAndType() {
        String text = CrashHandler.describe(Thread.currentThread(), new IllegalStateException("磁盘满"));
        assertTrue(text, text.contains(Thread.currentThread().getName()));
        assertTrue(text, text.contains("IllegalStateException"));
        assertTrue(text, text.contains("磁盘满"));
    }

    @Test
    public void describeHandlesNullsAndLongMessages() {
        assertNotNull(CrashHandler.describe(null, null));
        assertNotNull(CrashHandler.describe(null, new RuntimeException()));

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            sb.append('e');
        }
        String text = CrashHandler.describe(Thread.currentThread(), new RuntimeException(sb.toString()));
        assertTrue(text, text.contains("...(截断)"));
    }

    @Test
    public void crashIsWrittenThenHandedOff() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = new FileLogger(dir);
        RecordingHandler previous = new RecordingHandler();
        CrashHandler handler = new CrashHandler(logger, previous);

        IllegalStateException crash = new IllegalStateException("VIN LFV2A21K0H4123456 读失败");
        handler.uncaughtException(Thread.currentThread(), crash);

        assertEquals(1, previous.calls);
        assertSame(crash, previous.error);

        String text = read(new File(dir, FileLogger.FILE_NAME));
        assertTrue(text, text.contains("E/" + CrashHandler.TAG));
        assertTrue(text, text.contains("IllegalStateException"));
        assertTrue(text, text.contains("CrashHandlerTest"));
        assertFalse("崩溃日志也要脱敏", text.contains("LFV2A21K0H4123456"));
    }

    @Test
    public void secondCrashDoesNotDuplicateRecord() throws Exception {
        File dir = tmp.newFolder("logs");
        FileLogger logger = new FileLogger(dir);
        RecordingHandler previous = new RecordingHandler();
        CrashHandler handler = new CrashHandler(logger, previous);

        handler.uncaughtException(Thread.currentThread(), new IllegalStateException("第一次"));
        handler.uncaughtException(Thread.currentThread(), new IllegalStateException("第二次"));

        assertEquals("原处理器每次都要被调用", 2, previous.calls);
        String text = read(new File(dir, FileLogger.FILE_NAME));
        assertTrue(text, text.contains("第一次"));
        assertFalse("同一次崩溃只写一条", text.contains("第二次"));
    }

    @Test
    public void nullLoggerStillHandsOff() {
        RecordingHandler previous = new RecordingHandler();
        CrashHandler handler = new CrashHandler(null, previous);
        handler.uncaughtException(Thread.currentThread(), new RuntimeException("无日志器"));
        assertEquals(1, previous.calls);
    }

    @Test
    public void brokenLoggerDoesNotSwallowHandOff() {
        ILogger broken = new ILogger() {
            @Override
            public void w(String tag, String msg) {
                throw new IllegalStateException("写不了");
            }

            @Override
            public void w(String tag, String msg, Throwable t) {
                throw new IllegalStateException("写不了");
            }

            @Override
            public void e(String tag, String msg, Throwable t) {
                throw new IllegalStateException("写不了");
            }

            @Override
            public void flush() {
                throw new IllegalStateException("写不了");
            }

            @Override
            public void close() {
                throw new IllegalStateException("写不了");
            }
        };
        RecordingHandler previous = new RecordingHandler();
        CrashHandler handler = new CrashHandler(broken, previous);
        handler.uncaughtException(Thread.currentThread(), new RuntimeException("日志器坏了"));
        assertEquals(1, previous.calls);
    }
}
