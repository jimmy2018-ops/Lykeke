package com.lykeke.launcher.net;

import android.os.Build;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * API 19（Android 4.4）上的 TLS 1.2 适配。
 *
 * <p>问题：Android 4.4 引入了 Conscrypt，平台本身<strong>支持</strong> TLS 1.1/1.2，
 * 但 {@code SSLSocketFactory} 的<strong>默认启用协议列表里没有</strong> TLS 1.2
 * （只有 SSLv3 + TLSv1）。而本项目依赖的音乐/天气接口全部要求 TLS 1.2+，
 * 因此直接用默认配置会握手失败。
 *
 * <p>解法：在每次创建 socket 时，把 TLS 1.2（以及 1.1/1.3）显式加入启用协议列表。
 * 这不需要自带 JSSE —— 4.4 的 Conscrypt 已经把协议实现好了，只是默认不启用。
 *
 * <p>注意 API 20 及以上平台默认已启用 TLS 1.2，无需处理，故做了版本判断。
 */
public final class Tls12 {

    private Tls12() {
    }

    /** 是否为需要手动启用 TLS 1.2 的旧平台。 */
    public static boolean needsWorkaround() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP;
    }

    /**
     * 在给定 socket 上启用 TLS 1.2 及以上协议。
     * 若平台不支持 TLS 1.2 则保持原样（调用方随后会在握手阶段失败）。
     */
    public static void enable(SSLSocket socket) {
        if (socket == null) {
            return;
        }
        String[] supported = socket.getSupportedProtocols();
        String[] enabled = socket.getEnabledProtocols();

        String[] upgraded = enableTls12IfSupported(supported, enabled);
        if (upgraded != null) {
            socket.setEnabledProtocols(upgraded);
        }
    }

    /**
     * 在 enabled 列表中补上 TLS 1.2 / 1.3 / 1.1（前提是 supported 里确实支持）。
     *
     * @return 需要写入的新列表；若无需变更则返回 null
     */
    static String[] enableTls12IfSupported(String[] supported, String[] enabled) {
        if (supported == null || enabled == null) {
            return null;
        }
        boolean changed = false;
        String[] result = enabled.clone();

        // 顺序敏感：优先 TLS 1.3 > 1.2 > 1.1
        String[] wanted = {"TLSv1.3", "TLSv1.2", "TLSv1.1"};
        for (String w : wanted) {
            if (!contains(supported, w)) {
                continue;
            }
            if (!contains(result, w)) {
                result = append(result, w);
                changed = true;
            }
        }

        return changed ? result : null;
    }

    private static boolean contains(String[] arr, String value) {
        for (String s : arr) {
            if (s.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static String[] append(String[] arr, String value) {
        String[] out = Arrays.copyOf(arr, arr.length + 1);
        out[arr.length] = value;
        return out;
    }

    /**
     * 包装默认 SSLSocketFactory，在 createSocket 时自动启用 TLS 1.2。
     */
    public static SSLSocketFactory wrap(final SSLSocketFactory base) {
        return new WrappedSocketFactory(base);
    }

    private static class WrappedSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory base;

        WrappedSocketFactory(SSLSocketFactory base) {
            this.base = base;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return base.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return base.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return fix(base.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return fix(base.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return fix(base.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return fix(base.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return fix(base.createSocket(address, port, localAddress, localPort));
        }

        private Socket fix(Socket sock) {
            if (sock instanceof SSLSocket) {
                enable((SSLSocket) sock);
            }
            return sock;
        }
    }

    /**
     * 构造一个已启用 TLS 1.2 的 SSLSocketFactory。
     *
     * @throws NoSuchAlgorithmException 平台不支持 TLS
     * @throws KeyManagementException  密钥管理初始化失败
     */
    public static SSLSocketFactory createSocketFactory() throws NoSuchAlgorithmException, KeyManagementException {
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, null, null);
        return wrap(ctx.getSocketFactory());
    }
}
