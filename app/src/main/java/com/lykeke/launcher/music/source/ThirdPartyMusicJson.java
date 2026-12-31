package com.lykeke.launcher.music.source;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 把第三方配置 JSON 解析成 {@link ThirdPartyMusicConfig}。
 *
 * <p><b>容错</b>：缺 {@code id} 时补 {@code source_<序号>}（缓存键直接拿 id 做哈希，不能为 null）；
 * 空 {@code platforms} 或空 {@code sources} 不抛，由调用方判空给出「配置里没有可用源」。
 */
final class ThirdPartyMusicJson {

    private ThirdPartyMusicJson() {
    }

    static ThirdPartyMusicConfig parse(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        ThirdPartyMusicConfig config = new ThirdPartyMusicConfig();
        config.setVersion(root.optString("version", ""));
        config.setGlobal(parseGlobal(root.optJSONObject("global")));
        List<ThirdPartyMusicConfig.SourceConfig> sources = new ArrayList<>();
        JSONArray arr = root.optJSONArray("sources");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item != null) {
                    ThirdPartyMusicConfig.SourceConfig src = parseSource(item, i);
                    src.setGlobal(config.getGlobal());
                    sources.add(src);
                }
            }
        }
        config.setSources(sources);
        return config;
    }

    private static ThirdPartyMusicConfig.SourceConfig parseSource(JSONObject item, int index) {
        ThirdPartyMusicConfig.SourceConfig src = new ThirdPartyMusicConfig.SourceConfig();
        String id = item.optString("id", "").trim();
        src.setId(id.isEmpty() ? "source_" + index : id);
        src.setUpstream(item.optString("upstream", ""));
        src.setRequiresCredential(item.optBoolean("requiresCredential", false));
        src.setSecrets(toStringList(item.optJSONArray("secrets")));
        Map<String, ThirdPartyMusicConfig.PlatformConfig> platforms = new HashMap<>();
        JSONObject obj = item.optJSONObject("platforms");
        if (obj != null) {
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject p = obj.optJSONObject(key);
                if (p != null) {
                    platforms.put(key, parsePlatform(p));
                }
            }
        }
        src.setPlatforms(platforms);
        return src;
    }

    private static ThirdPartyMusicConfig.PlatformConfig parsePlatform(JSONObject obj) {
        ThirdPartyMusicConfig.PlatformConfig p = new ThirdPartyMusicConfig.PlatformConfig();
        p.setQualities(toStringList(obj.optJSONArray("qualities")));
        p.setPriority(obj.optInt("priority", 100));
        p.setTimeoutMs(obj.optInt("timeoutMs", 4500));
        if (obj.has("apiUrl")) {
            p.setApiUrl(obj.optString("apiUrl", null));
        }
        p.setMethod(obj.optString("method", "GET"));
        p.setHeaders(toStringMap(obj.optJSONObject("headers")));
        p.setParams(toStringMap(obj.optJSONObject("params")));
        if (obj.has("urlPath")) {
            p.setUrlPath(obj.optString("urlPath", null));
        }
        return p;
    }

    private static List<String> toStringList(JSONArray arr) {
        List<String> out = new ArrayList<>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (!v.isEmpty()) {
                    out.add(v);
                }
            }
        }
        return out;
    }

    private static Map<String, String> toStringMap(JSONObject obj) {
        Map<String, String> out = new HashMap<>();
        if (obj != null) {
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                out.put(key, obj.optString(key, ""));
            }
        }
        return out;
    }

    private static ThirdPartyMusicConfig.GlobalConfig parseGlobal(JSONObject obj) {
        ThirdPartyMusicConfig.GlobalConfig g = new ThirdPartyMusicConfig.GlobalConfig();
        if (obj != null) {
            g.setTotalTimeoutMs(obj.optInt("totalTimeoutMs", g.getTotalTimeoutMs()));
            g.setProviderTimeoutMs(obj.optInt("providerTimeoutMs", g.getProviderTimeoutMs()));
            g.setCacheTtlMs(obj.optInt("cacheTtlMs", g.getCacheTtlMs()));
        }
        return g;
    }
}
