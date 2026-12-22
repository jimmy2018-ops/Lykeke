package com.lykeke.launcher.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * 收藏（「喜欢」）的唯一真相：一份按加入顺序排的曲目路径表。
 *
 * <p><b>为什么收藏单独一个类而不是塞进歌单里</b>：本工程按「喜欢 = 一条内置歌单」建模
 * （见 {@link PlaylistStore#SYSTEM_LIKED_ID}），但<b>喜欢的数据只有这一份</b>——
 * 歌单那边只借壳，不另存一份曲目表。两个真相迟早会对不上：用户在队列页点「喜欢」，
 * 落在一个表里；歌单页读另一个表，看到的是旧状态。所以收藏的表在这里，
 * 歌单那边每次都来问它。
 *
 * <p><b>落盘格式</b>：JSON 字符串数组 {@code ["/sdcard/Music/a.mp3", ...]}，键
 * {@link #KEY}。数组顺序就是「加入顺序」，界面按这个顺序显示。
 *
 * <p><b>坏数据口径</b>：{@code null} / 空串 / 截断的 JSON / 不是数组 / 元素不是字符串
 * 一律当作<b>空收藏</b>，不抛异常。理由：偏好文件被写坏（断电写半行）在车机上是会发生的，
 * 而「收藏空了」用户能看见也能重新点，抛异常则整个音乐页打不开。元素里的空串与重复项
 * 在解析时丢掉，保证 {@link #size()} 与 {@link #favorites()} 口径一致。
 *
 * <p><b>幂等</b>：重复收藏同一首、重复取消同一首都不改变状态，也<b>不重复写盘</b>
 * （一次写盘就是一次闪存擦写，车机上不该为「已经是对的状态」付这个代价）。
 *
 * <p><b>线程</b>：所有公开方法 {@code synchronized}；扫盘回调在后台线程、
 * 点击在 UI 线程，两边都可能读收藏。
 */
public final class FavoriteStore {

    /** 落盘键。改它等于丢用户收藏，不要动。 */
    public static final String KEY = "music_favorites_v1";

    private final KeyValueStore store;

    /** 上次解析用的原始串；与存储里的当前值不一致时才重新解析。 */
    private String cachedRaw;
    /** 是否已经解析过一次（区分「还没读过」与「读过但存储里是 null」）。 */
    private boolean loaded;
    /** 按加入顺序的收藏路径；只在本类内部可写。 */
    private List<String> cached = new ArrayList<String>();

    /**
     * @param store 落盘介质，通常是 {@code new SharedPrefsKeyValueStore(StorageRepository.getInstance(ctx))}
     */
    public FavoriteStore(KeyValueStore store) {
        if (store == null) {
            throw new IllegalArgumentException("store 不能为 null");
        }
        this.store = store;
    }

    /**
     * 是否已收藏。
     *
     * @param path 曲目路径；{@code null} / 空串 / 全空白返回 {@code false}
     */
    public synchronized boolean isFavorite(String path) {
        String p = norm(path);
        return !p.isEmpty() && snapshot().contains(p);
    }

    /**
     * 设置收藏状态。
     *
     * @param path 曲目路径；非法路径（{@code null} / 空白）返回 {@code false} 且不改状态
     * @param on   {@code true} 收藏 / {@code false} 取消
     * @return {@code true} 表示<b>目标状态已成立</b>（含「本来就是这个状态」的幂等情形）；
     *         {@code false} 只在路径非法或写盘失败时返回
     */
    public synchronized boolean setFavorite(String path, boolean on) {
        String p = norm(path);
        if (p.isEmpty()) {
            return false;
        }
        List<String> next = new ArrayList<String>(snapshot());
        int at = next.indexOf(p);
        if (on) {
            if (at >= 0) {
                return true;      // 已经收藏：不重复写盘
            }
            next.add(p);
        } else {
            if (at < 0) {
                return true;      // 本来就没收藏：目标状态成立
            }
            next.remove(at);
        }
        return commit(next);
    }

    /**
     * 切换收藏状态（队列页 / 曲库页的一键「喜欢」）。
     *
     * @param path 曲目路径
     * @return <b>切换后</b>的状态；路径非法返回 {@code false}，写盘失败时返回切换前的状态
     */
    public synchronized boolean toggle(String path) {
        String p = norm(path);
        if (p.isEmpty()) {
            return false;
        }
        boolean now = isFavorite(p);
        boolean written = setFavorite(p, !now);
        return written ? !now : now;
    }

    /**
     * 收藏清单<b>副本</b>，按加入顺序。
     *
     * <p>返回新列表而不是内部表：界面常会对它排序 / 过滤，直接交出内部表会被改乱，
     * 且下次 {@link #isFavorite} 就判错。
     */
    public synchronized List<String> favorites() {
        return new ArrayList<String>(snapshot());
    }

    /** 收藏数（{@link #favorites()} 的长度）。 */
    public synchronized int size() {
        return snapshot().size();
    }

    // ---------------- 内部 ----------------

    /**
     * 取当前收藏（内部可写表，<b>调用方不得直接改</b>，所以只在 synchronized 方法里用）。
     *
     * <p>每次先问一遍存储里现在是什么串，与上次解析的原始串比对：不一致才重新解析。
     * 这样两个 {@code FavoriteStore} 实例指向同一份偏好（各页面各建一个）也不会各说各话，
     * 同时避免了「每个列表行都重新解析一遍 JSON」的开销。
     */
    private List<String> snapshot() {
        String raw = store.get(KEY, null);
        boolean same = loaded && (raw == null ? cachedRaw == null : raw.equals(cachedRaw));
        if (!same) {
            cached = parse(raw);
            cachedRaw = raw;
            loaded = true;
        }
        return cached;
    }

    /** 写盘成功才更新缓存；失败时缓存保持原值，界面看到的状态与磁盘一致。 */
    private boolean commit(List<String> next) {
        String json = toJson(next);
        if (!store.put(KEY, json)) {
            return false;
        }
        cached = next;
        cachedRaw = json;
        loaded = true;
        return true;
    }

    /** 解析落盘串；任何坏数据都返回空表（最差情况是用户重收藏一遍）。 */
    static List<String> parse(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.trim().isEmpty()) {
            return out;
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(raw);
        } catch (RuntimeException e) {
            return out;                        // 截断 / 半行：gson 抛的也是 RuntimeException 子类
        }
        if (root == null || !root.isJsonArray()) {
            return out;                        // 不是数组（含对象、裸字符串、数字）
        }
        for (JsonElement element : root.getAsJsonArray()) {
            if (!isText(element)) {
                continue;                      // 混进来的对象 / null / 数字 直接跳过
            }
            String path = norm(element.getAsString());
            if (!path.isEmpty() && !out.contains(path)) {
                out.add(path);                 // 去重 + 去空白，保证与 size() 口径一致
            }
        }
        return out;
    }

    /** 是否是「字符串」这一种基本类型（数字 / 布尔 / null / 对象 / 数组都不算）。 */
    static boolean isText(JsonElement element) {
        return element != null && element.isJsonPrimitive()
                && element.getAsJsonPrimitive().isString();
    }

    /** 序列化：用 gson 的 {@link JsonArray} 转义路径里的反斜杠与引号，不手拼字符串。 */
    static String toJson(List<String> paths) {
        JsonArray array = new JsonArray();
        if (paths != null) {
            for (String path : paths) {
                String p = norm(path);
                if (!p.isEmpty()) {
                    array.add(p);
                }
            }
        }
        return array.toString();
    }

    /** 归一化：去首尾空白；{@code null} 当空串。路径实际不含空白，统一处理只为挡住脏输入。 */
    private static String norm(String path) {
        return path == null ? "" : path.trim();
    }
}
