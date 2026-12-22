package com.lykeke.launcher.dlna;

import com.lykeke.launcher.lan.HttpRequestParser;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.Enumeration;
import java.util.Locale;

/**
 * 本机极小 HTTP 媒体服务（只服务「当前这一首」，支持 {@code Range}）。
 *
 * <p><b>为什么需要它</b>：投屏是把歌推给别的设备播，对方拿到 {@code CurrentURI} 后要来拉字节。
 * 本机存的是本地文件 / 缓存，对方不可能直接访问，所以必须起一个 HTTP 服务把当前这首歌吐出去。
 *
 * <p><b>安全边界</b>：路径固定为 {@code /media/<token>}，token 每次投屏会话新生成、
 * 不落盘，不是全盘可访问。token 不对一律 403，不回显收到的路径。
 *
 * <p><b>Range</b>：媒体播放器普遍先探一下范围再拉，故支持 {@code Range} /
 * {@code Content-Range} / {@code Accept-Ranges}；正文由 {@link MediaSink} 按区间流式写出，
 * 不整份读进内存（老车机 80 MB 内存上限）。
 *
 * <p>请求头解析复用 {@link HttpRequestParser}——同一套 HTTP 头解析只写一处，
 * 不为 DLNA 再抄一份。本类除 socket 外无 {@code android.*} 依赖，
 * {@code Range} 切分与响应头构造都是纯静态函数，可在 JVM 上逐条单测。
 */
public final class DlnaMediaServer implements DlnaMediaHost {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final int IO_TIMEOUT_MILLIS = 5000;

    private final MediaSink sink;

    private final int requestedPort;

    private ServerSocket socket;

    private Thread acceptThread;

    private volatile String token;

    private volatile String baseUrl;

    private volatile boolean running;

    public DlnaMediaServer(MediaSink sink) {
        this(sink, 0);
    }

    /**
     * @param sink  当前这首歌的字节来源
     * @param port  监听端口；传 0 由系统分配临时端口
     */
    public DlnaMediaServer(MediaSink sink, int port) {
        this.sink = sink;
        this.requestedPort = port;
    }

    @Override
    public void start(String token) throws IOException {
        if (running) {
            stop();
        }
        this.token = token;
        ServerSocket server = new ServerSocket(requestedPort);
        this.socket = server;
        this.baseUrl = "http://" + localAddress() + ":" + server.getLocalPort();
        this.running = true;
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "dlna-media");
        thread.setDaemon(true);
        this.acceptThread = thread;
        thread.start();
    }

    @Override
    public String baseUrl() {
        return baseUrl;
    }

    @Override
    public void stop() {
        running = false;
        ServerSocket server = socket;
        socket = null;
        if (server != null) {
            try {
                server.close();
            } catch (IOException ignored) {
                // 关 socket 失败不影响停服结论。
            }
        }
        Thread thread = acceptThread;
        acceptThread = null;
        if (thread != null) {
            thread.interrupt();
        }
        token = null;
        baseUrl = null;
    }

    private void acceptLoop() {
        while (running) {
            try {
                handle(socket.accept());
            } catch (IOException e) {
                if (!running) {
                    return;
                }
            }
        }
    }

    private void handle(Socket client) {
        try {
            client.setSoTimeout(IO_TIMEOUT_MILLIS);
            HttpRequestParser.Head head = HttpRequestParser.parse(client.getInputStream());
            if (!"GET".equals(head.method())) {
                write(client, responseHead(405, "text/plain", 0L, null));
                return;
            }
            if (!isTokenPath(head.path(), token)) {
                write(client, responseHead(403, "text/plain", 0L, null));
                return;
            }
            serveTrack(client, head);
        } catch (IOException e) {
            // 客户端提前断开是常态，不当作故障。
        } finally {
            closeQuietly(client);
        }
    }

    private void serveTrack(Socket client, HttpRequestParser.Head head) throws IOException {
        long size = sink.size();
        if (size < 0L) {
            write(client, responseHead(404, "text/plain", 0L, null));
            return;
        }
        Range range = parseRange(head.header("range"), size);
        if (range == null) {
            write(client, responseHead(416, "text/plain", 0L, null));
            return;
        }
        OutputStream out = client.getOutputStream();
        String contentRange = range.partial ? contentRange(range, size) : null;
        out.write(responseHead(range.partial ? 206 : 200, sink.mimeType(),
                range.length, contentRange));
        sink.writeRange(range.start, range.end, out);
        out.flush();
    }

    private void write(Socket client, byte[] payload) {
        try {
            OutputStream out = client.getOutputStream();
            out.write(payload);
            out.flush();
        } catch (IOException ignored) {
            // 写失败由调用方的 finally 关连接，这里不重复处理。
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关连接失败无需处理。
        }
    }

    /** 本次会话的媒体路径。 */
    public static String tokenPath(String token) {
        return "/media/" + token;
    }

    /** 请求路径是否正好是本次会话的媒体路径。 */
    public static boolean isTokenPath(String path, String token) {
        if (path == null || token == null || token.isEmpty()) {
            return false;
        }
        return path.equals(tokenPath(token));
    }

    /** 一个 Range 区间（闭区间）。 */
    public static final class Range {

        /** 是否只返回区间的一部分（true 时回 206）。 */
        public final boolean partial;

        /** 起始字节（含）。 */
        public final long start;

        /** 结束字节（含）。 */
        public final long end;

        /** 区间长度（字节）。 */
        public final long length;

        Range(boolean partial, long start, long end) {
            this.partial = partial;
            this.start = start;
            this.end = end;
            this.length = end - start + 1;
        }
    }

    /**
     * 解析 {@code Range} 头。
     *
     * <p>支持 {@code bytes=start-end}、{@code bytes=start-}、{@code bytes=-suffix}，
     * 只取第一个区间。无头或头非法时返回整段（{@code partial=false}）；
     * 区间完全落在文件外（无法满足）时返回 {@code null}，调用方据此回 416。
     *
     * @param header {@code Range} 头值，可为 {@code null}
     * @param size   资源总字节数
     * @return 解析结果；无法满足时为 {@code null}
     */
    public static Range parseRange(String header, long size) {
        long total = Math.max(0L, size);
        if (header == null || header.trim().isEmpty() || total == 0L) {
            return new Range(false, 0L, total - 1L);
        }
        String value = header.trim();
        if (!value.toLowerCase(Locale.US).startsWith("bytes=")) {
            return new Range(false, 0L, total - 1L);
        }
        String spec = value.substring("bytes=".length()).trim();
        int comma = spec.indexOf(',');
        if (comma >= 0) {
            spec = spec.substring(0, comma).trim();
        }
        int dash = spec.indexOf('-');
        if (dash < 0) {
            return new Range(false, 0L, total - 1L);
        }
        String first = spec.substring(0, dash).trim();
        String last = spec.substring(dash + 1).trim();
        try {
            if (first.isEmpty()) {
                return suffixRange(last, total);
            }
            return closedRange(first, last, total);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Range suffixRange(String suffixText, long total) {
        long suffix = Long.parseLong(suffixText);
        if (suffix <= 0L) {
            return null;
        }
        long start = Math.max(0L, total - suffix);
        return new Range(true, start, total - 1L);
    }

    private static Range closedRange(String firstText, String lastText, long total) {
        long start = Long.parseLong(firstText);
        long end = lastText.isEmpty() ? total - 1L : Long.parseLong(lastText);
        if (start >= total || end < start) {
            return null;
        }
        return new Range(true, start, Math.min(end, total - 1L));
    }

    private static String contentRange(Range range, long size) {
        return "bytes " + range.start + "-" + range.end + "/" + size;
    }

    /** 拼 HTTP 响应头（不含正文）。{@code contentRange} 为 {@code null} 时不带该头。 */
    public static byte[] responseHead(int status, String contentType, long length,
                                      String contentRange) {
        String type = contentType == null || contentType.isEmpty()
                ? "application/octet-stream" : contentType;
        StringBuilder sb = new StringBuilder(160);
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n");
        sb.append("Content-Type: ").append(type).append("\r\n");
        sb.append("Content-Length: ").append(Math.max(0L, length)).append("\r\n");
        if (contentRange != null) {
            sb.append("Content-Range: ").append(contentRange).append("\r\n");
        }
        sb.append("Accept-Ranges: bytes\r\n");
        sb.append("Connection: close\r\n\r\n");
        return sb.toString().getBytes(UTF8);
    }

    private static String reason(int status) {
        switch (status) {
            case 200:
                return "OK";
            case 206:
                return "Partial Content";
            case 403:
                return "Forbidden";
            case 404:
                return "Not Found";
            case 405:
                return "Method Not Allowed";
            case 416:
                return "Range Not Satisfiable";
            default:
                return "OK";
        }
    }

    /** 选一个同网段可用的 IPv4 地址；拿不到就回落本机回环。 */
    private static String localAddress() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = network.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address
                            && !address.isLoopbackAddress()
                            && !address.isLinkLocalAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
            // 枚举失败时走下面的回落。
        }
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }
}
