package com.lykeke.launcher.cloud;

/**
 * 云盘配置快照（domain 层不可变值对象，零 {@code android.*}）。
 *
 * <p><b>为什么不存密码本身</b>：密码的密文归 {@code CloudCredentialStore} 管，
 * 本对象只回答"配了什么地址、什么用户、连接该不该放行"。把密码塞进来会让这个值对象
 * 有机会被打印、被日志、被放进 Bundle——明文/密文都不该进这个对象。
 *
 * <p><b>字段口径</b>：
 * <ul>
 *   <li>{@code baseUrl}：规范化后的基地址（如 {@code https://nas.local:5006/dav}），
 *       末尾<b>不带</b>斜杠；空串表示未配置；</li>
 *   <li>{@code userName}：WebDAV 用户名，空串表示匿名；</li>
 *   <li>{@code rootPath}：用户选的根目录（{@code /} 或 {@code /music}）；</li>
 *   <li>{@code allowPlainHttp}：是否允许 {@code http://}（默认 false）；</li>
 *   <li>{@code cacheLimitMb}：音频缓存上限（MB），0 表示不缓存（只在线播）。</li>
 * </ul>
 */
public final class CloudConfig {

    /** 默认缓存上限：200 MB（约 40~60 首 mp3），见方案 §6 决策点 4。 */
    public static final int DEFAULT_CACHE_LIMIT_MB = 200;

    /** 缓存上限档位（设置页按档选，不让人手输数字）。 */
    public static final int[] CACHE_LIMIT_CHOICES_MB = {0, 100, 200, 500, 1024};

    /** 未配置：地址为空。 */
    public static final CloudConfig EMPTY =
            new CloudConfig("", "", "/", false, DEFAULT_CACHE_LIMIT_MB);

    public final String baseUrl;
    public final String userName;
    public final String rootPath;
    public final boolean allowPlainHttp;
    public final int cacheLimitMb;

    public CloudConfig(String baseUrl, String userName, String rootPath,
                       boolean allowPlainHttp, int cacheLimitMb) {
        this.baseUrl = baseUrl == null ? "" : baseUrl;
        this.userName = userName == null ? "" : userName;
        String root = WebDavPath.normalize(rootPath);
        this.rootPath = root == null ? "/" : root;
        this.allowPlainHttp = allowPlainHttp;
        this.cacheLimitMb = sanitizeLimit(cacheLimitMb);
    }

    /** 是否已配置（地址非空）。 */
    public boolean isConfigured() {
        return !baseUrl.isEmpty();
    }

    /** 是否匿名连接（没填用户名）。 */
    public boolean isAnonymous() {
        return userName.isEmpty();
    }

    /** 缓存上限的字节数；0 表示不缓存。 */
    public long cacheLimitBytes() {
        return (long) cacheLimitMb * 1024L * 1024L;
    }

    /** 换根目录，其余字段不变。 */
    public CloudConfig withRootPath(String newRoot) {
        return new CloudConfig(baseUrl, userName, newRoot, allowPlainHttp, cacheLimitMb);
    }

    /** 换缓存上限，其余字段不变。 */
    public CloudConfig withCacheLimit(int limitMb) {
        return new CloudConfig(baseUrl, userName, rootPath, allowPlainHttp, limitMb);
    }

    /** 把任意整数钳到合法档位（就近向下）；非档位值也能接受，只保证在 0~4096 之间。 */
    static int sanitizeLimit(int limitMb) {
        if (limitMb <= 0) {
            return 0;
        }
        return Math.min(limitMb, 4096);
    }

    @Override
    public String toString() {
        // 只印地址与用户是否为空，绝不印用户名本身（日志脱敏红线）
        return "CloudConfig{url=" + baseUrl + ", user=" + (isAnonymous() ? "-" : "set")
                + ", root=" + rootPath + ", http=" + allowPlainHttp
                + ", cacheMb=" + cacheLimitMb + "}";
    }
}
