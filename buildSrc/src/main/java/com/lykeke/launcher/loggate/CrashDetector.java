package com.lykeke.launcher.loggate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 崩溃识别：在采集到的日志行里找 FATAL / CRASH / ANR / Exception，命中即附上对应堆栈。
 *
 * <p>判定只看「标签 + 消息体」——先用 {@link ThreadTimeLine} 剥掉时间戳 / pid / 级别，
 * 再套关键词。原因很实在：日志级别字母里有 D、E，标签里有 AndroidRuntime，直接对整行
 * 做 contains 会把普通 E 级日志也算成崩溃，判据就没意义了。</p>
 *
 * <p>锚点分两档。能解析成 logcat 行的，标签可信，认全套（含 am_crash / am_anr 这类系统事件）；
 * 解析不了的裸文本行，只认绝无歧义的写法。这一条是被测试逼出来的：报告自己写的
 * 「未发现 FATAL / CRASH / ANR / Exception」若按裸文本算，门禁的结论文字会把自己判红。</p>
 */
final class CrashDetector {

    /** 关键词族：报告按族统计，够定级即可。 */
    enum Kind {
        FATAL,
        CRASH,
        ANR,
        EXCEPTION
    }

    /** 一条命中：用于判定的那一行 + 整段堆栈（含判定行本身）。 */
    static final class Finding {

        final Kind kind;
        final String headline;
        final List<String> trace;

        Finding(Kind kind, String headline, List<String> trace) {
            this.kind = kind;
            this.headline = headline;
            this.trace = Collections.unmodifiableList(new ArrayList<String>(trace));
        }
    }

    /** 判定结果。 */
    static final class Report {

        final List<Finding> findings;
        final int scanned;

        Report(List<Finding> findings, int scanned) {
            this.findings = Collections.unmodifiableList(new ArrayList<Finding>(findings));
            this.scanned = scanned;
        }

        boolean crashed() {
            return !findings.isEmpty();
        }

        int count(Kind kind) {
            int total = 0;
            for (Finding finding : findings) {
                if (finding.kind == kind) {
                    total++;
                }
            }
            return total;
        }
    }

    /** 解析成 logcat 行时用的全套锚点：标签可信，不会误伤散文。 */
    private static final Pattern[] PARSED_ANCHORS = {
            Pattern.compile("FATAL EXCEPTION|FATAL\\b.*\\bsignal\\b"),
            Pattern.compile("am_crash|\\bCRASH(ED)?\\b|Force finishing activity"),
            Pattern.compile("\\bANR in\\b|am_anr|Application Not Responding"),
    };
    /** 裸文本行用的严格锚点：只认字面形态唯一的写法。 */
    private static final Pattern[] RAW_ANCHORS = {
            Pattern.compile("FATAL EXCEPTION|FATAL\\b.*\\bsignal\\b"),
            Pattern.compile("am_crash|Force finishing activity"),
            Pattern.compile("\\bANR in\\b|am_anr"),
    };
    private static final Pattern EXCEPTION_TYPE = Pattern.compile(
            "(([a-zA-Z_$][\\w$]*\\.)+[A-Z][\\w$]*(Exception|Error))(:|\\s|$)");
    private static final Pattern STACK_FRAME = Pattern.compile(
            "^\\s*(at\\s+[\\w$.<>\\[\\]/:]+\\(.*\\)|Caused by:\\s|Suppressed:\\s)");
    /** 崩溃转储里不属于堆栈帧、但一定属于同一段的行（真实 logcat 会夹这些）。 */
    private static final Pattern DUMP_BODY = Pattern.compile(
            "^\\s*(Process:\\s|java\\.|android\\.|dalvik\\.|Caused by:|Suppressed:|\\.\\.\\.\\s\\d+\\smore)");
    private static final Pattern ANR_BLOCK = Pattern.compile("^\\s*(\"[^\"]+\"\\s+prio|----- pid |----- end )");
    private static final long MAX_TRACE_LINES = 60L;

    private CrashDetector() {
    }

    /** 从头扫到尾；每个命中带自己的堆栈段，已被前一段堆栈吃掉的行不再单独报一次。 */
    static Report scan(List<String> lines) {
        List<String> safe = lines == null ? Collections.<String>emptyList() : lines;
        List<Finding> findings = new ArrayList<Finding>();
        Set<String> seen = new LinkedHashSet<String>();
        int consumedUntil = -1;
        for (int i = 0; i < safe.size(); i++) {
            if (i <= consumedUntil) {
                continue;
            }
            Kind kind = classify(safe.get(i));
            if (kind == null || !seen.add(kind.name() + '\u0000' + safe.get(i).trim())) {
                continue;
            }
            List<String> trace = traceFrom(safe, i);
            consumedUntil = i + trace.size() - 1;
            findings.add(new Finding(kind, safe.get(i).trim(), trace));
        }
        return new Report(findings, safe.size());
    }

    /** 判定单行属于哪个关键词族；都不属于返回 null。 */
    static Kind classify(String rawLine) {
        if (rawLine == null || rawLine.trim().isEmpty()) {
            return null;
        }
        ThreadTimeLine entry = ThreadTimeLine.parse(rawLine);
        Pattern[] anchors = entry == null ? RAW_ANCHORS : PARSED_ANCHORS;
        String text = entry == null ? rawLine.trim() : entry.tag + " " + entry.message;
        for (int i = 0; i < anchors.length; i++) {
            if (anchors[i].matcher(text).find()) {
                return Kind.values()[i];
            }
        }
        if (EXCEPTION_TYPE.matcher(text).find() || STACK_FRAME.matcher(text).find()) {
            return Kind.EXCEPTION;
        }
        return null;
    }

    /** 从命中行往后收集堆栈，到进程 / 标签换了为止。 */
    static List<String> traceFrom(List<String> lines, int start) {
        List<String> trace = new ArrayList<String>();
        trace.add(lines.get(start).trim());
        ThreadTimeLine anchor = ThreadTimeLine.parse(lines.get(start));
        long budget = MAX_TRACE_LINES;
        for (int i = start + 1; i < lines.size() && budget > 0; i++) {
            if (!continues(anchor, lines.get(i))) {
                break;
            }
            trace.add(lines.get(i).trim());
            budget--;
        }
        return trace;
    }

    /** 续行判据：同一来源（pid + 标签），且形体上属于这段转储（堆栈帧 / 裸文本帧 / 又一条命中）。 */
    private static boolean continues(ThreadTimeLine anchor, String rawLine) {
        String line = rawLine == null ? "" : rawLine.trim();
        if (line.isEmpty()) {
            return false;
        }
        ThreadTimeLine entry = ThreadTimeLine.parse(line);
        if (entry != null && anchor != null && !anchor.sameSourceAs(entry)) {
            return false;
        }
        String text = entry == null ? line : entry.message;
        return isTraceBody(text) || classify(rawLine) != null;
    }

    /** 堆栈续行的形态：at / Caused by / Suppressed、崩溃转储的裸行，或 ANR 线程块。 */
    private static boolean isTraceBody(String text) {
        String trimmed = text == null ? "" : text.trim();
        return STACK_FRAME.matcher(trimmed).find() || DUMP_BODY.matcher(trimmed).find()
                || ANR_BLOCK.matcher(trimmed).find();
    }

    /** 取一行里第一个异常类型名，取不到返回 null。 */
    static String exceptionTypeOf(String rawLine) {
        ThreadTimeLine entry = ThreadTimeLine.parse(rawLine);
        String text = entry == null ? (rawLine == null ? "" : rawLine) : entry.message;
        Matcher matcher = EXCEPTION_TYPE.matcher(text);
        return matcher.find() ? matcher.group(1) : null;
    }
}
