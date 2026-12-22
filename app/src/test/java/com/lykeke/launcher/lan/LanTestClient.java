package com.lykeke.launcher.lan;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;

/**
 * 局域网单测用的最小 HTTP 客户端（测试支撑类，不进 main 源集）。
 *
 * {@link LanTransferServerTest} 与 {@code LanTransferTokenAuthTest} 两个测试类
 * 都要真连 socket、都要取头取体、都要发 multipart，各写一份必有一份先漂。
 * 抽到这里之后两边验的是同一条链路。
 *
 * <p><b>不做任何断言</b>：它只负责发请求、把原始字节/文本交回去，判定留在各测试类里。
 */
final class LanTestClient {

    static final Charset UTF8 = Charset.forName("UTF-8");

    private final int port;

    LanTestClient(int port) {
        this.port = port;
    }

    /** 发一次请求，返回响应文本（头 + 正文按 UTF-8 解）。 */
    String request(String method, String path, String contentType, byte[] body)
            throws IOException {
        return new String(requestBytes(method, path, contentType, body), UTF8);
    }

    /** 发一次请求，拿回原始字节（下载要按字节比对，不能先转成字符串）。 */
    byte[] requestBytes(String method, String path, String contentType, byte[] body)
            throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 3000);
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            StringBuilder head = new StringBuilder();
            head.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                    .append("Host: 127.0.0.1\r\n");
            if (contentType != null) {
                head.append("Content-Type: ").append(contentType).append("\r\n");
            }
            if (body != null) {
                head.append("Content-Length: ").append(body.length).append("\r\n");
            }
            head.append("Connection: close\r\n\r\n");
            out.write(head.toString().getBytes(UTF8));
            if (body != null) {
                out.write(body);
            }
            out.flush();
            return readBytes(socket.getInputStream());
        } finally {
            socket.close();
        }
    }

    /** 取响应正文（跳过头部）。 */
    static String bodyOf(String response) {
        int split = response.indexOf("\r\n\r\n");
        return split < 0 ? "" : response.substring(split + 4);
    }

    /** 取响应头原始字节含结束空行。 */
    static byte[] headBytesOf(byte[] response) {
        int end = indexOfHeadEnd(response);
        if (end < 0) {
            return response;
        }
        byte[] out = new byte[end];
        System.arraycopy(response, 0, out, 0, end);
        return out;
    }

    /** 取响应正文原始字节。 */
    static byte[] bodyBytesOf(byte[] response) {
        int split = indexOfHeadEnd(response);
        if (split < 0) {
            return new byte[0];
        }
        byte[] out = new byte[response.length - split];
        System.arraycopy(response, split, out, 0, out.length);
        return out;
    }

    static void writeBytes(File file, byte[] content) throws IOException {
        OutputStream out = new FileOutputStream(file);
        try {
            out.write(content);
        } finally {
            out.close();
        }
    }

    static byte[] multipart(String boundary, String filename, byte[] content)
            throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + filename + "\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n";
        out.write(head.getBytes(UTF8));
        out.write(content);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(UTF8));
        return out.toByteArray();
    }

    /** 只带普通表单字段、没有文件的 multipart。 */
    static byte[] multipartFieldsOnly(String boundary) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        String head = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"note\"\r\n\r\n"
                + "hello\r\n--" + boundary + "--\r\n";
        out.write(head.getBytes(UTF8));
        return out.toByteArray();
    }

    private static byte[] readBytes(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] tmp = new byte[4096];
        int n;
        while ((n = in.read(tmp)) > 0) {
            buf.write(tmp, 0, n);
        }
        return buf.toByteArray();
    }

    /** 头部结束位置（{@code \r\n\r\n} 之后第一个字节的下标）。 */
    private static int indexOfHeadEnd(byte[] response) {
        for (int i = 0; i + 3 < response.length; i++) {
            if (response[i] == '\r' && response[i + 1] == '\n'
                    && response[i + 2] == '\r' && response[i + 3] == '\n') {
                return i + 4;
            }
        }
        return -1;
    }
}
