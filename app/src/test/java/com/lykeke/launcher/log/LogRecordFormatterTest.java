package com.lykeke.launcher.log;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link LogRecordFormatter} 与 {@link LogSanitizer} 的纯函数单元测试。
 * 不落盘、不依赖 Android，跑得最快，先在这层锁住格式与脱敏口径。
 */
public class LogRecordFormatterTest {

    @Test
    public void formatHasTimestampLevelAndTag() {
        String line = LogRecordFormatter.format("W", "Net", "超时", null);
        assertTrue(line, line.matches("^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3} W/Net: 超时$"));
    }

    @Test
    public void formatAppendsStackOnNewLine() {
        String stack = "java.lang.RuntimeException: x\n\tat A.b(A.java:1)";
        String line = LogRecordFormatter.format("E", "Net", "崩了", stack);
        assertTrue(line, line.contains("E/Net: 崩了\n"));
        assertTrue(line, line.contains("at A.b(A.java:1)"));
    }

    @Test
    public void formatCleansTagAndFallsBackForBlank() {
        assertTrue(LogRecordFormatter.format("W", null, "m", null).endsWith("W/App: m"));
        assertTrue(LogRecordFormatter.format("W", "  ", "m", null).endsWith("W/App: m"));
        String multiline = LogRecordFormatter.format("W", "a\nb", "m", null);
        assertFalse(multiline, multiline.contains("a\nb"));
        assertTrue(multiline, multiline.contains("W/a b: m"));
    }

    @Test
    public void formatTruncatesOverlongRecord() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 9000; i++) {
            sb.append('x');
        }
        String line = LogRecordFormatter.format("W", "T", sb.toString(), null);
        assertTrue(line, line.endsWith("...(截断)"));
        assertTrue(line.length() <= LogRecordFormatter.MAX_RECORD_CHARS + 16);
    }

    @Test
    public void formatHandlesNullMessage() {
        String line = LogRecordFormatter.format("W", "T", null, null);
        assertTrue(line, line.contains("W/T: "));
    }

    @Test
    public void stackOfRendersThrowableAndHandlesNull() {
        assertTrue(LogRecordFormatter.stackOf(new IllegalStateException("boom"))
                .contains("IllegalStateException"));
        assertEquals("", LogRecordFormatter.stackOf(null));
    }

    @Test
    public void sanitizerMasksSensitiveValues() {
        String text = LogSanitizer.sanitize(
                "VIN LFV2A21K0H4123456 user=zhangsan lat=31.2304 13812345678 a@b.com");
        assertFalse(text, text.contains("LFV2A21K0H4123456"));
        assertFalse(text, text.contains("zhangsan"));
        assertFalse(text, text.contains("31.2304"));
        assertFalse(text, text.contains("13812345678"));
        assertFalse(text, text.contains("a@b.com"));
        assertTrue(text, text.contains(LogSanitizer.MASK_VIN));
        assertTrue(text, text.contains(LogSanitizer.MASK_PHONE));
        assertTrue(text, text.contains(LogSanitizer.MASK_EMAIL));
    }

    @Test
    public void sanitizerKeepsPlainTextAndHandlesNull() {
        String plain = "HUD 未连接，已回退到本机目录";
        assertEquals(plain, LogSanitizer.sanitize(plain));
        assertEquals("", LogSanitizer.sanitize(null));
        assertEquals("", LogSanitizer.sanitize(""));
    }
}
