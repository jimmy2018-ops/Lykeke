package com.lykeke.launcher.task;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * 「打开网址」任务的网址合法性判定（纯 Java，零 {@code android.*}，可直接单测）。
 *
 * <p><b>为什么单独一个类</b>：同一套规则有两个调用点——编辑页在保存前挡住非法值，
 * 执行器在到点再判一次（防旧数据 / 手改落盘串）。两处必须<b>同一口径</b>，
 * 否则会出现「编辑时能存、到点执行静默失败」这种最难查的故障。
 *
 * <p><b>白名单只有 http 与 https</b>：这是一条不可放宽的安全底线。
 * {@code file://} 能读本机任意可读文件、{@code content://} 能把别家应用的私有数据
 * 交给任意应用处理、{@code javascript:} 在 WebView 里就是一段可执行脚本、
 * {@code intent:} 还能拼出任意组件调用——定时任务在后台自动触发，用户看不见，
 * 一旦开了口子就是一个常驻的自启动入口。所以除这两个协议外<b>一律拒绝</b>，
 * 且拒绝理由说清是「协议不允许」，不是含糊的「格式错误」。
 *
 * <p><b>省略协议时自动补 https</b>：车机上打字很慢，用户往往只写
 * {@code www.example.com}。补的也是白名单内的 https，不构成口子；但它只在
 * 「看起来像一个主机名」时才补（含点、无空格），乱码仍然判非法。
 *
 * <p><b>必须有主机</b>：{@code https://} 这种只有协议头的串 {@code URI} 解析不报错，
 * 但跳转必然失败；{@code https://例子.测试} 这类非 ASCII 主机名在
 * {@code URI#getHost()} 上返回 null，本类按「拿不准就拒绝」处理——宁可让用户
 * 改用 punycode 或英文域名，也不放一个在本机必然打不开的地址进闹钟。
 *
 * <p>日志脱敏：{@link #hostOf(String)} 只吐主机名，路径与查询串可能带令牌，不落日志。
 */
public final class UrlRules {

    /** 判定通过。 */
    public static final int OK = 0;
    /** 网址为空（没填或只有空白）。 */
    public static final int EMPTY = 1;
    /** 协议不在白名单内（file / content / javascript / intent …）。 */
    public static final int BAD_SCHEME = 2;
    /** 格式错误（含空格、缺方括号、URI 解析直接失败）。 */
    public static final int MALFORMED = 3;
    /** 没有可用的主机名（只有协议头，或主机名是 URI 认不出的字符）。 */
    public static final int NO_HOST = 4;
    /** 过长，超出告警线。 */
    public static final int TOO_LONG = 5;

    /** 网址长度上限：正常网址远小于此，超限多半是粘错了整段文字。 */
    public static final int MAX_LENGTH = 2048;

    /** 允许的两个协议，小写比较。 */
    private static final String SCHEME_HTTP = "http";
    private static final String SCHEME_HTTPS = "https";

    private UrlRules() {
    }

    /**
     * 规范化：去首尾空白；没有协议但像一个主机名时补 {@code https://}。
     *
     * @param raw 用户输入，允许 null
     * @return 规范化后的串；输入为空时返回空串（永不返回 null）
     */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || hasScheme(trimmed)) {
            return trimmed;
        }
        return looksLikeHost(trimmed) ? SCHEME_HTTPS + "://" + trimmed : trimmed;
    }

    /**
     * 判定一条网址能不能进任务。
     *
     * @param raw 原始输入（未规范化也可以）
     * @return {@link #OK} 或其中一个失败码
     */
    public static int check(String raw) {
        String url = normalize(raw);
        if (url.isEmpty()) {
            return EMPTY;
        }
        if (url.length() > MAX_LENGTH) {
            return TOO_LONG;
        }
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return MALFORMED;
        }
        String scheme = uri.getScheme();
        if (scheme == null) {
            return MALFORMED;
        }
        if (!isAllowedScheme(scheme)) {
            return BAD_SCHEME;
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            return NO_HOST;
        }
        return OK;
    }

    /**
     * 是否可执行（一步到位）。
     *
     * @param raw 原始输入
     * @return true 表示协议与格式都过关
     */
    public static boolean isAllowed(String raw) {
        return check(raw) == OK;
    }

    /** 协议是否在白名单内（小写比较，大小写不敏感）。 */
    public static boolean isAllowedScheme(String scheme) {
        if (scheme == null) {
            return false;
        }
        String lower = scheme.toLowerCase(Locale.US);
        return SCHEME_HTTP.equals(lower) || SCHEME_HTTPS.equals(lower);
    }

    /**
     * 失败码的人话说明，直接给界面当提示。
     *
     * @param code {@link #check} 的返回值
     * @return 中文说明；{@link #OK} 返回空串
     */
    public static String describe(int code) {
        switch (code) {
            case EMPTY:
                return "请先填一个网址";
            case BAD_SCHEME:
                return "只支持 http 与 https 开头的网址，其它协议一律不允许";
            case MALFORMED:
                return "网址格式不对，请检查是否写全（例如 https://www.example.com）";
            case NO_HOST:
                return "网址里没有可识别的主机名，请改用英文字母或数字的域名";
            case TOO_LONG:
                return "网址太长（超过 " + MAX_LENGTH + " 个字符），请确认没粘错";
            default:
                return "";
        }
    }

    /**
     * 主机名，只用于脱敏日志。
     *
     * @param raw 原始输入
     * @return 主机名；解析不出时返回空串
     */
    public static String hostOf(String raw) {
        try {
            String host = new URI(normalize(raw)).getHost();
            return host == null ? "" : host;
        } catch (URISyntaxException e) {
            return "";
        }
    }

    /**
     * 有没有写协议（冒号前必须是合法协议字符，且不能是 {@code host:port} 形态）。
     *
     * <p><b>为什么要单独判 host:port</b>：RFC 3986 的协议名允许含点，
     * 所以 {@code example.com:8080} 会被 URI 解析成「协议 example.com」——
     * 用户只是写了「主机名 + 端口」，却被当成不认识的协议拒掉。
     * 判据是<b>两个条件同时成立</b>：
     * <ol>
     *   <li>冒号前含点（像主机名；{@code tel} / {@code data} 这类真协议不含点，
     *       所以 {@code tel:12345} 不会被误当成 host:port）；</li>
     *   <li>冒号后到首个 {@code / ? #} 为止全是数字（像端口）。</li>
     * </ol>
     * 两条都中才算 {@code host:port}，返回 false 交给 {@link #looksLikeHost} 补 https。
     */
    private static boolean hasScheme(String value) {
        int colon = value.indexOf(':');
        if (colon <= 0) {
            return false;
        }
        if (value.lastIndexOf('.', colon - 1) >= 0 && portFollows(value, colon + 1)) {
            return false;
        }
        for (int i = 0; i < colon; i++) {
            char ch = value.charAt(i);
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '+' || ch == '-' || ch == '.';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /** {@code from} 起、到首个 {@code / ? #} 为止，是否至少有一位且全是数字。 */
    private static boolean portFollows(String value, int from) {
        if (from >= value.length()) {
            return false;
        }
        for (int i = from; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '/' || ch == '?' || ch == '#') {
                return i > from;
            }
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * 是否像一个省略了协议的主机名：含点、不含空白、不以点开头。
     *
     * <p>用「含点」而不是「含 http」这类猜测：{@code 乱码} 不含点，因此不会被补成
     * {@code https://乱码} 蒙混过关；{@code www.example.com} 含点，补上就能用。
     */
    private static boolean looksLikeHost(String value) {
        if (value.indexOf('.') <= 0) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isWhitespace(ch)) {
                return false;
            }
        }
        return true;
    }
}
