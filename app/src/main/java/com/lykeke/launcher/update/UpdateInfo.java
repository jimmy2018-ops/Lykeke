package com.lykeke.launcher.update;

/**
 * 一个可用版本的描述（值对象，纯 Java，零 android 依赖）。
 *
 * <p>字段全部只读，构造后不可变；界面与 {@link UpdateManager} 共享同一份。
 *
 * <p>为什么版本号是「语义版本字符串」而不是 versionCode：发布包由人手工打 tag，
 * versionCode 容易忘改；{@code 0.1.0 < 0.2.0} 这种语义比较能直接对上用户的认知，
 * 具体比较规则见 {@link UpdateChecker#compareVersions}。
 */
public final class UpdateInfo {

    /** 版本号，已去掉 tag 前缀（{@code v0.2.0} → {@code 0.2.0}）。 */
    public final String versionName;

    /** 安装包下载地址；该版本没带 APK 资产时为空串。 */
    public final String downloadUrl;

    /** 更新说明（发布正文）；可能为空串。 */
    public final String releaseNotes;

    /** 发布时间，ISO 8601 原文；可能为空串。 */
    public final String publishedAt;

    /** 安装包字节数；未知为 0。 */
    public final long sizeBytes;

    /**
     * 安装包摘要，格式 {@code <算法>:<十六进制>}（如 {@code sha256:9f2c…}）。
     * 发布清单没带摘要时为空串——<b>空串会让下载校验直接判失败</b>（见 {@link ApkIntegrity}）。
     *
     * {@code assets[].digest} 现在给的是 {@code sha256:…}，硬塞进 MD5 字段会让校验必然失败。
     */
    public final String digest;

    /** 不带摘要的构造：只可能在「上游压根不给 digest」的老清单上用到。 */
    public UpdateInfo(String versionName, String downloadUrl, String releaseNotes,
                      String publishedAt, long sizeBytes) {
        this(versionName, downloadUrl, releaseNotes, publishedAt, sizeBytes, "");
    }

    public UpdateInfo(String versionName, String downloadUrl, String releaseNotes,
                      String publishedAt, long sizeBytes, String digest) {
        this.versionName = safe(versionName);
        this.downloadUrl = safe(downloadUrl);
        this.releaseNotes = safe(releaseNotes);
        this.publishedAt = safe(publishedAt);
        this.sizeBytes = sizeBytes < 0L ? 0L : sizeBytes;
        this.digest = safe(digest);
    }

    /**
     * 该版本是否带了可用摘要。
     *
     * <p>界面据此提示「发布清单未提供校验摘要，本次更新已拦下」——把「清单缺字段」
     * 说清楚，而不是让车主对着一个「校验失败」猜。
     */
    public boolean hasUsableDigest() {
        return ApkIntegrity.parse(digest) != null;
    }

    /** 该版本是否提供了可下载的安装包。没有时界面只能提示去发布页手动取。 */
    public boolean hasDownload() {
        return !downloadUrl.isEmpty();
    }

    /** 发布时间只取 {@code YYYY-MM-DD}（发布时间的原文是带时区的 ISO 串）。 */
    public String publishedDate() {
        return publishedAt.length() >= DATE_LENGTH ? publishedAt.substring(0, DATE_LENGTH) : publishedAt;
    }

    @Override
    public String toString() {
        return "版本 " + versionName;
    }

    /** {@code YYYY-MM-DD} 的长度。 */
    private static final int DATE_LENGTH = 10;

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
