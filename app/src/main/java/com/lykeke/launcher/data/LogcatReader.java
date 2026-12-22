package com.lykeke.launcher.data;

import com.lykeke.launcher.domain.LogDumpPolicy;
import com.lykeke.launcher.log.AppLog;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>派单三条硬限制的落点</b>：
 * <ul>
 *   <li><b>只给诊断页</b>：本类<b>只有 {@code ui/BugReportPage} 一个调用点</b>，
 *       由 {@code OfflineCapabilityWiringTest} 扫全包钉住；</li>
 *   <li><b>不进启动路径</b>：无静态初始化、无定时器、无「开机先抓一份」；</li>
 *   <li><b>不许上传</b>：本类只把内容返回给调用方，<b>一个 Socket 都不碰</b>，
 *       导出仍走车主手动那条路（{@code IDiagnosticExporter}）。</li>
 * </ul>
 *
 * <p><b>为什么用 {@code exec logcat -d} 而不是 {@code logcat -f} 后台抓</b>：
 * {@code -d} 是「dump 一次就退」，进程立刻结束、不会在车机上留下一个常驻的 logcat。
 * 常驻 logcat 在熄火断电的车机上意味着「每次上电就多一个进程在读日志」，
 * 而这一页一年被打开不了几次——不值得为它常驻。
 *
 * <p><b>为什么要有 {@link #MAX_BYTES} 上限</b>：{@code -d} 会把整个环形缓冲吐出来，
 * 车机上可以是几十 MB。老车机内存只有 1 GB 量级，把几十 MB 字符串读进内存
 * 就等于把桌面撑爆。所以按行与按字节<b>两道</b>上限一起掐，谁先到算谁。
 */
public final class LogcatReader {

    private static final String TAG = "LogcatReader";

    /** {@code logcat} 可执行文件的绝对路径（Android 上一直是这个位置）。 */
    private static final String CMD_LOGCAT = "/system/bin/logcat";

    /**
     * 一次最多读多少字节。
     *
     * <p>取 512 KB：足够覆盖一次崩溃前后几分钟的日志（车机 logcat 通常 2~8 KB/s），
     * 又只有 {@code 项目约定.md} 80 MB 内存门槛的千分之六。
     */
    static final int MAX_BYTES = 512 * 1024;

    /** 一次抓取的结果。空结果也是合法结果（表示「没抓到」而不是「出错」）。 */
    public static final class Dump implements Serializable {

        private static final long serialVersionUID = 1L;

        private final List<String> lines;
        private final boolean ok;
        private final String note;

        private Dump(List<String> lines, boolean ok, String note) {
            this.lines = lines;
            this.ok = ok;
            this.note = note == null ? "" : note;
        }

        /** 抓到的行（可能被上限截断）。 */
        public List<String> lines() {
            return Collections.unmodifiableList(lines);
        }

        /** 有没有真的抓到（进程起来了且读到东西）。 */
        public boolean ok() {
            return ok;
        }

        /** 给人看的一句说明；成功时为空串。 */
        public String note() {
            return note;
        }

        /** 行数。 */
        public int size() {
            return lines.size();
        }

        /** 拼成一段可直接落盘的文本。 */
        public String toText() {
            StringBuilder text = new StringBuilder();
            for (String line : lines) {
                text.append(line).append('\n');
            }
            return text.toString();
        }
    }

    private LogcatReader() {
    }

    /**
     * 抓一份 logcat 快照（只读、一次性、抓完即退）。
     *
     * @param hasReadLogs 能力门 {@code FEATURE_READ_LOGS} 的结论；
     *                    false 时<b>根本不发这条命令</b>，直接返回「这条路不可用」
     * @param maxLines    最多多少行（由调用方按 {@link LogDumpPolicy#clampLines} 钳好）
     * @return 抓取结果，永不为 null
     */
    public static Dump capture(boolean hasReadLogs, int maxLines) {
        if (LogDumpPolicy.sourceOf(hasReadLogs) != LogDumpPolicy.SOURCE_LOGCAT) {
            // 没权限就一次都不 exec：宁可返回「不可用」，也不去系统日志里留一串拒绝记录
            return new Dump(new ArrayList<String>(), false,
                    "no READ_LOGS privilege");
        }
        int limit = LogDumpPolicy.clampLines(maxLines);
        List<String> lines = new ArrayList<String>();
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{CMD_LOGCAT, "-d", "-v", "time"});
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), "UTF-8"));
            int bytes = 0;
            String line;
            while ((line = reader.readLine()) != null) {
                if (lines.size() >= limit || bytes >= MAX_BYTES) {
                    break;
                }
                lines.add(line);
                bytes += line.length() + 1;
            }
            reader.close();
            process.waitFor();
            return new Dump(lines, !lines.isEmpty(), "");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return new Dump(lines, false, "interrupted");
        } catch (RuntimeException e) {
            AppLog.w(TAG, "capture failed:" + e.getClass().getSimpleName());
            return new Dump(lines, !lines.isEmpty(), e.getClass().getSimpleName());
        } catch (Exception e) {
            AppLog.w(TAG, "capture failed");
            return new Dump(lines, !lines.isEmpty(), e.getClass().getSimpleName());
        } finally {
            if (process != null) {
                process.destroy();     // -d 会自己退，这里只是兜一次，绝不留常驻进程
            }
        }
    }
}
