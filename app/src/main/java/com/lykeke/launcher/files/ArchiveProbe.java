package com.lykeke.launcher.files;

import java.io.File;

/**
 *
 * <p><b>为什么要抽一个接口</b>：真正的实现要用 {@code PackageManager.getPackageArchiveInfo}，
 * 那需要 {@code Context}，在 JVM 单测里造不出来（本工程没有 Robolectric）。
 * 把读取动作收在一个接口后面，扫描器（{@link ApkScanner}）就只认
 * 「给一个文件、还我版本名与 versionCode」这一件事，排序与筛选因此全部可单测。
 *
 * <p><b>实现方只有一处</b>：{@code data/PackageArchiveProbe}，只读解析、<b>不执行</b>
 * APK 里的任何代码（与 {@code update/ApkInstallGuard.SystemArchiveProbe} 同一手法）。
 */
public interface ArchiveProbe {

    /**
     * 读一个安装包的版本元数据。
     *
     * @param apk 待解析文件；允许为 null
     * @return 解析结果；解析失败返回 {@link Version#UNKNOWN}，<b>永不返回 null</b>
     */
    Version probe(File apk);

    /** 一个安装包的只读元数据。 */
    final class Version {

        /** 什么都读不到：包坏了、ROM 裁了接口、或路径压根不是 APK。 */
        public static final Version UNKNOWN = new Version("", "", 0L);

        private final String packageName;
        private final String versionName;
        private final long versionCode;

        public Version(String packageName, String versionName, long versionCode) {
            this.packageName = packageName == null ? "" : packageName;
            this.versionName = versionName == null ? "" : versionName;
            this.versionCode = Math.max(0L, versionCode);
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
    }
}
