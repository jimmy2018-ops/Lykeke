package com.lykeke.launcher.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * 播放队列的落盘（业务层，零 {@code android.*}）：存「路径数组 + 每行的批 + 当前下标」。
 *
 * <p><b>为什么只存这三样</b>：队列里放不下曲目元数据（标题 / 歌手会随重扫而变，
 * 而且 U 盘拔掉之后那些元数据全过期），能跨断电活下来的身份只有路径。
 * 曲名之类由持有方按路径回曲库查，查不到就跳过。所以落盘格式刻意做成最小的
 * {@code {"tracks":["/a.mp3"],"groups":["library"],"index":0}}。
 *
 * {@code groups} 字段的（旧版本写的），读进来一律归「本地曲库整库」那一组——
 * <b>绝不许因为缺这个字段就把队列当坏数据清空</b>。漏读一条用户排了半天的队列，
 * 比组头画得不对严重得多。三种形态都认：
 * <ul>
 *   <li><b>没有 {@code groups}</b>（旧格式）→ 全部归整库；</li>
 *   <li><b>{@code groups} 比 {@code tracks} 短</b>（中途断电写半截）→ 短的那几行归整库；</li>
 *   <li><b>某一行是 {@code null} / 不是字符串 / 认不出的键</b> → 那一行归未分组。</li>
 * </ul>
 *
 * <p><b>坏数据一律当空队列</b>：{@code null} / 空串 / 截断的 JSON / 不是对象 /
 * {@code tracks} 不是数组 / 下标越界，全部回退成「空队列 + 下标 -1」，不抛异常。
 * 理由与 {@link FavoriteStore} 一致：车机断电会写出半行，而「队列空了」用户能看见也能重建，
 * 抛异常则整个音乐页打不开。
 *
 * <p><b>下标越界不算「钳一下」而是整条丢</b>：队列的当前曲是「用户正在听的那首」，
 * 下标指到不存在的项时，钳到相邻项会静悄悄地换一首歌播——用户听到的不是他点的那首，
 * 比空队列更难发现。空队列至少会让界面显示「队列为空」。
 *
 * <p><b>幂等</b>：要写的内容与盘上已有内容逐字相同就不写（车机每写一次都是一次闪存擦写）。
 * 与 {@link FavoriteStore} 的「缓存原始串再比对」不同，这里每次都问一遍介质：
 * 队列的写比收藏频繁（每次切歌都可能变），多一次内存读远小于一次误写盘。
 *
 * <p><b>线程</b>：公开方法 {@code synchronized}；切歌在主线程、插拔重扫后的恢复也在主线程，
 * 两边都不会读到半更新。
 */
public final class QueueStore {

    /** 落盘键。改它等于丢用户队列，不要动。 */
    public static final String KEY = "music_queue_v1";

    private static final String FIELD_TRACKS = "tracks";
    private static final String FIELD_GROUPS = "groups";
    private static final String FIELD_INDEX = "index";

    private final KeyValueStore store;

    /**
     * @param store 落盘介质，通常是 {@code new SharedPrefsKeyValueStore(StorageRepository.getInstance(ctx))}
     */
    public QueueStore(KeyValueStore store) {
        if (store == null) {
            throw new IllegalArgumentException("store 不能为 null");
        }
        this.store = store;
    }

    /**
     * 读出队列（冷启动恢复的唯一入口）。
     *
     * @return 永不为 {@code null}；盘上没有或内容坏掉时返回空队列（下标 {@code -1}）
     */
    public synchronized PlayQueue load() {
        PlayQueue queue = new PlayQueue();
        String raw = store.get(KEY, null);
        if (raw == null || raw.trim().isEmpty()) {
            return queue;
        }
        JsonObject object = objectOrNull(raw);
        if (object == null) {
            return queue;                      // 截断 / 半行 / 不是对象：当空队列
        }
        JsonElement tracksElement = object.get(FIELD_TRACKS);
        if (tracksElement == null || !tracksElement.isJsonArray()) {
            return queue;                      // tracks 缺失或不是数组
        }
        List<String> paths = readPaths(tracksElement.getAsJsonArray());
        int index = readIndex(object.get(FIELD_INDEX));
        if (paths.isEmpty() || index < 0 || index >= paths.size()) {
            return queue;                      // 空表 / 下标越界：整条当坏数据
        }
        queue.setTracks(paths, readGroups(object.get(FIELD_GROUPS), paths.size()), index);
        return queue;
    }

    /** 解析成 JSON 对象；不是对象 / 解析失败一律返回 {@code null}（当坏数据）。 */
    private static JsonObject objectOrNull(String raw) {
        JsonElement root;
        try {
            root = JsonParser.parseString(raw);
        } catch (RuntimeException e) {
            return null;                       // 截断 / 半行：gson 抛的也是 RuntimeException 子类
        }
        if (root == null || !root.isJsonObject()) {
            return null;                       // 不是对象（含数组、裸字符串、数字）
        }
        return root.getAsJsonObject();
    }

    /** 读路径数组：跳过混进来的对象 / null / 数字 / 空串。 */
    private static List<String> readPaths(JsonArray array) {
        List<String> paths = new ArrayList<String>();
        for (JsonElement element : array) {
            if (!FavoriteStore.isText(element)) {
                continue;
            }
            String path = element.getAsString().trim();
            if (!path.isEmpty()) {
                paths.add(path);
            }
        }
        return paths;
    }

    /**
     * 读每一项的批。
     *
     * <p><b>旧格式（没有这个字段）是这条队列最可能的形态</b>，所以这里的第一条分支
     * 必须是「整条归整库」而不是「整条当坏数据」。缺项按 {@link QueueGroup#library()}
     * 补齐——读回来的每一行都必须有批，否则界面要再判一次「这一行有没有组」。
     *
     * @param element   {@code groups} 字段；可能为 {@code null}（旧格式）
     * @param trackSize 曲目数（结果长度与它恒等）
     * @return 每一行的批，长度 = {@code trackSize}
     */
    private static List<QueueGroup> readGroups(JsonElement element, int trackSize) {
        List<QueueGroup> groups = new ArrayList<QueueGroup>(trackSize);
        JsonArray array = element != null && element.isJsonArray() ? element.getAsJsonArray() : null;
        for (int i = 0; i < trackSize; i++) {
            if (array == null || i >= array.size()) {
                groups.add(QueueGroup.library());          // 旧格式 / 写得比曲目短
                continue;
            }
            JsonElement item = array.get(i);
            if (!FavoriteStore.isText(item)) {
                groups.add(QueueGroup.ungrouped());        // 那一行写坏了
                continue;
            }
            groups.add(QueueGroup.parse(item.getAsString()));
        }
        return groups;
    }

    /**
     * 把队列写回盘。
     *
     * @param queue 队列；{@code null} 按空队列落盘
     * @return {@code true} 表示盘上内容已经是这份队列（含「本来就是这样、没重复写」的幂等情形）；
     *         {@code false} 只在写盘失败时返回
     */
    public synchronized boolean save(PlayQueue queue) {
        String json = toJson(queue);
        if (json.equals(store.get(KEY, null))) {
            return true;                       // 已经落盘：不重复写
        }
        return store.put(KEY, json);
    }

    // ---------------- 内部 ----------------

    /**
     * 读下标。
     *
     * <p>缺失 / 不是数字 / 不是整数 / 负数一律 {@code -1}，由 {@link #load()} 判成坏数据。
     * 这里不抛：{@code getAsInt()} 遇到 {@code 2.5} 这种会抛 {@link NumberFormatException}。
     */
    private static int readIndex(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isNumber()) {
            return -1;
        }
        try {
            return element.getAsInt();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * 序列化：用 gson 转义路径里的反斜杠与引号，不手拼字符串。
     *
     * <p>{@code groups} 与 {@code tracks} 按下标一一对应；曲目为空时也照样写出空数组——
     * 少一个字段会让下一次读走「旧格式」那条分支，而空队列本来就没有组可言。
     */
    static String toJson(PlayQueue queue) {
        JsonArray tracks = new JsonArray();
        JsonArray groups = new JsonArray();
        int index = -1;
        if (queue != null) {
            List<String> paths = queue.tracks();
            for (int i = 0; i < paths.size(); i++) {
                String path = paths.get(i);
                if (path == null || path.trim().isEmpty()) {
                    continue;
                }
                tracks.add(path.trim());
                groups.add(queue.groupOf(i).key());
            }
            index = queue.index();
        }
        JsonObject root = new JsonObject();
        root.add(FIELD_TRACKS, tracks);
        root.add(FIELD_GROUPS, groups);
        root.addProperty(FIELD_INDEX, tracks.size() == 0 ? -1 : index);
        return root.toString();
    }
}
