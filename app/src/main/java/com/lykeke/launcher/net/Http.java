package com.lykeke.launcher.net;

import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/**
 * 统一 HTTP 客户端。
 *
 * <p>关键点：在 API 19 上默认不启用 TLS 1.2，所有 HTTPS 请求都会握手失败。
 * 这里统一注入 {@link Tls12} 包装后的 SSLSocketFactory。
 */
public final class Http {

    private static final String TAG = "LykekeHttp";
    public static final String UA = "Lykeke/1.0";
    private static final int TIMEOUT_MS = 12000;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private Http() {
    }

    /** 懒加载的 TLS 1.2 socket factory；失败时降级为 null（走平台默认）。 */
    private static volatile SSLSocketFactory tlsFactory;
    private static volatile boolean tlsChecked;

    /**
     * 取（并缓存）TLS 1.2 工厂。
     *
     * <p>公开是为了让「本包外的 https 请求」复用同一份：API 19 上不补 TLS 1.2 的 https 请求
     * 一律握手失败，而「补丁只写一处」这件事比封装更值钱。目前两个调用方：
     * {@link HttpJsonFetcher}（本包内）与音源脚本的 HTTP 桥
     * （{@code com.lykeke.launcher.music.source.js.JsHttpBridge}）。
     *
     * <p><b>不装 TrustManager、不关主机名校验</b>：这里只补协议版本。
     * 任何为了「連得上」而放宽证书校验的改动都会把凭据交给链路上的任何人。
     *
     * @return 工厂；平台不支持时返回 {@code null}（调用方随后会在握手阶段失败）
     */
    public static SSLSocketFactory factory() {
        if (!tlsChecked) {
            synchronized (Http.class) {
                if (!tlsChecked) {
                    try {
                        tlsFactory = Tls12.createSocketFactory();
                    } catch (Throwable t) {
                        Log.w(TAG, "TLS 1.2 factory unavailable, falling back", t);
                        tlsFactory = null;
                    }
                    tlsChecked = true;
                }
            }
        }
        return tlsFactory;
    }

    public static String get(String url) throws IOException {
        return get(url, null);
    }

    public static String get(String url, String referer) throws IOException {
        return get(url, referer, null);
    }

    /**
     * 带自定义请求头的 GET。
     *
     * <p>上游接口常以 {@code User-Agent} / {@code Origin} 一类自定义头判定调用方，
     * 只带 UA + Referer 会被直接拒掉。这里把配置里的头逐个挂上去；
     * {@code User-Agent} 与 {@code Referer} 由调用方给了就以调用方为准，
     * 连接参数（TLS 1.2 适配、超时、重定向）与 {@link #get(String, String)} 完全一致。
     *
     * @param url     地址
     * @param referer 来源页；{@code null} 表示不带
     * @param headers 额外请求头；{@code null} 或空表与两参重载同义
     */
    public static String get(String url, String referer, Map<String, String> headers)
            throws IOException {
        HttpURLConnection c = open(url, referer, headers);
        try {
            c.setRequestMethod("GET");
            return readBody(c);
        } finally {
            c.disconnect();
        }
    }

    public static String postForm(String url, String formBody, String referer) throws IOException {
        return postForm(url, formBody, referer, null);
    }

    /**
     * 带自定义请求头的表单 POST。
     *
     * @param url      地址
     * @param formBody 已编码的表单体
     * @param referer  来源页；{@code null} 表示不带
     * @param headers  额外请求头；{@code null} 或空表与三参重载同义
     */
    public static String postForm(String url, String formBody, String referer,
                                  Map<String, String> headers) throws IOException {
        HttpURLConnection c = open(url, referer, headers);
        try {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            byte[] body = formBody.getBytes(UTF8);
            c.setFixedLengthStreamingMode(body.length);
            OutputStream os = c.getOutputStream();
            try {
                os.write(body);
                os.flush();
            } finally {
                os.close();
            }
            return readBody(c);
        } finally {
            c.disconnect();
        }
    }

    public static byte[] getBytes(String url) throws IOException {
        HttpURLConnection c = open(url, null);
        try {
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException("HTTP " + code + " for " + url);
            }
            return readAll(c.getInputStream(), c.getContentEncoding());
        } finally {
            c.disconnect();
        }
    }

    /**
     * 流式下载到文件，返回写入的字节数。
     *
     * <p>为什么不能 {@link #getBytes(String)} 再写盘：应用自更新下的是十几 MB 的安装包，
     * 整包读进堆内存会在老车机上造成一次几十 MB 的峰值。这里按 8KB 缓冲边读边写，
     * 堆里只有一个缓冲区；连接参数（TLS 1.2 适配、UA、超时）与其他方法完全一致。
     *
     * <p>目标文件由调用方负责用「先写临时文件再改名」的方式保证断电不残留半截文件。
     *
     * @param url    下载地址
     * @param target 落盘文件，父目录必须已存在
     * @return 写入的字节数
     * @throws IOException 非 200 响应、网络中断或写盘失败
     */
    public static long download(String url, File target) throws IOException {
        HttpURLConnection c = open(url, null);
        try {
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IOException("HTTP " + code + " for " + url);
            }
            return copyToFile(c, target);
        } finally {
            c.disconnect();
        }
    }

    /** 边读边写；gzip 响应先解压再落盘。 */
    private static long copyToFile(HttpURLConnection c, File target) throws IOException {
        InputStream is = c.getInputStream();
        String encoding = c.getContentEncoding();
        OutputStream os = null;
        long written = 0L;
        try {
            if (encoding != null && encoding.toLowerCase().contains("gzip")) {
                is = new GZIPInputStream(is);
            }
            os = new FileOutputStream(target);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                os.write(buf, 0, n);
                written += n;
            }
            os.flush();
            return written;
        } finally {
            closeQuietly(os);
            closeQuietly(is);
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (IOException ignored) {
            // 关闭失败不影响已写入的内容
        }
    }

    private static HttpURLConnection open(String url, String referer) throws IOException {
        return open(url, referer, null);
    }

    /**
     * 建连接并挂头。顺序是「默认值 → 调用方自定义头」：
     * 调用方明确给了哪个头就覆盖哪个，没给的保住默认 UA 与语言偏好。
     */
    private static HttpURLConnection open(String url, String referer,
                                          Map<String, String> headers) throws IOException {
        URL u = new URL(url);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        if (referer != null) {
            c.setRequestProperty("Referer", referer);
        }
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    c.setRequestProperty(e.getKey(), e.getValue());
                }
            }
        }

        // 核心：在旧平台上补上 TLS 1.2
        if (c instanceof HttpsURLConnection) {
            SSLSocketFactory f = factory();
            if (f != null) {
                ((HttpsURLConnection) c).setSSLSocketFactory(f);
            }
        }
        return c;
    }

    private static String readBody(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        InputStream is = (code >= 200 && code < 400) ? c.getInputStream() : c.getErrorStream();
        if (is == null) {
            throw new IOException("HTTP " + code + " with empty body");
        }
        byte[] raw = readAll(is, c.getContentEncoding());
        return decode(raw);
    }

    private static byte[] readAll(InputStream is, String contentEncoding) throws IOException {
        try {
            if (contentEncoding != null && contentEncoding.toLowerCase().contains("gzip")) {
                is = new GZIPInputStream(is);
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            try {
                is.close();
            } catch (IOException ignored) {
                // 关闭失败不影响已读取内容
            }
        }
    }

    /**
     * 字节解码：优先 UTF-8，若出现替换字符则回退 GBK。
     * QQ 音乐等接口对中文查询会返回 GBK。
     */
    public static String decode(byte[] raw) {
        String utf8 = new String(raw, UTF8);
        if (utf8.indexOf('�') >= 0) {
            try {
                return new String(raw, Charset.forName("GBK"));
            } catch (Throwable ignored) {
                return utf8;
            }
        }
        return utf8;
    }

    /**
     * 去掉 JSONP 包裹，取出第一个回调参数。
     *
     * <p>只在首字符不是 {@code &#123;} 或 {@code &#91;} 时才当作 JSONP 处理：正文里
     * 出现括号很常见（如歌名 "海阔天空 (Live)"），无条件按首个 {@code (} 截断会把
     * 正常的 JSON 响应切成碎片。
     */
    public static String firstJsonCallback(String body) {
        if (body == null) {
            return null;
        }
        String s = body.trim();
        if (s.startsWith("{") || s.startsWith("[")) {
            return s;
        }
        int open = s.indexOf('(');
        int close = s.lastIndexOf(')');
        if (open < 0 || close <= open) {
            return s;
        }
        return s.substring(open + 1, close).trim();
    }

    public static String urlencode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (IOException e) {
            return s;
        }
    }
}
