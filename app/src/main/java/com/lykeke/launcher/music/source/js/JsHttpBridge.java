package com.lykeke.launcher.music.source.js;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * 脚本 {@code lx.request} 的宿主实现：一次真正的 HTTP 请求。
 *
 * <p><b>为什么不能直接用 {@code Http.get}</b>：那个只做 GET、只回字符串、超时固定 12 s、
 * 并且会跟着 {@code HttpURLConnection} 的默认重定向跑。脚本要的是原样的
 * {@code statusCode} / {@code headers} / 响应体——它自己按状态码判重定向、自己挑 URL。
 * 所以这里必须<b>关掉自动重定向</b>（{@code setInstanceFollowRedirects(false)}）：
 * 让宿主替脚本跟一遍，脚本看到的就是最终页而不是 302，它那套「同源才带凭据头」的
 * 规则会失效。
 *
 * <p><b>TLS 1.2</b>：API 19 默认只开 SSLv3 + TLSv1，公网上稍新的站一律握手失败。
 * 复用 {@link com.lykeke.launcher.net.Http} 那一份工厂（<b>只补协议版本，不装信任所有证书的
 * TrustManager、不关主机名校验</b>）：同一处补丁，同一处维护，也绝不为「连上」而放弃校验——
 * 那样等于把音源脚本的网关凭据交给路上的任何人。
 *
 * <p><b>线程</b>：{@link #execute} 阻塞，必须放在 IO 线程。本类不起线程。
 */
public final class JsHttpBridge {

    private static final String TAG = "LykekeJsHttp";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    /** 响应体上限：脚本做的是「拿一个 JSON / 试一下链接」，2 MB 远够；防止错误链接拖垮车机。 */
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int DEFAULT_TIMEOUT_MS = 8000;
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36";

    private JsHttpBridge() {
    }

    /** 一次请求的输入。 */
    public static final class Request {
        public String url = "";
        public String method = "GET";
        public Map<String, String> headers;
        public String body;
        /** {@code form}：键值对用 {@code &} 拼好的字符串（脚本用它替代 JSON body）。 */
        public String form;
        public int timeoutMs = DEFAULT_TIMEOUT_MS;
    }

    /** 一次请求的产物；字段名与脚本读取的形态逐字对齐。 */
    public static final class Response {
        public int statusCode;
        public String statusMessage = "";
        public Map<String, List<String>> headers;
        public String body = "";

        /** 给脚本用的参数字符串（脚本从 {@code resp} 上直接读这些名字）。 */
        public String toScriptReply() {
            return body;
        }
    }

    /**
     * 发一次请求。
     *
     * @param request 请求
     * @return 响应；{@code null} 表示网络层失败（连不上 / 超时 / 非法地址）
     */
    public static Response execute(Request request) {
        if (request == null || !JsSourceProtocol.isHttpUrl(request.url)) {
            Log.w(TAG, "请求地址无效，已丢弃");
            return null;
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(request.url).openConnection();
            // 脚本自己按状态码判重定向，宿主绝不能替它跟（见类注释）
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod(normalizeMethod(request.method));
            connection.setConnectTimeout(clampTimeout(request.timeoutMs));
            connection.setReadTimeout(clampTimeout(request.timeoutMs));
            connection.setRequestProperty("User-Agent", UA);
            applyHeaders(connection, request.headers);
            applyTls(connection);
            String payload = payloadOf(request);
            if (payload != null) {
                connection.setDoOutput(true);
                byte[] raw = payload.getBytes(UTF8);
                connection.setFixedLengthStreamingMode(raw.length);
                OutputStream out = connection.getOutputStream();
                try {
                    out.write(raw);
                } finally {
                    closeQuietly(out);
                }
            }
            Response response = new Response();
            response.statusCode = connection.getResponseCode();
            response.statusMessage = safe(connection.getResponseMessage());
            response.headers = connection.getHeaderFields();
            InputStream stream = response.statusCode >= 200 && response.statusCode < 400
                    ? connection.getInputStream() : connection.getErrorStream();
            response.body = stream == null ? "" : readCapped(stream);
            return response;
        } catch (IOException e) {
            Log.w(TAG, "请求失败（" + JsScriptSourceManager.hostOf(request.url) + "）：" + e.getMessage());
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** 只允许这几种方法；脚本里出现过的是 GET / HEAD / POST。 */
    static String normalizeMethod(String method) {
        String value = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
        if ("HEAD".equals(value) || "POST".equals(value) || "GET".equals(value)
                || "PUT".equals(value) || "DELETE".equals(value)) {
            return value;
        }
        return "GET";
    }

    /** 脚本给的超时可能很小（50 ms 也可能是 0），夹到可用区间。 */
    static int clampTimeout(int timeoutMs) {
        if (timeoutMs <= 0) {
            return DEFAULT_TIMEOUT_MS;
        }
        return Math.min(Math.max(timeoutMs, 50), 20000);
    }

    /** {@code form} 优先于 {@code body}：脚本用 form 表达表单提交。 */
    private static String payloadOf(Request request) {
        if (request.form != null && !request.form.isEmpty()) {
            return request.form;
        }
        return request.body;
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

    /** 只补 TLS 1.2 协议版本；证书与主机名校验保持平台默认（绝不放宽）。 */
    private static void applyTls(HttpURLConnection connection) {
        if (!(connection instanceof HttpsURLConnection)) {
            return;
        }
        SSLSocketFactory factory = com.lykeke.launcher.net.Http.factory();
        if (factory != null) {
            ((HttpsURLConnection) connection).setSSLSocketFactory(factory);
        }
    }

    /** 读响应体，最多 {@link #MAX_BYTES} 字节；超限截断而不是失败。 */
    static String readCapped(InputStream stream) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            byte[] buffer = new byte[8192];
            int total = 0;
            while (true) {
                int read = stream.read(buffer);
                if (read <= 0) {
                    break;
                }
                int room = MAX_BYTES - total;
                if (read >= room) {
                    out.write(buffer, 0, Math.max(room, 0));
                    break;
                }
                out.write(buffer, 0, read);
                total += read;
            }
            return new String(out.toByteArray(), UTF8);
        } finally {
            closeQuietly(stream);
        }
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        try {
            closeable.close();
        } catch (IOException ignored) {
            // 关闭失败不影响已读到的内容
        }
    }
}
