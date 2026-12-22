package com.lykeke.launcher.domain;

/**
 * 一次「生成诊断包」的结果（domain 层，不可变值对象，零 Android 依赖）。
 *
 * <p><b>为什么要有它</b>：打包失败的原因要能原样回到界面上（目录不可写、闪存满、
 * 没有可打包的内容），界面不能靠「文件存在与否」去猜。成功与失败两种形态用一个类
 * 表达，界面只判 {@link #ok()}，不去碰异常类型。
 *
 * <p><b>字段口径</b>：{@link #path()} 是包在车机上的绝对路径（界面直接显示给车主，
 * 让他能在文件管理器里找到）；{@link #bytes()} 是包的实际字节数；{@link #entries()}
 * 是 zip 里的条目个数。失败时三项分别是空串 / {@code 0} / {@code 0}。
 *
 * <p><b>不含任何车辆身份</b>：本对象只描述「这一次打包」，不携带车型、安装号、VIN——
 * 那些只在包内的 manifest 里出现一次。
 */
public final class DiagnosticReport {

    private final boolean ok;
    private final String path;
    private final long bytes;
    private final int entries;
    private final long createdAtMs;
    private final String message;

    private DiagnosticReport(boolean ok, String path, long bytes, int entries,
                             long createdAtMs, String message) {
        this.ok = ok;
        this.path = path == null ? "" : path;
        this.bytes = bytes;
        this.entries = entries;
        this.createdAtMs = createdAtMs;
        this.message = message == null ? "" : message;
    }

    /**
     * 成功：包里确实落了文件。
     *
     * @param path        包在车机上的绝对路径；null 当空串
     * @param bytes       包的实际字节数
     * @param entries     zip 条目个数
     * @param createdAtMs 生成时刻（毫秒）
     */
    public static DiagnosticReport success(String path, long bytes, int entries, long createdAtMs) {
        return new DiagnosticReport(true, path, bytes, entries, createdAtMs, "");
    }

    /**
     * 失败：一个字节都没生成（半成品文件会被删掉，不留坏包）。
     *
     * @param message 人话原因；null 当空串
     */
    public static DiagnosticReport failure(String message) {
        return new DiagnosticReport(false, "", 0L, 0, 0L, message);
    }

    /** 是否成功。 */
    public boolean ok() {
        return ok;
    }

    /** 包的绝对路径；失败时为空串。 */
    public String path() {
        return path;
    }

    /** 包的字节数；失败时为 0。 */
    public long bytes() {
        return bytes;
    }

    /** zip 条目个数；失败时为 0。 */
    public int entries() {
        return entries;
    }

    /** 生成时刻（毫秒）；失败时为 0。 */
    public long createdAtMs() {
        return createdAtMs;
    }

    /** 失败原因（人话）；成功时为空串。 */
    public String message() {
        return message;
    }
}
