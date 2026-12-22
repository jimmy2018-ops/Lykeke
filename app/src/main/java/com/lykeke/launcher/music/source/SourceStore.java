package com.lykeke.launcher.music.source;

import com.lykeke.launcher.music.KeyValueStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 远端来源配置的唯一真相：增删改查 + 落盘。
 *
 * <p><b>落盘格式</b>（键 {@value #KEY}）：一个 JSON 对象
 * <pre>
 * {"version":1,"sources":[
 *   {"kind":"subsonic","name":"家里NAS","address":"192.168.1.2","port":4040,
 *    "user":"me","secret":"ob1.q8f3…","auth":"token","enabled":true}
 * ]}
 * </pre>
 * 用<b>对象</b>包一层而不是裸数组：以后要加「默认来源」「上次同步时间」这类整表级字段时，
 * 老版本读到不认识的对象键会忽略、新版本读到缺键会走默认值——两边都不用写迁移代码。
 *
 * <p><b>密码</b>：只以 {@link SecretCodec} 的混淆形态（{@code secret}）落盘，
 * <b>明文密码不写进 JSON</b>。读到历史明文（老版本 / 手改过的文件）时原样恢复出明文，
 * 下次 {@link #save} 自动升级成混淆形态。
 *
 * <p><b>未识别 kind 透传（preserved）</b>：{@link SourceKind#parse} 返回 {@code null}
 * 且 {@code address} 非空的条目（如历史 {@code "samba"} 配置）按<b>盘串原文区间</b>截取成
 * 逐字节相同的片段存入 {@link #preserved} 字段：字段顺序、{@code enabled:false}、
 * 未知扩展字段（含嵌套对象 / 数组）、{@code secret} 编码形态全部原样
 * （不 decode / re-encode，避免盐漂移）。{@link #all()} 不返回它们（不暴露给
 * UI / 播放层），但 {@link #commit} 会把它们追加到已识别条目之后一起落盘。
 * 这样 add / update / remove 任何已识别来源时，旧的未识别配置不被抹除、不被改写。
 * 若原文区间截取与解析结果对不齐（防御路径），置 {@link #preservedGuard}，
 * {@link #commit} 拒绝写盘并返回 {@code false}——显式失败，不静默丢字段。
 * {@link #clear()} 清空全部（含 preserved），并复位 guard；已空时幂等跳过。
 *
 * <p><b>坏数据口径</b>：{@code null} / 空串 / 截断 JSON / 根不是对象 / {@code sources} 不是数组
 * → <b>空列表</b>，不抛；单个来源坏掉只丢那一条（类型不认识 + address 为空、重复地址、
 * 名称为空的补默认名）。理由与 {@code FavoriteStore} / {@link com.lykeke.launcher.music.RecentStore}
 * 一致：车机断电会写出半行，而「来源列表空了」用户能看见也能重填，抛异常则整个音乐页打不开。
 *
 * <p><b>幂等</b>：内容与盘上逐字相同就不写盘。车机上每次写都是一次闪存擦写，
 * 而曲库页每次进都会读一遍配置——不能因为「读」触发「写」。
 *
 * <p><b>线程</b>：公开方法 {@code synchronized}；同步线程读配置与界面写配置不会读到半更新。
 */
public final class SourceStore {

    /** 落盘键。改它等于丢用户的来源配置，不要动。 */
    public static final String KEY = "music_sources_v1";

    /** 格式版本号（对象里的 {@code version}）。 */
    public static final int VERSION = 1;

    /** 上限：车机上不会有几十个 NAS，超过此数一定是有东西在乱写。 */
    public static final int MAX_SOURCES = 16;

    private final KeyValueStore store;

    /** 上次解析用的原始串；与存储当前值不一致才重新解析。 */
    private String cachedRaw;
    private boolean loaded;
    /** 按落盘顺序；只在本类内部可写。 */
    private List<SourceConfig> cached = new ArrayList<SourceConfig>();
    /**
     * 未识别 kind 条目的盘串原文片段（逐字节原样：字段顺序、enabled 实值、
     * 未知扩展字段、secret 编码形态都不动）。add/update/remove 时原样追加回落盘串，
     * 不暴露给 UI / 播放层。
     */
    private List<String> preserved = new ArrayList<String>();
    /**
     * 原文区间截取与解析结果失配（防御路径）时为 true：commit 拒写，
     * 不静默丢 preserved 字段；clear 复位。
     */
    private boolean preservedGuard;

    /**
     * @param store 落盘介质，通常是 {@code new SharedPrefsKeyValueStore(StorageRepository.getInstance(ctx))}
     */
    public SourceStore(KeyValueStore store) {
        if (store == null) {
            throw new IllegalArgumentException("store 不能为 null");
        }
        this.store = store;
    }

    /**
     * 全部已识别来源（按添加顺序）。不含 preserved（未识别 kind）条目。
     *
     * @return 新列表（可安全交给界面遍历）；盘上为空或内容坏掉时是空列表
     */
    public synchronized List<SourceConfig> all() {
        return new ArrayList<SourceConfig>(snapshot());
    }

    /** 条数（已识别）。 */
    public synchronized int size() {
        return snapshot().size();
    }

    /** 是否一条都没有配（已识别）。 */
    public synchronized boolean isEmpty() {
        return snapshot().isEmpty();
    }

    /**
     * 按身份键（类型 + 地址 + 端口）找一条。
     *
     * @param config 参照配置，只看它的 {@link SourceConfig#identity()}；{@code null} 返回 {@code null}
     * @return 已存在的那一条；没有返回 {@code null}
     */
    public synchronized SourceConfig find(SourceConfig config) {
        if (config == null) {
            return null;
        }
        return findIn(snapshot(), config);
    }

    /**
     * 新增一条。
     *
     * <p><b>重复地址直接拒绝</b>：同一个地址加两次只会让同步线程拉两遍同样的列表，
     * 界面上出现两条一模一样、删掉一条还有一条的来源。判据用 {@link SourceConfig#identity()}
     * （类型 + 地址 + 端口），因此同一台机器上的 Subsonic 与 Navidrome 可以并存。
     *
     * @param config 新来源；{@code null} / 地址为空 / 重复 / 超上限 均返回 {@code false}
     * @return {@code true} 表示已落盘
     */
    public synchronized boolean add(SourceConfig config) {
        if (config == null || !config.configured()) {
            return false;
        }
        List<SourceConfig> current = snapshot();
        if (current.size() >= MAX_SOURCES) {
            return false;
        }
        if (findIn(current, config) != null) {
            return false;
        }
        List<SourceConfig> next = new ArrayList<SourceConfig>(current);
        next.add(config);
        return commit(next);
    }

    /**
     * 更新一条（按身份键定位，整条替换）。
     *
     * <p>地址 / 端口变了就是另一条来源，所以定位失败时返回 {@code false}：
     * 「改地址」在语义上等于「删旧的、加新的」，由调用方决定，本方法不替它猜。
     *
     * @param config 新内容；{@code null} / 地址为空 / 找不到 均返回 {@code false}
     * @return {@code true} 表示已落盘
     */
    public synchronized boolean update(SourceConfig config) {
        if (config == null || !config.configured()) {
            return false;
        }
        List<SourceConfig> current = snapshot();
        String key = config.identity();
        List<SourceConfig> next = new ArrayList<SourceConfig>(current.size());
        boolean found = false;
        for (SourceConfig existing : current) {
            if (!found && existing.identity().equals(key)) {
                next.add(config);
                found = true;
            } else {
                next.add(existing);
            }
        }
        return found && commit(next);
    }

    /**
     * 删掉一条。
     *
     * @param config 目标；按身份键匹配，{@code null} 返回 {@code false}
     * @return {@code true} 表示确实删掉并落盘了
     */
    public synchronized boolean remove(SourceConfig config) {
        if (config == null) {
            return false;
        }
        List<SourceConfig> current = snapshot();
        String key = config.identity();
        List<SourceConfig> next = new ArrayList<SourceConfig>(current.size());
        boolean found = false;
        for (SourceConfig existing : current) {
            if (!found && existing.identity().equals(key)) {
                found = true;
            } else {
                next.add(existing);
            }
        }
        return found && commit(next);
    }

    /**
     * 清空全部来源（含 preserved 条目）。
     *
     * <p>直接写空 JSON 并同步清空内存四件套，绕过 sameContent 早退，
     * 避免「cached 已识别为空但 preserved 仍有内容」时内存与盘不一致。
     * 若 cached 和 preserved 均已为空，视为幂等操作，跳过写盘。
     */
    public synchronized void clear() {
        // 若已识别与 preserved 均已为空，幂等跳过（不擦闪存）
        if (loaded && cached.isEmpty() && preserved.isEmpty() && !preservedGuard) {
            return;
        }
        String json = toJson(new ArrayList<SourceConfig>(), new ArrayList<String>());
        store.put(KEY, json);
        cached = new ArrayList<SourceConfig>();
        preserved = new ArrayList<String>();
        cachedRaw = json;
        loaded = true;
        preservedGuard = false;
    }

    /**
     * 读到已落盘的原始串（诊断 / 单测用）。
     *
     * @return 盘上的 JSON；没有时返回 {@code null}
     */
    public String raw() {
        return store.get(KEY, null);
    }

    // ---------------- 序列化 ----------------

    /**
     * 序列化成落盘串（仅已识别来源，preserved 为空）。
     *
     * @param sources 来源表；{@code null} 视为空表
     * @return JSON 文本
     */
    static String toJson(List<SourceConfig> sources) {
        return toJson(sources, new ArrayList<String>());
    }

    /**
     * 序列化成落盘串，尾部追加 preserved（未识别 kind）原始片段。
     *
     * <p>{@code null} 密码写成 {@code "secret":""}（键在、值为空），不省略键：
     * 「没配密码」和「这条记录没这个字段」是两件事，前者要能在界面显示「未设置」。
     *
     * @param sources   已识别来源；{@code null} 视为空表
     * @param preserved 未识别 kind 原始片段；{@code null} 视为空表
     * @return JSON 文本
     */
    static String toJson(List<SourceConfig> sources, List<String> preserved) {
        int knownSize = sources == null ? 0 : sources.size();
        int presSize = preserved == null ? 0 : preserved.size();
        StringBuilder sb = new StringBuilder(128 + (knownSize + presSize) * 128);
        sb.append("{\"version\":").append(VERSION).append(",\"sources\":[");
        boolean first = true;
        if (sources != null) {
            for (SourceConfig source : sources) {
                if (source == null) {
                    continue;
                }
                if (!first) {
                    sb.append(',');
                }
                first = false;
                appendSource(sb, source);
            }
        }
        if (preserved != null) {
            for (String frag : preserved) {
                if (frag == null || frag.trim().isEmpty()) {
                    continue;
                }
                if (!first) {
                    sb.append(',');
                }
                first = false;
                sb.append(frag);
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    private static void appendSource(StringBuilder sb, SourceConfig source) {
        sb.append("{\"kind\":").append(CatalogJson.quote(source.kind().id()));
        sb.append(",\"name\":").append(CatalogJson.quote(source.name()));
        sb.append(",\"address\":").append(CatalogJson.quote(source.address()));
        sb.append(",\"port\":").append(source.port());
        sb.append(",\"user\":").append(CatalogJson.quote(source.user()));
        sb.append(",\"secret\":").append(CatalogJson.quote(SecretCodec.encode(source.password())));
        // auth：令牌档也写出 "auth":"token"（不省略键）——
        // 省略键与「值是默认值」在排查时是两件事，且界面要按这个键显示当前选的是哪一档。
        sb.append(",\"auth\":").append(CatalogJson.quote(source.authMode().id()));
        sb.append(",\"enabled\":true}");
    }

    /**
     * 解析落盘串，返回已识别来源 + preserved 原文片段 + guard 状态。
     *
     * <p>preserved 片段从盘串原文按区间截取（见 {@link PreservedSpans}），逐字节透传；
     * 截取与解析结果对不齐时 guardTripped 为 true，由 {@link #commit} 拒写。
     */
    static ParseResult parseResult(String raw) {
        List<SourceConfig> configs = new ArrayList<SourceConfig>();
        List<String> presv = new ArrayList<String>();
        if (raw == null || raw.trim().isEmpty()) {
            return new ParseResult(configs, presv, false);
        }
        CatalogJson.Node root = CatalogJson.parseObject(raw);
        CatalogJson.Node items = root == null ? null : root.children("sources");
        PreservedSpans spans = PreservedSpans.of(raw);
        boolean guard = !spans.aligned(items);
        if (items != null) {
            for (int k = 0; k < items.size(); k++) {
                CatalogJson.Node node = items.at(k);
                if (node == null || !node.isObject()) {
                    continue;
                }
                SourceKind kind = SourceKind.parse(node.string("kind"));
                if (kind == null) {
                    // 未识别 kind：address 非空才有价值透传，否则是彻底坏条目直接丢
                    String address = node.string("address");
                    if (!address.trim().isEmpty()) {
                        String span = spans.entryAt(k);
                        if (span == null) {
                            guard = true;      // 找不到原文：不冒充保留
                        } else {
                            presv.add(span);
                        }
                    }
                    continue;
                }
                SourceConfig config = parseOne(node, kind);
                if (config == null || findIn(configs, config) != null) {
                    continue;
                }
                if (configs.size() < MAX_SOURCES) {
                    configs.add(config);
                }
                // 已识别条数达到上限后不停止循环：后续条目可能是未识别 kind，
                // 需要继续扫描以便把它们收入 preserved；提前 break 会丢 preserved。
            }
        }
        return new ParseResult(configs, presv, guard);
    }

    /** 解析一条已识别 kind 的节点；地址为空时返回 {@code null}（丢这一条）。 */
    private static SourceConfig parseOne(CatalogJson.Node node, SourceKind kind) {
        String address = node.string("address");
        if (address.trim().isEmpty()) {
            return null;
        }
        String name = node.string("name");
        int port = (int) node.longValue("port", 0L);
        String user = node.string("user");
        String password = SecretCodec.decode(node.string("secret"));
        // 而当年的行为就是令牌认证（见 SourceConfig.AuthMode.parse）。
        SourceConfig.AuthMode authMode = SourceConfig.AuthMode.parse(node.string("auth"));
        return new SourceConfig(kind, name, address, port, user, password, authMode);
    }

    /**
     * 解析落盘串，同时提取 preserved 片段。
     *
     * @param raw 盘上内容
     * @return 已识别来源表（永不为 {@code null}）；坏数据 → 空表，单条坏 → 丢那条
     */
    static List<SourceConfig> parse(String raw) {
        return parseResult(raw).configs;
    }

    /** 解析结果：已识别配置 + preserved 原文片段 + 防御 guard。 */
    static final class ParseResult {
        final List<SourceConfig> configs;
        final List<String> preserved;
        /** 原文区间截取与解析结果失配时为 true；commit 拒写以防静默丢字段。 */
        final boolean guardTripped;

        ParseResult(List<SourceConfig> configs, List<String> preserved, boolean guardTripped) {
            this.configs = configs;
            this.preserved = preserved;
            this.guardTripped = guardTripped;
        }
    }

    /**
     * 从盘串原文里按 JSON 值边界截取 {@code sources} 数组里每个元素的原始子串。
     *
     * <p>不调用 CatalogJson 解析器（它不记录偏移量）；用一个极小的只向前扫描器：
     * 跳空白、按字符类（字符串 / 嵌套 { [ / 数字 / 字面量）确定值的结束位置。
     * 适配同一字符集与深度上限（{@link CatalogJson#MAX_DEPTH}）。
     *
     * <p>若文档不符合预期结构（已被外部修改 / BOM / 截断），返回 {@link #EMPTY}；
     * 调用方须通过 {@link #aligned(CatalogJson.Node)} 判断是否与解析节点数目对齐。
     */
    static final class PreservedSpans {
        static final PreservedSpans EMPTY = new PreservedSpans(null, null);

        private final String raw;
        /** sources 数组每个元素的 [start,end) 下标对；null 表示扫描失败。 */
        private final int[] spans;

        private PreservedSpans(String raw, int[] spans) {
            this.raw = raw;
            this.spans = spans;
        }

        /** 扫描 {@code raw} 里 {@code "sources"} 数组的元素区间。 */
        static PreservedSpans of(String raw) {
            if (raw == null) {
                return EMPTY;
            }
            try {
                int pos = skipToSourcesArray(raw);
                return pos < 0 ? EMPTY : scanArray(raw, pos);
            } catch (RuntimeException e) {
                return EMPTY;
            }
        }

        /** 扫描器是否与 CatalogJson 解析出的 sources 数组大小对齐。 */
        boolean aligned(CatalogJson.Node items) {
            int expected = items == null ? 0 : items.size();
            return spans == null ? expected == 0 : (spans.length / 2) == expected;
        }

        /**
         * 返回第 {@code index} 个元素的原始子串；下标越界或 spans 为 null 时返回 {@code null}。
         */
        String entryAt(int index) {
            if (spans == null || index < 0 || index >= spans.length / 2) {
                return null;
            }
            return raw.substring(spans[index * 2], spans[index * 2 + 1]);
        }

        /** 找到 {@code "sources":[} 后 {@code [} 的下一位置；找不到返回 -1。 */
        private static int skipToSourcesArray(String raw) {
            int len = raw.length();
            int pos = len > 0 && raw.charAt(0) == '\uFEFF' ? 1 : 0;
            while (pos < len && raw.charAt(pos) != '{') {
                pos++;
            }
            return pos >= len ? -1 : findSourcesArrayStart(raw, pos + 1);
        }

        /** 在根对象体（pos 指向 { 之后第一字符）里找 sources 数组开口。 */
        private static int findSourcesArrayStart(String raw, int pos) {
            int[] keySpan = new int[2];
            while (true) {
                pos = skipSpace(raw, pos);
                if (pos >= raw.length() || raw.charAt(pos) == '}') {
                    return -1;
                }
                pos = skipMemberKey(raw, pos, keySpan);
                if (pos < 0) {
                    return -1;
                }
                if ("sources".equals(raw.substring(keySpan[0] + 1, keySpan[1] - 1))) {
                    return pos < raw.length() && raw.charAt(pos) == '[' ? pos + 1 : -1;
                }
                pos = skipValue(raw, pos, 0);
                if (pos < 0) {
                    return -1;
                }
                pos = elementSep(raw, pos, '}');
                if (pos < 0) {
                    return -1;
                }
            }
        }

        /**
         * 跳过对象成员的「键字符串 + 冒号 + 空白」。keySpan 记录键引号区间
         * （开引号下标、闭引号下一位），返回值起始 pos，失败 -1。
         */
        private static int skipMemberKey(String raw, int pos, int[] keySpan) {
            if (pos >= raw.length() || raw.charAt(pos) != '"') {
                return -1;
            }
            keySpan[0] = pos;
            pos = skipString(raw, pos);
            if (pos < 0) {
                return -1;
            }
            keySpan[1] = pos;
            pos = skipSpace(raw, pos);
            if (pos >= raw.length() || raw.charAt(pos) != ':') {
                return -1;
            }
            return skipSpace(raw, pos + 1);
        }

        /**
         * 元素后的分隔符：逗号 → 消耗后的新 pos；容器闭合 → -(闭合括号下一位) - 2
         * （调用方用 -返回值-2 还原）；其余（含截断）→ -1。
         */
        private static int elementSep(String raw, int pos, char close) {
            pos = skipSpace(raw, pos);
            if (pos >= raw.length()) {
                return -1;
            }
            char c = raw.charAt(pos);
            pos++;
            if (c == close) {
                return -pos - 2;
            }
            return c == ',' ? pos : -1;
        }

        /** 扫描 sources 数组，记录每个元素的 [start,end)。 */
        private static PreservedSpans scanArray(String raw, int pos) {
            List<Integer> startEnds = new ArrayList<Integer>(8);
            while (true) {
                pos = skipSpace(raw, pos);
                if (pos >= raw.length()) {
                    return EMPTY;
                }
                if (raw.charAt(pos) == ']') {
                    break;
                }
                int start = pos;
                pos = skipValue(raw, pos, 0);
                if (pos < 0) {
                    return EMPTY;
                }
                startEnds.add(start);
                startEnds.add(pos);
                int sep = elementSep(raw, pos, ']');
                if (sep == -1) {
                    return EMPTY;
                }
                if (sep < -1) {
                    break;
                }
                pos = sep;
            }
            int[] spans = new int[startEnds.size()];
            for (int k = 0; k < spans.length; k++) {
                spans[k] = startEnds.get(k);
            }
            return new PreservedSpans(raw, spans);
        }

        /** 跳过空白；返回跳后 pos。 */
        static int skipSpace(String raw, int pos) {
            int len = raw.length();
            while (pos < len) {
                char c = raw.charAt(pos);
                if (c != ' ' && c != '\t' && c != '\n' && c != '\r') {
                    break;
                }
                pos++;
            }
            return pos;
        }

        /** 跳过当前值（任意类型）；返回值结束后的 pos，失败返回 -1。 */
        static int skipValue(String raw, int pos, int depth) {
            if (depth > CatalogJson.MAX_DEPTH || pos >= raw.length()) {
                return -1;
            }
            char c = raw.charAt(pos);
            if (c == '"') {
                return skipString(raw, pos);
            }
            if (c == '{' || c == '[') {
                return skipContainer(raw, pos, depth, c, c == '{' ? '}' : ']');
            }
            if (c == 't') {
                return skipLiteral(raw, pos, "true");
            }
            if (c == 'f') {
                return skipLiteral(raw, pos, "false");
            }
            if (c == 'n') {
                return skipLiteral(raw, pos, "null");
            }
            return skipNumber(raw, pos);
        }

        /** 跳过 JSON 字符串（带引号）；返回结束后 pos（即结束引号下一位），失败 -1。 */
        static int skipString(String raw, int pos) {
            int len = raw.length();
            if (pos >= len || raw.charAt(pos) != '"') {
                return -1;
            }
            pos++;  // 跳开引号
            while (pos < len) {
                char c = raw.charAt(pos);
                if (c == '"') {
                    return pos + 1;
                }
                if (c == '\\') {
                    pos += 2;   // 跳过转义序列的引号后字符（字符串结束只认未转义的引号）
                } else if (c < 0x20) {
                    return -1;  // 非法控制字符
                } else {
                    pos++;
                }
            }
            return -1;
        }

        /**
         * 跳过 JSON 对象或数组（open 为 '{' 或 '['，close 为 '}' 或 ']'）。
         * 返回闭合括号下一位，失败 -1。元素间只接受 {@code ,} 与空白；对象成员比数组
         * 多一对「键字符串 + 冒号」（由 {@link #skipMemberKey} 统一处理）。
         */
        private static int skipContainer(String raw, int pos, int depth, char open, char close) {
            pos++;
            pos = skipSpace(raw, pos);
            if (pos < raw.length() && raw.charAt(pos) == close) {
                return pos + 1;
            }
            int[] keySpan = new int[2];
            while (true) {
                pos = skipSpace(raw, pos);
                if (open == '{') {
                    pos = skipMemberKey(raw, pos, keySpan);
                }
                if (pos < 0) {
                    return -1;
                }
                pos = skipValue(raw, pos, depth + 1);
                if (pos < 0) {
                    return -1;
                }
                int sep = elementSep(raw, pos, close);
                if (sep == -1) {
                    return -1;
                }
                if (sep < -1) {
                    return -sep - 2;
                }
                pos = sep;
            }
        }

        /** 数字字符集（数字 / 小数点 / 指数符号 / 正负号）。 */
        private static final String NUMBER_CHARS = "0123456789.eE+-";

        /** 跳过 JSON 数字；返回数字结束后 pos，失败 -1。 */
        private static int skipNumber(String raw, int pos) {
            int len = raw.length();
            int start = pos;
            if (pos < len && raw.charAt(pos) == '-') {
                pos++;
            }
            while (pos < len && NUMBER_CHARS.indexOf(raw.charAt(pos)) >= 0) {
                pos++;
            }
            return pos > start ? pos : -1;
        }

        /** 跳过字面量（true/false/null）；返回结束后 pos，失败 -1。 */
        private static int skipLiteral(String raw, int pos, String word) {
            if (!raw.startsWith(word, pos)) {
                return -1;
            }
            return pos + word.length();
        }
    }

    /** 在给定表里按身份键找。 */
    private static SourceConfig findIn(List<SourceConfig> sources, SourceConfig target) {
        String key = target.identity();
        for (SourceConfig existing : sources) {
            if (existing.identity().equals(key)) {
                return existing;
            }
        }
        return null;
    }

    /**
     * 取当前表（内部可写表，<b>调用方不得直接改</b>，所以只在 synchronized 方法里用）。
     *
     * <p>每次先问一遍存储里现在是什么串，与上次解析的原始串比对：不一致才重新解析。
     * 这样两个 {@code SourceStore} 实例指向同一份偏好也不会各说各话，
     * 同时避免「每次读都重新解析一遍 JSON」。同时刷新 preserved。
     */
    private List<SourceConfig> snapshot() {
        String raw = store.get(KEY, null);
        boolean same = loaded && (raw == null ? cachedRaw == null : raw.equals(cachedRaw));
        if (!same) {
            ParseResult result = parseResult(raw);
            cached = result.configs;
            preserved = result.preserved;
            preservedGuard = result.guardTripped;
            cachedRaw = raw;
            loaded = true;
        }
        return cached;
    }

    /**
     * 写盘成功才更新缓存；失败时缓存保持原值，界面看到的与磁盘一致。
     *
     * <p><b>为什么用「内容相等」而不是「序列化串相等」判断要不要写</b>：
     * 密码落盘形态每次编码都换新盐，同一条配置连续序列化两次得到的串必然不同。
     * 若按串比对，一次「读出来又写回去」就会擦一遍闪存——车机上每次写都是一次闪存擦写。
     * 所以这里比的是「业务内容是否逐字段相同」。preserved 不参与内容比较（它在盘串层透传）。
     */
    private boolean commit(List<SourceConfig> next) {
        if (preservedGuard) {
            return false;               // 原文截取失配：拒写，不静默丢 preserved 字段
        }
        if (loaded && sameContent(cached, next)) {
            return true;                        // 已识别内容没变：不重复擦闪存
        }
        String json = toJson(next, preserved);
        if (!store.put(KEY, json)) {
            return false;
        }
        cached = new ArrayList<SourceConfig>(next);
        cachedRaw = json;
        loaded = true;
        return true;
    }

    /** 两张表的业务内容是否逐条逐字段相同（含明文密码，不含落盘形态，不含 preserved）。 */
    private static boolean sameContent(List<SourceConfig> left, List<SourceConfig> right) {
        if (left.size() != right.size()) {
            return false;
        }
        for (int k = 0; k < left.size(); k++) {
            if (!sameConfig(left.get(k), right.get(k))) {
                return false;
            }
        }
        return true;
    }

    /** 两条配置是否逐字段相同。 */
    private static boolean sameConfig(SourceConfig a, SourceConfig b) {
        return a.kind() == b.kind()
                && a.name().equals(b.name())
                && a.address().equals(b.address())
                && a.port() == b.port()
                && a.user().equals(b.user())
                && a.password().equals(b.password())
                && a.authMode() == b.authMode();
    }

    /**
     * 只读视图（给「曲库合流」这类只读方用）。
     *
     * @return 不可变列表
     */
    public List<SourceConfig> snapshotView() {
        return Collections.unmodifiableList(all());
    }
}

