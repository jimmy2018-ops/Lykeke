package com.lykeke.launcher.cover;

import android.util.Log;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.Charset;

/**
 * 本机封面 HTTP 服务。
 *
 * <p>桌面/车机需要把当前播放的封面暴露给外部组件（如手机端、导航投屏）拉取，
 * 约定为本机 {@code 127.0.0.1:<port>/current.jpg}。
 *
 * <p>直接用 {@link ServerSocket} 实现最小 HTTP/1.1 响应而非引入 Web 框架：
 * 车机上资源紧张，且需求就是一个 GET 返回 JPEG。
 */
public class CoverServer {

    private static final String TAG = "CoverServer";
    private static final Charset ASCII = Charset.forName("US-ASCII");
    private static final int MAX_REQUEST_BYTES = 4096;

    private final int port;
    private volatile byte[] cover = new byte[0];
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;

    public CoverServer(int port) {
        this.port = port;
    }

    /** 更新当前封面内容。 */
    public void setCover(byte[] jpeg) {
        this.cover = jpeg == null ? new byte[0] : jpeg;
    }

    public byte[] getCover() {
        return cover;
    }

    public boolean isRunning() {
        return running;
    }

    /** 启动服务（异步）。 */
    public synchronized void start() throws IOException {
        if (running) {
            return;
        }
        serverSocket = new ServerSocket(port, 4, InetAddress.getByName("127.0.0.1"));
        running = true;
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop();
            }
        }, "cover-http-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    /** 停止服务。 */
    public synchronized void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
                // 关闭失败无需处理，accept 循环会因异常退出
            }
            serverSocket = null;
        }
    }

    private void acceptLoop() {
        while (running) {
            Socket client = null;
            try {
                client = serverSocket.accept();
                client.setSoTimeout(3000);
                handle(client);
            } catch (IOException e) {
                if (running) {
                    Log.w(TAG, "accept failed", e);
                }
            } finally {
                if (client != null) {
                    try {
                        client.close();
                    } catch (IOException ignored) {
                        // 单个连接关闭失败不影响服务
                    }
                }
            }
        }
    }

    private void handle(Socket client) throws IOException {
        // 只需读请求行 + 头部的 Content-Length 为止，不必等完整请求体
        InputStream in = client.getInputStream();
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] tmp = new byte[512];
        int n;
        int headerEnd = -1;
        while (buf.size() < MAX_REQUEST_BYTES) {
            n = in.read(tmp);
            if (n < 0) {
                break;
            }
            buf.write(tmp, 0, n);
            headerEnd = indexOfHeaderEnd(buf.toByteArray());
            if (headerEnd >= 0) {
                break;
            }
        }
        if (headerEnd < 0) {
            respondNotFound(client.getOutputStream());
            return;
        }

        String head = new String(buf.toByteArray(), 0, headerEnd, ASCII);
        String requestLine = head.isEmpty() ? "" : head.split("\r\n", 2)[0];
        // 形如 "GET /current.jpg?v=1 HTTP/1.1"
        String[] parts = requestLine.split(" ");
        boolean isGet = parts.length > 0 && "GET".equalsIgnoreCase(parts[0]);
        String path = parts.length > 1 ? parts[1] : "";

        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }

        if (isGet && "/current.jpg".equals(path)) {
            byte[] body = cover;
            if (body.length == 0) {
                respondNotFound(client.getOutputStream());
            } else {
                respondJpeg(client.getOutputStream(), body);
            }
        } else {
            respondNotFound(client.getOutputStream());
        }
    }

    private static int indexOfHeaderEnd(byte[] data) {
        for (int i = 0; i + 3 < data.length; i++) {
            if (data[i] == '\r' && data[i + 1] == '\n'
                    && data[i + 2] == '\r' && data[i + 3] == '\n') {
                return i + 4;
            }
        }
        return -1;
    }

    private void respondJpeg(OutputStream rawOut, byte[] body) throws IOException {
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: image/jpeg\r\n"
                + "Cache-Control: public, max-age=86400\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Connection: close\r\n\r\n";
        BufferedOutputStream out = new BufferedOutputStream(rawOut);
        out.write(head.getBytes(ASCII));
        out.write(body);
        out.flush();
    }

    private void respondNotFound(OutputStream rawOut) throws IOException {
        String head = "HTTP/1.1 404 Not Found\r\n"
                + "Content-Length: 0\r\n"
                + "Connection: close\r\n\r\n";
        BufferedOutputStream out = new BufferedOutputStream(rawOut);
        out.write(head.getBytes(ASCII));
        out.flush();
    }
}
