package com.lykeke.launcher.lan;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 最小 HTTP/1.x 请求头解析（domain 层，纯 Java）。
 *
 * <p>只做一件事：读请求行与请求头，产出不可变 {@link Head}。
 * <b>不读请求体</b>——上传的文件可能是几百 MB，必须在 {@link MultipartParser}
 * 里边读边落盘，不能先整个读进内存（老车机 80 MB 内存上限）。
 *
 * <p>为什么手写：NanoHTTPD 等 Web 框架会引入第三方依赖与合规风险，
 * 而本项目只需要 GET/POST 两条路径，手写的表面积反而更小、可单测。
 *
 * <p>头部一律按 UTF-8 解码：HTTP 规范要求头部是 ASCII，现代浏览器在
 * multipart 的文件名里直接塞 UTF-8 原始字节，按 UTF-8 解码才不会把中文文件名弄成问号。
 */
public final class HttpRequestParser {

    /** 请求头总长度上限，防止畸形请求把内存吃满。 */
    public static final int MAX_HEAD_BYTES = 8192;

    /** 单行（请求行 / 每个头）长度上限。 */
    public static final int MAX_LINE_BYTES = 4096;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private HttpRequestParser() {
    }

    /** 解析结果：方法 + 路径 + 头。请求体留在原始流里，由调用方消费。 */
    public static final class Head {

        private final String method;
        private final String target;
        private final String path;
        private final String query;
        private final Map<String, String> headers;

        Head(String method, String target, Map<String, String> headers) {
            this.method = method;
            this.target = target;
            int q = target.indexOf('?');
            this.path = q >= 0 ? target.substring(0, q) : target;
            this.query = q >= 0 ? target.substring(q + 1) : null;
            this.headers = Collections.unmodifiableMap(headers);
        }

        /** 请求方法，已转大写（GET / POST）。 */
        public String method() {
            return method;
        }

        /** 路径部分（不含查询串）。 */
        public String path() {
            return path;
        }

        /** 查询串；无查询串时返回 null。 */
        public String query() {
            return query;
        }

        /** 请求头查值，名称大小写不敏感；不存在返回 null。 */
        public String header(String name) {
            return name == null ? null : headers.get(name.toLowerCase(Locale.US));
        }

        /** Content-Type 头；不存在返回空串。 */
        public String contentType() {
            String v = header("content-type");
            return v == null ? "" : v;
        }

        /** Content-Length；缺失或非法返回 -1。 */
        public long contentLength() {
            String v = header("content-length");
            if (v == null) {
                return -1L;
            }
            try {
                return Long.parseLong(v.trim());
            } catch (NumberFormatException e) {
                return -1L;
            }
        }
    }

    /**
     * 读请求行 + 请求头，直到空行为止。
     *
     * @param in 客户端输入流（建议已是 BufferedInputStream）
     * @throws IOException 流提前结束 / 请求行非法 / 头部超长
     */
    public static Head parse(InputStream in) throws IOException {
        String requestLine = readLine(in);
        if (requestLine == null || requestLine.isEmpty()) {
            throw new IOException("空请求行");
        }
        String[] parts = requestLine.split(" ");
        if (parts.length < 2 || parts[1].isEmpty()) {
            throw new IOException("请求行非法");
        }
        Map<String, String> headers = new LinkedHashMap<String, String>();
        int total = requestLine.length();
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            total += line.length();
            if (total > MAX_HEAD_BYTES) {
                throw new IOException("请求头超长");
            }
            putHeader(headers, line);
        }
        return new Head(parts[0].toUpperCase(Locale.US), normalizeTarget(parts[1]), headers);
    }

    /**
     * 读一行（以 \n 结尾，去掉尾部 \r）。流已结束且没读到内容时返回 null。
     *
     * @param limit 单行最大字节数，超过抛 {@link IOException}
     */
    static String readLine(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(64);
        int b;
        while ((b = in.read()) >= 0) {
            if (b == '\n') {
                return trimCr(buf.toByteArray());
            }
            buf.write(b);
            if (buf.size() > limit) {
                throw new IOException("请求头单行超长");
            }
        }
        if (buf.size() == 0) {
            return null;
        }
        return trimCr(buf.toByteArray());
    }

    /** 读一行（默认单行上限）。 */
    static String readLine(InputStream in) throws IOException {
        return readLine(in, MAX_LINE_BYTES);
    }

    /**
     * 取头部参数值，兼容 {@code key=value} 与 {@code key="value"} 两种写法。
     *
     * <p>多用于 {@code Content-Disposition} 的 name/filename 与
     * {@code Content-Type} 的 boundary。找不到返回 null。
     */
    public static String headerParameter(String header, String key) {
        if (header == null || key == null) {
            return null;
        }
        String token = key + "=";
        int from = 0;
        while (true) {
            int idx = header.indexOf(token, from);
            if (idx < 0) {
                return null;
            }
            if (!isTokenBoundary(header, idx) ) {
                from = idx + 1;
                continue;
            }
            return valueAt(header, idx + token.length());
        }
    }

    private static void putHeader(Map<String, String> headers, String line) {
        int colon = line.indexOf(':');
        if (colon <= 0) {
            return;
        }
        String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
        if (name.isEmpty() || headers.containsKey(name)) {
            return;
        }
        headers.put(name, line.substring(colon + 1).trim());
    }

    /** 绝对形式请求目标（http://host/path）取出路径部分；普通形式原样返回。 */
    private static String normalizeTarget(String target) {
        if (target == null || target.isEmpty()) {
            return "/";
        }
        if (target.charAt(0) == '/') {
            return target;
        }
        int scheme = target.indexOf("://");
        if (scheme < 0) {
            return "/" + target;
        }
        int slash = target.indexOf('/', scheme + 3);
        return slash < 0 ? "/" : target.substring(slash);
    }

    /** key 前面必须是分隔符，避免 {@code name=} 命中 {@code filename=}。 */
    private static boolean isTokenBoundary(String header, int idx) {
        if (idx == 0) {
            return true;
        }
        char prev = header.charAt(idx - 1);
        return prev == ';' || prev == ' ' || prev == ':' || prev == ',';
    }

    private static String valueAt(String header, int start) {
        if (start >= header.length()) {
            return null;
        }
        if (header.charAt(start) == '"') {
            int end = header.indexOf('"', start + 1);
            return end < 0 ? null : header.substring(start + 1, end);
        }
        int end = header.indexOf(';', start);
        String value = end < 0 ? header.substring(start) : header.substring(start, end);
        return value.trim();
    }

    private static String trimCr(byte[] raw) {
        int len = raw.length;
        if (len > 0 && raw[len - 1] == '\r') {
            len--;
        }
        return new String(raw, 0, len, UTF8);
    }
}
