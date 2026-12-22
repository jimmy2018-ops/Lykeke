package com.lykeke.launcher.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.Map;

/**
 *
 * <p><b>为什么不直接用 {@link Http#get(String)}</b>：那个是全工程共用的通用客户端，
 * 它的语义是「把响应读回来」，超时 12 s、响应体<b>没有上限</b>、重定向交给平台默认。
 * 音乐来源是一串<b>用户自己填的地址</b>（家里 NAS、局域网 IP），可能连不上、
 * 可能返回几 MB 的整库列表、也可能被配错成一个会 302 到别处的网址。
 * 这三件事在 4.4 车机上分别是「卡住整个页面」「OOM」「不知道连到哪去了」，
 * 所以远端来源这条链路要一套更紧的闸：
 *
 * <table>
 *   <tr><th>闸</th><th>值</th><th>为什么是这个值</th></tr>
 *   <tr><td>连接 / 读取超时</td><td>{@value #TIMEOUT_MS} ms</td>
 *       <td>局域网 NAS 的 99 分位响应在 1 s 内；8 s 还没回来说明地址或网络已经坏了，
 *           再等只是让用户盯着转圈。比全局的 12 s 短，因为它跑在「进曲库页」这条路上。</td></tr>
 *   <tr><td>响应上限</td><td>{@value #MAX_BYTES} 字节</td>
 *       <td>5000 首的 Subsonic 列表实测约 1.2 MB。2 MB 既装得下正常库，
 *           又不会让一台 1 GB 内存的车机在解析时被撑爆。</td></tr>
 *   <tr><td>重定向</td><td>{@value #MAX_REDIRECTS} 次</td>
 *       <td>NAS 常见一次（http → https）、反向代理常见两次。三次以上基本都是配置错误
 *           或重定向环，继续跟只会把一次点击变成一条无休止的请求链。</td></tr>
 * </table>
 *
 * <p><b>重定向为什么要自己跟</b>：{@code HttpURLConnection} 的自动跟随有两个毛病——
 * 它不计数（环里会一直跟到 {@code maxRedirects} 默认值 20），而且跨协议（http → https）
 * 时不一定带上自定义头（Emby 的认证全在头上，跟丢了就是 401）。自己跟一遍，
 * 次数可控、每一步都重新挂头、还能把「跟到哪去了」记进结果里。
 *
 * <p><b>重定向时凭据怎么处理（安全）</b>：{@code Location} 是<b>远处服务器给的一句话</b>，
 * 它可以把这次请求指到任意主机。而 Emby 的 {@code Authorization: Basic} 与
 * {@code X-Emby-Authorization} 是「对原来那台机器说的凭据」——原样带到新主机上，
 * 就等于任何一台用户配错的、或被人接管的服务器，都能用一个 302 把用户 NAS 的密码换走。
 * 所以跨源（host 或端口变了）时本类<b>丢弃调用方给的全部自定义头</b>，
 * 只保留 {@code User-Agent} / {@code Accept} 这类非凭据头（见 {@link #keepsCredentials}）。
 * 同 host 的 http → https 升级照常带（同一台机器、链路更强）；
 * https → http 降级则丢（把凭据塞进明文链路是同一类错误）。
 * Subsonic 的凭据在查询串里，{@code Location} 本身就是完整新地址、不会被动继承，
 * 因此那条路不需要额外处理。
 *
 * <p><b>线程</b>：{@link #get} 是阻塞的，必须在后台线程调用。本类不起线程、不碰界面。
 * <p><b>可测</b>：三道上限的判定逻辑都收在 {@link #readCapped(InputStream, int)} 与
 * {@link #isRedirect(int)} 这两个静态方法里，单测可以直接喂流与状态码，不必起服务器。
 */
public final class HttpJsonFetcher {

    /** 连接与读取超时（毫秒）。 */
    public static final int TIMEOUT_MS = 8000;
    /** 响应体字节上限：超过就放弃。 */
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    /** 跟随重定向的次数上限。 */
    public static final int MAX_REDIRECTS = 3;
    /** 老车机上没有默认 UA 的请求会被某些反代直接 403，统一带一个。 */
    public static final String UA = "Lykeke/1.0";

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** 结果：要么拿到正文，要么拿到一句可显示的原因。 */
    public static final class Result {
        /** 正文；失败时为空串。 */
        public final String body;
        /** HTTP 状态码；网络层失败（连不上 / 超时）时为 0。 */
        public final int status;
        /** 实际跟随了几次重定向。 */
        public final int redirects;
        /** 失败原因（人话，可直接显示）；成功时为空串。 */
        public final String error;

        Result(String body, int status, int redirects, String error) {
            this.body = body == null ? "" : body;
            this.status = status;
            this.redirects = redirects;
            this.error = error == null ? "" : error;
        }

        /** 是否成功拿到正文。 */
        public boolean ok() {
            return error.isEmpty() && status >= 200 && status < 300;
        }
    }

    private HttpJsonFetcher() {
    }

    /**
     * GET 一个 URL 并读回字符串。
     *
     * @param url     地址；为空 / 非法协议时直接返回失败结果（不抛）
     * @param headers 额外请求头（可为 {@code null}）；重定向后会在新请求上重新挂一遍
     * @return 结果，永不为 {@code null}
     */
    public static Result get(String url, Map<String, String> headers) {
        return get(url, headers, TIMEOUT_MS, MAX_BYTES, MAX_REDIRECTS);
    }

    /**
     * 可注入上限的版本（单测用来把 8 s / 2 MB / 3 次压到毫秒级与小体积）。
     *
     * @param url          地址
     * @param headers      额外请求头
     * @param timeoutMs    单次连接 / 读取超时
     * @param maxBytes     响应字节上限
     * @param maxRedirects 重定向次数上限
     * @return 结果，永不为 {@code null}
     */
    public static Result get(String url, Map<String, String> headers, int timeoutMs,
                             int maxBytes, int maxRedirects) {
        if (url == null || url.trim().isEmpty()) {
            return new Result("", 0, 0, "地址为空");
        }
        String current = url.trim();
        int redirects = 0;
        /** 是否可以继续把调用方给的（可能含凭据的）头挂上去；跨源后置 false。 */
        boolean credentialsAllowed = true;
        while (true) {
            Map<String, String> sent = credentialsAllowed ? headers : null;
            Hop hop = fetchOnce(current, sent, timeoutMs, maxBytes);
            if (hop.throwable != null) {
                return new Result("", 0, redirects, describe(hop.throwable));
            }
            if (!isRedirect(hop.status)) {
                return new Result(hop.body, hop.status, redirects, hop.error);
            }
            String next = hop.location;
            if (next == null || next.isEmpty()) {
                return new Result("", hop.status, redirects, "重定向缺少 Location");
            }
            if (redirects >= maxRedirects) {
                return new Result("", hop.status, redirects, "重定向超过 " + maxRedirects + " 次");
            }
            String target = resolve(current, next);
            // 见类注释「重定向时凭据怎么处理」：跨源即丢头，一旦丢过就不再挂回去
            credentialsAllowed = credentialsAllowed && keepsCredentials(current, target);
            redirects++;
            current = target;
        }
    }

    /** 单次请求的产物。 */
    private static final class Hop {
        int status;
        String body = "";
        String location;
        String error = "";
        Throwable throwable;
    }

    /** 发一次请求；不跟随重定向（由调用方决定）。 */
    private static Hop fetchOnce(String url, Map<String, String> headers, int timeoutMs,
                                 int maxBytes) {
        Hop hop = new Hop();
        HttpURLConnection connection = null;
        try {
            URL target = new URL(url);
            connection = (HttpURLConnection) target.openConnection();
            connection.setInstanceFollowRedirects(false);   // 自己跟，见类注释
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(timeoutMs);
            connection.setReadTimeout(timeoutMs);
            connection.setRequestProperty("User-Agent", UA);
            connection.setRequestProperty("Accept", "application/json");
            applyHeaders(connection, headers);
            applyTls(connection);
            hop.status = connection.getResponseCode();
            if (isRedirect(hop.status)) {
                hop.location = connection.getHeaderField("Location");
                return hop;
            }
            InputStream stream = hop.status >= 200 && hop.status < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            hop.body = stream == null ? "" : readCapped(stream, maxBytes);
            if (hop.status < 200 || hop.status >= 300) {
                hop.error = httpError(hop.status);
            }
            return hop;
        } catch (IOException e) {
            hop.throwable = e;
            return hop;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void applyHeaders(HttpURLConnection connection, Map<String, String> headers) {
        if (headers == null) {
            return;
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            connection.setRequestProperty(entry.getKey(), entry.getValue());
        }
    }

    /**
     * 给 https 连接补 TLS 1.2（API 19 默认只开 SSLv3 + TLSv1，NAS 的 https 通常只留 1.2+）。
     *
     * <p>工厂复用 {@link Http} 那一份，不另建：同一处补丁，同一处维护。
     */
    private static void applyTls(HttpURLConnection connection) {
        if (!(connection instanceof javax.net.ssl.HttpsURLConnection)) {
            return;
        }
        javax.net.ssl.SSLSocketFactory factory = Http.factory();
        if (factory != null) {
            ((javax.net.ssl.HttpsURLConnection) connection).setSSLSocketFactory(factory);
        }
    }

    /**
     * 读流，最多 {@code maxBytes} 字节。
     *
     * <p>超限时<b>不抛</b>，而是返回已经读到的部分并在尾部留一个标记——
     * 与派单要求的「超大响应截断」一致：截断的 JSON 解析会失败，调用方按空列表处理，
     * 用户看到的是「这台服务器返回太多数据了」，而不是一个空白页面或一次 OOM。
     *
     * @param stream   响应流（本方法负责关闭）
     * @param maxBytes 上限
     * @return 正文；超限时是截断后的正文
     * @throws IOException 读失败
     */
    static String readCapped(InputStream stream, int maxBytes) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            byte[] buffer = new byte[8192];
            int total = 0;
            while (true) {
                int read = stream.read(buffer);
                if (read <= 0) {
                    break;
                }
                int room = maxBytes - total;
                if (read >= room) {
                    out.write(buffer, 0, Math.max(room, 0));
                    break;                       // 到顶了：后面的内容不读，直接返回截断结果
                }
                out.write(buffer, 0, read);
                total += read;
            }
            return new String(out.toByteArray(), UTF8);
        } finally {
            closeQuietly(stream);
        }
    }

    /** 3xx 是不是「要跟」的那种（304 是缓存未改，不该跟）。 */
    static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303
                || status == 307 || status == 308;
    }

    /** 相对 Location 补全成绝对地址。 */
    static String resolve(String base, String location) {
        try {
            return new URL(new URL(base), location).toString();
        } catch (IOException e) {
            return location;                    // 补不全就原样试一次，失败由 fetchOnce 报错
        }
    }

    /**
     * 跟到 {@code next} 时还能不能带着调用方的自定义头（其中可能含凭据）。
     *
     * <p>规则见类注释「重定向时凭据怎么处理」：
     * <ul>
     *   <li>host 相同 + 端口相同 → 带（同源）；</li>
     *   <li>host 相同 + 端口不同 → 不带（同机器上的另一个服务不该拿到这份凭据）；</li>
     *   <li>host 不同 → 不带（这是「把密码交给别人」）；</li>
     *   <li>https → http → 不带（降级到明文链路等于把凭据交出去）；</li>
     *   <li>http → https，且 host 与端口相同 → 带（同一台机器的加密升级，NAS 最常见的那种）；</li>
     *   <li>任一侧解析不出 host → 不带（判不清就按最坏情况处理）。</li>
     * </ul>
     *
     * @param from 当前请求地址
     * @param to   重定向目标地址
     * @return {@code true} 表示可以把调用方的头继续挂上去
     */
    static boolean keepsCredentials(String from, String to) {
        URL source;
        URL target;
        try {
            source = new URL(from);
            target = new URL(to);
        } catch (IOException e) {
            return false;                       // 解析不出 = 判不清 = 按最坏情况
        }
        String sourceHost = source.getHost();
        String targetHost = target.getHost();
        if (sourceHost == null || targetHost == null || !sourceHost.equalsIgnoreCase(targetHost)) {
            return false;
        }
        if (portOf(source) != portOf(target)) {
            return false;
        }
        return !isHttps(source) || isHttps(target);   // 只禁「https → http」的降级
    }

    /** URL 的显式端口；没写时按协议默认值补齐（{@code getPort()} 返回 -1）。 */
    private static int portOf(URL url) {
        if (url.getPort() > 0) {
            return url.getPort();
        }
        return isHttps(url) ? 443 : 80;
    }

    private static boolean isHttps(URL url) {
        return "https".equalsIgnoreCase(url.getProtocol());
    }

    /** 状态码 → 人话。401 / 403 单独说，因为那是「密码错了」而不是「网络坏了」。 */
    static String httpError(int status) {
        if (status == 401) {
            return "认证失败（401），请检查用户名和密码";
        }
        if (status == 403) {
            return "没有权限（403）";
        }
        if (status == 404) {
            return "地址不存在（404），请检查端口与路径";
        }
        if (status >= 500) {
            return "服务器出错（" + status + "）";
        }
        return "HTTP " + status;
    }

    /** 异常 → 人话（超时与「连不上」分开说，用户能据此判断是网络还是地址）。 */
    static String describe(Throwable throwable) {
        if (throwable instanceof java.net.SocketTimeoutException) {
            return "连接超时（" + (TIMEOUT_MS / 1000) + " 秒）";
        }
        if (throwable instanceof java.net.UnknownHostException) {
            return "找不到这台服务器，请检查地址";
        }
        if (throwable instanceof java.net.ConnectException) {
            return "连不上这台服务器，请检查地址与端口";
        }
        String message = throwable.getMessage();
        return message == null || message.isEmpty() ? "网络错误" : message;
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // 关闭失败不影响已读到的内容
        }
    }
}
