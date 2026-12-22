package com.lykeke.launcher.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * 最近播放的唯一真相：一份按<b>最近在前</b>排的曲目路径表。
 *
 * <p><b>为什么是「最近在前」而不是「加入顺序」</b>：{@link FavoriteStore} 存的是用户主动
 * 收藏的顺序（点位序有意义），最近播放存的是时间倒序——两者语义相反，所以不复用同一份表。
 * 界面按下标从上往下画，第一条就是刚听过的那首，不需要再排一次序。
 *
 * <p><b>落盘格式</b>：JSON 字符串数组 {@code ["/sdcard/Music/a.mp3", ...]}，键 {@link #KEY}。
 * 数组下标 0 是最新的，末尾是最旧的。只存路径：曲名 / 歌手会随重扫而变，U 盘拔掉之后
 * 那些元数据全过期，能跨断电活下来的身份只有路径，持有方按路径回曲库查、查不到就跳过。
 *
 * <p><b>为什么有上限</b>：最近播放是「方便」，不是「收藏」。没有上限它会长成几千条，
 * 每次起播都要重写整个 JSON 数组（车机上每次写盘都是一次闪存擦写），冷启动还要解析
 * 几千条再丢掉。{@link #MAX} 取 50：一屏十几条，翻三四屏够用，写盘也就几 KB。
 *
 * <p><b>坏数据口径</b>：{@code null} / 空串 / 截断的 JSON / 不是数组 → <b>空集合</b>，不抛；
 * 数组里混进非字符串 / 空串的<b>单项</b>只丢那一项，好的照收。理由与 {@link FavoriteStore}
 * 一致：车机断电会写出半行，而「最近列表空了」用户能看见也能重新播，抛异常则整个音乐页打不开。
 *
 * <p><b>幂等</b>：要写的内容与盘上已有内容逐字相同就不写。连续 add 同一首曲目
 * 结果仍是「一条、在首位」，且只写一次盘。
 *
 * <p><b>线程</b>：公开方法 {@code synchronized}；起播在主线程、冷启动恢复在构造后的首次读，
 * 两边都不会读到半更新。
 */
public final class RecentStore {

    /** 落盘键。改它等于丢用户的最近播放，不要动。 */
    public static final String KEY = "music_recent_v1";

    /** 上限：超过就丢最旧的那几条。取 50 的理由见类注释。 */
    public static final int MAX = 50;

    private final KeyValueStore store;

    /** 上次解析用的原始串；与存储里的当前值不一致时才重新解析。 */
    private String cachedRaw;
    /** 是否已经解析过一次（区分「还没读过」与「读过但存储里是 null」）。 */
    private boolean loaded;
    /** 最近在前；只在本类内部可写。 */
    private List<String> cached = new ArrayList<String>();

    /**
     * @param store 落盘介质，通常是 {@code new SharedPrefsKeyValueStore(StorageRepository.getInstance(ctx))}
     */
    public RecentStore(KeyValueStore store) {
        if (store == null) {
            throw new IllegalArgumentException("store 不能为 null");
        }
        this.store = store;
    }

    /**
     * 记一次播放：置顶去重，超过 {@link #MAX} 丢最旧。
     *
     * <p>已在这首挪到首位而不是留原位——「最近」的含义就是刚听过，留在原位等于没记住这次播放。
     * 超过上限时从<b>末尾</b>（最旧）丢，丢到正好 {@link #MAX} 条。
     *
     * <p>写盘失败时内存<b>不</b>更新：界面接下来看到的是盘上那份，与冷启动后一致；
     * 若这里先改了内存，用户会看到一首「最近播过」的歌，重启后消失。
     *
     * @param path 曲目路径；{@code null} / 空串 / 全空白直接忽略（不写盘）
     */
    public synchronized void add(String path) {
        String p = norm(path);
        if (p.isEmpty()) {
            return;
        }
        List<String> next = new ArrayList<String>(snapshot());
        next.remove(p);                 // 置顶去重：先摘掉旧位置（不存在时是空操作）
        next.add(0, p);
        while (next.size() > MAX) {
            next.remove(next.size() - 1);   // 丢最旧（末尾）
        }
        commit(next);
    }

    /**
     * 最近播放的<b>副本</b>，最近在前。
     *
     * <p>返回新列表而不是内部表：界面会拿它做过滤 / 滚动定位，直接交出内部表会被改乱，
     * 下次 {@link #add} 就基于一份脏数据算。
     *
     * @return 永不为 {@code null}；盘上没有或内容坏掉时是空列表
     */
    public synchronized List<String> recent() {
        return new ArrayList<String>(snapshot());
    }

    /** 条数（等于 {@link #recent()} 的长度，不会超过 {@link #MAX}）。 */
    public synchronized int size() {
        return snapshot().size();
    }

    /**
     * 清空（用户点「清除最近播放」）。
     *
     * <p>落盘成 {@code []} 而不是删键：{@code KeyValueStore} 没有删除语义，
     * 写成空数组同样让下次冷启动读到空集合；内容已经为空时不重复写盘。
     */
    public synchronized void clear() {
        commit(new ArrayList<String>());
    }

    /**
     *
     * <p><b>为什么要单独一条</b>：{@link #clear()} 是「全清」，用户想清掉某一首
     * （听错 / 别人的歌）就只能全清再逐首重听，那不叫删除。
     *
     * <p><b>不存在时静默返回</b>：删一条本来就没有的记录不是错误——
     * 界面可能按一份稍旧的快照连点两次，第二次点到的已经没了。
     * 抛异常会让「点了没反应」升级成崩溃，而用户只是多点了一下。
     * 那时也<b>不写盘</b>：内容没变就不该擦一次闪存（与 {@link #add} 的幂等同一口径）。
     *
     * <p><b>落盘一致</b>：写盘成功才更新内存；写失败时内存保持原值，
     * 界面看到的与盘上一致（下次冷启动那一条还在，与本次「没删成」相符）。
     *
     * @param path 曲目路径；{@code null} / 空串 / 全空白 / 不在表里 都静默返回
     * @return {@code true} 表示这一条确实被删掉并落盘了；{@code false} 表示什么都没做
     *         （不在表里或写盘失败）
     */
    public synchronized boolean remove(String path) {
        String p = norm(path);
        if (p.isEmpty()) {
            return false;
        }
        List<String> current = snapshot();
        if (!current.contains(p)) {
            return false;
        }
        List<String> next = new ArrayList<String>(current);
        next.remove(p);
        return commit(next);
    }

    // ---------------- 内部 ----------------

    /**
     * 取当前列表（内部可写表，<b>调用方不得直接改</b>，所以只在 synchronized 方法里用）。
     *
     * <p>每次先问一遍存储里现在是什么串，与上次解析的原始串比对：不一致才重新解析。
     * 这样两个 {@code RecentStore} 实例指向同一份偏好也不会各说各话，同时避免
     * 「每次 add 都重新解析一遍 JSON」。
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

    /** 写盘成功才更新缓存；失败时缓存保持原值，界面看到的与磁盘一致。 */
    private boolean commit(List<String> next) {
        String json = toJson(next);
        if (loaded && json.equals(cachedRaw)) {
            return true;                // 内容没变：不重复写盘
        }
        if (!store.put(KEY, json)) {
            return false;
        }
        cached = next;
        cachedRaw = json;
        loaded = true;
        return true;
    }

    /**
     * 解析落盘串；任何坏数据都返回空表，单项坏只丢那一项。
     *
     * <p>解析时也按 {@link #MAX} 截断：盘上若被写过超长数组（旧版本上限更大 / 手改过），
     * 读进来就自愈，保证 {@link #size()} 永不超过上限。
     */
    static List<String> parse(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null || raw.trim().isEmpty()) {
            return out;
        }
        JsonElement root;
        try {
            root = JsonParser.parseString(raw);
        } catch (RuntimeException e) {
            return out;                 // 截断 / 半行：gson 抛的也是 RuntimeException 子类
        }
        if (root == null || !root.isJsonArray()) {
            return out;                 // 不是数组（含对象、裸字符串、数字、字面 null）
        }
        for (JsonElement element : root.getAsJsonArray()) {
            if (out.size() >= MAX) {
                break;                  // 超长数组：只留最近的 MAX 条
            }
            if (!FavoriteStore.isText(element)) {
                continue;               // 混进来的对象 / null / 数字 / 布尔 直接跳过
            }
            String path = norm(element.getAsString());
            if (!path.isEmpty() && !out.contains(path)) {
                out.add(path);          // 去空白 + 去重，保证与 size() 口径一致
            }
        }
        return out;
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
