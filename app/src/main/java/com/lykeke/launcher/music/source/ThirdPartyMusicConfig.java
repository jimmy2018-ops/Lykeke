package com.lykeke.launcher.music.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 第三方音乐源配置
 * 
 * <p>配置是一份 JSON：顶层 {@code sources} 列出一个个音源，每个音源下的 {@code platforms}
 * 按平台代号（{@code wy} 网易 / {@code tx} 腾讯 / {@code kw} 酷我 / {@code kg} 酷狗 / {@code mg} 咪咕）
 * 各自写一份取流接口声明。可配置多个音源提供者。
 * 配置地址由用户在本应用的音乐源页填写，形如：
 * <ul>
 *   <li>代码托管平台的原始文件直链</li>
 *   <li>用户自建或公开的静态站点</li>
 * </ul>
 * 
 * <pre>{@code
 * {
 *   "version": "1.0",
 *   "sources": [
 *     {
 *       "id": "tx-cyapi",
 *       "upstream": "cyapi",
 *       "requiresCredential": false,
 *       "secrets": [],
 *       "platforms": {
 *         "tx": {
 *           "qualities": ["128k", "320k"],
 *           "priority": 2,
 *           "timeoutMs": 4500,
 *           "apiUrl": "https://cyapi.top/API/qq_music.php?apikey=xxx&mid={mid}",
 *           "urlPath": ["data", "url"]
 *         }
 *       }
 *     }
 *   ]
 * }
 * }</pre>
 */
public class ThirdPartyMusicConfig {
    
    public static final String SUPPORTED_PLATFORMS = "wy,tx,kw,kg,mg";
    public static final List<String> SUPPORTED_QUALITIES = Arrays.asList("128k", "320k", "flac", "flac24bit");
    
    private String version;
    private List<SourceConfig> sources;
    private GlobalConfig global;
    
    public static class GlobalConfig {
        // 调度配置
        private int totalTimeoutMs = 8000;        // 总超时
        private int providerTimeoutMs = 4500;     // 单 provider 超时
        private int hedgeDelayMs = 1500;          // 延迟探测
        private int maxConcurrentProviders = 2;   // 并发数
        private int cacheTtlMs = 75000;           // 缓存 TTL
        private int cooldownMs = 60000;           // 失败冷却
        private int healthFailThreshold = 3;      // 失败阈值
        
        // 验证配置
        private int validateHeadTimeoutMs = 3000;    // HEAD 验证超时
        private int validateRangeTimeoutMs = 5000;   // Range GET 超时
        
        // 默认音质（按平台）
        private Map<String, String> defaultQuality = new HashMap<>();

        // Getters and Setters
        public int getTotalTimeoutMs() { return totalTimeoutMs; }
        public void setTotalTimeoutMs(int totalTimeoutMs) { this.totalTimeoutMs = totalTimeoutMs; }
        
        public int getProviderTimeoutMs() { return providerTimeoutMs; }
        public void setProviderTimeoutMs(int providerTimeoutMs) { this.providerTimeoutMs = providerTimeoutMs; }
        
        public int getHedgeDelayMs() { return hedgeDelayMs; }
        public void setHedgeDelayMs(int hedgeDelayMs) { this.hedgeDelayMs = hedgeDelayMs; }
        
        public int getMaxConcurrentProviders() { return maxConcurrentProviders; }
        public void setMaxConcurrentProviders(int maxConcurrentProviders) { this.maxConcurrentProviders = maxConcurrentProviders; }
        
        public int getCacheTtlMs() { return cacheTtlMs; }
        public void setCacheTtlMs(int cacheTtlMs) { this.cacheTtlMs = cacheTtlMs; }
        
        public int getCooldownMs() { return cooldownMs; }
        public void setCooldownMs(int cooldownMs) { this.cooldownMs = cooldownMs; }
        
        public int getHealthFailThreshold() { return healthFailThreshold; }
        public void setHealthFailThreshold(int healthFailThreshold) { this.healthFailThreshold = healthFailThreshold; }
        
        public int getValidateHeadTimeoutMs() { return validateHeadTimeoutMs; }
        public void setValidateHeadTimeoutMs(int validateHeadTimeoutMs) { this.validateHeadTimeoutMs = validateHeadTimeoutMs; }
        
        public int getValidateRangeTimeoutMs() { return validateRangeTimeoutMs; }
        public void setValidateRangeTimeoutMs(int validateRangeTimeoutMs) { this.validateRangeTimeoutMs = validateRangeTimeoutMs; }
        
        @Nullable
        public String getDefaultQuality(@NonNull String platform) {
            return defaultQuality.get(platform);
        }
        
        public void setDefaultQuality(@NonNull String platform, @NonNull String quality) {
            defaultQuality.put(platform, quality);
        }
        
        public Map<String, String> getDefaultQualityMap() {
            return new HashMap<>(defaultQuality);
        }
    }
    
    public static class SourceConfig {
        private String id;                            // Provider 唯一标识
        private String upstream;                      // 上游名称
        private boolean requiresCredential = false;   // 是否需要凭证
        private List<String> secrets = new ArrayList<>();  // 敏感信息（apikey等）
        private Map<String, PlatformConfig> platforms = new HashMap<>();  // 支持的平台
        
        // 全局配置引用（由 ThirdPartyMusicConfig 注入）
        private GlobalConfig global;
        
        // Getters and Setters
        @NonNull
        public String getId() { return id; }
        public void setId(@NonNull String id) { this.id = id; }
        
        @NonNull
        public String getUpstream() { return upstream; }
        public void setUpstream(@NonNull String upstream) { this.upstream = upstream; }
        
        public boolean isRequiresCredential() { return requiresCredential; }
        public void setRequiresCredential(boolean requiresCredential) { this.requiresCredential = requiresCredential; }
        
        @NonNull
        public List<String> getSecrets() { return Collections.unmodifiableList(secrets); }
        public void setSecrets(@NonNull List<String> secrets) { this.secrets = new ArrayList<>(secrets); }
        
        @NonNull
        public Map<String, PlatformConfig> getPlatforms() { return Collections.unmodifiableMap(platforms); }
        public void setPlatforms(@NonNull Map<String, PlatformConfig> platforms) { this.platforms = new HashMap<>(platforms); }
        
        public PlatformConfig getPlatformConfig(@NonNull String platform) {
            return platforms.get(platform);
        }
        
        public boolean supportsPlatform(@NonNull String platform) {
            return platforms.containsKey(platform);
        }
        
        public boolean supportsQuality(@NonNull String platform, @NonNull String quality) {
            PlatformConfig config = platforms.get(platform);
            return config != null && config.getQualities().contains(quality);
        }
        
        @Nullable
        public GlobalConfig getGlobal() {
            return global;
        }
        
        public void setGlobal(@Nullable GlobalConfig global) {
            this.global = global;
        }
    }
    
    public static class PlatformConfig {
        private List<String> qualities = new ArrayList<>();  // 支持的质量等级
        private int priority = 100;                          // 优先级（越小越优先）
        private int timeoutMs = 4500;                        // 超时时间
        
        // API 配置
        private String apiUrl;         // API 地址模板，支持占位符：{mid}, {songmid}, {songId}, {quality}, {songName}, {singer}
        private String method = "GET"; // HTTP 方法
        private Map<String, String> headers = new HashMap<>();  // 请求头
        private Map<String, String> params = new HashMap<>();   // URL 参数
        private String urlPath;       // 响应中 URL 路径（JSON Path 简化格式："data.url" 或 ["data", "url"]）
        
        // Getters and Setters
        @NonNull
        public List<String> getQualities() { return Collections.unmodifiableList(qualities); }
        public void setQualities(@NonNull List<String> qualities) { this.qualities = new ArrayList<>(qualities); }
        
        public int getPriority() { return priority; }
        public void setPriority(int priority) { this.priority = priority; }
        
        public int getTimeoutMs() { return timeoutMs; }
        public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
        
        @Nullable
        public String getApiUrl() { return apiUrl; }
        public void setApiUrl(@Nullable String apiUrl) { this.apiUrl = apiUrl; }
        
        @NonNull
        public String getMethod() { return method; }
        public void setMethod(@NonNull String method) { this.method = method; }
        
        @NonNull
        public Map<String, String> getHeaders() { return Collections.unmodifiableMap(headers); }
        public void setHeaders(@NonNull Map<String, String> headers) { this.headers = new HashMap<>(headers); }
        
        @NonNull
        public Map<String, String> getParams() { return Collections.unmodifiableMap(params); }
        public void setParams(@NonNull Map<String, String> params) { this.params = new HashMap<>(params); }
        
        @Nullable
        public String getUrlPath() { return urlPath; }
        public void setUrlPath(@Nullable String urlPath) { this.urlPath = urlPath; }
        
        // 辅助方法
        public boolean supportsQuality(@NonNull String quality) {
            return qualities.contains(quality);
        }
    }
    
    // Getters and Setters
    @Nullable
    public String getVersion() { return version; }
    public void setVersion(@Nullable String version) { this.version = version; }
    
    @Nullable
    public List<SourceConfig> getSources() { return sources != null ? Collections.unmodifiableList(sources) : null; }
    public void setSources(@Nullable List<SourceConfig> sources) { 
        this.sources = sources != null ? new ArrayList<>(sources) : null; 
    }
    
    @Nullable
    public GlobalConfig getGlobal() { return global; }
    public void setGlobal(@Nullable GlobalConfig global) { this.global = global; }
    
    // 辅助方法
    public SourceConfig getSourceById(@NonNull String id) {
        if (sources == null) return null;
        for (SourceConfig source : sources) {
            if (id.equals(source.getId())) {
                return source;
            }
        }
        return null;
    }
    
    public List<SourceConfig> getSourcesForPlatform(@NonNull String platform) {
        List<SourceConfig> result = new ArrayList<>();
        if (sources == null) return result;
        for (SourceConfig source : sources) {
            if (source.supportsPlatform(platform)) {
                result.add(source);
            }
        }
        return result;
    }
    
    /**
     * 获取平台支持的所有质量等级
     */
    @NonNull
    public List<String> getSupportedQualities(@NonNull String platform) {
        List<String> result = new ArrayList<>();
        if (sources == null) return result;
        
        Map<String, Boolean> qualitySet = new HashMap<>();
        for (SourceConfig source : sources) {
            PlatformConfig config = source.getPlatformConfig(platform);
            if (config != null) {
                for (String quality : config.getQualities()) {
                    qualitySet.put(quality, true);
                }
            }
        }
        
        // 按优先级排序
        for (String q : SUPPORTED_QUALITIES) {
            if (qualitySet.containsKey(q)) {
                result.add(q);
            }
        }
        
        return result;
    }
}
