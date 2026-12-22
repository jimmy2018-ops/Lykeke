package com.lykeke.launcher.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 歌单集合的唯一真相：用户歌单存在本类，内置「喜欢」借 {@link FavoriteStore} 的曲目。
 *
 * <p><b>「喜欢」不是另存一份</b>：{@link #SYSTEM_LIKED_ID} 那条歌单的名字与曲目都是
 * 现从 {@link FavoriteStore} 取的，本类<b>不把它的曲目写进落盘串</b>。否则用户点一次「喜欢」，
 * 两个地方各写一次，谁后写谁赢；冷启动恢复时两份数据对不上，界面就会出现
 * 「收藏页有、歌单页没有」这种自相矛盾。一条数据一个出处，是这一块的唯一原则。
 *
 * <p><b>落盘格式</b>：键 {@link #KEY}，JSON 数组，每项是
 * {@code {"id":"…","name":"…","tracks":["path",…]}}，数组顺序即歌单显示顺序
 * （「喜欢」不在此列，它恒排第一，见 {@link #playlists()}）。
 *
 * <p><b>坏数据口径</b>：{@code null} / 空串 / 截断 JSON / 不是数组 / 项不是对象 → 用户歌单为空，
 * 不抛异常；单个项坏掉只丢那一项（id 空、重名 id、以及冒用 {@link #SYSTEM_LIKED_ID} 的项都丢弃），
 * 别让一条脏记录带垮整张表。
 *
 * <p><b>幂等</b>：改名成同名、加已在列表里的曲、删不在列表里的曲、删不存在的歌单
 * 都不写盘，直接返回「目标状态是否成立」。
 *
 * <p><b>线程</b>：公开方法全部 {@code synchronized}；与 {@link FavoriteStore} 的锁无嵌套顺序问题
 * （本类调收藏时只调它的同步方法，收藏那边从不回调本类）。
 */
public final class PlaylistStore {

    /** 落盘键。改它等于丢用户歌单，不要动。 */
    public static final String KEY = "music_playlists_v1";
    /** 内置「喜欢」的固定 id。 */
    public static final String SYSTEM_LIKED_ID = "system-liked";
    /** 内置「喜欢」的显示名；界面可以另起文案，但数据层身份以 id 为准。 */
    public static final String SYSTEM_LIKED_NAME = "喜欢";
    /** 名字为空时的占位（与 {@link LocalGrouping} 的「未知歌手」同一口径：业务层给兜底名，界面不自己编）。 */
    static final String DEFAULT_NAME = "新歌单";

    private final KeyValueStore store;
    private final FavoriteStore favorites;

    /** 上次解析用的原始串；与存储当前值不一致才重新解析。 */
    private String cachedRaw;
    private boolean loaded;
    /** 用户歌单（不含「喜欢」），按落盘顺序。 */
    private List<Playlist> cached = new ArrayList<Playlist>();

    /**
     * @param store     落盘介质
     * @param favorites 收藏，内置「喜欢」的曲目由它提供；不可为 {@code null}
     */
    public PlaylistStore(KeyValueStore store, FavoriteStore favorites) {
        if (store == null) {
            throw new IllegalArgumentException("store 不能为 null");
        }
        if (favorites == null) {
            throw new IllegalArgumentException("favorites 不能为 null");
        }
        this.store = store;
        this.favorites = favorites;
    }

    /**
     * 全部歌单，<b>内置「喜欢」恒排第一</b>，其后是用户歌单（按创建顺序）。
     *
     * <p>返回新列表，且每项都是当场重建的副本：「喜欢」的曲目每次现读收藏，
     * 用户刚点的收藏立刻就能在歌单页看见。
     */
    public synchronized List<Playlist> playlists() {
        List<Playlist> out = new ArrayList<Playlist>();
        out.add(likedPlaylist());
        out.addAll(snapshot());
        return out;
    }

    /**
     * 按 id 取歌单。
     *
     * @param id 歌单 id；{@code null} 返回 {@code null}
     * @return 歌单副本；找不到返回 {@code null}
     */
    public synchronized Playlist byId(String id) {
        String key = norm(id);
        if (key.isEmpty()) {
            return null;
        }
        if (SYSTEM_LIKED_ID.equals(key)) {
            return likedPlaylist();
        }
        for (Playlist playlist : snapshot()) {
            if (playlist.id.equals(key)) {
                return rebuild(playlist);
            }
        }
        return null;
    }

    /**
     * 新建用户歌单。
     *
     * @param name 显示名；空白时用 {@link #DEFAULT_NAME}。<b>同名允许</b>，身份只看 id
     * @return 新歌单 id（永不为 {@code null}）；写盘失败返回 {@code null}
     */
    public synchronized String create(String name) {
        List<Playlist> next = new ArrayList<Playlist>(snapshot());
        String id = newId(next);
        next.add(new Playlist(id, normalizeName(name), false, null));
        return commit(next) ? id : null;
    }

    /**
     * 改名。
     *
     * @param id   歌单 id
     * @param name 新名字；空白时用 {@link #DEFAULT_NAME}
     * @return {@code true} 表示改完了（含「本来就叫这个名」）；内置歌单、id 不存在、写盘失败返回
     *         {@code false}
     */
    public synchronized boolean rename(String id, String name) {
        String key = norm(id);
        if (key.isEmpty() || SYSTEM_LIKED_ID.equals(key)) {
            return false;                                   // 内置「喜欢」不可改名
        }
        List<Playlist> current = snapshot();
        int at = indexOf(current, key);
        if (at < 0) {
            return false;
        }
        Playlist old = current.get(at);
        String title = normalizeName(name);
        if (title.equals(old.name)) {
            return true;                                    // 同名：幂等，不写盘
        }
        List<Playlist> next = new ArrayList<Playlist>(current);
        next.set(at, new Playlist(old.id, title, false, old.trackPaths));
        return commit(next);
    }

    /**
     * 删除歌单。
     *
     * @param id 歌单 id
     * @return {@code true} 表示删掉了；<b>内置「喜欢」恒返回 {@code false}</b>，
     *         id 不存在返回 {@code false}，写盘失败返回 {@code false}
     */
    public synchronized boolean delete(String id) {
        String key = norm(id);
        if (key.isEmpty() || SYSTEM_LIKED_ID.equals(key)) {
            return false;                                   // 内置「喜欢」不可删
        }
        List<Playlist> current = snapshot();
        int at = indexOf(current, key);
        if (at < 0) {
            return false;
        }
        List<Playlist> next = new ArrayList<Playlist>(current);
        next.remove(at);
        return commit(next);
    }

    /**
     * 加一首曲目。
     *
     * <p>对内置「喜欢」而言，加曲<b>就是收藏</b>（写到 {@link FavoriteStore}），
     * 本类不另存。
     *
     * @param id   歌单 id
     * @param path 曲目路径
     * @return {@code true} 表示这次真的加进去了；<b>已经在里面返回 {@code false}</b>，
     *         id 不存在 / 路径非法 / 写盘失败同样 {@code false}
     */
    public synchronized boolean addTrack(String id, String path) {
        String key = norm(id);
        String track = norm(path);
        if (key.isEmpty() || track.isEmpty()) {
            return false;
        }
        if (SYSTEM_LIKED_ID.equals(key)) {
            return addLiked(track);
        }
        List<Playlist> current = snapshot();
        int at = indexOf(current, key);
        if (at < 0) {
            return false;
        }
        Playlist old = current.get(at);
        if (old.trackPaths.contains(track)) {
            return false;                                   // 去重
        }
        List<String> tracks = new ArrayList<String>(old.trackPaths);
        tracks.add(track);
        List<Playlist> next = new ArrayList<Playlist>(current);
        next.set(at, new Playlist(old.id, old.name, false, tracks));
        return commit(next);
    }

    /**
     * 移除一首曲目。
     *
     * <p>对内置「喜欢」而言，移曲<b>就是取消收藏</b>。
     *
     * @param id   歌单 id
     * @param path 曲目路径
     * @return {@code true} 表示这次真的移掉了；本来就不在里面返回 {@code false}
     */
    public synchronized boolean removeTrack(String id, String path) {
        String key = norm(id);
        String track = norm(path);
        if (key.isEmpty() || track.isEmpty()) {
            return false;
        }
        if (SYSTEM_LIKED_ID.equals(key)) {
            return removeLiked(track);
        }
        List<Playlist> current = snapshot();
        int at = indexOf(current, key);
        if (at < 0) {
            return false;
        }
        Playlist old = current.get(at);
        if (!old.trackPaths.contains(track)) {
            return false;
        }
        List<String> tracks = new ArrayList<String>(old.trackPaths);
        tracks.remove(track);
        List<Playlist> next = new ArrayList<Playlist>(current);
        next.set(at, new Playlist(old.id, old.name, false, tracks));
        return commit(next);
    }

    // ---------------- 内置「喜欢」 ----------------

    /** 收藏加曲：已经是收藏返回 false（幂等，不重复写盘）。 */
    private boolean addLiked(String track) {
        if (favorites.isFavorite(track)) {
            return false;
        }
        return favorites.setFavorite(track, true);
    }

    /** 收藏移曲：本来没有返回 false。 */
    private boolean removeLiked(String track) {
        if (!favorites.isFavorite(track)) {
            return false;
        }
        return favorites.setFavorite(track, false);
    }

    /** 现建一条「喜欢」：曲目直接取收藏快照，绝不从落盘串里读。 */
    private Playlist likedPlaylist() {
        return new Playlist(SYSTEM_LIKED_ID, SYSTEM_LIKED_NAME, true, favorites.favorites());
    }

    // ---------------- 内部 ----------------

    /** 用户歌单的内部表；存储串变了才重新解析。 */
    private List<Playlist> snapshot() {
        String raw = store.get(KEY, null);
        boolean same = loaded && (raw == null ? cachedRaw == null : raw.equals(cachedRaw));
        if (!same) {
            cached = parse(raw);
            cachedRaw = raw;
            loaded = true;
        }
        return cached;
    }

    /** 写盘成功才换缓存：写失败时界面看到的仍是磁盘上的旧状态，不会出现「看着改了、重启就没了」。 */
    private boolean commit(List<Playlist> next) {
        String json = toJson(next);
        if (!store.put(KEY, json)) {
            return false;
        }
        cached = next;
        cachedRaw = json;
        loaded = true;
        return true;
    }

    /** 复制一条歌单：字段全 final，复制是为了让外面拿不到内部表。 */
    private static Playlist rebuild(Playlist source) {
        return new Playlist(source.id, source.name, source.systemLiked, source.trackPaths);
    }

    private static int indexOf(List<Playlist> list, String id) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /** 生成不与现有歌单（含内置「喜欢」）撞的 id。 */
    private static String newId(List<Playlist> existing) {
        String id = UUID.randomUUID().toString();
        while (SYSTEM_LIKED_ID.equals(id) || indexOf(existing, id) >= 0) {
            id = UUID.randomUUID().toString();
        }
        return id;
    }

    /**
     * 解析落盘串；任何坏数据都返回空表。
     *
     * <p>单项级的容错：缺 id / id 是空白 / id 与前面重复 / 冒用 {@link #SYSTEM_LIKED_ID}
     * 的项直接丢弃——它们要么定位不到，要么会制造第二个真相。
     */
    static List<Playlist> parse(String raw) {
        List<Playlist> out = new ArrayList<Playlist>();
        if (raw == null || raw.trim().isEmpty()) {
            return out;
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(raw);
        } catch (RuntimeException e) {
            return out;                                     // 截断 / 半行
        }
        if (root == null || !root.isJsonArray()) {
            return out;
        }
        for (JsonElement element : root.getAsJsonArray()) {
            Playlist one = parseOne(element);
            if (one == null || indexOf(out, one.id) >= 0) {
                continue;
            }
            out.add(one);
        }
        return out;
    }

    /** 解析单个歌单项；形状不对返回 {@code null}。 */
    private static Playlist parseOne(JsonElement element) {
        if (element == null || !element.isJsonObject()) {
            return null;
        }
        JsonObject obj = element.getAsJsonObject();
        String id = norm(stringOf(obj, "id"));
        if (id.isEmpty() || SYSTEM_LIKED_ID.equals(id)) {
            return null;
        }
        return new Playlist(id, normalizeName(stringOf(obj, "name")), false, stringsOf(obj, "tracks"));
    }

    /** 序列化用户歌单（不含「喜欢」：它没有自己的落盘记录）。 */
    static String toJson(List<Playlist> playlists) {
        JsonArray array = new JsonArray();
        if (playlists != null) {
            for (Playlist playlist : playlists) {
                if (playlist == null || playlist.systemLiked || SYSTEM_LIKED_ID.equals(playlist.id)) {
                    continue;
                }
                JsonObject obj = new JsonObject();
                obj.addProperty("id", playlist.id);
                obj.addProperty("name", playlist.name);
                JsonArray tracks = new JsonArray();
                for (String path : playlist.trackPaths) {
                    tracks.add(path);
                }
                obj.add("tracks", tracks);
                array.add(obj);
            }
        }
        return array.toString();
    }

    /** 取字符串字段：只有 JSON 字符串才算，数字 / 布尔 / null 一律当空串（脏数据不猜意图）。 */
    private static String stringOf(JsonObject obj, String key) {
        JsonElement value = obj.get(key);
        if (!FavoriteStore.isText(value)) {
            return "";
        }
        return value.getAsString();
    }

    /** 取字符串数组；不是数组 / 元素不是字符串时跳过该项。 */
    private static List<String> stringsOf(JsonObject obj, String key) {
        List<String> out = new ArrayList<String>();
        JsonElement value = obj.get(key);
        if (value == null || !value.isJsonArray()) {
            return out;
        }
        for (JsonElement item : value.getAsJsonArray()) {
            if (!FavoriteStore.isText(item)) {
                continue;
            }
            String path = norm(item.getAsString());
            if (!path.isEmpty() && !out.contains(path)) {
                out.add(path);
            }
        }
        return out;
    }

    /** 名字归一化：去首尾空白，空白时用 {@link #DEFAULT_NAME}。 */
    private static String normalizeName(String name) {
        String n = norm(name);
        return n.isEmpty() ? DEFAULT_NAME : n;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim();
    }
}
