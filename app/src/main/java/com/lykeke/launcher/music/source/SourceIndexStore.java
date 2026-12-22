package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.KeyValueStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 *
 * <p><b>它解决什么</b>：车机熄火即断电、地库常常没网。此前远端曲目只活在内存里
 * （{@link SourceLibrary} 的一个 volatile 字段），冷启动后必须重新拉一遍才有内容，
 * 没网时远端歌<b>直接从曲库里消失</b>——用户以为歌被删了。落一份索引后，
 * 冷启动立刻能给出一份「上次看到的歌单」，后台 {@link SourceLibrary#refresh} 成功再覆盖。
 *
 * <p><b>落盘形态</b>（键 {@value #KEY}）：
 * <pre>
 * {"version":1,"sources":[
 *   {"label":"家里NAS","tracks":[
 *     {"i":"al1","t":"歌名","a":"歌手","b":"专辑","d":253000,"s":8123456,
 *      "p":"music/a.mp3","x":"mp3","u":"…"}
 *   ]}
 * ]}
 * </pre>
 * 用短键（{@code i/t/a/b/d/s/p/x/u}）不是图省事：老车机的偏好文件整份读进内存，
 * 200 KB 上限下每个键省 5~10 个字节，就能多放几十首歌。字段含义写在
 * {@link #appendTrack} 里，解析侧一一对应，别处不需要认这些键。
 *
 * <p><b>两条上限，缺一不可</b>：
 * <ul>
 *   <li>{@link #MAX_TRACKS_PER_SOURCE}＝2000 首/来源——防止某台服务器一次吐出几万首，
 *       把「显示一份歌单」变成「解析一份索引」；</li>
 *   <li>{@link #MAX_BYTES}＝200 KB 总量——车机的 {@code /data} 分区很小，
 *       而偏好文件是<b>整份</b>读进内存的，超了会拖慢冷启动。</li>
 * </ul>
 * 超限时<b>按来源顺序从头保留、截掉尾巴</b>：先保留下来的那几台服务器是用户先加的，
 * 也最可能常用。截断只发生在曲目之间，所以落盘串永远是一份合法 JSON。
 *
 * <p><b>坏数据口径</b>（与 {@link SourceStore} 一致）：{@code null} / 空串 / 截断 JSON /
 * 根不是对象 / {@code sources} 不是数组 → <b>空列表，不抛</b>；单个来源坏掉只丢那一条；
 * 单条曲目缺 id 丢那一首。{@link #VERSION} 与本类不一致的整份索引丢弃——
 * 宁可少一份离线歌单（下次同步就补回来），也不要把旧格式硬解成错的数据。
 *
 * <p><b>幂等</b>：落盘串与盘上逐字相同就不写盘（车机上每次写都是一次闪存擦写）。
 *
 * <p><b>线程</b>：公开方法 {@code synchronized}；同步线程写、界面线程读不会读到半更新。
 *
 * <p>零 {@code android.*}：可 JVM 单测。
 */
public final class SourceIndexStore {

    /** 落盘键。改它等于丢用户的离线歌单（下次同步会补回来，但离线时会空一屏），不要动。 */
    public static final String KEY = "music_source_index_v1";

    /** 格式版本号。解析时不一致就整份丢弃。 */
    public static final int VERSION = 1;

    /** 每个来源最多留多少首。 */
    public static final int MAX_TRACKS_PER_SOURCE = 2000;

    /** 整份索引的字节上限（UTF-8）。 */
    public static final int MAX_BYTES = 200 * 1024;

    /** 收尾 {@code ]}} 的保留量，避免「刚好写满」时拼不上括号。 */
    private static final int TAIL_RESERVE = 16;

    private final KeyValueStore media;

    /** 上次解析用的原始串与结果（串没变就不重新解析）。 */
    private String cachedRaw;
    private List<RemoteTrack> cached;

    /**
     * @param media 落盘介质，通常是 {@code new SharedPrefsKeyValueStore(…)}；不可为 {@code null}
     */
    public SourceIndexStore(KeyValueStore media) {
        if (media == null) {
            throw new IllegalArgumentException("media 不能为 null");
        }
        this.media = media;
    }

    /**
     * 读全部来源的索引曲目（按落盘顺序：来源在前的先出）。
     *
     * @return 曲目（不可变）；没有索引或数据坏掉时是空列表
     */
    public synchronized List<RemoteTrack> load() {
        return Collections.unmodifiableList(new ArrayList<RemoteTrack>(snapshot()));
    }

    /**
     * 只读某一台来源的索引曲目。
     *
     * @param label 来源显示名（{@link RemoteTrack#sourceLabel}）；{@code null} 返回空表
     * @return 曲目（不可变）
     */
    public synchronized List<RemoteTrack> load(String label) {
        List<RemoteTrack> out = new ArrayList<RemoteTrack>();
        if (label == null) {
            return out;
        }
        for (RemoteTrack track : snapshot()) {
            if (label.equals(track.sourceLabel)) {
                out.add(track);
            }
        }
        return out;
    }

    /**
     * 覆盖写一份索引（按 {@link RemoteTrack#sourceLabel} 分组）。
     *
     * @param tracks 曲目；{@code null} 或空表等于清空索引
     * @return {@code true} 表示盘上已是这份内容（含「内容没变所以没写」）
     */
    public synchronized boolean save(List<RemoteTrack> tracks) {
        String json = toJson(tracks);
        if (json.equals(media.get(KEY, null))) {
            return true;                        // 内容没变：不重复擦闪存
        }
        if (!media.put(KEY, json)) {
            return false;
        }
        cachedRaw = json;
        cached = parse(json);
        return true;
    }

    /** 清掉索引（用户删光来源、或服务器明确说「我没有歌」时调）。已经在空时不重复写盘。 */
    public synchronized void clear() {
        String raw = media.get(KEY, null);
        if (raw == null || raw.isEmpty()) {
            cachedRaw = raw;
            cached = Collections.emptyList();
            return;
        }
        media.put(KEY, "");
        cachedRaw = "";
        cached = Collections.emptyList();
    }

    /** 盘上现在是什么（诊断 / 单测用）。 */
    public String raw() {
        return media.get(KEY, null);
    }

    // ---------------- 序列化 ----------------

    /**
     * 序列化成落盘串（带两条上限）。
     *
     * @param tracks 曲目；{@code null} 视为空
     * @return JSON 文本；永远不会超过 {@link #MAX_BYTES}
     */
    static String toJson(List<RemoteTrack> tracks) {
        Map<String, List<RemoteTrack>> groups = group(tracks);
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"version\":").append(VERSION).append(",\"sources\":[");
        int budget = MAX_BYTES - TAIL_RESERVE;
        int bytes = utf8Length(sb);
        boolean firstGroup = true;
        for (Map.Entry<String, List<RemoteTrack>> group : groups.entrySet()) {
            String head = (firstGroup ? "{\"label\":" : ",{\"label\":")
                    + CatalogJson.quote(group.getKey()) + ",\"tracks\":[";
            int headCost = utf8Length(head);
            if (bytes + headCost + 8 > budget) {
                break;                          // 连一个空来源组的头都放不下：后面的全部不要
            }
            sb.append(head);
            bytes += headCost;
            firstGroup = false;
            bytes = appendGroupTracks(sb, group.getValue(), budget, bytes);
            sb.append("]}");
            bytes += 2;
            if (bytes >= budget) {
                break;                          // 本组已经写满预算：收尾，不再收后面的来源
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    /**
     * 往一个来源组里追加曲目（受两条上限约束）。
     *
     * @return 追加完之后的总字节数
     */
    private static int appendGroupTracks(StringBuilder sb, List<RemoteTrack> tracks,
                                         int budget, int startBytes) {
        int bytes = startBytes;
        boolean first = true;
        int limit = Math.min(tracks.size(), MAX_TRACKS_PER_SOURCE);
        for (int k = 0; k < limit; k++) {
            RemoteTrack track = tracks.get(k);
            if (track == null) {
                continue;
            }
            String one = (first ? "" : ",") + trackJson(track);
            int cost = utf8Length(one);
            if (bytes + cost > budget) {
                return bytes;                   // 预算用尽：本组到此为止
            }
            sb.append(one);
            bytes += cost;
            first = false;
        }
        return bytes;
    }

    /** 一条曲目的 JSON（短键；字段与 {@link #parseTrack} 一一对应）。 */
    private static String trackJson(RemoteTrack track) {
        StringBuilder sb = new StringBuilder(160);
        sb.append("{\"i\":").append(CatalogJson.quote(track.id));
        sb.append(",\"t\":").append(CatalogJson.quote(track.title));
        if (!track.artist.isEmpty()) {
            sb.append(",\"a\":").append(CatalogJson.quote(track.artist));
        }
        if (!track.album.isEmpty()) {
            sb.append(",\"b\":").append(CatalogJson.quote(track.album));
        }
        if (track.durationMs > 0) {
            sb.append(",\"d\":").append(track.durationMs);
        }
        if (track.size > 0) {
            sb.append(",\"s\":").append(track.size);
        }
        if (!track.remotePath.isEmpty()) {
            sb.append(",\"p\":").append(CatalogJson.quote(track.remotePath));
        }
        if (!track.suffix.isEmpty()) {
            sb.append(",\"x\":").append(CatalogJson.quote(track.suffix));
        }
        if (track.userId != null) {
            sb.append(",\"u\":").append(CatalogJson.quote(track.userId));
        }
        return sb.append('}').toString();
    }

    // ---------------- 解析 ----------------

    /**
     * 解析落盘串。
     *
     * @param raw 盘上内容
     * @return 曲目（不可变，永不为 {@code null}）；坏数据 / 版本不符 → 空表
     */
    static List<RemoteTrack> parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        CatalogJson.Node root = CatalogJson.parseObject(raw);
        if (root == null || root.longValue("version", -1L) != VERSION) {
            return Collections.emptyList();
        }
        CatalogJson.Node sources = root.children("sources");
        if (sources == null) {
            return Collections.emptyList();
        }
        List<RemoteTrack> out = new ArrayList<RemoteTrack>();
        for (int k = 0; k < sources.size(); k++) {
            CatalogJson.Node group = sources.at(k);
            if (group == null || !group.isObject()) {
                continue;
            }
            String label = group.string("label").trim();
            if (label.isEmpty()) {
                continue;                       // 没有来源名的曲目合流时归不到任何来源
            }
            appendParsed(group.children("tracks"), label, out);
        }
        return Collections.unmodifiableList(out);
    }

    /** 解析一个来源组的 {@code tracks} 数组。 */
    private static void appendParsed(CatalogJson.Node tracks, String label, List<RemoteTrack> out) {
        if (tracks == null) {
            return;
        }
        int limit = Math.min(tracks.size(), MAX_TRACKS_PER_SOURCE);
        for (int k = 0; k < limit; k++) {
            CatalogJson.Node node = tracks.at(k);
            RemoteTrack track = node == null || !node.isObject() ? null : parseTrack(node, label);
            if (track != null) {
                out.add(track);
            }
        }
    }

    /** 解析一条曲目；缺 id 返回 {@code null}（没有 id 就取不到流，收了也没用）。 */
    private static RemoteTrack parseTrack(CatalogJson.Node node, String label) {
        String id = node.string("i").trim();
        if (id.isEmpty()) {
            return null;
        }
        return new RemoteTrack(id,
                node.string("t"),
                node.string("a"),
                node.string("b"),
                node.longValue("d", 0L),
                node.longValue("s", 0L),
                node.string("p"),
                node.string("x"),
                label,
                node.string("u"));
    }

    // ---------------- 内部 ----------------

    /** 按 sourceLabel 分组，保持首次出现的顺序。 */
    private static Map<String, List<RemoteTrack>> group(List<RemoteTrack> tracks) {
        Map<String, List<RemoteTrack>> groups = new LinkedHashMap<String, List<RemoteTrack>>();
        if (tracks == null) {
            return groups;
        }
        for (RemoteTrack track : tracks) {
            if (track == null) {
                continue;
            }
            String label = track.sourceLabel;
            List<RemoteTrack> bucket = groups.get(label);
            if (bucket == null) {
                bucket = new ArrayList<RemoteTrack>(8);
                groups.put(label, bucket);
            }
            if (bucket.size() < MAX_TRACKS_PER_SOURCE) {
                bucket.add(track);
            }
        }
        return groups;
    }

    /** 当前表（串没变就不重新解析）。 */
    private List<RemoteTrack> snapshot() {
        String raw = media.get(KEY, null);
        if (cached != null && (raw == null ? cachedRaw == null : raw.equals(cachedRaw))) {
            return cached;
        }
        cached = parse(raw);
        cachedRaw = raw;
        return cached;
    }

    /**
     * UTF-8 字节数（不分配中间数组）。
     *
     * <p>逐字符算而不是 {@code getBytes("UTF-8").length}：那样每追加一条曲目就要复制一遍
     * 整份缓冲，2000 首就是 2000 次全量拷贝加一份临时数组，在车机的单核上会直接卡住。
     *
     * <p>代理对按 4 字节计（一个补充平面字符在 UTF-8 里是 4 字节、在 UTF-16 里是 2 个 char），
     * 不这样算会把含 emoji 的歌名算少一半，截断时就会切在半个字符上。
     */
    static int utf8Length(CharSequence text) {
        if (text == null) {
            return 0;
        }
        int bytes = 0;
        for (int k = 0; k < text.length(); k++) {
            char c = text.charAt(k);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && k + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(k + 1))) {
                bytes += 4;
                k++;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }
}
