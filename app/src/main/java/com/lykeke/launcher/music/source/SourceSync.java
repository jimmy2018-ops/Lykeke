package com.lykeke.launcher.music.source;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 从一个 {@link SourceConfig} 拉到远端曲目列表（业务层）。
 *
 * <p><b>职责边界</b>：本类只做「拼地址 → 取 JSON → 交给解析器 → 汇总」，
 * 不含任何 Android 类型、不碰界面、不起线程（线程由调用方给，见 {@link #syncAsync}）。
 * 于是「401 怎么报」「一个来源坏了会不会带垮其余的」「取消怎么停」都能在 JVM 上单测。
 *
 * <p><b>两家的取数路径</b>：
 * <ul>
 *   <li>Subsonic / Navidrome：先 {@code getAlbumList2} 拿专辑；若响应里内联了曲目就直接用，
 *       否则对每个专辑再取 {@code getAlbum} 里的 {@code song[]}。
 *       <b>专辑数有上限</b>（{@link #MAX_ALBUMS}）：一次进曲库页最多发这么多请求，
 *       再多就是让用户在门口等几分钟，而不是「等它慢慢拉完」；</li>
 *   <li>Emby：一次 {@code /emby/Items} 就够了（{@code Recursive=true}）。</li>
 * </ul>
 *
 * <p><b>取消</b>：{@link #cancel()} 置一个 volatile 标记，循环每取一个专辑检查一次。
 * 已经在路上的那次请求不会被打断（HTTP 层没有可中断的连接），但它返回后立刻退出，
 * 不再发下一个——车机上「切走页面还继续拉二十个专辑」正是要避免的那件事。
 *
 * <p><b>失败口径</b>：单个来源失败<b>只影响它自己</b>，{@link Result#errors} 里记一条人话，
 * 其余来源照常汇总。全部失败时界面显示第一条错误——不显示「加载失败」这种什么都不说的句子。
 */
public final class SourceSync {

    /** 一个来源最多取多少个专辑的曲目（每取一个是一次请求）。 */
    public static final int MAX_ALBUMS = 20;

    private final JsonFetcher fetcher;
    /** 每个 Emby 来源一份用户 id 缓存（键为 {@link SourceConfig#identity()}）。 */
    private final Map<String, EmbyUsers> users = new HashMap<String, EmbyUsers>();
    /** 取消标记；{@code volatile} 因为它由界面线程写、同步线程读。 */
    private volatile boolean cancelled;
    /** 已发出的请求数（诊断 / 单测用：「取消之后不再发请求」要有据可查）。 */
    private volatile int requests;

    /**
     * @param fetcher 网络出口；不可为 {@code null}
     */
    public SourceSync(JsonFetcher fetcher) {
        if (fetcher == null) {
            throw new IllegalArgumentException("fetcher 不能为 null");
        }
        this.fetcher = fetcher;
    }

    /** 请求取消：之后不再发起新请求，正在等的那次返回后立刻收尾。可重复调用。 */
    public void cancel() {
        cancelled = true;
    }

    /** 是否已被取消。 */
    public boolean cancelled() {
        return cancelled;
    }

    /** 已经发出的请求数。 */
    public int requests() {
        return requests;
    }

    /**
     * 极简执行器抽象（{@code java.util.concurrent.Executor} 已够用，这里只为了让
     * 接口名说人话、且不把 {@code Concurrent} 包泄漏进业务层签名之外的地方）。
     */
    public interface Executor {
        /** 提交一个任务。 */
        void execute(Runnable task);
    }

    /** 结果回调，在调用方给的线程上触发（生产是 IO 线程，由调用方切主线程）。 */
    public interface Callback {
        /**
         * @param result 汇总结果，永不为 {@code null}
         */
        void onResult(Result result);
    }

    /**
     * 在后台线程里跑一次同步，结果回调给 {@link Callback}。
     *
     * <p><b>为什么结果回调不在主线程</b>：本类不认识 {@code android.os.Handler}
     * （那样就进不了 JVM 单测）。切主线程是调用方的事——它知道自己手里的是哪个
     * {@code Handler}，也知道页面此刻还在不在。
     *
     * @param configs 来源清单（可为 {@code null}，视为空）
     * @param executor 执行器，生产传单线程低优先级池
     * @param callback 结果回调（可为 {@code null}，此时只拉不报）
     */
    public void syncAsync(final List<SourceConfig> configs, Executor executor,
                          final Callback callback) {
        if (executor == null) {
            throw new IllegalArgumentException("executor 不能为 null");
        }
        executor.execute(new Runnable() {
            @Override
            public void run() {
                Result result = sync(configs);
                if (callback != null) {
                    callback.onResult(result);
                }
            }
        });
    }

    /**
     * 同步拉取（阻塞；生产路径经 {@link #syncAsync} 在后台线程调用）。
     *
     * @param configs 来源清单；{@code null} 视为空
     * @return 汇总结果，永不为 {@code null}
     */
    public Result sync(List<SourceConfig> configs) {
        Result result = new Result();
        if (configs == null || configs.isEmpty()) {
            return result;
        }
        for (SourceConfig config : configs) {
            if (cancelled) {
                result.cancelled = true;
                break;
            }
            if (config == null || !config.configured()) {
                continue;
            }
            try {
                syncOne(config, result);
            } catch (RuntimeException e) {
                // 解析器已经足够宽容，走到这里说明是没预料到的形态：记一条，继续下一个来源
                result.errors.add(config.name() + "：" + e.getClass().getSimpleName());
            }
        }
        return result;
    }

    /** 拉一个来源；结果追加进 {@code out}。 */
    private void syncOne(SourceConfig config, Result out) {
        List<RemoteTrack> tracks = tracksOf(config, out);
        for (RemoteTrack track : tracks) {
            if (!out.contains(track)) {
                out.tracks.add(track);
            }
        }
    }

    /** 按协议分派到具体的拉取路径。 */
    private List<RemoteTrack> tracksOf(SourceConfig config, Result out) {
        SourceKind.Protocol protocol = config.kind().protocol();
        return protocol == SourceKind.Protocol.EMBY
                ? syncEmby(config, out)
                : syncSubsonic(config, out);
    }

    // ---------------- Emby ----------------

    private List<RemoteTrack> syncEmby(SourceConfig config, Result out) {
        String url = SourceUrl.embyItems(config, MAX_ALBUMS * 100);
        if (url.isEmpty()) {
            out.errors.add(config.name() + "：地址没填完");
            return new ArrayList<RemoteTrack>();
        }
        JsonFetcher.Reply reply = fetch(url, SourceUrl.embyHeaders(config));
        if (!reply.ok()) {
            out.errors.add(config.name() + "：" + reply.error);
            return new ArrayList<RemoteTrack>();
        }
        CatalogResult parsed = EmbyCatalog.parse(reply.body, config.name());
        if (!parsed.ok()) {
            out.errors.add(config.name() + "：" + parsed.error);
        }
        return withUserId(config, parsed.tracks, out);
    }

    /**
     * 给 Emby 曲目回填用户 id（拼流地址的必填项）。
     *
     * <p>顺序上放在「曲目已拿到」之后：用户 id 取不到时曲库照样要能显示（只是放不了），
     * 反过来先取用户再取曲库会让「没登录」这种错误把整页变成空白。
     *
     * <p>取不到用户时不改曲目、只加一条错误：{@link SourcePlayable} 碰到缺 userId 的曲目
     * 会给出「取不到 Emby 用户 id，请检查用户名与密码后重新同步曲库」，
     * 用户照这句话去改就行。
     */
    private List<RemoteTrack> withUserId(SourceConfig config, List<RemoteTrack> tracks, Result out) {
        if (tracks.isEmpty()) {
            return tracks;
        }
        EmbyUsers users = userCache(config);
        String userId = users.resolve();
        if (userId.isEmpty()) {
            out.errors.add(config.name() + "：" + EmbyUsers.NO_USER_ID
                    + "（" + users.lastError() + "）");
            return tracks;
        }
        List<RemoteTrack> named = new ArrayList<RemoteTrack>(tracks.size());
        for (RemoteTrack track : tracks) {
            named.add(track.withUserId(userId));
        }
        return named;
    }

    /**
     * 一个来源一份 {@link EmbyUsers} 缓存。
     *
     * <p>键用 {@link SourceConfig#identity()}（类型 + 地址 + 端口）：改了密码也算同一个来源，
     * 但地址变了就是另一台服务器，必须重新取。同步是长期复用的对象（{@link SourceLibrary}
     * 持有一个），缓存跨次同步有效；进程重启后重取一次，代价只是多一个请求。
     */
    private EmbyUsers userCache(SourceConfig config) {
        String key = config.identity();
        EmbyUsers cached = users.get(key);
        if (cached != null) {
            return cached;
        }
        EmbyUsers created = new EmbyUsers(config, fetcher);
        users.put(key, created);
        return created;
    }

    // ---------------- Subsonic / Navidrome ----------------

    private List<RemoteTrack> syncSubsonic(SourceConfig config, Result out) {
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("type", "alphabeticalByName");
        params.put("size", String.valueOf(MAX_ALBUMS));
        String listUrl = SourceUrl.subsonicApi(config, "getAlbumList2", params);
        if (listUrl.isEmpty()) {
            out.errors.add(config.name() + "：地址没填完");
            return new ArrayList<RemoteTrack>();
        }
        JsonFetcher.Reply reply = fetch(listUrl, null);
        if (!reply.ok()) {
            out.errors.add(config.name() + "：" + reply.error);
            return new ArrayList<RemoteTrack>();
        }
        CatalogResult listed = SubsonicCatalog.parseAlbumList(reply.body, config.name());
        if (!listed.ok()) {
            out.errors.add(config.name() + "：" + listed.error);
            return new ArrayList<RemoteTrack>();
        }
        if (!listed.tracks.isEmpty()) {
            return listed.tracks;               // 服务端内联了曲目：不必再逐个取专辑
        }
        return fetchAlbumSongs(config, SubsonicCatalog.albumIds(reply.body), out);
    }

    /** 逐个专辑取曲目（受 {@link #MAX_ALBUMS} 与取消标记约束）。 */
    private List<RemoteTrack> fetchAlbumSongs(SourceConfig config, List<String> albumIds, Result out) {
        List<RemoteTrack> tracks = new ArrayList<RemoteTrack>();
        int limit = Math.min(albumIds.size(), MAX_ALBUMS);
        for (int k = 0; k < limit; k++) {
            if (cancelled) {
                out.cancelled = true;
                return tracks;
            }
            Map<String, String> params = new HashMap<String, String>(2);
            params.put("id", albumIds.get(k));
            String url = SourceUrl.subsonicApi(config, "getAlbum", params);
            JsonFetcher.Reply reply = fetch(url, null);
            if (!reply.ok()) {
                out.errors.add(config.name() + "：" + reply.error);
                continue;                       // 一个专辑取不到不影响其余
            }
            CatalogResult parsed = SubsonicCatalog.parseAlbumSongs(reply.body, config.name());
            if (!parsed.ok()) {
                out.errors.add(config.name() + "：" + parsed.error);
                continue;
            }
            tracks.addAll(parsed.tracks);
        }
        return tracks;
    }

    /** 计数 + 真正发请求。 */
    private JsonFetcher.Reply fetch(String url, Map<String, String> headers) {
        requests++;
        return fetcher.get(url, headers);
    }

    /** 汇总结果：所有来源的曲目 + 一条条人话错误。 */
    public static final class Result {
        /** 所有来源的曲目（已去重，按来源顺序）。 */
        public final List<RemoteTrack> tracks = new ArrayList<RemoteTrack>();
        /** 每个来源一条错误（人话）；全成功时为空表。 */
        public final List<String> errors = new ArrayList<String>();
        /** 是否因为取消而提前收尾。 */
        public boolean cancelled;

        /** 曲目条数。 */
        public int size() {
            return tracks.size();
        }

        /** 是否拿到了任何曲目。 */
        public boolean hasTracks() {
            return !tracks.isEmpty();
        }

        /**
         * 第一个错误（界面兜底要显示的那一句）。
         *
         * @return 第一条错误；没有错误返回空串
         */
        public String firstError() {
            return errors.isEmpty() ? "" : errors.get(0);
        }

        /** 是否有来源失败。 */
        public boolean hasErrors() {
            return !errors.isEmpty();
        }

        /** 是否全部成功（没有错误、也没有被取消）。 */
        public boolean ok() {
            return errors.isEmpty() && !cancelled;
        }

        /** 去重判定：同一来源的同一 id 只收一次。 */
        private boolean contains(RemoteTrack track) {
            String key = track.key();
            for (RemoteTrack existing : tracks) {
                if (existing.key().equals(key)) {
                    return true;
                }
            }
            return false;
        }
    }
}

