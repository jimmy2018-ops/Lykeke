package com.lykeke.launcher.cloud;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * WebDAV 传输的「最小 HTTP 客户端」（数据与平台层）。
 *
 * <p><b>为什么不能用 {@link java.net.HttpURLConnection}</b>：Android 的
 * {@code HttpURLConnection} 把请求方法写死成 {@code [OPTIONS, GET, HEAD, POST, PUT,
 * DELETE, TRACE]}，{@code setRequestMethod("PROPFIND")} 直接
 * {@code ProtocolException: Unknown method 'PROPFIND'}——API 19 实测如此，
 * 高版本也没放开。WebDAV 的核心方法就是 PROPFIND，用它就意味着云盘功能在
 * <b>任何</b>安卓版本上都起不来，不只是老车机。
 *
 * <p><b>本类只做一件事</b>：在一条 TCP 连接上把「方法 + 路径 + 头 + 请求体」写出去，
 * 按 HTTP/1.1 读回状态行、响应头与正文。不解析 WebDAV 语义、不拼 URL、不管认证头内容
 * （认证头由 {@link WebDavEndpoint} 算好传入）。
 *
 * <p><b>只支持 http</b>：https 需要 TLS 与证书校验，{@link WebDavClient} 在 scheme 为
 * https 时仍走 {@link java.net.HttpURLConnection}（那里既然要 TLS，就顺带受方法限制——
 * 若真需要 https + PROPFIND，必须换更完整的客户端，这一条如实写在这里，不装作已经支持）。
 *
 * <p><b>老车机防护</b>：连接与读超时都由调用方设定；正文按 {@code Content-Length} 或
 * chunked 读完即停，不会无限等待；响应体有上限，防止一个大目录把内存吃光。
 */
final class WebDavSocketClient {

    /** 响应体上限：与 {@link WebDavEndpoint} 的 PROPFIND 上限保持一致。 */
    private static final int MAX_BODY_BYTES = 8 * 1024 * 1024;

    /** 一次响应的最小结构。 */
    static final class Response {
        final int status;
        final String body;
        final String location;
        final String contentEncoding;

        Response(int status, String body, String location, String contentEncoding) {
            this.status = status;
            this.body = body;
            this.location = location;
            this.contentEncoding = contentEncoding;
        }
    }

    private final String host;
    private final int port;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    WebDavSocketClient(String host, int port, int connectTimeoutMs, int readTimeoutMs) {
        this.host = host;
        this.port = port;
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
    }

    /**
     * 发一个请求并读回完整响应。
     *
     * @param method        请求方法（PROPFIND / GET / …）
     * @param target        请求行里的路径（含查询串，以 {@code /} 开头）
     * @param headers       额外请求头，元素为「名字 + 值」，值可为 null
     * @param body          请求体；null 表示不发送
     * @param maxBodyBytes  正文最多读多少字节
     * @return 响应
     * @throws IOException 网络失败
     */
    Response execute(String method, String target, String[][] headers, byte[] body,
                     int maxBodyBytes) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), connectTimeoutMs);
            socket.setSoTimeout(readTimeoutMs);
            writeRequest(socket.getOutputStream(), method, target, headers, body);
            return readResponse(socket.getInputStream(), maxBodyBytes);
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 关闭失败不影响已经读到的内容
            }
        }
    }

    /** 写请求行 + 头 + 体。{@code Connection: close} 让服务端在响应后关连接，读到 EOF 即止。 */
    private void writeRequest(OutputStream out, String method, String target, String[][] headers,
                              byte[] body) throws IOException {
        StringBuilder head = new StringBuilder(256);
        head.append(method).append(' ').append(target).append(" HTTP/1.1\r\n");
        head.append("Host: ").append(host).append(':').append(port).append("\r\n");
        head.append("Connection: close\r\n");
        if (headers != null) {
            for (String[] header : headers) {
                if (header == null || header.length < 2 || header[0] == null || header[1] == null) {
                    continue;
                }
                head.append(header[0]).append(": ").append(header[1]).append("\r\n");
            }
        }
        head.append("Content-Length: ").append(body == null ? 0 : body.length).append("\r\n");
        head.append("\r\n");
        out.write(head.toString().getBytes("ISO-8859-1"));
        if (body != null && body.length > 0) {
            out.write(body);
        }
        out.flush();
    }

    /** 读状态行 + 头 + 正文。 */
    private Response readResponse(InputStream in, int maxBodyBytes) throws IOException {
        String statusLine = readLine(in);
        if (statusLine == null || statusLine.isEmpty()) {
            throw new IOException("empty response");
        }
        int status = parseStatus(statusLine);
        String location = null;
        String encoding = null;
        long contentLength = -1L;
        boolean chunked = false;
        String line = readLine(in);
        while (line != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String name = line.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT);
                String value = line.substring(colon + 1).trim();
                if ("location".equals(name)) {
                    location = value;
                } else if ("content-encoding".equals(name)) {
                    encoding = value;
                } else if ("content-length".equals(name)) {
                    contentLength = parseLong(value);
                } else if ("transfer-encoding".equals(name) && value.contains("chunked")) {
                    chunked = true;
                }
            }
            line = readLine(in);
        }
        boolean hasBody = status != 204 && status != 304 && !(status >= 100 && status < 200);
        String body = hasBody
                ? readBody(in, chunked, contentLength, maxBodyBytes)
                : "";
        return new Response(status, body, location, encoding);
    }

    /** 按 chunked / Content-Length / 读到 EOF 三种情形取正文，超过上限即停。 */
    private String readBody(InputStream in, boolean chunked, long contentLength, int maxBodyBytes)
            throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
        if (chunked) {
            readChunked(in, out, maxBodyBytes);
        } else if (contentLength >= 0 && contentLength <= maxBodyBytes) {
            copyFixed(in, out, (int) contentLength);
        } else {
            copyUntilEof(in, out, maxBodyBytes);
        }
        return out.toString("UTF-8");
    }

    private void readChunked(InputStream in, ByteArrayOutputStream out, int maxBodyBytes)
            throws IOException {
        while (true) {
            String sizeLine = readLine(in);
            if (sizeLine == null) {
                return;
            }
            int semicolon = sizeLine.indexOf(';');
            String hex = (semicolon < 0 ? sizeLine : sizeLine.substring(0, semicolon)).trim();
            int size;
            try {
                size = Integer.parseInt(hex, 16);
            } catch (NumberFormatException badChunk) {
                return;
            }
            if (size <= 0) {
                return;                      // 末块
            }
            if (out.size() + size > maxBodyBytes) {
                return;
            }
            copyFixed(in, out, size);
            readLine(in);                    // 块尾 CRLF
        }
    }

    private void copyFixed(InputStream in, ByteArrayOutputStream out, int length) throws IOException {
        byte[] buffer = new byte[4096];
        int remaining = length;
        while (remaining > 0) {
            int read = in.read(buffer, 0, Math.min(buffer.length, remaining));
            if (read <= 0) {
                return;
            }
            out.write(buffer, 0, read);
            remaining -= read;
        }
    }

    private void copyUntilEof(InputStream in, ByteArrayOutputStream out, int maxBodyBytes)
            throws IOException {
        byte[] buffer = new byte[4096];
        int read;
        while ((read = in.read(buffer)) > 0) {
            out.write(buffer, 0, read);
            if (out.size() >= maxBodyBytes) {
                return;
            }
        }
    }

    /** 读一行（到 CRLF），返回去掉 CRLF 的内容；EOF 返回 null。 */
    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder(96);
        int c = in.read();
        if (c < 0) {
            return null;
        }
        while (c >= 0) {
            if (c == '\n') {
                int len = sb.length();
                if (len > 0 && sb.charAt(len - 1) == '\r') {
                    sb.setLength(len - 1);
                }
                return sb.toString();
            }
            sb.append((char) c);
            c = in.read();
        }
        return sb.toString();
    }

    /** {@code HTTP/1.1 207 Multi-Status} → 207；解析不出返回 0。 */
    private static int parseStatus(String statusLine) {
        String[] parts = statusLine.split(" ");
        if (parts.length < 2) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[1]);
        } catch (NumberFormatException badStatus) {
            return 0;
        }
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (RuntimeException notANumber) {
            return -1L;
        }
    }
}
