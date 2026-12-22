package com.lykeke.launcher.loggate;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 一行 `logcat -v threadtime` 的解析结果。
 *
 * <p>把「谁打的」和「打了什么」拆开，是因为崩溃判定必须只看消息体：日志级别字母里有 D/E，
 * 标签里有 AndroidRuntime，直接对整行做关键字匹配会把普通 E 级日志也算成崩溃。
 * 解析失败时 {@link #parse(String)} 返回 null，调用方按整行兜底。</p>
 */
final class ThreadTimeLine {

    private static final Pattern FORMAT = Pattern.compile(
            "^(\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d{3})\\s+(\\d+)\\s+(\\d+)\\s+([VDIWEFAS])\\s+(.+?)\\s*:\\s?(.*)$");

    final String prefix;
    final String pid;
    final String tid;
    final String tag;
    final String message;

    private ThreadTimeLine(String prefix, String pid, String tid, String tag, String message) {
        this.prefix = prefix;
        this.pid = pid;
        this.tid = tid;
        this.tag = tag;
        this.message = message;
    }

    static ThreadTimeLine parse(String line) {
        if (line == null) {
            return null;
        }
        Matcher matcher = FORMAT.matcher(line.trim());
        if (!matcher.matches()) {
            return null;
        }
        return new ThreadTimeLine(matcher.group(1), matcher.group(2), matcher.group(3),
                matcher.group(5).trim(), matcher.group(6));
    }

    /** 同进程同标签：崩溃转储的后续行（含堆栈）都是这个形态。 */
    boolean sameSourceAs(ThreadTimeLine other) {
        return other != null && pid.equals(other.pid) && tag.equals(other.tag);
    }
}
