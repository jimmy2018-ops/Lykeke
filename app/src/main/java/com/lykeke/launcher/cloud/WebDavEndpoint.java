package com.lykeke.launcher.cloud;

import com.lykeke.launcher.net.Tls12;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * WebDAV 的「传输入口」（数据与平台层）：开连接、跟重定向、读/写字节。
 *
 * <p><b>为什么从 {@link WebDavClient} 里拆出来</b>：客户端本体（列目录 / 取文件 / 探测）
 * 与「怎么把字节安全地送上线路」是两件不同的事。拆开后，认证头的去留规则只在这一类里
 * 出现一次——{@code Authorization} 仅在<b>同源</b>跳转上重发；客户端不再碰到
 * {@link HttpURLConnection}。这也是 {@code 项目约定.md} §2 单文件 500 行门槛的硬要求。
 *
 * <p><b>凭证口径</b>：认证头由构造方算好传进来，本类<b>不存密码</b>、不打印它。
 */
final class WebDavEndpoint {

    /** 连接超时：车机 Wi-Fi 差，给足；比 `net/Http` 的 12s 稍长是因为 NAS 可能刚唤醒。 */
    static final int CONNECT_TIMEOUT_MS = 8000;

    /** 读超时：PROPFIND 大目录可能慢，给 15s。 */
    static final int READ_TIMEOUT_MS = 15000;

    /** 重定向最多跟几次（自实现，为了控制跨源丢凭证）。 */
    private static final int MAX_REDIRECTS = 3;

    /** PROPFIND 响应体上限：一份目录列表不该有这么大。 */
    private static final int MAX_BODY_BYTES = 8 * 1024 * 1024;

    private final String baseUrl;
    /** 认证头 {@code Basic xxx}；匿名为 null。**不许打日志**。 */
    private final String authorization;

    /**
     * @param baseUrl       规范化基地址（用于把相对 Location 拼回绝对地址）
     * @param authorization 认证头；可为 null
     */
    WebDavEndpoint(String baseUrl, String authorization) {
        this.baseUrl = baseUrl;
        this.authorization = authorization;
    }

    /**
     * 打开一个带认证的连接，并**手工跟随同源重定向**。
     *
     * <p>为什么手工跟随：{@link HttpURLConnection#setInstanceFollowRedirects} 会自动把
     * {@code Authorization} 头原样带到新地址——换主机就等于把 Basic 凭证交给第三方。
     *
     * @param url 目标地址
     * @return 已就绪的连接（调用方负责 disconnect）
     * @throws IOException 网络失败 / 跨源重定向被拒 / 跳转次数超限
     */
    HttpURLConnection open(String url) throws IOException {
        String current = url;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            HttpURLConnection conn = rawOpen(current);
            conn.setInstanceFollowRedirects(false);
            if (authorization != null && WebDavAuth.sameOrigin(current, url)) {
                conn.setRequestProperty("Authorization", authorization);
            }
            int status = conn.getResponseCode();
            if (!isRedirect(status)) {
                return conn;
            }
            String next = nextHop(conn, url);
            current = next;
        }
        throw new IOException("too many redirects");
    }

    /** 发一个 PROPFIND 之类的请求体，返回原始状态与响应正文。 */
    Response send(String method, String url, String body, boolean depthZero) {
        if (isPlainHttp(url)) {
            return sendOverSocket(method, url, body, depthZero);
        }
        HttpURLConnection conn = null;
        try {
            conn = open(url);
            conn.setRequestMethod(method);
            conn.setRequestProperty("Depth", depthZero ? "0" : "1");
            conn.setRequestProperty("Content-Type", "application/xml; charset=utf-8");
            writeBody(conn, body);
            int status = conn.getResponseCode();
            if (isRedirect(status)) {
                return new Response(status, "", new CloudError(CloudError.BAD_URL, "redirect"));
            }
            if (status == 200 || status == 207 || status == 204) {
                return new Response(status, readBody(conn), CloudError.none());
            }
            return new Response(status, "", new CloudError(CloudError.fromHttpStatus(status),
                    String.valueOf(status)));
        } catch (SocketTimeoutException e) {
            return new Response(0, "", new CloudError(CloudError.TIMEOUT, ""));
        } catch (IOException e) {
            return new Response(0, "", classify(e));
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * 明文 http 走自写的最小 HTTP 客户端发请求。
     *
     * <p><b>为什么必须分这一条路</b>：Android 的 {@code HttpURLConnection} 只认
     * {@code OPTIONS/GET/HEAD/POST/PUT/DELETE/TRACE}，{@code "PROPFIND"} 一调就
     * {@code ProtocolException: Unknown method}（API 19 模拟器实测）。而 PROPFIND 正是
     * WebDAV 列目录的唯一方法——不分流就意味着云盘在任何安卓版本上都用不了。
     * 传输细节见 {@link WebDavSocketClient}；本方法只管把 URL 拆成 host/port/path，
     * 把认证头按同源规则放进去，再把结果翻译成 {@link Response}。
     */
    private Response sendOverSocket(String method, String url, String body, boolean depthZero) {
        java.net.URL parsed = WebDavAuth.parse(url);
        if (parsed == null) {
            return new Response(0, "", new CloudError(CloudError.BAD_URL, ""));
        }
        int port = parsed.getPort() > 0 ? parsed.getPort() : 80;
        String target = parsed.getFile();
        if (target == null || target.isEmpty()) {
            target = "/";
        }
        java.util.List<String[]> headers = new java.util.ArrayList<String[]>(4);
        headers.add(new String[] {"Depth", depthZero ? "0" : "1"});
        headers.add(new String[] {"Content-Type", "application/xml; charset=utf-8"});
        headers.add(new String[] {"User-Agent", "Lykeke/1.0 (WebDAV)"});
        headers.add(new String[] {"Accept", "*/*"});
        if (authorization != null && WebDavAuth.sameOrigin(url, baseUrl)) {
            headers.add(new String[] {"Authorization", authorization});
        }
        byte[] payload = body == null ? null
                : body.getBytes(java.nio.charset.Charset.forName("UTF-8"));
        try {
            WebDavSocketClient socketClient = new WebDavSocketClient(parsed.getHost(), port,
                    CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
            WebDavSocketClient.Response raw = socketClient.execute(method, target,
                    headers.toArray(new String[headers.size()][]), payload, MAX_BODY_BYTES);
            int status = raw.status;
            if (isRedirect(status)) {
                // 同源跳转交给调用方重发一次；跨源一律不跟，避免把凭证送到第三方主机
                if (raw.location != null && WebDavAuth.sameOrigin(raw.location, url)) {
                    return sendOverSocket(method, WebDavAuth.url(baseUrl,
                            WebDavPath.normalize(raw.location)), body, depthZero);
                }
                return new Response(status, "", new CloudError(CloudError.BAD_URL, "redirect"));
            }
            if (status == 200 || status == 207 || status == 204) {
                return new Response(status, raw.body, CloudError.none());
            }
            return new Response(status, "", new CloudError(CloudError.fromHttpStatus(status),
                    String.valueOf(status)));
        } catch (SocketTimeoutException e) {
            return new Response(0, "", new CloudError(CloudError.TIMEOUT, ""));
        } catch (IOException e) {
            return new Response(0, "", classify(e));
        }
    }

    /** 是否明文 http（决定走 {@link WebDavSocketClient} 还是 {@link HttpURLConnection}）。 */
    private static boolean isPlainHttp(String url) {
        return url != null && url.regionMatches(true, 0, "http://", 0, 7);
    }

    /**
     * 把响应体写到目标文件（先写 {@code .tmp} 由调用方负责改名，这里只管字节）。
     *
     * @return 写入字节数
     */
    static long copyTo(InputStream raw, String encoding, java.io.File target) throws IOException {
        InputStream is = raw;
        OutputStream os = null;
        long written = 0L;
        try {
            if (isGzip(encoding)) {
                is = new GZIPInputStream(is);
            }
            os = new java.io.FileOutputStream(target);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = is.read(buffer)) > 0) {
                os.write(buffer, 0, read);
                written += read;
            }
            os.flush();
            return written;
        } finally {
            closeQuietly(os);
            closeQuietly(is);
        }
    }

    /** 异常 → 错误码。 */
    static CloudError classify(IOException e) {
        if (e instanceof SocketTimeoutException) {
            return new CloudError(CloudError.TIMEOUT, "");
        }
        if (e instanceof java.net.UnknownHostException) {
            return new CloudError(CloudError.UNREACHABLE, "");
        }
        if (e instanceof javax.net.ssl.SSLException) {
            return new CloudError(CloudError.TLS_FAILED, "");
        }
        String message = e.getMessage();
        if (message != null && message.contains("cross-origin")) {
            return new CloudError(CloudError.BAD_URL, "cross-origin");
        }
        return new CloudError(CloudError.UNREACHABLE, "");
    }

    static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // 关闭失败不影响已读写的内容
        }
    }

    static void deleteQuietly(java.io.File file) {
        if (file == null) {
            return;
        }
        try {
            file.delete();
        } catch (RuntimeException ignored) {
            // 删不掉只会多占一点空间
        }
    }

    /** 一次 HTTP 交互的结果。 */
    static final class Response {
        final int status;
        final String body;
        final CloudError error;

        Response(int status, String body, CloudError error) {
            this.status = status;
            this.body = body;
            this.error = error;
        }

        boolean ok() {
            return error != null && error.ok() && (status == 200 || status == 204 || status == 207);
        }
    }

    // ---------------- 内部 ----------------

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    /**
     * 取下一跳地址；跨源直接抛异常。
     *
     * <p>跨源不跟是硬规则：凭证不外流优先于"能不能跳到"。
     */
    private String nextHop(HttpURLConnection conn, String originUrl) throws IOException {
        String location = conn.getHeaderField("Location");
        conn.disconnect();
        if (location == null || location.isEmpty()) {
            throw new IOException("redirect without Location");
        }
        String next = location.startsWith("http")
                ? location
                : WebDavAuth.url(baseUrl, WebDavPath.normalize(location));
        if (next == null || !WebDavAuth.sameOrigin(next, originUrl)) {
            throw new IOException("cross-origin redirect refused");
        }
        return next;
    }

    private void writeBody(HttpURLConnection conn, String body) throws IOException {
        byte[] payload = body.getBytes(java.nio.charset.Charset.forName("UTF-8"));
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(payload.length);
        OutputStream os = conn.getOutputStream();
        try {
            os.write(payload);
            os.flush();
        } finally {
            closeQuietly(os);
        }
    }

    /** 造一个基础连接（TLS 1.2 适配与 UA 在这里统一）。 */
    private HttpURLConnection rawOpen(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(READ_TIMEOUT_MS);
        conn.setRequestProperty("User-Agent", "Lykeke/1.0 (WebDAV)");
        conn.setRequestProperty("Accept", "*/*");
        if (conn instanceof HttpsURLConnection) {
            SSLSocketFactory factory = tlsFactory();
            if (factory != null) {
                ((HttpsURLConnection) conn).setSSLSocketFactory(factory);
            }
        }
        return conn;
    }

    /** 复用 {@code net/Tls12} 的适配；失败时返回 null（走平台默认）。 */
    private static volatile SSLSocketFactory tlsFactory;
    private static volatile boolean tlsChecked;

    private static SSLSocketFactory tlsFactory() {
        if (!tlsChecked) {
            synchronized (WebDavEndpoint.class) {
                if (!tlsChecked) {
                    try {
                        tlsFactory = Tls12.createSocketFactory();
                    } catch (Throwable t) {
                        tlsFactory = null;
                    }
                    tlsChecked = true;
                }
            }
        }
        return tlsFactory;
    }

    private static String readBody(HttpURLConnection conn) throws IOException {
        InputStream is = conn.getInputStream();
        try {
            if (isGzip(conn.getContentEncoding())) {
                is = new GZIPInputStream(is);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = is.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                if (out.size() > MAX_BODY_BYTES) {
                    break;
                }
            }
            return new String(out.toByteArray(), java.nio.charset.Charset.forName("UTF-8"));
        } finally {
            closeQuietly(is);
        }
    }

    private static boolean isGzip(String encoding) {
        return encoding != null && encoding.toLowerCase(java.util.Locale.ROOT).contains("gzip");
    }
}
