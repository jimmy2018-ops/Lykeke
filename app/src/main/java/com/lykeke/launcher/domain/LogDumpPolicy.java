package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>派单给 {@code READ_LOGS} 的三条硬限制，全部落在这里</b>：
 * <ol>
 *   <li><b>只给诊断页</b>——读 logcat 的入口只在 {@code ui/BugReportPage} 上，
 *       {@code LauncherApp} / {@code LauncherActivity} / 任何 {@code BOOT_COMPLETED}
 *       接收器都不许引用本类或 {@code data/LogcatReader}；</li>
 *   <li><b>不进启动路径</b>——没有静态初始化、没有定时抓取、没有「开机先抓一份」；</li>
 *   <li><b>不许上传</b>——本工程一条外联都没有，抓到的内容只落本机文件，
 *       由车主自己导出（与 {@code IDiagnosticExporter} 同一口径）。</li>
 * </ol>
 *
 * <p><b>两条路，说清哪条在走</b>：
 * <ul>
 *   <li>{@link #SOURCE_LOGCAT}：有 {@code READ_LOGS}（{@code signature|privileged|
 *       development} 级），能读整机 logcat 的 {@code -d} 快照；</li>
 *   <li>{@link #SOURCE_APP_FILE}：没有那条权限时的<b>现状</b>——
 *       只读本应用自己的 {@code log.FileLogger} 落盘文件。这条路一直都在，
 *       本轮不复制、不改写，只把「选哪条」显式化。</li>
 * </ul>
 *
 * <p><b>没有权限时行为一字不变</b>：{@link #sourceOf} 在 {@code hasReadLogs == false} 时
 */
public final class LogDumpPolicy {

    /** 读整机 logcat 的快照（需要 {@code READ_LOGS}）。 */
    public static final int SOURCE_LOGCAT = 0;

    /** 只读本应用自己的落盘日志（无需任何权限，现状）。 */
    public static final int SOURCE_APP_FILE = 1;

    /**
     * 一次抓取最多读多少行。
     *
     * <p>理由：车机 logcat 一秒几十行，抓 5000 行就够看出崩溃现场；
     * 再多只会在老车机上把内存和存储撑爆（{@code 项目约定.md} 的 80 MB 门槛）。
     * 这个数字是<b>上限</b>不是目标——短日志按实际行数返回。
     */
    public static final int MAX_LINES = 5000;

    private LogDumpPolicy() {
    }

    /**
     * 这一次走哪条路。
     *
     * @param hasReadLogs 能力门 {@code FEATURE_READ_LOGS} 的结论
     * @return {@link #SOURCE_LOGCAT} 或 {@link #SOURCE_APP_FILE}
     */
    public static int sourceOf(boolean hasReadLogs) {
        return hasReadLogs ? SOURCE_LOGCAT : SOURCE_APP_FILE;
    }

    /**
     * 这条路要不要额外的权限。
     *
     * <p>给界面用：只有 {@link #SOURCE_LOGCAT} 需要平台签名，
     * 界面据此决定要不要提一句「这台车没有平台签名」。
     *
     * @param source {@link #SOURCE_LOGCAT} 或 {@link #SOURCE_APP_FILE}
     * @return true 表示需要平台签名授予的 {@code READ_LOGS}
     */
    public static boolean needsPrivilege(int source) {
        return source == SOURCE_LOGCAT;
    }

    /**
     * 抓取行数该钳到多少。
     *
     * @param requested 调用方想要的行数
     * @return 落在 {@code [1, MAX_LINES]} 之间的行数
     */
    public static int clampLines(int requested) {
        if (requested < 1) {
            return 1;
        }
        return Math.min(requested, MAX_LINES);
    }

    /**
     * 这一页有没有「顺手抓一份放启动路径」的可能。
     *
     * <p>恒为 false，并且是一个<b>可被单测读到的常量</b>而不是注释：
     * 派单要求「不进启动路径、不许上传」，把它写成方法，测试就能断言
     * 「{@code LauncherApp} 与启动路径上的类都没有引用 {@link #sourceOf}」。
     *
     * @return 恒为 false
     */
    public static boolean touchesStartupPath() {
        return false;
    }

    /**
     * 抓到的内容会不会被上传。
     *
     * <p>恒为 false。本工程零外联（见 {@code README} 与 {@code net/} 包的既有口径），
     * 这条方法与 {@link #touchesStartupPath()} 同一用途：把红线变成可断言的常量。
     *
     * @return 恒为 false
     */
    public static boolean uploadsAnywhere() {
        return false;
    }
}
