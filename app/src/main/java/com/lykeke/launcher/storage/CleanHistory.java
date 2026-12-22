package com.lykeke.launcher.storage;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * 上一次清理结果的历史档（storage 层，纯 {@code java.io}）。
 *
 * <p><b>为什么必须落盘</b>：车机熄火就是断电，删到一半进程就没了。用户再上车打开这一页时
 * 必须能看到「上次那批删了哪些、哪几个没删掉」，否则「清理」永远只有本次会话的一瞬间，
 * 出了事没有现场。
 *
 * <p><b>断电安全</b>：先写 {@code .tmp} 再 {@link File#renameTo} 覆盖正式档。
 * 断电最坏只留下一个不完整的临时文件，正式档要么是上一批的完整结果，要么是这一批的完整结果，
 * 不会出现「半份结果被当成全部」。
 *
 * <p><b>上限</b>：只保留最近 {@value #MAX_LINES} 条。清单可能几千行，全存下来既慢又会撑满
 * 老车机的小卡，而人真正会看的只有最后几条失败原因。
 *
 * <p><b>行格式</b>：{@code 结局|字节|种类|路径|原因}，字段内的竖线换成斜杠。
 * 不用 JSON：解析器是纯 Java 的，多一层格式就多一条能崩的路径。
 */
public final class CleanHistory {

    /** 历史档文件名。 */
    public static final String FILE_NAME = "clean-history.txt";

    /** 最多保留多少条结果。 */
    public static final int MAX_LINES = 200;

    /** 头行前缀：{@code #at=时间戳 deleted=n failed=n skipped=n}。 */
    private static final String HEADER = "#at=";

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final File file;

    /**
     * @param dir 历史档所在目录（通常是清理沙箱根）；null 时读写都退化为空操作
     */
    public CleanHistory(File dir) {
        this.file = dir == null ? null : new File(dir, FILE_NAME);
    }

    /**
     * 记下这一批结果。
     *
     * @param results 结果清单
     * @param atMs    这批开始的时刻（落进头行，重进时显示「什么时候清的」）
     * @return true 表示写盘成功；任何失败都只返回 false，不抛
     */
    public boolean save(List<CleanResult> results, long atMs) {
        if (file == null || results == null) {
            return false;
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            return false;
        }
        File tmp = new File(file.getPath() + ".tmp");
        Writer writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(tmp), UTF8);
            writer.write(HEADER + atMs
                    + " deleted=" + CleanResult.countDeleted(results)
                    + " failed=" + CleanResult.countFailed(results)
                    + " skipped=" + CleanResult.countSkipped(results)
                    + " cancelled=" + CleanResult.countCancelled(results)
                    + " freed=" + CleanResult.freedBytes(results) + "\n");
            int written = 0;
            for (CleanResult result : results) {
                if (result == null || written >= MAX_LINES) {
                    continue;
                }
                writer.write(lineOf(result) + "\n");
                written++;
            }
            writer.flush();
        } catch (IOException e) {
            closeQuietly(writer);
            tmp.delete();
            return false;
        } catch (RuntimeException e) {
            closeQuietly(writer);
            tmp.delete();
            return false;
        }
        closeQuietly(writer);
        if (file.isFile() && !file.delete()) {
            tmp.delete();
            return false;
        }
        if (!tmp.renameTo(file)) {
            tmp.delete();
            return false;
        }
        return true;
    }

    /**
     * 读上一次的结果。
     *
     * @return 历史档；文件不存在或读不动时返回空档（**不返回 null**，界面永远有话可说）
     */
    public Report load() {
        Report report = new Report();
        if (file == null || !file.isFile()) {
            return report;
        }
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), UTF8));
            String line = reader.readLine();
            if (line != null && line.startsWith(HEADER)) {
                // 只去掉行首的注释符，保留 at= / deleted= 这些字段名，界面拼提示时直接可用
                report.header = line.substring(1);
            }
            while ((line = reader.readLine()) != null) {
                if (line.length() == 0) {
                    continue;
                }
                CleanResult parsed = parse(line);
                if (parsed != null) {
                    report.results.add(parsed);
                }
            }
        } catch (IOException e) {
            return new Report();
        } catch (RuntimeException e) {
            return new Report();
        } finally {
            closeQuietly(reader);
        }
        return report;
    }

    /** 单行编码：五个字段用竖线隔开，字段内的竖线换斜杠。 */
    static String lineOf(CleanResult result) {
        return field(result.outcome().name())
                + "|" + result.bytes()
                + "|" + field(result.kind() == null ? "" : result.kind().name())
                + "|" + field(result.path())
                + "|" + field(result.reason());
    }

    /** 单行解码；格式不对返回 null（坏行跳过，不让一个坏字节毁掉整份历史）。 */
    static CleanResult parse(String line) {
        String[] parts = line.split("\\|", -1);
        if (parts.length < 5) {
            return null;
        }
        CleanOutcome outcome = outcomeOf(parts[0]);
        if (outcome == null) {
            return null;
        }
        long bytes = 0L;
        try {
            bytes = Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            bytes = 0L;
        }
        return new CleanResult(parts[3], kindOf(parts[2]), outcome, bytes, parts[4]);
    }

    private static CleanOutcome outcomeOf(String raw) {
        for (CleanOutcome outcome : CleanOutcome.values()) {
            if (outcome.name().equals(raw)) {
                return outcome;
            }
        }
        return null;
    }

    private static CleanKind kindOf(String raw) {
        for (CleanKind kind : CleanKind.values()) {
            if (kind.name().equals(raw)) {
                return kind;
            }
        }
        return null;
    }

    private static String field(String raw) {
        return raw == null ? "" : raw.replace('|', '/').replace('\n', ' ').replace('\r', ' ');
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // 关不掉也没有更多可做的：结果已经写完或已判失败
        }
    }

    /** 上一次清理的读数。 */
    public static final class Report {

        /** 头行原文（{@code at=... deleted=...}），没有历史档时为空串。 */
        private String header = "";

        private final List<CleanResult> results = new ArrayList<CleanResult>();

        public String header() {
            return header;
        }

        public List<CleanResult> results() {
            return results;
        }

        /** 读到了历史档（哪怕只有头行）。 */
        public boolean hasData() {
            return !header.isEmpty() || !results.isEmpty();
        }

        /** 上次成功删掉的条数。 */
        public int deleted() {
            return CleanResult.countDeleted(results);
        }

        /** 上次删失败的条数。 */
        public int failed() {
            return CleanResult.countFailed(results);
        }
    }
}
