package com.lykeke.launcher.music.source;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.lykeke.launcher.cloud.ExoPlayback;
import com.lykeke.launcher.music.Song;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * 把「远端曲目 + 来源配置」变成播放内核认得的一份来源。
 *
 * <p><b>它补的是哪一步</b>：{@code cloud/ExoPlayback.Source.remote(url, headers, label)} 从
 * 只产出 {@link RemoteTrack} 这种「描述」，没有产出「地址」。于是远端曲目在列表里画得出来、
 * 点下去没有地址可播——这就是上一轮误判成「要等流式播放下一版」的那件事。实际缺的只有
 * 拼地址这一步，而拼地址的纯函数已经在 {@link SourceUrl} 里（{@code subsonicStream} /
 * {@code embyStream}）。本类把它们接到 {@code ExoPlayback.Source} 上，链路就通了。
 *
 * <p><b>分层</b>：{@code music/source} 对 {@code cloud} 只有一个依赖，就是
 * {@code ExoPlayback.Source} 这个值对象（它只装 {@code File} / {@code url} / {@code headers} /
 * {@code label} 四个字段，没有任何播放逻辑）。本类<b>不持有</b> {@link ExoPlayback} 实例、
 * <b>不调用</b> {@code play()}——真正的播放由界面层把这份 Source 交给播放内核。
 * 这样依赖是单向的：{@code music/source} 知道「要播什么」，不知道「怎么播」。
 *
 * <p><b>为什么每次点播都要重算、不能缓存</b>：地址里带一次性凭据
 * （Subsonic 的 {@code t}/{@code s} 盐、Emby 的 {@code PlaySessionId}）。
 * 缓存一份 URL 反复用，轻则第二次播放被服务端判成重放，重则盐过期直接 401。
 * 所以 {@link #playable} 是纯函数，调用方在「点下去那一刻」调它。
 * {@link MergedSong} 因此<b>不缓存</b> Source，只持有 {@link RemoteTrack}。
 *
 * <p><b>拿不到地址时返回 {@code null} 而不抛</b>：配置没填完、Emby 缺用户 id、曲目 id 为空，
 * 这三种都是「此刻放不了」。返回 {@code null} 让界面能显示一句人话（{@link #explain}），
 * 抛异常则会把整页崩掉。
 *
 * <p>纯函数，零 {@code android.*}：可在 JVM 上直接单测。
 */
public final class SourcePlayable {

    private SourcePlayable() {
    }

    /**
     * 把一条远端曲目变成可播来源。
     *
     * <p>两家分流：
     * <ul>
     *   <li>Subsonic / Navidrome：地址走 {@code /rest/stream}，凭据在查询串里，故
     *       <b>headers 传 {@code null}</b>——空表也无害，但 {@code null} 才是
     *       「这次请求不需要额外头」的准确表达；</li>
     *   <li>Emby：地址走 {@code /Audio/{Id}/stream[.后缀]}，凭据走认证头，故
     *       headers 用 {@link SourceUrl#embyStreamHeaders}。</li>
     * </ul>
     *
     * @param config 来源配置（须是该曲目所属的那一份）
     * @param track  远端曲目
     * @return 播放来源；拼不出时返回 {@code null}（原因见 {@link #explain}）
     */
    public static ExoPlayback.Source playable(SourceConfig config, RemoteTrack track) {
        String reason = problem(config, track);
        if (!reason.isEmpty()) {
            return null;
        }
        return config.kind().protocol() == SourceKind.Protocol.EMBY
                ? embySource(config, track)
                : subsonicSource(config, track);
    }

    /**
     * 拼不出来时给人看的一句话（能拼出来时返回空串）。
     *
     * <p>与 {@link #playable} 分开，是为了让 {@code playable} 的签名只有一个返回值
     * （派单定的形态），而界面仍然能拿到「为什么点不动」。两处判定共用
     * {@link #problem}，不会出现「playable 说能播、explain 说不能播」的分叉。
     *
     * @param config 来源配置
     * @param track  远端曲目
     * @return 一句话；能播时为空串
     */
    public static String explain(SourceConfig config, RemoteTrack track) {
        return problem(config, track);
    }

    // ---------------- 内部 ----------------

    /**
     * 能否拼出地址；不能时返回原因，能时返回空串。
     *
     * <p>判定顺序按「用户最容易修的那一条先说」排：配置没了 → 曲目 id 没了 →
     * 地址没填 → 地址认不出主机名 → Emby 用户 id 没了。这样界面上永远先提示最能动手解决的那件事。
     *
     * {@link SourceConfig#configured()}（地址非空），而地址栏粘成 {@code http://} 时
     * 它非空、{@link SourceUrl#base} 却返回空串——于是 {@link #playable} 返回 {@code null}
     * 而 {@link #explain} 返回空串，界面会认为「这条本来能播」，点下去毫无反应。
     * 现在两处共用 {@code base()} 这个唯一判据，不会再出现这种自相矛盾。
     */
    private static String problem(SourceConfig config, RemoteTrack track) {
        if (config == null) {
            return "来源配置已不存在，请在设置里重新添加这个来源";
        }
        if (track == null || track.id.trim().isEmpty()) {
            return "这条曲目没有服务器 id，取不到流地址";
        }
        if (!config.configured()) {
            return "来源「" + config.name() + "」的地址没填完";
        }
        if (SourceUrl.base(config).isEmpty()) {
            return "来源「" + config.name() + "」的地址认不出主机名，请检查填写（形如 192.168.1.2:8096）";
        }
        if (config.kind().protocol() == SourceKind.Protocol.EMBY
                && (track.userId == null || track.userId.trim().isEmpty())) {
            return EmbyUsers.NO_USER_ID;
        }
        return "";
    }

    /** Subsonic / Navidrome：地址即凭据，无额外头。 */
    private static ExoPlayback.Source subsonicSource(SourceConfig config, RemoteTrack track) {
        String url = SourceUrl.subsonicStream(config, track.id);
        return url.isEmpty() ? null : ExoPlayback.Source.remote(url, null, track.title);
    }

    /**
     * Emby：地址 + 认证头。
     *
     * <p>缺 {@code userId} 时这里一定走不到——{@link #problem} 已经拦住了。
     * 之所以在 {@link #problem} 里拦而不是在这里拦，是为了让「为什么点不动」
     * 与「能不能播」用同一处判定，不会出现两套结论。
     */
    private static ExoPlayback.Source embySource(SourceConfig config, RemoteTrack track) {
        String url = SourceUrl.embyStream(config, track.id, track.userId,
                SourceUrl.newPlaySessionId(), track.suffix);
        return url.isEmpty() ? null
                : ExoPlayback.Source.remote(url, SourceUrl.embyStreamHeaders(config), track.title);
    }

    // ---------------- 第三方音乐源支持 ----------------

    /**
     * 第三方音源提供者的调度器（单例）。
     */
    private static final ScheduledExecutorService PROVIDER_EXECUTOR =
            Executors.newSingleThreadScheduledExecutor();

    /**
     * 第三方音源提供者缓存。
     */
    private static final ThirdPartyMusicSourceProviderCache PROVIDER_CACHE =
            new ThirdPartyMusicSourceProviderCache();

    /**
     * 把第三方音乐源配置的曲目变成可播来源。
     *
     * @param provider 第三方音源提供者
     * @param music    音乐信息
     * @param quality  音质（128k/320k/flac）
     * @return 播放来源；拼不出时返回 {@code null}
     */
    @Nullable
    public static ExoPlayback.Source playable(ThirdPartyMusicProvider provider, Song music, String quality) {
        PlayableResult result = provider.request(music, quality);
        if (result.isAvailable()) {
            return ExoPlayback.Source.remote(result.getUrl(), null, music.title);
        }
        return null;
    }

    /**
     * 获取第三方音源提供者。
     *
     * @param config     源配置
     * @param platform   平台（tx/kw/kg/wy/mg）
     * @param quality    音质
     * @return 音源提供者；不可用时返回 {@code null}
     */
    @Nullable
    public static ThirdPartyMusicProvider getProvider(ThirdPartyMusicConfig.SourceConfig config,
                                                       String platform, String quality) {
        return PROVIDER_CACHE.getProvider(config, platform, quality, PROVIDER_EXECUTOR);
    }

    /**
     * 获取平台支持的所有音质。
     *
     * @param config   源配置
     * @param platform 平台
     * @return 支持的音质列表
     */
    @NonNull
    public static List<String> getSupportedQualities(ThirdPartyMusicConfig.SourceConfig config, String platform) {
        ThirdPartyMusicProvider provider = getProvider(config, platform, null);
        if (provider != null) {
            return provider.getSupportedQualities(platform);
        }
        return Provider.EMPTY_QUALITIES;
    }

    // ---------------- MusicSource.Provider 接口定义 ----------------

    /**
     * 音质不可用状态。
     */
    public static class PlayableStatus {
        public static final PlayableStatus AVAILABLE = new PlayableStatus("AVAILABLE");
        public static final PlayableStatus ERROR = new PlayableStatus("ERROR");
        public static final PlayableStatus NOT_SUPPORTED = new PlayableStatus("NOT_SUPPORTED");

        private final String name;

        PlayableStatus(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * 可播放结果。
     */
    public static class PlayableResult {
        private final PlayableStatus status;
        private final String url;
        private final String message;

        public PlayableResult(String url) {
            this.status = PlayableStatus.AVAILABLE;
            this.url = url;
            this.message = null;
        }

        public PlayableResult(PlayableStatus status, String message) {
            this.status = status;
            this.url = null;
            this.message = message;
        }

        public boolean isAvailable() {
            return status == PlayableStatus.AVAILABLE;
        }

        @Nullable
        public String getUrl() {
            return url;
        }

        @Nullable
        public String getMessage() {
            return message;
        }

        @NonNull
        public PlayableStatus getStatus() {
            return status;
        }
    }

    /**
     * 音源提供者接口。
     */
    public interface Provider {
        List<String> EMPTY_QUALITIES = Collections.emptyList();

        /**
         * 获取提供者 ID。
         */
        @NonNull
        String getId();

        /**
         * 获取上游地址。
         */
        @NonNull
        String getUpstream();

        /**
         * 是否需要凭证。
         */
        boolean requiresCredential();

        /**
         * 获取密钥列表。
         */
        @NonNull
        List<String> getSecrets();

        /**
         * 是否支持指定平台。
         */
        boolean supportsPlatform(@NonNull String platform);

        /**
         * 是否支持指定音质。
         */
        boolean supportsQuality(@NonNull String platform, @NonNull String quality);

        /**
         * 获取支持的音质列表。
         */
        @NonNull
        List<String> getSupportedQualities(@NonNull String platform);

        /**
         * 获取优先级（数值越大优先级越高）。
         */
        int getPriority();

        /**
         * 获取超时时间（毫秒）。
         */
        int getTimeoutMs();

        /**
         * 请求播放地址。
         */
        @NonNull
        PlayableResult request(@NonNull Song music, @NonNull String quality);
    }
}

