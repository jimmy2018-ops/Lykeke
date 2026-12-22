package com.lykeke.launcher.files;

import java.io.File;

/**
 *
 * <p><b>为什么单独一个值对象</b>：扫描（{@link ApkScanner}）产出它、排序
 * （{@link ApkOrder}）只认它、装前分派（{@link InstallPolicy}）只读它、
 * 界面（{@code FileBrowserPage}）只负责画。四处共用同一个形状，
 * 就不会出现「扫描时读到包名、界面又自己解析一遍」这种两份真相。
 *
 * <p>它<b>不持有 {@code Context}</b>，也<b>不读任何系统 API</b>——
 * 包名 / 版本名 / versionCode 由平台探针（{@link ArchiveProbe}）在扫描时填好。
 *
 * <p><b>为什么不放 {@link File} 只放路径</b>：{@code File} 的 {@code equals}
 * 比的是字符串，但 {@code new File(a)} 与 {@code new File(b)} 不一定同源；
 * 存绝对路径字符串，去重与相等判断都只有一种含义。
 */
public final class ApkEntry {

    private final String path;
    private final String name;
    private final long bytes;
    private final long modifiedAtMs;
    private final String packageName;
    private final String versionName;
    private final long versionCode;

    /**
     * @param path         绝对路径
     * @param name         文件名（含 {@code .apk}）
     * @param bytes        文件字节数；读不到时传 0
     * @param modifiedAtMs 最后修改时刻；读不到时传 0
     * @param packageName  包名；解析不到传空串
     * @param versionName  版本名；解析不到传空串
     * @param versionCode  版本号；解析不到传 0
     */
    public ApkEntry(String path, String name, long bytes, long modifiedAtMs,
                    String packageName, String versionName, long versionCode) {
        this.path = path == null ? "" : path;
        this.name = name == null ? "" : name;
        this.bytes = Math.max(0L, bytes);
        this.modifiedAtMs = Math.max(0L, modifiedAtMs);
        this.packageName = packageName == null ? "" : packageName;
        this.versionName = versionName == null ? "" : versionName;
        this.versionCode = Math.max(0L, versionCode);
    }

    public String path() {
        return path;
    }

    public String name() {
        return name;
    }

    public long bytes() {
        return bytes;
    }

    public long modifiedAtMs() {
        return modifiedAtMs;
    }

    public String packageName() {
        return packageName;
    }

    public String versionName() {
        return versionName;
    }

    public long versionCode() {
        return versionCode;
    }

    /**
     * 版本信息读到了没有。
     *
     * <p><b>为什么界面要能问这一句</b>：解析失败有三种完全不同的原因——
     * 包坏了、ROM 裁了 {@code getPackageArchiveInfo}、文件读权限没给。
     * 界面必须如实说「版本读不到」，不能凭空显示一个 {@code v (0)} 让人以为是真的。
     *
     * @return true 表示 versionName 或 versionCode 至少有一项读到了
     */
    public boolean versionKnown() {
        return !versionName.isEmpty() || versionCode > 0L;
    }

    /**
     * 版本标签：{@code v1.2.3 (45)}。
     *
     * <p><b>为什么不带中文</b>：这是纯粹的「版本名 + 版本号」拼接，
     * 项目红线要求 Java 里不出现中文字面量；「读不到」那句话由界面用
     * {@code R.string.file_browser_version_unknown} 补，本方法只负责
     * 「读到了就拼出来、读不到就返回空串」这一个判断。
     *
     * <p>两种情况各占一半：有的包只写了 {@code versionName}，有的只有 versionCode。
     * 只拼能拿到的那部分，不补一个假的 {@code 0}。
     *
     * @return 版本标签；两项都读不到时返回空串
     */
    public String versionLabel() {
        if (!versionKnown()) {
            return "";
        }
        StringBuilder label = new StringBuilder(24);
        if (!versionName.isEmpty()) {
            label.append('v').append(versionName);
        }
        if (versionCode > 0L) {
            if (label.length() > 0) {
                label.append(' ');
            }
            label.append('(').append(versionCode).append(')');
        }
        return label.toString();
    }

    /** 对应的文件对象；空路径时返回 null（调用方须判）。 */
    public File file() {
        return path.isEmpty() ? null : new File(path);
    }

    /** 只按路径判等：同一个文件不会因为扫了两次被当成两个。 */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ApkEntry)) {
            return false;
        }
        return path.equals(((ApkEntry) other).path);
    }

    @Override
    public int hashCode() {
        return path.hashCode();
    }

    @Override
    public String toString() {
        return name + " " + bytes + "B " + versionName + "(" + versionCode + ")";
    }
}
