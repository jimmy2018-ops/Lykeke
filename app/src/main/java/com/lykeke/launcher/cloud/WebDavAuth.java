package com.lykeke.launcher.cloud;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/**
 * WebDAV 的地址校验与认证头构造（domain 层纯函数，零 {@code android.*}）。
 *
 * <p><b>这一层是安全边界</b>：{@link CloudConfig#baseUrl} 是用户手输的任意字符串。
 * 所有"能不能连"的判断集中在这里，别处不许自己拼 URL、不许自己拼 Basic 头——
 * 散着写必然有一处漏掉 scheme 检查或漏掉换主机丢凭证。
 *
 * <p><b>三条硬规则</b>（对应 {@code docs/WebDAV 密码存储方案.md} §6.2）：
 * <ol>
 *   <li>scheme 只认 {@code http} / {@code https}；{@code http} 必须显式放行；</li>
 *   <li>拒绝 {@code file:} / {@code content:} / {@code javascript:} / {@code data:} 等一切其它 scheme；</li>
 *   <li>**不跟随跨主机重定向**：换主机就丢认证头（由调用方 {@code WebDavClient} 执行，
 *       判定入口在这里：{@link #sameOrigin}）。</li>
 * </ol>
 */
public final class WebDavAuth {

    private WebDavAuth() {
    }

    /**
     * 校验并规范化基地址。
     *
     * @param raw            用户输入（可带尾斜杠、可带路径前缀）
     * @param allowPlainHttp 是否允许明文 http
     * @return 规范化后的基地址（无尾斜杠）；非法返回 null
     */
    public static String normalizeBaseUrl(String raw, boolean allowPlainHttp) {
        String scheme = schemeOf(raw, allowPlainHttp);
        if (scheme == null) {
            return null;                     // 无 scheme / 非 http(s) / 明文未放行
        }
        String rest = raw.trim().substring(scheme.length() + 3);
        String hostPart = hostOf(rest);
        if (hostPart == null) {
            return null;                     // 没有主机 / 主机含空白 / 塞了 user:pass@
        }
        String normPath = WebDavPath.normalize(pathOf(rest));
        if (normPath == null) {
            return null;
        }
        String base = scheme + "://" + hostPart + ("/".equals(normPath) ? "" : normPath);
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    /**
     * 取出合法的 scheme。
     *
     * @param raw            用户输入
     * @param allowPlainHttp 是否允许明文 http
     * @return {@code https} / {@code http}；不合法返回 null
     */
    private static String schemeOf(String raw, boolean allowPlainHttp) {
        if (raw == null) {
            return null;
        }
        String lower = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("https://")) {
            return "https";
        }
        if (lower.startsWith("http://") && allowPlainHttp) {
            return "http";                   // 明文连接必须显式放行
        }
        return null;
    }

    /**
     * 取出主机段（含可选端口）。
     *
     * @param rest scheme 之后的整段
     * @return 主机段；不合法返回 null
     */
    private static String hostOf(String rest) {
        if (rest.isEmpty() || rest.startsWith("/")) {
            return null;                     // 没有主机
        }
        int slash = rest.indexOf('/');
        String hostPart = slash < 0 ? rest : rest.substring(0, slash);
        if (hostPart.isEmpty() || hostPart.indexOf(' ') >= 0) {
            return null;
        }
        if (hostPart.indexOf('@') >= 0) {
            // 地址里塞 user:pass@ 的写法：拒绝，凭证只走 Authorization 头
            return null;
        }
        return hostPart;
    }

    /** 取出路径段（含前导 {@code /}）；没有路径返回空串。 */
    private static String pathOf(String rest) {
        int slash = rest.indexOf('/');
        return slash < 0 ? "" : rest.substring(slash);
    }

    /**
     * 是否同一个源（scheme + host + port 全同）。
     *
     * <p>跨源重定向时调用方<b>必须</b>丢弃 {@code Authorization} 头——把 Basic 凭证
     * 交给第三方主机是本方案最不该犯的错。
     *
     * @param a 地址 A
     * @param b 地址 B
     * @return 同源返回 true；任一为空返回 false
     */
    public static boolean sameOrigin(String a, String b) {
        String oa = originOf(a);
        return oa != null && oa.equals(originOf(b));
    }

    /**
     * 取 {@code scheme://host[:port]} 形态。
     *
     * @param url 完整地址
     * @return 源；无法解析返回 null
     */
    static String originOf(String url) {
        if (url == null) {
            return null;
        }
        int schemeEnd = url.indexOf("://");
        if (schemeEnd <= 0) {
            return null;
        }
        String scheme = url.substring(0, schemeEnd).toLowerCase(java.util.Locale.ROOT);
        int pathStart = url.indexOf('/', schemeEnd + 3);
        String host = pathStart < 0 ? url.substring(schemeEnd + 3) : url.substring(schemeEnd + 3, pathStart);
        int at = host.indexOf('@');
        if (at >= 0) {
            host = host.substring(at + 1);
        }
        return host.isEmpty() ? null : scheme + "://" + host.toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * 造 {@code Authorization: Basic} 头的值。
     *
     * <p><b>注意</b>：返回值含凭证，**绝不允许写日志**。调用方用完即弃，不存字段。
     *
     * @param userName 用户名
     * @param password 密码
     * @return {@code Basic xxx}；用户名或密码为空时返回 null（表示匿名，不带头）
     */
    public static String basicHeader(String userName, char[] password) {
        if (userName == null || userName.isEmpty() || password == null || password.length == 0) {
            return null;
        }
        StringBuilder plain = new StringBuilder(userName.length() + password.length + 1);
        plain.append(userName).append(':');
        plain.append(password);
        byte[] raw = utf8(plain.toString());
        // 立刻清掉本地明文副本（String 本身清不掉，这是 Java 的既有局限，如实记录在方案 §2.4）
        for (int i = 0; i < plain.length(); i++) {
            plain.setCharAt(i, '\0');
        }
        return "Basic " + Base64Codec.encode(raw);
    }

    /**
     * 解析完整地址为 {@link java.net.URL}（给 {@link WebDavSocketClient} 取 host / port / path）。
     *
     * <p><b>为什么不直接 {@code new URL(url)}</b>：这里要挡住畸形地址而不是抛异常到上层，
     * 且只放行 http/https——{@code webdav://}、{@code file://} 之类不该被当成可连地址。
     *
     * @param url 完整地址
     * @return 解析结果；非法 / scheme 不支持返回 null
     */
    public static java.net.URL parse(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        try {
            java.net.URL parsed = new java.net.URL(url);
            String protocol = parsed.getProtocol();
            if (!"http".equals(protocol) && !"https".equals(protocol)) {
                return null;
            }
            return parsed.getHost() == null || parsed.getHost().isEmpty() ? null : parsed;
        } catch (java.net.MalformedURLException badUrl) {
            return null;
        }
    }

    /**
     * 拼完整请求地址。
     *
     * @param baseUrl 规范化基地址（{@link #normalizeBaseUrl} 的产出）
     * @param path    服务器路径（{@code /} 或 {@code /music/a.mp3}）
     * @return 完整地址；任一入参非法返回 null
     */
    public static String url(String baseUrl, String path) {
        if (baseUrl == null || baseUrl.isEmpty()) {
            return null;
        }
        String norm = WebDavPath.normalize(path);
        if (norm == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(baseUrl.length() + norm.length() + 1);
        sb.append(baseUrl);
        sb.append('/');
        if (!"/".equals(norm)) {
            sb.append(encodePath(norm.substring(1)));
        }
        return sb.toString();
    }

    /**
     * 路径百分号编码：每段单独编码，保留 {@code /}。
     *
     * @param path 已规范化路径（不含前导 /）
     * @return 编码后的路径
     */
    static String encodePath(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        String[] segments = path.split("/", -1);
        StringBuilder sb = new StringBuilder(path.length() + 16);
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) {
                sb.append('/');
            }
            sb.append(encodeSegment(segments[i]));
        }
        return sb.toString();
    }

    /**
     * 单段编码：{@code URLEncoder} 的 {@code +} 换成 {@code %20}，
     * 并补回它不编码但对路径有意义的 {@code ! ' ( ) *} 之外的少数几个。
     */
    static String encodeSegment(String segment) {
        if (segment == null || segment.isEmpty()) {
            return "";
        }
        try {
            return URLEncoder.encode(segment, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return segment;
        }
    }

    private static byte[] utf8(String s) {
        return s.getBytes(java.nio.charset.Charset.forName("UTF-8"));
    }
}
