package com.lykeke.launcher.music.source;

import java.io.UnsupportedEncodingException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把 {@link SourceConfig} 拼成实际的请求地址与认证头（纯函数，零 {@code android.*}）。
 *
 * <p><b>为什么要单独一个类</b>：URL 拼接是本轮唯一「错了就整条链路连不上、但界面看不出来」
 * 的地方——端口缺省、{@code http://} 前缀、中文路径前缀、密码里的 {@code &}、IPv6 方括号，
 * 每一条都能让请求 404 或 401，而错法各不相同。把它们收成纯函数，就能在 JVM 上逐条钉死。
 *
 * <p><b>两家认证方式完全不同</b>：
 * <ul>
 *   <li>Subsonic / Navidrome：凭据在<b>查询串</b>里。用协议 1.13.0 起的令牌形态
 *       {@code t=md5(密码 + 盐)} + {@code s=盐}，而不是 {@code p=明文}——
 *       明文密码进了 URL 就会被日志、反向代理、错误上报抄走，而令牌只对这一次请求有效
 *       （盐是我们自己现生成的），<b>明文密码一个字都不出现在请求里</b>；</li>
 *   <li>Emby：凭据在<b>请求头</b>（{@code Authorization: Basic …} + {@code X-Emby-Authorization}），
 *       URL 里零凭据。</li>
 * </ul>
 *
 * <p><b>转义</b>：一律 RFC 3986 百分号编码（空格 {@code %20}，不用表单编码的 {@code +}）。
 * {@code : / ? # [ ] @ ! $ & ' ( ) * + , ; =} 全部编码，中文按 UTF-8 逐字节编码。
 * 不用 {@code URLEncoder} 正是因为它按 {@code application/x-www-form-urlencoded} 来，
 * 空格写成 {@code +}、{@code *} 不编码，两处都与本类契约不符。
 */
public final class SourceUrl {

    /** Subsonic API 版本：{@code 1.16.1} 是 Navidrome 与主流 Subsonic 服务端都认的稳定值。 */
    public static final String SUBSONIC_API_VERSION = "1.16.1";
    /** Subsonic 要求带客户端标识（服务端日志与限流按它区分）。 */
    public static final String CLIENT_NAME = "Lykeke";
    /** Emby 客户端标识。 */
    public static final String EMBY_CLIENT = "Lykeke";
    /** Emby 设备名（服务端「设备」列表里显示这个）。 */
    public static final String EMBY_DEVICE = "CarHeadUnit";

    /** 令牌盐的长度（十六进制字符数）。Subsonic 要求盐至少 6 个字符。 */
    public static final int SALT_LENGTH = 8;

    /**
     * Emby 流地址里的 {@code MaxStreamingBitrate}（bps）。
     *
     * <p>值直接取官方样例（{@code MaxStreamingBitrate=140000000}）。本工程一律带
     * {@code Static=true} 直取原文件，这个数不参与转码决策，只是给服务端的「声明上限」；
     * 填 0 或省略会让部分版本回落到很低的默认码率。
     */
    public static final String EMBY_MAX_BITRATE = "140000000";

    /** 文件扩展名的最大长度（{@code webma} 是 5，留到 8 足够）。 */
    public static final int MAX_SUFFIX = 8;

    /** 未保留字符集（RFC 3986 §2.3）：这些不编码，其余全编码。 */
    private static final String UNRESERVED =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";

    /**
     * {@code PlaySessionId} 的单调计数器。
     *
     * <p><b>为什么用静态计数器而不是 {@code Random}</b>：Emby 要求「每个流地址唯一」，
     * 而同一毫秒里连点两首歌完全可能发生。计数器保证唯一，且格式固定
     * （{@code 毫秒-序号}），单测能逐字断言，不必为「随机」去伪造一个可注入的随机源。
     * 只增不减、进程内唯一；重启后从 0 起，但毫秒部分已经变了，撞不上。
     */
    private static final java.util.concurrent.atomic.AtomicLong PLAY_SESSION_SEQ =
            new java.util.concurrent.atomic.AtomicLong();

    private SourceUrl() {
    }

    // ---------------- 地址解析 ----------------

    /**
     * 解析地址栏，得到 scheme / host / 端口 / 路径前缀。
     *
     * <p>接受这几种写法：{@code 192.168.1.2}、{@code 192.168.1.2:4533}、
     * {@code http://nas.local}、{@code https://nas.local/music}、{@code [fe80::1]:8096}。
     *
     * @param config 来源配置
     * @return 解析结果；地址为空时返回 {@code null}
     */
    public static Endpoint endpoint(SourceConfig config) {
        if (config == null || !config.configured()) {
            return null;
        }
        String raw = config.address().trim();
        boolean https = isHttps(raw);
        raw = stripScheme(raw);
        // 用户粘了一条完整 API 地址：问号之后的部分不是站点根，丢掉
        int query = raw.indexOf('?');
        if (query >= 0) {
            raw = raw.substring(0, query);
        }
        String path = "";
        int slash = raw.indexOf('/');
        if (slash >= 0) {
            path = trimTrailingSlashes(raw.substring(slash));
            raw = raw.substring(0, slash);
        }
        HostPort hostPort = splitHostPort(raw, config.effectivePort());
        return new Endpoint(https, hostPort.host, hostPort.port, path);
    }

    private static boolean isHttps(String raw) {
        return raw.toLowerCase(java.util.Locale.US).startsWith("https://");
    }

    private static String stripScheme(String raw) {
        String lower = raw.toLowerCase(java.util.Locale.US);
        if (lower.startsWith("https://")) {
            return raw.substring(8);
        }
        if (lower.startsWith("http://")) {
            return raw.substring(7);
        }
        return raw;
    }

    /** 拆出 host 与端口：IPv6 的方括号里含冒号，不能按第一个冒号切。 */
    private static HostPort splitHostPort(String authority, int fallbackPort) {
        if (authority.isEmpty()) {
            return new HostPort("", fallbackPort);
        }
        if (authority.charAt(0) == '[') {
            int close = authority.indexOf(']');
            if (close < 0) {
                return new HostPort(authority, fallbackPort);    // 残缺的 IPv6：原样交给 URL 解析去报错
            }
            String rest = authority.substring(close + 1);
            String tail = rest.startsWith(":") ? rest.substring(1) : "";
            return new HostPort(authority.substring(0, close + 1), portOf(tail, fallbackPort));
        }
        int colon = authority.lastIndexOf(':');
        if (colon < 0) {
            return new HostPort(authority, fallbackPort);
        }
        return new HostPort(authority.substring(0, colon),
                portOf(authority.substring(colon + 1), fallbackPort));
    }

    private static int portOf(String text, int fallback) {
        if (text == null || text.trim().isEmpty()) {
            return fallback;
        }
        try {
            int port = Integer.parseInt(text.trim());
            return port > 0 && port <= 65535 ? port : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * 站点根地址（不含尾斜杠），如 {@code http://192.168.1.2:4040} 或
     * {@code https://nas.local/music}。
     *
     * @param config 来源配置
     * @return 根地址；地址为空返回空串
     */
    public static String base(SourceConfig config) {
        Endpoint endpoint = endpoint(config);
        if (endpoint == null || endpoint.host.isEmpty()) {
            return "";
        }
        return (endpoint.https ? "https://" : "http://")
                + endpoint.host + ":" + endpoint.port + endpoint.path;
    }

    // ---------------- Subsonic / Navidrome ----------------

    /**
     * Subsonic / Navidrome 的一条 API 地址。
     *
     * @param config 来源配置
     * @param method API 方法名，如 {@code getAlbumList2}（不要带 {@code .view}）
     * @param params 额外查询参数（可为 {@code null}）；值中的特殊字符会转义
     * @return 完整 URL；配置不完整返回空串
     */
    public static String subsonicApi(SourceConfig config, String method, Map<String, String> params) {
        String root = base(config);
        if (root.isEmpty() || method == null || method.trim().isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(root.length() + 160);
        sb.append(root).append("/rest/").append(method.trim()).append(".view");
        sb.append(authQuery(config, randomSalt()));
        appendParams(sb, params);
        return sb.toString();
    }

    /**
     * 认证与固定参数段：{@code ?u=…&t=…&s=…&v=…&c=…&f=json}（令牌档）或
     * {@code ?u=…&p=enc:<hex>&v=…&c=…&f=json}（密码档）。
     *
     * <p>没有密码时改用 {@code p} 占位吗？<b>不</b>——匿名 Subsonic 服务器只要
     * {@code u}/{@code v}/{@code c}/{@code f} 就够，塞一个空密码进去反而会被判成空凭据
     * （两档都一样：密码为空就整段凭据都不带）。
     *
     * 「clear text or hex-encoded」的 {@code p}，1.13.0 起推荐令牌；错误码 41 是
     * 「Token authentication not supported for LDAP users.」。所以
     * {@link SourceConfig.AuthMode#PASSWORD} 档拼 {@code p=enc:<hex>}，
     * {@link SourceConfig.AuthMode#TOKEN} 档拼 {@code t}/{@code s}。
     *
     * <p><b>只用 {@code enc:} 形态，永不明文 {@code p=}</b>：明文密码进 URL 会被日志、
     * 反向代理、错误上报抄走。官方两个样例里明文那条本工程<b>不实现</b>。
     *
     * <p>密码档<b>不带盐</b>（{@code s}/{@code t} 一个都不出现）：{@code p} 与
     * {@code t}/{@code s} 是互斥的两套凭据，同时发出去服务端按哪一套判都说不清，
     * 而协议只定义了「二选一」。
     *
     * @param config 来源配置
     * @param salt   本次请求的盐（十六进制串）；密码档不使用
     * @return 以 {@code ?} 开头的查询段
     */
    static String authQuery(SourceConfig config, String salt) {
        StringBuilder sb = new StringBuilder(96);
        sb.append("?u=").append(encode(config.user()));
        appendCredential(sb, config, salt);
        sb.append("&v=").append(SUBSONIC_API_VERSION);
        sb.append("&c=").append(CLIENT_NAME);
        sb.append("&f=json");
        return sb.toString();
    }

    /**
     * 追加凭据段（两档）。
     *
     * <p>密码为空时什么都不加：此时 {@code p} 与 {@code t}/{@code s} 都是空凭据，
     * 发出去只会被服务端当成「用空密码登录」并返回 40（认证失败），
     * 而匿名访问本来只要 {@code u}+{@code v}+{@code c} 就成立。
     *
     * @param sb     目标缓冲
     * @param config 来源配置
     * @param salt   本次请求的盐（令牌档用）
     */
    private static void appendCredential(StringBuilder sb, SourceConfig config, String salt) {
        String password = config.password();
        if (password.isEmpty()) {
            return;
        }
        if (config.authMode() == SourceConfig.AuthMode.PASSWORD) {
            // p=enc:<hex>：hex 只含 0-9a-z，RFC 3986 下无需再转义，但走同一套 encode 更稳
            sb.append("&p=enc:").append(encode(hex(password)));
            return;
        }
        sb.append("&t=").append(subsonicToken(password, salt));
        sb.append("&s=").append(encode(salt));
    }

    /**
     * UTF-8 文本 → 小写十六进制串（官方 {@code p=enc:<hex>} 用的就是这种形态）。
     *
     * <p>官方样例：密码 {@code sesame} 写成 {@code p=enc:736573616d65}
     * （{@code 7365 7361 6d65} 正是 {@code sesame} 的 ASCII 字节）。
     *
     * <p><b>为什么用 UTF-8 而不是平台默认编码</b>：中文密码在 Windows 默认码页下
     * 编出来是 GBK 字节，服务端按 UTF-8 解就是乱码，表现成「密码明明对却 40」。
     *
     * @param text 原文；{@code null} 视为空串
     * @return 小写十六进制；空串返回空串
     */
    public static String hex(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return hexBytes(utf8(text));
    }

    /**
     * Subsonic 令牌：{@code md5(密码 + 盐)} 的小写十六进制。
     *
     * <p>这就是 Subsonic API 1.13.0 文档定义的 {@code t} 参数。把密码和盐拼起来做一次
     * 摘要，服务端用同一套算法验证；网络上看不到密码，重放也只对同一次请求有效。
     *
     * @param password 明文密码
     * @param salt     本次盐（十六进制串，至少 {@link #SALT_LENGTH} 个字符）
     * @return 32 位小写十六进制；密码为空返回空串
     */
    public static String subsonicToken(String password, String salt) {
        if (password == null || password.isEmpty()) {
            return "";
        }
        return md5Hex(password + (salt == null ? "" : salt));
    }

    /** 生成一个 {@link #SALT_LENGTH} 位的十六进制盐。 */
    static String randomSalt() {
        java.util.Random random = new java.util.Random();
        char[] out = new char[SALT_LENGTH];
        for (int k = 0; k < out.length; k++) {
            out[k] = Character.forDigit(random.nextInt(16), 16);
        }
        return new String(out);
    }

    /**
     * Subsonic / Navidrome 的流地址（{@code /rest/stream}）——<b>点了能出声的那一条</b>。
     *
     * <p>官方原文（{@code https://www.subsonic.org/pages/api.jsp}）：
     * 「{@code stream} · Streams a given media file.」参数 {@code id}（必填，
     * A string which uniquely identifies the file to stream）、{@code maxBitRate}、
     * {@code format}（{@code raw} = 不转码）；「Returns binary data on success」。
     *
     * <p><b>为什么用 {@code /rest/stream} 而不是 {@code /rest/download}</b>：{@code download}
     * 要求服务端允许下载权限，且部分实现会带 {@code Content-Disposition: attachment}；
     * ExoPlayer 吃的是能 seek 的 progressive 流，{@code stream} 才是协议里给播放器的那一条。
     *
     * <p><b>明文密码依旧不进 URL</b>：认证段由 {@link #authQuery} 给，按档分流——
     * 令牌档走 {@code t}/{@code s}（{@code md5(密码 + 盐)}，每次现生成一个盐），
     * 两档都不出现明文密码。
     *
     * <p><b>{@code maxBitRate=0} 是「不限制」</b>：协议里 0 表示不转码取原始码率，
     * 正是车机本地网络该走的路径（转码会额外吃服务端 CPU，且 seek 变难）。
     *
     * 样例（{@code id} 含空格与 {@code &}，逐段转义）：
     * <pre>
     * http://192.168.1.2:4040/rest/stream?u=me&amp;t=04cf1ad3…&amp;s=1a2b3c4d
     *     &amp;v=1.16.1&amp;c=Lykeke&amp;f=json&amp;id=al%201%26x&amp;maxBitRate=0&amp;format=raw
     * </pre>
     *
     * @param config  来源配置
     * @param trackId 服务端曲目 id；空白返回空串（拿不到 id 就取不到流）
     * @return 完整 URL；配置不完整或 id 为空时返回空串
     */
    public static String subsonicStream(SourceConfig config, String trackId) {
        String root = base(config);
        String id = trackId == null ? "" : trackId.trim();
        if (root.isEmpty() || id.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(root.length() + 200);
        sb.append(root).append("/rest/stream");
        sb.append(authQuery(config, randomSalt()));
        sb.append("&id=").append(encode(id));
        sb.append("&maxBitRate=0&format=raw");
        return sb.toString();
    }


    /**
     * 「测试连接」要打的那一条地址（纯函数，<b>不发请求</b>）。
     *
     * <p><b>两家分别打哪一条</b>：
     * <ul>
     *   <li>Subsonic / Navidrome：{@code {base}/rest/ping} + 完整认证段。官方
     *       {@code api.jsp} 的 {@code ping} 一节原文：「Used to test connectivity with the server.
     *       Takes no extra parameters.」「Returns an empty {@code <subsonic-response>} element
     *       on success.」——它<b>不碰曲库</b>，所以「能不能连上」与「库里有没有歌」是两件事，
     *       失败时不会把「库是空的」误报成「连不上」；</li>
     *   <li>Emby：{@code {base}/emby/System/Info}。这是 Emby 的服务器信息接口，
     *       响应里带 {@code ServerName} / {@code Version}，同样不碰曲库。</li>
     * </ul>
     *
     * <p><b>认证段与正式请求同源</b>：走 {@link #authQuery}，两档（令牌 / {@code enc:} 密码）
     * 由 {@link SourceConfig#authMode()} 决定。所以「测试连接成功」意味着「同一套凭据
     * 在正式请求里也成立」——若这里另拼一套，就会出现「测试通过、进曲库却 40」那种
     * 最难查的分叉。
     *
     * <p><b>只发 GET 不带正文</b>：老车机上一次探测要尽量轻，且不产生任何写操作。
     *
     * @param config 来源配置
     * @return 完整 URL；配置不完整（地址没填 / 认不出主机名）时返回空串
     */
    public static String ping(SourceConfig config) {
        if (config == null) {
            return "";
        }
        String root = base(config);
        if (root.isEmpty()) {
            return "";
        }
        if (config.kind().protocol() == SourceKind.Protocol.EMBY) {
            return root + "/emby/System/Info";
        }
        return root + "/rest/ping" + authQuery(config, randomSalt());
    }

    /**
     * 测试连接要不要带认证头（Emby 要，Subsonic 不要）。
     *
     * <p>单独一个方法而不是让调用方 {@code if (kind == EMBY)}：探测方
     * （{@link SourceProbe}）只该关心「这条地址 + 这些头」，不该再学一遍两家的差异。
     *
     * @param config 来源配置
     * @return 头表；Subsonic 系列与参数为 {@code null} 时返回空表
     */
    public static Map<String, String> pingHeaders(SourceConfig config) {
        if (config == null || config.kind().protocol() != SourceKind.Protocol.EMBY) {
            return new LinkedHashMap<String, String>();
        }
        return embyHeaders(config);
    }

    // ---------------- Emby ----------------

    /**
     * Emby 的曲目列表地址（{@code /emby/Items}）。
     *
     * @param config 来源配置
     * @param limit  期望条数（{@code <= 0} 时不带该参数）
     * @return 完整 URL；配置不完整返回空串
     */
    public static String embyItems(SourceConfig config, int limit) {
        String root = base(config);
        if (root.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(root.length() + 180);
        sb.append(root).append("/emby/Items");
        sb.append("?Recursive=true&IncludeItemTypes=Audio&Fields=RunTimeTicks");
        sb.append("&SortBy=SortName&SortOrder=Ascending");
        if (limit > 0) {
            sb.append("&Limit=").append(limit);
        }
        return sb.toString();
    }

    /**
     * Emby 的认证头。
     *
     * <p>两个头各管一件事：
     * <ul>
     *   <li>{@code X-Emby-Authorization}：Emby 要求每个请求声明客户端身份，缺了它部分版本直接 400；</li>
     *   <li>{@code Authorization: Basic}：用户名密码认证。Emby 在无 token 时接受 Basic，
     *       于是不必先走一遍登录换 token——车机上少一次往返，也少一份要落盘的 token。</li>
     * </ul>
     *
     * @param config 来源配置
     * @return 头名 → 值（按插入顺序）；参数为 {@code null} 时返回空表
     */
    public static Map<String, String> embyHeaders(SourceConfig config) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (config == null) {
            return headers;
        }
        headers.put("X-Emby-Authorization", "MediaBrowser Client=\"" + EMBY_CLIENT
                + "\", Device=\"" + EMBY_DEVICE + "\", DeviceId=\"" + deviceId(config)
                + "\", Version=\"1.0.0\"");
        if (config.needsCredentials()) {
            String pair = config.user() + ":" + config.password();
            headers.put("Authorization", "Basic " + base64(utf8(pair)));
        }
        headers.put("Accept", "application/json");
        return headers;
    }

    /**
     * 设备标识：Emby 按它区分「同一个人从几台设备登录」。
     *
     * <p>取配置身份键的哈希而不是随机值：随机值每次冷启动都变，服务端会堆出一串幽灵设备。
     *
     * @param config 来源配置
     * @return 16 位十六进制
     */
    public static String deviceId(SourceConfig config) {
        if (config == null) {
            return "0000000000000000";
        }
        return md5Hex(config.identity()).substring(0, 16);
    }

    /**
     * Emby 的<b>流</b>请求头（音频字节流用，不是 JSON 接口用）。
     *
     * <p>与 {@link #embyHeaders} 的差别只有一条：<b>不声明 {@code Accept: application/json}</b>。
     * 同一个头拿去要一段 mp3，等于告诉服务端「我期待一份 JSON」——反向代理或某些
     * Emby 版本会据此回一段错误 JSON（HTTP 200 + 正文是 JSON），ExoPlayer 拿到它只会
     * 报一句语焉不详的解析错误。这条差别不是洁癖，是「点了没反应」的常见来源之一。
     *
     * <p>认证头两个都留着：{@code X-Emby-Authorization} 声明客户端身份（缺了它部分版本
     * 直接 400），{@code Authorization: Basic} 走用户名密码。凭据只在这两个头里，
     * URL 上一个字的密码都没有（{@code UserId} 是用户 id，不是密码）。
     *
     * @param config 来源配置
     * @return 头名 → 值（按插入顺序）；参数为 {@code null} 时返回空表
     */
    public static Map<String, String> embyStreamHeaders(SourceConfig config) {
        Map<String, String> headers = embyHeaders(config);
        headers.remove("Accept");
        return headers;
    }

    /**
     * Emby 的流地址（{@code /Audio/{Id}/stream} 家族）——<b>点了能出声的那一条</b>。
     *
     * <p>官方原文（{@code https://dev.emby.media/doc/restapi/Audio-Streaming.html}）：
     * <ul>
     *   <li>「The base audio url is {@code /Audio/{Id}/stream}. Some players will have better
     *       results when the url has an audio file extension, so we also provide several aliases
     *       to account for that: {@code /Audio/{Id}/stream}、{@code /Audio/{Id}/stream.{Container}}」；</li>
     *   <li>「Generally, it is recommend to use a url with a file extension that matches the format
     *       you wish to encode to as many players will perform better seeing the file extension in
     *       the url.」；</li>
     *   <li>「{@code Item Id and MediaSourceId are the only required parameters.}」；</li>
     *   <li>「To direct stream an audio file, simply use the {@code static=true} parameter.」；</li>
     *   <li>Universal 那条接口的 {@code UserId} / {@code DeviceId} / {@code api_key} /
     *       {@code MaxStreamingBitrate} / {@code PlaySessionId} 全是 required。</li>
     * </ul>
     *
     * <p><b>为什么走 legacy 带扩展名那条、而不是 {@code /universal}</b>：{@code /universal}
     * 会让服务端在「直出」与「转码」之间自行决策，转码出来的流 seek 只能靠
     * {@code StartTimeTicks} 重开一次（官方 Seeking 一节明说「When transcoding, this will not be
     * possible」）。本轮只走 progressive 直出，带扩展名 + {@code Static=true} 是最短路径：
     * ExoPlayer 拿到 Content-Type 与后缀就能直接 seek。
     *
     * <p><b>UserId 从哪来</b>：{@code /emby/Items} 的每条曲目<b>不含</b>
     * {@code UserId}——官方 OpenAPI（{@code https://swagger.emby.media/openapi.json}）
     * 里 {@code BaseItemDto} 的 138 个属性没有 {@code UserId}（只有 {@code UserData}，
     * 其 {@code UserItemDataDto} 也只有 {@code ItemId} 没有用户 id）。所以调用方必须先取一次
     * 用户 id（{@link #embyUsers} → {@link #embyUserId}），再传进来。
     * 拿不到 userId 时<b>返回空串</b>——不带 UserId 请求，Emby 会当匿名访问直接 401，
     * 那种失败会表现成「点了没反应」，比一开始就报「取不到用户」更难查。
     *
     * <p>样例（{@code itemId=a1b2}、{@code suffix=mp3}）：
     * <pre>
     * http://192.168.1.3:8096/emby/Audio/a1b2/stream.mp3?UserId=e8837bc1-ad67-520e-8cd2-f629e3155721
     *     &amp;DeviceId=9f2c0a41b7d3e605&amp;MaxStreamingBitrate=140000000&amp;PlaySessionId=1732190000000-1
     *     &amp;Static=true
     * </pre>
     *
     * @param config        来源配置
     * @param itemId        曲目 {@code Id}；空白返回空串
     * @param userId        Emby 用户 id（{@link #embyUserId} 的结果）；空白返回空串
     * @param playSessionId 本流的唯一 id（{@link #newPlaySessionId()}）；空白返回空串
     * @return 完整 URL；任一必填参数为空、或配置不完整时返回空串
     */
    public static String embyStream(SourceConfig config, String itemId, String userId,
                                    String playSessionId) {
        return embyStream(config, itemId, userId, playSessionId, "");
    }

    /**
     * 同上，带容器后缀（决定是否拼成 {@code /stream.{suffix}}）。
     *
     * <p>后缀<b>只影响 URL 末端</b>，不进查询串：它在 path 里，转义规则不同
     * （{@code .} 是未保留字符，正常容器名 {@code mp3}/{@code flac}/{@code webma} 都不需要编码）。
     * 非法后缀（含非字母数字、超长）一律丢掉退回 {@code /stream}——
     * 服务端只认自己那几种别名，拼一个 {@code /stream.海豚音} 只会 404。
     *
     * @param config        来源配置
     * @param itemId        曲目 {@code Id}
     * @param userId        Emby 用户 id
     * @param playSessionId 本流的唯一 id
     * @param suffix        容器后缀（{@code mp3} / {@code flac} …）；空 / 非法则不带上
     * @return 完整 URL；必填参数缺失或配置不完整时返回空串
     */
    public static String embyStream(SourceConfig config, String itemId, String userId,
                                    String playSessionId, String suffix) {
        String root = base(config);
        String id = itemId == null ? "" : itemId.trim();
        String user = userId == null ? "" : userId.trim();
        String session = playSessionId == null ? "" : playSessionId.trim();
        if (root.isEmpty() || id.isEmpty() || user.isEmpty() || session.isEmpty()) {
            return "";
        }
        String tail = safeSuffix(suffix);
        StringBuilder sb = new StringBuilder(root.length() + 200);
        sb.append(root).append("/emby/Audio/").append(encode(id)).append("/stream");
        if (!tail.isEmpty()) {
            sb.append('.').append(tail);
        }
        sb.append("?UserId=").append(encode(user));
        sb.append("&DeviceId=").append(encode(deviceId(config)));
        sb.append("&MaxStreamingBitrate=").append(EMBY_MAX_BITRATE);
        sb.append("&PlaySessionId=").append(encode(session));
        sb.append("&Static=true");
        return sb.toString();
    }

    /**
     * Emby 的用户列表地址（{@code GET /emby/Users}）。
     *
     * <p>官方 OpenAPI（{@code https://swagger.emby.media/openapi.json}）里
     * {@code /Users} 的 summary 是「Gets a list of users」，200 响应是
     * {@code array<UserDto>}；{@code UserDto} 带 {@code Id}。这就是 {@code UserId} 的来源。
     *
     * <p><b>为什么不用 {@code /Users/Me}</b>：那份 OpenAPI 的 {@code paths} 里
     * <b>没有</b> {@code /Users/Me}（{@code /Users}、{@code /Users/Public}、{@code /Users/{Id}}
     * 三条才存在）。文档里查不到的东西不写进代码——查不到就是查不到。
     *
     * <p><b>为什么仍然先试 {@code /Users/Public}</b>：它不需要认证（官方 summary：
     * 「Gets a list of publicly visible users for display on a login screen」、
     * description「No authentication required」），而 {@code /Users} 的 description 是
     * 「Requires authentication as user」。
     *
     * 而在多用户服务器上，登录界面常常只摆一两个常用账号。所以它给出的列表
     * <b>可能不含本机这份配置的用户</b>。取 {@link #embyUserId} 时按名字匹配；
     * 匹配不上且候选不唯一就返回空串，再由 {@link EmbyUsers} 退到带认证的 {@code /Users}
     * ——那条返回的是「全部用户」，对本配置更权威。
     *
     * @param config 来源配置
     * @return 完整 URL；配置不完整返回空串
     */
    public static String embyUsers(SourceConfig config, boolean publicOnly) {
        String root = base(config);
        if (root.isEmpty()) {
            return "";
        }
        return root + (publicOnly ? "/emby/Users/Public" : "/emby/Users");
    }

    /**
     * 从 {@code /emby/Users} 或 {@code /emby/Users/Public} 的响应里取「本机这一份配置」的用户 id。
     *
     * <p>挑选规则（按优先级，命中即返回）：
     * <ol>
     *   <li>配置里写了用户名的，取 {@code Name} 与之相等（大小写不敏感）的那一条；</li>
     *   <li>匹配不上、且<b>配置里没写用户名</b>、名单又只有一个候选时，取那个候选；</li>
     *   <li>其余情况一律返回<b>空串</b>，由调用方换一条接口再试、最后报「用户名对不上」。</li>
     * </ol>
     *
     * 理由写的是「最坏情况是播到另一个用户的库」。那不是可以接受的代价——
     * {@code UserId} 是交给服务端做权限判定与播放记录归属的身份：
     * <ul>
     *   <li>用别人的 id 请求一首自己没权限的歌，服务端按<b>那个人的</b>权限放行，
     *       于是「越权播了别人的内容」，界面上完全看不出来；</li>
     *   <li>播放记录、继续观看等会记到别人头上；</li>
     *   <li>若那个人恰好没有这个库的权限，则是 403——用户以为是自己密码错了。</li>
     * </ul>
     * 三种结果都比「明说一句用户名对不上」更坏。单用户服务器仍走第 2 条（配置里没填用户名时），
     * 不会因为这次收紧而播不了；填了用户名的照第 1 条精确匹配。
     *
     * <p>响应形态容错：根可以是数组（{@code [...]}），也可以是 {@code {"Items":[…]}}。
     *
     * @param json     响应正文
     * @param userName 配置里的用户名；空白表示只按「候选唯一」取
     * @return 用户 id；解析不出、或名对不上时返回空串
     */
    public static String embyUserId(String json, String userName) {
        CatalogJson.Node root = CatalogJson.parse(json == null ? null : json.trim());
        if (root == null) {
            return "";
        }
        CatalogJson.Node list = root.isArray() ? root : root.children("Items");
        if (list == null || list.size() == 0) {
            return "";
        }
        String wanted = userName == null ? "" : userName.trim();
        String only = "";
        int candidates = 0;
        for (int k = 0; k < list.size(); k++) {
            CatalogJson.Node one = list.at(k);
            if (one == null || !one.isObject()) {
                continue;
            }
            String id = one.string("Id").trim();
            if (id.isEmpty()) {
                continue;
            }
            candidates++;
            only = id;
            if (!wanted.isEmpty() && wanted.equalsIgnoreCase(one.string("Name").trim())) {
                return id;
            }
        }
        // 没写用户名时「只有一个候选」是唯一能确定的答案；写了用户名就必须真匹配上。
        return wanted.isEmpty() && candidates == 1 ? only : "";
    }

    /**
     * 响应里是否<b>至少有一个</b>带 {@code Id} 的用户。
     *
     * <p>只用来区分两种失败：名单本身为空（服务器没给），还是名单有人但都对不上名
     * （用户名填错）。这两句提示指向的动作完全不同，不能混成一句「取不到用户 id」。
     *
     * @param json 响应正文
     * @return {@code true} 表示名单里至少有一个人
     */
    public static boolean hasUsers(String json) {
        CatalogJson.Node root = CatalogJson.parse(json == null ? null : json.trim());
        if (root == null) {
            return false;
        }
        CatalogJson.Node list = root.isArray() ? root : root.children("Items");
        if (list == null) {
            return false;
        }
        for (int k = 0; k < list.size(); k++) {
            CatalogJson.Node one = list.at(k);
            if (one != null && one.isObject() && !one.string("Id").trim().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 造一个 Emby 的 {@code PlaySessionId}。
     *
     * <p>官方要求「this should be generated client-side and is intended to be a unique value
     * per stream URL」。本实现是 {@code 毫秒时间戳-进程内自增序号}，例如
     * {@code 1732190000000-7}。
     *
     * <p><b>为什么不用 {@code Random}</b>：随机数只能断言「两次不同」，无法断言格式；
     * 而「格式对不对」正是这条 URL 会被服务端接受与否的一部分。计数器则两者都能钉死：
     * 同一毫秒里连发两次，序号不同；跨毫秒后时间戳自己就变了。
     *
     * @return 非空、进程内单调唯一的 id
     */
    public static String newPlaySessionId() {
        return System.currentTimeMillis() + "-" + PLAY_SESSION_SEQ.incrementAndGet();
    }

    /** 合法容器后缀（纯字母数字、长度受限、小写）；不合法返回空串。 */
    static String safeSuffix(String suffix) {
        String text = suffix == null ? "" : suffix.trim().toLowerCase(java.util.Locale.US);
        if (text.isEmpty() || text.length() > MAX_SUFFIX) {
            return "";
        }
        for (int k = 0; k < text.length(); k++) {
            char c = text.charAt(k);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            if (!ok) {
                return "";
            }
        }
        return text;
    }

    // ---------------- 编码工具 ----------------

    /** 追加额外查询参数（跳过空键与 null 值，值全部转义）。 */
    private static void appendParams(StringBuilder sb, Map<String, String> params) {
        if (params == null) {
            return;
        }
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || key.trim().isEmpty() || value == null) {
                continue;
            }
            sb.append('&').append(encode(key)).append('=').append(encode(value));
        }
    }

    /**
     * RFC 3986 百分号编码（UTF-8）。
     *
     * @param text 原文；{@code null} 视为空串
     * @return 编码后的文本
     */
    public static String encode(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        byte[] bytes = utf8(text);
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (byte b : bytes) {
            char c = (char) (b & 0xFF);
            if (UNRESERVED.indexOf(c) >= 0) {
                sb.append(c);
            } else {
                sb.append('%');
                sb.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)));
                sb.append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return sb.toString();
    }

    /** UTF-8 编码；JDK 一定有 UTF-8，拿不到时退化成平台编码（实际不会发生）。 */
    static byte[] utf8(String text) {
        try {
            return text.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            return text.getBytes();
        }
    }

    /**
     * 小写十六进制（字节版）。
     *
     * <p>与 {@link #hex(String)} 名字分开而不是重载：{@code hex(null)} 在两个重载之间
     * 会编译歧义（{@code null} 既像 {@code String} 又像 {@code byte[]}），
     * 而调用处写 {@code hex(null)} 的本意永远是「空文本」。
     */
    static String hexBytes(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    /**
     * MD5 摘要的小写十六进制。
     *
     * <p>用途是 Subsonic 协议令牌与 Emby 设备标识——协议规定的算法，不是本工程自选的密码学。
     * 拿不到 MD5 时退化成 hashCode 文本（仍然稳定、不抛），代价只是那台机器上认证会失败，
     * 而不是整条链路崩溃。
     */
    static String md5Hex(String input) {
        byte[] raw = utf8(input == null ? "" : input);
        try {
            return hexBytes(java.security.MessageDigest.getInstance("MD5").digest(raw));
        } catch (Exception e) {
            return String.format(java.util.Locale.US, "%08x", input == null ? 0 : input.hashCode());
        }
    }

    /**
     * Base64（标准字母表、不换行）。
     *
     * <p>不用 {@code android.util.Base64}：那是平台类，用了本类就再也进不了 JVM 单测。
     */
    static String base64(byte[] bytes) {
        final String table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder sb = new StringBuilder((bytes.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < bytes.length) {
            int triple = ((bytes[i] & 0xFF) << 16) | ((bytes[i + 1] & 0xFF) << 8) | (bytes[i + 2] & 0xFF);
            sb.append(table.charAt((triple >> 18) & 0x3F));
            sb.append(table.charAt((triple >> 12) & 0x3F));
            sb.append(table.charAt((triple >> 6) & 0x3F));
            sb.append(table.charAt(triple & 0x3F));
            i += 3;
        }
        int rest = bytes.length - i;
        if (rest == 1) {
            int triple = (bytes[i] & 0xFF) << 16;
            sb.append(table.charAt((triple >> 18) & 0x3F));
            sb.append(table.charAt((triple >> 12) & 0x3F));
            sb.append("==");
        } else if (rest == 2) {
            int triple = ((bytes[i] & 0xFF) << 16) | ((bytes[i + 1] & 0xFF) << 8);
            sb.append(table.charAt((triple >> 18) & 0x3F));
            sb.append(table.charAt((triple >> 12) & 0x3F));
            sb.append(table.charAt((triple >> 6) & 0x3F));
            sb.append('=');
        }
        return sb.toString();
    }

    /** 去掉尾部的斜杠。 */
    private static String trimTrailingSlashes(String path) {
        String out = path;
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }

    /** 解析出的站点端点。 */
    public static final class Endpoint {
        /** 是否走 https。 */
        public final boolean https;
        /** 主机（IPv6 保留方括号）；可能为空。 */
        public final String host;
        /** 端口（已按默认值补齐）。 */
        public final int port;
        /** 路径前缀，形如 {@code /music}；没有前缀时为空串。 */
        public final String path;

        Endpoint(boolean https, String host, int port, String path) {
            this.https = https;
            this.host = host;
            this.port = port;
            this.path = path;
        }
    }

    /** 主机 + 端口的中间产物。 */
    private static final class HostPort {
        final String host;
        final int port;

        HostPort(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }
}
