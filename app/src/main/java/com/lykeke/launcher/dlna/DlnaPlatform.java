package com.lykeke.launcher.dlna;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.DatagramPacket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code dlna} 三个网络接口的真实实现（平台层）。
 *
 * <p>集中放在这里，是为了让编排层（{@link DlnaController}）与纯函数层
 * （{@link SsdpMessage} / {@link DeviceDescription} / {@link SoapAction} / {@link DidlLite}）
 * 都不碰具体 socket 类型：编排层只认接口，测试用假实现，真实实现只在平台层出现一次。
 *
 * <p>三类实现：
 * <ul>
 *   <li>{@link SsdpTransport}：{@code MulticastSocket} 组播收发；</li>
 *   <li>{@link SoapPoster}：{@code HttpURLConnection} 发 SOAP POST 与取设备描述 GET；</li>
 *   <li>{@link MediaSink}：从本地文件按区间读当前这首歌的字节。</li>
 * </ul>
 *
 * <p>本类不引任何第三方库，全部走 JDK / Android 平台 API。
 */
public final class DlnaPlatform {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final int CONNECT_TIMEOUT_MILLIS = 5000;

    private static final int READ_TIMEOUT_MILLIS = 5000;

    private static final int IO_BUFFER_SIZE = 8192;

    private DlnaPlatform() {
    }

    /** 建一个真实的 SSDP 组播收发。 */
    public static SsdpTransport newSsdpTransport() {
        try {
            return new SsdpTransportImpl();
        } catch (IOException e) {
            throw new IllegalStateException("DLNA SSDP socket 起不来", e);
        }
    }

    /** 建一个真实的 SOAP / HTTP 收发。 */
    public static SoapPoster newSoapPoster() {
        return new SoapPosterImpl();
    }

    /**
     * 建一个文件型的媒体字节源。
     *
     * @param file     当前这首歌的本地文件
     * @param mimeType MIME 类型
     */
    public static MediaSink newFileSink(File file, String mimeType) {
        return new FileMediaSink(file, mimeType);
    }

    /** 真实 SSDP 实现：组播发请求、在超时内收响应。 */
    private static final class SsdpTransportImpl implements SsdpTransport {

        private final MulticastSocket socket;

        SsdpTransportImpl() throws IOException {
            MulticastSocket created = new MulticastSocket(null);
            created.setReuseAddress(true);
            created.bind(new InetSocketAddress(0));
            created.setTimeToLive(1);
            this.socket = created;
        }

        @Override
        public List<String> search(String request, int timeoutMillis) throws IOException {
            List<String> responses = new ArrayList<String>();
            if (request == null || request.isEmpty()) {
                return responses;
            }
            InetAddress group = InetAddress.getByName(SsdpMessage.SSDP_GROUP);
            socket.joinGroup(group);
            byte[] data = request.getBytes(UTF8);
            socket.send(new DatagramPacket(data, data.length, group, SsdpMessage.SSDP_PORT));
            long deadline = System.currentTimeMillis() + Math.max(0L, timeoutMillis);
            int wait = (int) Math.min(Integer.MAX_VALUE,
                    Math.max(1L, deadline - System.currentTimeMillis()));
            socket.setSoTimeout(wait);
            while (System.currentTimeMillis() < deadline) {
                byte[] buffer = new byte[2048];
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(packet);
                } catch (SocketTimeoutException e) {
                    break;
                }
                responses.add(new String(packet.getData(), 0, packet.getLength(), UTF8));
            }
            return responses;
        }

        @Override
        public void close() {
            // DatagramSocket.close() 不声明受检异常，且重复关闭是空操作，直接调用即可。
            socket.close();
        }
    }

    /** 真实 SOAP / HTTP 实现。 */
    private static final class SoapPosterImpl implements SoapPoster {

        @Override
        public String post(String url, String soapAction, String body) throws IOException {
            HttpURLConnection connection = open(url);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", SoapAction.contentType());
            if (soapAction != null) {
                connection.setRequestProperty("SOAPAction", soapAction);
            }
            byte[] data = body == null ? new byte[0] : body.getBytes(UTF8);
            connection.setFixedLengthStreamingMode(data.length);
            OutputStream out = connection.getOutputStream();
            try {
                out.write(data);
            } finally {
                out.close();
            }
            return readBody(connection);
        }

        @Override
        public String get(String url) throws IOException {
            HttpURLConnection connection = open(url);
            connection.setRequestMethod("GET");
            return readBody(connection);
        }

        private static HttpURLConnection open(String url) throws IOException {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
            connection.setReadTimeout(READ_TIMEOUT_MILLIS);
            return connection;
        }

        private static String readBody(HttpURLConnection connection) throws IOException {
            int code = connection.getResponseCode();
            InputStream in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (in == null) {
                return "";
            }
            try {
                ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                byte[] chunk = new byte[IO_BUFFER_SIZE];
                int read;
                while ((read = in.read(chunk)) >= 0) {
                    buffer.write(chunk, 0, read);
                }
                return new String(buffer.toByteArray(), UTF8);
            } finally {
                in.close();
            }
        }
    }

    /** 文件型媒体字节源：按区间从本地文件读，不整份读进内存。 */
    private static final class FileMediaSink implements MediaSink {

        private final File file;

        private final String mimeType;

        FileMediaSink(File file, String mimeType) {
            this.file = file;
            this.mimeType = mimeType == null || mimeType.isEmpty()
                    ? "application/octet-stream" : mimeType;
        }

        @Override
        public long size() {
            return file != null && file.isFile() ? file.length() : -1L;
        }

        @Override
        public String mimeType() {
            return mimeType;
        }

        @Override
        public void writeRange(long start, long end, OutputStream out) throws IOException {
            if (file == null || !file.isFile()) {
                throw new IOException("媒体文件不存在");
            }
            long length = file.length();
            long from = Math.max(0L, Math.min(start, length));
            long to = Math.max(from, Math.min(end, length - 1L));
            RandomAccessFile source = new RandomAccessFile(file, "r");
            try {
                source.seek(from);
                byte[] buffer = new byte[IO_BUFFER_SIZE];
                long remaining = to - from + 1L;
                while (remaining > 0L) {
                    int want = (int) Math.min(buffer.length, remaining);
                    int read = source.read(buffer, 0, want);
                    if (read < 0) {
                        break;
                    }
                    out.write(buffer, 0, read);
                    remaining -= read;
                }
            } finally {
                source.close();
            }
        }
    }
}
