package com.lykeke.launcher.storage;

import java.util.List;

/**
 * 一条清理结果（storage 层，纯数据，零 android 依赖）。
 *
 * <p><b>只记字符串不记 File</b>：删完的文件对象已经没有意义；结果要落盘、要给
 * 断电后的下一次启动看，那时路径可能已经不存在了。所以只留「路径 + 结局 + 体积 + 原因」。
 *
 * <p><b>汇总口径</b>在这里统一：成功数 / 失败数 / 跳过数 / 实际释放字节。
 * 界面的状态行与落盘记录都问这里，不各算一套。
 */
public final class CleanResult {

    private final String path;
    private final CleanKind kind;
    private final CleanOutcome outcome;
    private final long bytes;
    private final String reason;

    /**
     * @param path    绝对路径（正斜杠形式）
     * @param kind    种类；未知传 null
     * @param outcome 结局
     * @param bytes   体积（只对 DELETED 有意义，其余记 0）
     * @param reason  人话原因；无原因传空串
     */
    public CleanResult(String path, CleanKind kind, CleanOutcome outcome, long bytes,
                       String reason) {
        this.path = path == null ? "" : path;
        this.kind = kind;
        this.outcome = outcome == null ? CleanOutcome.SKIPPED : outcome;
        this.bytes = bytes < 0L ? 0L : bytes;
        this.reason = reason == null ? "" : reason;
    }

    public String path() {
        return path;
    }

    public CleanKind kind() {
        return kind;
    }

    public CleanOutcome outcome() {
        return outcome;
    }

    public long bytes() {
        return bytes;
    }

    public String reason() {
        return reason;
    }

    @Override
    public String toString() {
        return outcome + " " + (kind == null ? "" : kind.name()) + " " + path
                + (reason.isEmpty() ? "" : " (" + reason + ")");
    }

    // ---------------- 汇总 ----------------

    /** 一批结果里成功删掉了多少条。 */
    public static int countDeleted(List<CleanResult> results) {
        return count(results, CleanOutcome.DELETED);
    }

    /** 一批结果里失败了多少条。 */
    public static int countFailed(List<CleanResult> results) {
        return count(results, CleanOutcome.FAILED);
    }

    /** 一批结果里跳过了多少条。 */
    public static int countSkipped(List<CleanResult> results) {
        return count(results, CleanOutcome.SKIPPED);
    }

    /** 一批结果里被中断了多少条。 */
    public static int countCancelled(List<CleanResult> results) {
        return count(results, CleanOutcome.CANCELLED);
    }

    /** 一批结果里实际释放的字节数（只算真删掉的）。 */
    public static long freedBytes(List<CleanResult> results) {
        long total = 0L;
        if (results == null) {
            return total;
        }
        for (CleanResult result : results) {
            if (result != null && result.outcome == CleanOutcome.DELETED) {
                total += result.bytes;
            }
        }
        return total;
    }

    private static int count(List<CleanResult> results, CleanOutcome wanted) {
        int total = 0;
        if (results == null) {
            return total;
        }
        for (CleanResult result : results) {
            if (result != null && result.outcome == wanted) {
                total++;
            }
        }
        return total;
    }
}
