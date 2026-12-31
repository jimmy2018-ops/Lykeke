package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.KeyValueStore;
import com.lykeke.launcher.music.Music;
import com.lykeke.launcher.music.Song;
import com.lykeke.launcher.music.Source;
import com.lykeke.launcher.music.source.js.JsScriptSourceManager;
import com.lykeke.launcher.net.HttpJsonFetcher;

import java.io.IOException;
import java.util.List;

/**
 * 第三方音乐源桥接：URL 存取、JSON 拉取与 {@link SourcePlayable} 取流打通。
 *
 * <p><b>两种音源格式</b>：同一个输入框收两种地址——
 * <ul>
 *   <li><b>JSON 配置</b>（以 {@code {} 开头）：走 {@link ThirdPartyMusicConfig} 那套声明式取流；</li>
 *   <li><b>JS 脚本</b>（形如 {@code https://.../xxx.js}）：走 {@link JsScriptSourceManager}
 *       在 QuickJS 里跑脚本取流。</li>
 * </ul>
 * 判据放在 {@link #isScriptUrl}：<b>只看地址形态，不靠拉一遍内容再猜</b>——
 * 用户粘贴后要立刻知道填对了没有，而拉内容需要网络、需要等，还会把一次误填变成一次慢响应。
 *
 * <p><b>网络时机</b>：{@link #fetchConfig} 与 {@link #resolveStream} 都是阻塞网络调用，
 * 调用方必须放到 IO 线程执行（与 {@link Music} 的既有纪律一致）。
 *
 * <p><b>协议</b>：配置 JSON 走本包已有的 {@link ThirdPartyMusicConfig}（音源配置结构），
 * 取流走 {@link SourcePlayable#getProvider}（自带 Provider 缓存与调度器）。
 */
public final class ThirdPartyMusicSource {

    /** 落盘键名（同一个偏好文件里只有这一处读写它）。 */
    public static final String CONFIG_URL_KEY = "third_party_music_source_url";

    private static final String DEFAULT_QUALITY = "320k";
    /** 脚本地址的写法标记：路径以它结尾就按 JS 音源处理。 */
    private static final String SCRIPT_SUFFIX = ".js";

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
     * 判断地址是 JS 脚本音源还是 JSON 配置音源。
     *
     * <p><b>为什么看后缀就够</b>：JSON 音源的地址由提供方给出，形态是
     * {@code .../config.json} 或一个接口；脚本音源一律以 {@code .js} 结尾（脚本网关的
     * 分发约定）。带 query 的情形（{@code xxx.js?v=2}）也要认，所以先剥 query 与 hash
     * 再判后缀——否则换个版本号就被误判成 JSON，用户会看到「配置里没有可用音源」。
     *
     * @param rawUrl 用户填的地址
     * @return {@code true} 表示按 JS 脚本处理
     */
    public static boolean isScriptUrl(String rawUrl) {
        String url = rawUrl == null ? "" : rawUrl.trim();
        if (!isHttpUrl(url)) {
            return false;
        }
        int cut = url.length();
        int query = url.indexOf('?');
        if (query >= 0) {
            cut = query;
        }
        int hash = url.indexOf('#');
        if (hash >= 0 && hash < cut) {
            cut = hash;
        }
        String path = url.substring(0, cut).toLowerCase(java.util.Locale.ROOT);
        return path.endsWith(SCRIPT_SUFFIX);
    }

    /**
     * 给一首歌解析第三方播放地址并包成 {@link SourcePlayable} 可用的远端 Source。
     *
     * <p>两种音源在此分流：脚本源交给 {@link JsScriptSourceManager}（首次点击才装载引擎），
     * 声明式源走原来的 provider 循环。两边都对调用方是同一种返回值。
     *
     * @param quality 期望音质；该平台不支持时自动回退到源支持的音质
     * @return 远端播放来源；未配置 URL / 无匹配源 / 上游失败时返回 {@code null}
     */
    public static com.lykeke.launcher.cloud.ExoPlayback.Source resolveStream(
            KeyValueStore store, Song music, String quality) throws IOException {
        if (music == null || music.provider == null) {
            return null;
        }
        String url = getUrl(store);
        if (isScriptUrl(url)) {
            return resolveByScript(url, music, quality);
        }
        String platform = platformOf(music.provider);
        ThirdPartyMusicConfig config = fetchConfig(url);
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

    /**
     * 走 JS 脚本取流。
     *
     * <p>脚本引擎是<b>懒装</b>的：{@link JsScriptSourceManager} 构造时不碰 native，
     * 第一次调用到这里才装载 QuickJS。桌面首屏因此没有 JNI 加载成本。
     *
     * @param scriptUrl 脚本地址
     * @param music     歌
     * @param quality   期望音质
     * @return 远端 Source；取不到时 {@code null}（由上层给「没给出可播地址」的提示）
     */
    private static com.lykeke.launcher.cloud.ExoPlayback.Source resolveByScript(
            String scriptUrl, Song music, String quality) {
        String streamUrl = JsScriptSourceManager.shared(DEFAULT_SCRIPT_FACTORY)
                .resolveStreamUrl(scriptUrl, music, quality);
        if (streamUrl.isEmpty()) {
            return null;
        }
        return com.lykeke.launcher.cloud.ExoPlayback.Source.remote(streamUrl, null, music.title);
    }

    /** 生产用的引擎工厂：造 QuickJS 真身。测试通过 {@link JsScriptSourceManager#shared} 自行注入。 */
    private static final JsScriptSourceManager.Factory DEFAULT_SCRIPT_FACTORY =
            new JsScriptSourceManager.Factory() {
                @Override
                public com.lykeke.launcher.music.source.js.JsEngineHost create(String scriptUrl) {
                    return com.lykeke.launcher.music.source.js.JsScriptRuntime.create(scriptUrl);
                }
            };

    /** 业务来源枚举 → 音源配置里的平台代号（与各平台的通用简称口径一致）。 */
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
