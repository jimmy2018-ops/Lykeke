package com.lykeke.launcher.log;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 日志行拼装（domain 层，纯函数）：时间戳 + 等级 + tag + 正文 + 异常栈，超长截断。
 *
 * <p>单独拆出来的原因：{@link FileLogger} 的职责是「把一行文本安全地写到卡上」，
 * 拼格式是另一件事，混在一起既超行数上限也不好单测。这里只做字符串处理，
 * 不碰文件、不碰 Android API，因此可以在纯 JVM 单测里直接验证。
 */
final class LogRecordFormatter {

    /** 单条记录上限（含异常栈），防止一次异常刷出几十 MB。 */
    static final int MAX_RECORD_CHARS = 4096;

    private static final int TAG_MAX_CHARS = 40;

    private static final int STACK_MAX_CHARS = 4096;

    private static final String TRUNCATED = "...(截断)";

    private static final ThreadLocal<SimpleDateFormat> TIME_FORMAT =
            new ThreadLocal<SimpleDateFormat>() {
                @Override
                protected SimpleDateFormat initialValue() {
                    return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
                }
            };

    private LogRecordFormatter() {
    }

    /**
     * 拼一行记录。
     *
     * @param level 等级字符：W / E
     * @param tag   模块名，null / 空 / 含换行都会被清洗
     * @param msg   正文，已脱敏
     * @param stack 异常栈，已脱敏；无异常传 null
     * @return 单行或多行文本，长度不超过 {@link #MAX_RECORD_CHARS} + {@link #TRUNCATED} 长度
     */
    static String format(String level, String tag, String msg, String stack) {
        StringBuilder sb = new StringBuilder(160);
        sb.append(timestamp()).append(' ').append(level).append('/').append(cleanTag(tag));
        sb.append(": ").append(msg != null ? msg : "");
        if (stack != null) {
            sb.append('\n').append(stack);
        }
        if (sb.length() > MAX_RECORD_CHARS) {
            sb.setLength(MAX_RECORD_CHARS);
            sb.append(TRUNCATED);
        }
        return sb.toString();
    }

    /** 异常栈文本（截断到 {@link #STACK_MAX_CHARS}）。 */
    static String stackOf(Throwable t) {
        if (t == null) {
            return "";
        }
        StringWriter sw = new StringWriter(256);
        PrintWriter pw = new PrintWriter(sw);
        t.printStackTrace(pw);
        pw.flush();
        String stack = sw.toString();
        return stack.length() > STACK_MAX_CHARS
                ? stack.substring(0, STACK_MAX_CHARS) + TRUNCATED : stack;
    }

    private static String timestamp() {
        SimpleDateFormat fmt = TIME_FORMAT.get();
        return fmt != null ? fmt.format(new Date()) : String.valueOf(System.currentTimeMillis());
    }

    /** tag 清洗：空值给 App，换行压成空格，超长截断，保证一条记录不因 tag 炸行。 */
    private static String cleanTag(String tag) {
        if (tag == null || tag.isEmpty()) {
            return "App";
        }
        String oneLine = tag.replace('\n', ' ').replace('\r', ' ').trim();
        if (oneLine.isEmpty()) {
            return "App";
        }
        return oneLine.length() > TAG_MAX_CHARS ? oneLine.substring(0, TAG_MAX_CHARS) : oneLine;
    }
}
