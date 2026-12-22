package com.lykeke.launcher.domain;

import java.util.Locale;

/**
 *
 * <p><b>为什么抽出来</b>：这段逻辑在本工程里原本有三份一模一样的实现——
 * {@code ui/StorageCleanPage#humanSize}、{@code ui/BugReportPage#humanSize}、
 * 「KB / MB」，再抄第四份就是四处口径，改一处三处不动。现在只有这一份，
 * 三个旧入口各自转调本类，签名与输出<b>逐字不变</b>（调用点在 {@code ui} 包内，
 * 由它们保留包可见方法，避免把 ui 的对外面撑大）。
 *
 * <p><b>口径</b>：小于 1 KB 显示字节；小于 1 MB 取整到 KB；再往上保留一位小数。
 * 车机上这几个数量级够用——安装包与清理项不会有 GB 级，出现 GB 时也仍是
 * {@code 1234.5 MB} 这种能读的形式，不另立第四档。
 *
 * <p><b>为什么用 {@link Locale#US}</b>：小数点必须是 {@code .}。某些车机的默认
 * 区域会把小数点渲染成逗号，{@code 1,5 MB} 在中文语境里会被读成「1 和 5」。
 */
public final class ByteSize {

    private static final long KB = 1024L;
    private static final long MB = KB * 1024L;

    private ByteSize() {
    }

    /**
     * 把字节数折成人能读的短串。
     *
     * @param bytes 字节数；负数按 0 处理（读不到大小时不该显示 {@code -1 B}）
     * @return {@code 512 B} / {@code 37 KB} / {@code 12.3 MB}，永不为 null
     */
    public static String of(long bytes) {
        long safe = Math.max(0L, bytes);
        if (safe < KB) {
            return safe + " B";
        }
        if (safe < MB) {
            return (safe / KB) + " KB";
        }
        return String.format(Locale.US, "%.1f MB", safe / (double) MB);
    }
}
