package com.lykeke.launcher.music.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;

/**
 * 第三方音源提供者缓存
 * 
 * <p>管理 {@link ThirdPartyMusicProvider} 的生命周期和复用。
 * 同一个配置+平台+质量组合只创建一个 provider 实例。
 */
class ThirdPartyMusicSourceProviderCache {
    
    private final ConcurrentHashMap<CacheKey, ThirdPartyMusicProvider> cache = new ConcurrentHashMap<>();
    
    private static class CacheKey {
        private final String sourceId;
        private final String platform;
        private final String quality;
        
        CacheKey(String sourceId, String platform, String quality) {
            this.sourceId = sourceId;
            this.platform = platform;
            this.quality = quality;
        }
        
        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            CacheKey cacheKey = (CacheKey) o;
            return sourceId.equals(cacheKey.sourceId) &&
                    platform.equals(cacheKey.platform) &&
                    (quality == null ? cacheKey.quality == null : quality.equals(cacheKey.quality));
        }
        
        @Override
        public int hashCode() {
            int result = sourceId.hashCode();
            result = 31 * result + platform.hashCode();
            result = 31 * result + (quality != null ? quality.hashCode() : 0);
            return result;
        }
    }
    
    @Nullable
    public ThirdPartyMusicProvider getProvider(@NonNull ThirdPartyMusicConfig.SourceConfig config,
                                               @NonNull String platform,
                                               @Nullable String quality,
                                               @NonNull ScheduledExecutorService executor) {
        CacheKey key = new CacheKey(config.getId(), platform, quality);

        // 先把结果准备好再 put 进去，而不是用 computeIfAbsent + lambda：
        // minSdk 19 上 D8 会把 lambda desugar 成 java.util.function.Function ——
        // 那是 API 24 才有的类型，Dalvik 上 link 阶段就失败（Failed resolving ...
        // interface 'Ljava/util/function/Function;'），随后的 NoClassDefFoundError
        // 会让 VFY 把这个方法后半段整段作废。这里不依赖任何 java.util.function。
        ThirdPartyMusicProvider existing = cache.get(key);
        if (existing != null) {
            return existing;
        }
        ThirdPartyMusicProvider created = create(config, platform, quality, executor);
        if (created == null) {
            return null;
        }
        ThirdPartyMusicProvider raced = cache.putIfAbsent(key, created);
        return raced != null ? raced : created;
    }

    @Nullable
    private ThirdPartyMusicProvider create(@NonNull ThirdPartyMusicConfig.SourceConfig config,
                                          @NonNull String platform,
                                          @Nullable String quality,
                                          @NonNull ScheduledExecutorService executor) {
        ThirdPartyMusicConfig.PlatformConfig platformConfig = config.getPlatforms().get(platform);
        if (platformConfig == null || (quality != null && !platformConfig.getQualities().contains(quality))) {
            return null;
        }
        return new ThirdPartyMusicProvider(config, platformConfig, platform, executor);
    }
    
    public void removeProvider(@NonNull String sourceId, @NonNull String platform, @Nullable String quality) {
        CacheKey key = new CacheKey(sourceId, platform, quality);
        cache.remove(key);
    }
    
    public void clear() {
        cache.clear();
    }
}
