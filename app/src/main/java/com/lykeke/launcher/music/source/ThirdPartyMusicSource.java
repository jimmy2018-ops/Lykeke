package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.KeyValueStore;
import com.lykeke.launcher.music.Music;
import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;
import com.lykeke.launcher.net.HttpJsonFetcher;

import java.io.IOException;
import java.util.List;

/**
 * 第三方音乐源桥接：URL 存取、JSON 拉取与 {@link SourcePlayable} 取流打通。
 *
 * <p><b>网络时机</b>：{@link #fetchConfig} 与 {@link #resolveStream} 都是阻塞网络调用，
 * 调用方必须放到 IO 线程执行（与 {@link Music} 的既有纪律一致）。
 *
 * <p><b>协议</b>：配置 JSON 走本包已有的 {@link ThirdPartyMusicConfig}（lx-music-source 结构），
 * 取流走 {@link SourcePlayable#getProvider}（自带 Provider 缓存与调度器）。
 */
public final class ThirdPartyMusicSource {

    /** 落盘键名（同一个偏好文件里只有这一处读写它）。 */
    public static final String CONFIG_URL_KEY = "third_party_music_source_url";

    private static final String DEFAULT_QUALITY = "320k";

    private ThirdPartyMusicSource() {
    }

    /** 读已保存的配置 URL（未保存返回空串）。 */
    public static String getUrl(KeyValueStore store) {
        return store == null ? "" : store.get(CONFIG_URL_KEY, "");
    }

    /**
     * 校验并保存 URL；非法地址返回 {@code false} 且不落盘。
     * 只允许 {@code http://} / {@code https://}，长度 ≤ 2048，防止误粘整段文本。
     */
    public static boolean saveUrl(KeyValueStore store, String rawUrl) {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (!isHttpUrl(url) || store == null) {
            return false;
        }
        return store.put(CONFIG_URL_KEY, url);
    }

    /** 拉取并解析第三方配置 JSON（阻塞，须在 IO 线程调）。 */
    public static ThirdPartyMusicConfig fetchConfig(String rawUrl) throws IOException {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (!isHttpUrl(url)) {
            throw new IOException("invalid url");
        }
        HttpJsonFetcher.Result reply = HttpJsonFetcher.get(url, null);
        if (!reply.ok() || reply.body == null) {
            throw new IOException("http failed: " + reply.status + " " + reply.error);
        }
        ThirdPartyMusicConfig config;
        try {
            config = ThirdPartyMusicJson.parse(reply.body);
        } catch (org.json.JSONException e) {
            throw new IOException("bad json: " + e.getMessage());
        }
        if (config.getSources() == null || config.getSources().isEmpty()) {
            throw new IOException("no sources in config");
        }
        return config;
    }

    /**
     * 给一首歌解析第三方播放地址并包成 {@link SourcePlayable} 可用的远端 Source。
     *
     * @param quality 期望音质；该平台不支持时自动回退到源支持的音质
     * @return 远端播放来源；未配置 URL / 无匹配源 / 上游失败时返回 {@code null}
     */
    public static com.lykeke.launcher.cloud.ExoPlayback.Source resolveStream(
            KeyValueStore store, Song music, String quality) throws IOException {
        if (music == null || music.provider == null) {
            return null;
        }
        String platform = platformOf(music.provider);
        ThirdPartyMusicConfig config = fetchConfig(getUrl(store));
        List<ThirdPartyMusicConfig.SourceConfig> candidates = config.getSourcesForPlatform(platform);
        for (ThirdPartyMusicConfig.SourceConfig src : candidates) {
            String q = pickQuality(src, platform, quality);
            if (q == null) {
                continue;
            }
            ThirdPartyMusicProvider provider = SourcePlayable.getProvider(src, platform, q);
            if (provider != null) {
                SourcePlayable.PlayableResult result = provider.request(music, q);
                if (result.isAvailable() && result.getUrl() != null) {
                    return com.lykeke.launcher.cloud.ExoPlayback.Source
                            .remote(result.getUrl(), null, music.title);
                }
            }
        }
        return null;
    }

    /** 业务来源枚举 → lx-music-source 平台代号（与上游文档口径一致）。 */
    static String platformOf(Source source) {
        if (source == Source.QQ) {
            return "tx";
        }
        if (source == Source.NETEASE) {
            return "wy";
        }
        return "kg";
    }

    private static String pickQuality(ThirdPartyMusicConfig.SourceConfig src,
                                      String platform, String want) {
        if (want != null && src.supportsQuality(platform, want)) {
            return want;
        }
        if (src.supportsQuality(platform, DEFAULT_QUALITY)) {
            return DEFAULT_QUALITY;
        }
        List<String> supported = src.getPlatformConfig(platform).getQualities();
        return supported.isEmpty() ? null : supported.get(0);
    }

    private static boolean isHttpUrl(String url) {
        return url.length() <= 2048
                && (url.startsWith("http://") || url.startsWith("https://"));
    }
}
