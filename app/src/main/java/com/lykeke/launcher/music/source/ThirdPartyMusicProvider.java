package com.lykeke.launcher.music.source;

import static com.lykeke.launcher.music.source.SourcePlayable.PlayableStatus;
import static com.lykeke.launcher.music.source.SourcePlayable.PlayableResult;

import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.net.Http;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 第三方音乐源适配器
 *
 * <p>将 {@link ThirdPartyMusicConfig.SourceConfig} 转换为可执行的音源提供者。
 * 调用协议是「用户提供一份 JSON 配置，配置里写明每个平台的取流接口」，支持：
 * <ul>
 *   <li>HTTP API 调用（GET / POST）</li>
 *   <li>地址与参数里的占位符替换（{@code {mid}} {@code {songmid}} {@code {songId}}
 *       {@code {quality}} {@code {songName}} {@code {title}} {@code {singer}}）</li>
 *   <li>响应中按点分路径取播放地址</li>
 *   <li>自定义请求头与参数（含 UA，整表透传给 HTTP 客户端）</li>
 *   <li>失败重试与健康状态跟踪</li>
 * </ul>
 *
 * <p>拼地址与编码的规则收在 {@link ThirdPartyRequestBuilder}，本类只管取回响应与解析结果。
 */
public class ThirdPartyMusicProvider implements SourcePlayable.Provider {
    
    private static final String TAG = "ThirdPartyProvider";
    
    private final ThirdPartyMusicConfig.SourceConfig config;
    private final ThirdPartyMusicConfig.PlatformConfig platformConfig;
    private final String platform;
    private final ScheduledExecutorService executor;
    
    // 健康状态
    private int failCount = 0;
    private long lastFailTime = 0;
    private boolean health = true;
    
    public ThirdPartyMusicProvider(
            @NonNull ThirdPartyMusicConfig.SourceConfig config,
            @NonNull ThirdPartyMusicConfig.PlatformConfig platformConfig,
            @NonNull String platform,
            @NonNull ScheduledExecutorService executor) {
        this.config = config;
        this.platformConfig = platformConfig;
        this.platform = platform;
        this.executor = executor;
    }
    
    @NonNull
    @Override
    public String getId() {
        return config.getId();
    }
    
    @NonNull
    @Override
    public String getUpstream() {
        return config.getUpstream();
    }
    
    @Override
    public boolean requiresCredential() {
        return config.isRequiresCredential();
    }
    
    @NonNull
    @Override
    public List<String> getSecrets() {
        return config.getSecrets();
    }
    
    @Override
    public boolean supportsPlatform(@NonNull String p) {
        return platform.equals(p);
    }
    
    @Override
    public boolean supportsQuality(@NonNull String p, @NonNull String q) {
        return platform.equals(p) && platformConfig.getQualities().contains(q);
    }
    
    @NonNull
    @Override
    public List<String> getSupportedQualities(@NonNull String p) {
        if (!platform.equals(p)) {
            return SourcePlayable.Provider.EMPTY_QUALITIES;
        }
        return platformConfig.getQualities();
    }
    
    @Override
    public int getPriority() {
        return platformConfig.getPriority();
    }
    
    @Override
    public int getTimeoutMs() {
        return platformConfig.getTimeoutMs();
    }
    
    // 健康状态管理
    public boolean isHealthy() {
        if (!health) {
            long cooldownMs = getCooldownMs();
            if (System.currentTimeMillis() - lastFailTime >= cooldownMs) {
                health = true;
            }
        }
        return health;
    }
    
    public void noteSuccess() {
        failCount = 0;
        health = true;
    }
    
    public void noteFailure() {
        failCount++;
        lastFailTime = System.currentTimeMillis();
        if (failCount >= getHealthFailThreshold()) {
            health = false;
        }
    }
    
    // 拼请求：占位符换值 + 逐值编码，规则全在 ThirdPartyRequestBuilder
    @Nullable
    private ThirdPartyRequestBuilder builderFor(@NonNull Song music, @NonNull String quality) {
        if (TextUtils.isEmpty(platformConfig.getApiUrl())) {
            Log.w(TAG, "API URL is empty for source: " + config.getId());
            return null;
        }
        return new ThirdPartyRequestBuilder(platformConfig.getApiUrl(), platformConfig.getParams());
    }

    @NonNull
    @Override
    public PlayableResult request(@NonNull Song music, @NonNull String quality) {
        if (!isHealthy()) {
            Log.w(TAG, "Provider is unhealthy: " + config.getId());
            return new PlayableResult(PlayableStatus.ERROR, "Provider is unhealthy");
        }

        ThirdPartyRequestBuilder builder = builderFor(music, quality);
        if (builder == null) {
            return new PlayableResult(PlayableStatus.ERROR, "Failed to build URL");
        }
        Map<String, String> values = ThirdPartyRequestBuilder.valuesFor(
                music.id, music.title, music.artist, quality);

        String method = platformConfig.getMethod();
        try {
            if ("POST".equalsIgnoreCase(method)) {
                return executePost(builder, values, music, quality);
            }
            if (!"GET".equalsIgnoreCase(method)) {
                Log.w(TAG, "Unsupported HTTP method: " + method + ", fallback to GET");
            }
            return executeGet(builder, values, music, quality);
        } catch (IOException e) {
            Log.e(TAG, "Request failed for source: " + config.getId(), e);
            noteFailure();
            return new PlayableResult(PlayableStatus.ERROR, "Request failed: " + e.getMessage());
        }
    }

    @NonNull
    private PlayableResult executeGet(@NonNull ThirdPartyRequestBuilder builder,
                                      @NonNull Map<String, String> values,
                                      @NonNull Song music, @NonNull String quality) throws IOException {
        String url = builder.buildGetUrl(values);
        if (url == null) {
            Log.w(TAG, "Unresolved placeholder in apiUrl for source: " + config.getId());
            noteFailure();
            return new PlayableResult(PlayableStatus.ERROR, "Unresolved placeholder in apiUrl");
        }
        String body = Http.get(url, referer(), platformConfig.getHeaders());
        return parseResponse(body, music, quality);
    }

    @NonNull
    private PlayableResult executePost(@NonNull ThirdPartyRequestBuilder builder,
                                       @NonNull Map<String, String> values,
                                       @NonNull Song music, @NonNull String quality) throws IOException {
        String url = ThirdPartyRequestBuilder.resolve(platformConfig.getApiUrl(), values);
        if (ThirdPartyRequestBuilder.hasPlaceholder(url)) {
            Log.w(TAG, "Unresolved placeholder in apiUrl for source: " + config.getId());
            noteFailure();
            return new PlayableResult(PlayableStatus.ERROR, "Unresolved placeholder in apiUrl");
        }
        String body = Http.postForm(url, builder.buildEncodedBody(values),
                referer(), platformConfig.getHeaders());
        return parseResponse(body, music, quality);
    }

    /** 配置里写明的来源页；键不区分大小写（配置作者常写成小写）。 */
    @Nullable
    private String referer() {
        Map<String, String> headers = platformConfig.getHeaders();
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, String> e : headers.entrySet()) {
            if ("referer".equalsIgnoreCase(e.getKey())) {
                return e.getValue();
            }
        }
        return null;
    }
    
    @NonNull
    private PlayableResult parseResponse(@NonNull String body, @NonNull Song music, @NonNull String quality) {
        try {
            String urlPath = platformConfig.getUrlPath();
            
            // 如果没有指定路径，尝试解析为直接 URL
            if (TextUtils.isEmpty(urlPath)) {
                // 尝试各种可能的字段名
                String url = extractUrlFromJson(body, 
                        new String[]{"url", "link", "download_url", "play_url", "file", "data", "songUrl", "song_url", "playUrl"});
                if (url != null && isValidUrl(url)) {
                    noteSuccess();
                    return new PlayableResult(url);
                }
            } else {
                // 使用 JSON Path 解析
                String url = extractByUrlPath(body, urlPath);
                if (url != null && isValidUrl(url)) {
                    noteSuccess();
                    return new PlayableResult(url);
                }
            }
            
            Log.w(TAG, "Failed to extract URL from response for source: " + config.getId());
            noteFailure();
            return new PlayableResult(PlayableStatus.ERROR, "Failed to extract URL");
            
        } catch (Exception e) {
            Log.e(TAG, "Failed to parse response: " + body, e);
            noteFailure();
            return new PlayableResult(PlayableStatus.ERROR, "Parse error: " + e.getMessage());
        }
    }
    
    @Nullable
    private String extractUrlFromJson(@NonNull String json, @NonNull String[] keys) {
        try {
            JSONObject obj = new JSONObject(json);
            String direct = findKeyInObject(obj, keys);
            return direct != null ? direct : findKeyInDataArray(obj.optJSONArray("data"), keys);
        } catch (JSONException e) {
            Log.e(TAG, "JSON parse error", e);
            return null;
        }
    }

    @Nullable
    private String findKeyInObject(JSONObject obj, String[] keys) {
        for (String key : keys) {
            String url = obj.optString(key);
            if (!TextUtils.isEmpty(url) && isValidUrl(url)) {
                return url;
            }
            String nested = key.contains(".") ? readNested(obj, key) : null;
            if (nested != null) {
                return nested;
            }
        }
        return null;
    }

    @Nullable
    private String findKeyInDataArray(JSONArray arr, String[] keys) {
        if (arr == null) {
            return null;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject item = arr.optJSONObject(i);
            if (item == null) {
                continue;
            }
            for (String key : keys) {
                String url = item.optString(key);
                if (!TextUtils.isEmpty(url) && isValidUrl(url)) {
                    return url;
                }
            }
        }
        return null;
    }

    @Nullable
    private String readNested(JSONObject obj, String path) {
        String[] parts = path.split("\\.");
        JSONObject current = obj;
        for (int i = 0; i < parts.length - 1; i++) {
            current = current.optJSONObject(parts[i]);
            if (current == null) {
                return null;
            }
        }
        String url = current.optString(parts[parts.length - 1]);
        return !TextUtils.isEmpty(url) && isValidUrl(url) ? url : null;
    }
    
    @Nullable
    private String extractByUrlPath(@NonNull String json, @NonNull String urlPath) {
        try {
            if (urlPath.contains(".")) {
                String[] parts = urlPath.split("\\.");
                JSONObject obj = new JSONObject(json);
                JSONObject current = obj;
                
                for (int i = 0; i < parts.length - 1; i++) {
                    current = current.optJSONObject(parts[i]);
                    if (current == null) return null;
                }
                
                String lastKey = parts[parts.length - 1];
                String url = current.optString(lastKey);
                if (!TextUtils.isEmpty(url) && isValidUrl(url)) {
                    return url;
                }
            } else {
                JSONObject obj = new JSONObject(json);
                String url = obj.optString(urlPath);
                if (!TextUtils.isEmpty(url) && isValidUrl(url)) {
                    return url;
                }
            }
        } catch (JSONException e) {
            Log.e(TAG, "JSON parse error for path: " + urlPath, e);
        }
        
        return null;
    }
    
    private boolean isValidUrl(@Nullable String url) {
        if (TextUtils.isEmpty(url)) return false;
        
        // 简单验证
        return url.startsWith("http://") || url.startsWith("https://");
    }
    
    // 配置获取
    private int getCooldownMs() {
        ThirdPartyMusicConfig.GlobalConfig global = config.getGlobal();
        return global != null ? global.getCooldownMs() : 60000;
    }
    
    private int getHealthFailThreshold() {
        ThirdPartyMusicConfig.GlobalConfig global = config.getGlobal();
        return global != null ? global.getHealthFailThreshold() : 3;
    }
}
