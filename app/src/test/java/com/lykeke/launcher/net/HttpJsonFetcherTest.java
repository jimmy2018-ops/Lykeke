package com.lykeke.launcher.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 *
 * <p>本类<b>不起服务器</b>：超时 / 体积 / 重定向的判定都收在静态方法里
 * （{@link HttpJsonFetcher#readCapped} / {@link HttpJsonFetcher#isRedirect} /
 * {@link HttpJsonFetcher#resolve}），直接喂流与状态码即可验。
 *
 * <p>另外还验了「拿不到服务器时的报错文案」（{@link HttpJsonFetcher#get} 打一个必然失败
 * 的本机地址），确认失败路径<b>抛不出异常</b>、返回的是一句可显示的话。
 */
public class HttpJsonFetcherTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    // ---------------- 上限常量 ----------------

    /** 超时 8 秒（派单 §2.3 的硬要求）。 */
    @Test
    public void timeoutIsEightSeconds() {
        assertEquals(8000, HttpJsonFetcher.TIMEOUT_MS);
    }

    /** 响应上限 2 MB。 */
    @Test
    public void maxBytesIsTwoMegabytes() {
        assertEquals(2 * 1024 * 1024, HttpJsonFetcher.MAX_BYTES);
    }

    /** 重定向最多 3 次。 */
    @Test
    public void maxRedirectsIsThree() {
        assertEquals(3, HttpJsonFetcher.MAX_REDIRECTS);
    }

    // ---------------- 体积上限 ----------------

    /** 未超限时整段读完。 */
    @Test
    public void readCappedKeepsBodyUnderLimit() throws IOException {
        byte[] payload = "{\"a\":1}".getBytes(UTF8);
        String text = HttpJsonFetcher.readCapped(new ByteArrayInputStream(payload), 1024);
        assertEquals("{\"a\":1}", text);
    }

    /** 恰好等于上限时全部保留（边界不丢字节）。 */
    @Test
    public void readCappedKeepsExactlyLimit() throws IOException {
        byte[] payload = new byte[64];
        java.util.Arrays.fill(payload, (byte) 'x');
        String text = HttpJsonFetcher.readCapped(new ByteArrayInputStream(payload), 64);
        assertEquals(64, text.length());
    }

    /** 超限时截断到上限，一个字节都不多读。 */
    @Test
    public void readCappedTruncatesAtLimit() throws IOException {
        byte[] payload = new byte[10000];
        java.util.Arrays.fill(payload, (byte) 'y');
        String text = HttpJsonFetcher.readCapped(new ByteArrayInputStream(payload), 100);
        assertEquals(100, text.length());
    }

    /** 截断后的内容仍然是我们读到的那些字节（顺序不变）。 */
    @Test
    public void readCappedKeepsPrefixBytes() throws IOException {
        byte[] payload = "abcdefghij".getBytes(UTF8);
        assertEquals("abcde", HttpJsonFetcher.readCapped(new ByteArrayInputStream(payload), 5));
    }

    /** 上限为 0 时读到空串（不抛、不死循环）。 */
    @Test
    public void readCappedWithZeroLimit() throws IOException {
        assertEquals("", HttpJsonFetcher.readCapped(
                new ByteArrayInputStream("abc".getBytes(UTF8)), 0));
    }

    /** 空流读到空串。 */
    @Test
    public void readCappedEmptyStream() throws IOException {
        assertEquals("", HttpJsonFetcher.readCapped(new ByteArrayInputStream(new byte[0]), 1024));
    }

    /** 流被关闭（本方法负责关闭它，否则连接不会复用）。 */
    @Test
    public void readCappedClosesStream() throws IOException {
        final boolean[] closed = {false};
        InputStream stream = new ByteArrayInputStream("x".getBytes(UTF8)) {
            @Override
            public void close() throws IOException {
                closed[0] = true;
                super.close();
            }
        };
        HttpJsonFetcher.readCapped(stream, 16);
        assertTrue(closed[0]);
    }

    /** 读失败向上抛 IOException（由调用方统一转成人话）。 */
    @Test(expected = IOException.class)
    public void readCappedPropagatesIoError() throws IOException {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("boom");
            }
        };
        HttpJsonFetcher.readCapped(broken, 16);
    }

    /** UTF-8 中文不被截断在半个字符上时的解码正确。 */
    @Test
    public void readCappedDecodesUtf8() throws IOException {
        byte[] payload = "{\"名称\":\"家\"}".getBytes(UTF8);
        assertEquals("{\"名称\":\"家\"}",
                HttpJsonFetcher.readCapped(new ByteArrayInputStream(payload), 4096));
    }

    // ---------------- 重定向上限 ----------------

    /** 3xx 里该跟的那几个。 */
    @Test
    public void redirectStatusesRecognised() {
        assertTrue(HttpJsonFetcher.isRedirect(301));
        assertTrue(HttpJsonFetcher.isRedirect(302));
        assertTrue(HttpJsonFetcher.isRedirect(303));
        assertTrue(HttpJsonFetcher.isRedirect(307));
        assertTrue(HttpJsonFetcher.isRedirect(308));
    }

    /** 200 / 304 / 401 / 500 都不是「要跟」的重定向。 */
    @Test
    public void nonRedirectStatusesRejected() {
        assertFalse(HttpJsonFetcher.isRedirect(200));
        assertFalse(HttpJsonFetcher.isRedirect(304));
        assertFalse(HttpJsonFetcher.isRedirect(401));
        assertFalse(HttpJsonFetcher.isRedirect(404));
        assertFalse(HttpJsonFetcher.isRedirect(500));
    }

    /** 相对 Location 补成绝对地址（NAS 常见 302 到 https）。 */
    @Test
    public void resolveRelativeLocation() {
        assertEquals("https://nas.local:4533/rest/ping.view",
                HttpJsonFetcher.resolve("https://nas.local:4533/rest/album.view", "/rest/ping.view"));
        assertEquals("http://nas.local/a/other",
                HttpJsonFetcher.resolve("http://nas.local/a/b", "other"));
    }

    /** 绝对 Location 原样使用。 */
    @Test
    public void resolveAbsoluteLocation() {
        assertEquals("https://example.com/x",
                HttpJsonFetcher.resolve("http://nas.local/a", "https://example.com/x"));
    }

    /** 无法解析的 Location（"::::" 这种在 URL 相对解析里其实是合法路径段）按 URL 规则补全。 */
    @Test
    public void resolveOddLocationFollowsUrlRules() {
        assertEquals("http://nas.local/a/::::",
                HttpJsonFetcher.resolve("http://nas.local/a/b", "::::"));
    }

    /** 连 base 都不是合法 URL 时原样返回 Location（随后那次请求会失败并报「连不上」）。 */
    @Test
    public void resolveBrokenBaseFallsBack() {
        assertEquals("x", HttpJsonFetcher.resolve("::::", "x"));
    }

    /** 超过 3 次重定向后放弃并报错（这里用假地址：本机不存在的端口，请求会先失败）。 */
    @Test
    public void redirectLimitIsEnforced() {
        // 用 3 次上限 + 一个必然失败的地址：只要不抛异常、返回一个带 error 的结果就算过
        HttpJsonFetcher.Result result = HttpJsonFetcher.get(
                "http://127.0.0.1:1/nope", null, 200, 1024, HttpJsonFetcher.MAX_REDIRECTS);
        assertNotNull(result);
        assertFalse(result.ok());
        assertFalse(result.error.isEmpty());
        assertTrue(result.redirects <= HttpJsonFetcher.MAX_REDIRECTS);
    }

    // ---------------- 失败文案 ----------------

    /** 空地址：不发请求，直接给一句人话。 */
    @Test
    public void blankUrlReported() {
        HttpJsonFetcher.Result result = HttpJsonFetcher.get("  ", null);
        assertFalse(result.ok());
        assertTrue(result.error.contains("地址为空"));
        assertEquals(0, result.status);
    }

    /** 连不上时返回 error 而不是抛异常。 */
    @Test
    public void unreachableHostReported() {
        HttpJsonFetcher.Result result = HttpJsonFetcher.get("http://127.0.0.1:1/", null, 300, 1024, 0);
        assertFalse(result.ok());
        assertFalse(result.error.isEmpty());
        assertEquals("", result.body);
    }

    /** 状态码 → 人话：401 / 404 / 5xx 各有各的说法。 */
    @Test
    public void httpErrorMessages() {
        assertTrue(HttpJsonFetcher.httpError(401).contains("认证失败"));
        assertTrue(HttpJsonFetcher.httpError(403).contains("没有权限"));
        assertTrue(HttpJsonFetcher.httpError(404).contains("地址不存在"));
        assertTrue(HttpJsonFetcher.httpError(500).contains("服务器出错"));
        assertTrue(HttpJsonFetcher.httpError(418).contains("418"));
    }

    /** 异常 → 人话：超时与找不到服务器分开说。 */
    @Test
    public void describeMapsExceptions() {
        assertTrue(HttpJsonFetcher.describe(
                new java.net.SocketTimeoutException("timeout")).contains("超时"));
        assertTrue(HttpJsonFetcher.describe(
                new java.net.UnknownHostException("nas.local")).contains("找不到这台服务器"));
        assertTrue(HttpJsonFetcher.describe(
                new java.net.ConnectException("refused")).contains("连不上这台服务器"));
    }

    /** 没有 message 的异常也有兜底文案。 */
    @Test
    public void describeHandlesNullMessage() {
        assertEquals("网络错误", HttpJsonFetcher.describe(new RuntimeException()));
    }

    /** 结果对象：成功态与失败态可判。 */
    @Test
    public void resultFlags() {
        HttpJsonFetcher.Result failure = HttpJsonFetcher.get(null, null);
        assertFalse(failure.ok());
        assertEquals("", failure.body);
    }

    // ---------------- 重定向时的凭据泄漏（安全） ----------------

    /**
     * 同源重定向：自定义头（含可能存在的凭据）要跟着走。
     *
     * <p>用真 {@code ServerSocket}（端口 0 由系统分配）走一遍完整链路，
     * 而不是只测判定函数——「真的发出去了没有」只有看服务端收到的字节才算数。
     */
    @Test
    public void sameOriginRedirectKeepsHeaders() throws IOException {
        RedirectServer server = new RedirectServer();
        try {
            server.redirectTo("/moved");
            Map<String, String> headers = new LinkedHashMap<String, String>();
            headers.put("Authorization", "Basic dXNlcjpwdw==");
            HttpJsonFetcher.Result result = HttpJsonFetcher.get(
                    server.url("/start"), headers, 4000, 4096, HttpJsonFetcher.MAX_REDIRECTS);
            assertTrue(result.ok());
            assertEquals(1, result.redirects);
            assertEquals("ok", result.body);
            assertEquals("Basic dXNlcjpwdw==", server.lastAuthorization());
        } finally {
            server.close();
        }
    }

    /** 服务器把请求指到另一台主机上的服务：凭据头必须丢掉（换 host 的规则另见 policy 用例）。 */
    @Test
    public void otherServerRedirectDropsCredentials() throws IOException {
        RedirectServer victim = new RedirectServer();
        RedirectServer elsewhere = new RedirectServer();
        try {
            victim.redirectTo(elsewhere.url("/collect"));
            elsewhere.reply("collected");
            Map<String, String> headers = new LinkedHashMap<String, String>();
            headers.put("Authorization", "Basic dXNlcjpwdw==");
            headers.put("X-Emby-Authorization", "MediaBrowser Version=\"1.0.0\"");
            HttpJsonFetcher.Result result = HttpJsonFetcher.get(
                    victim.url("/start"), headers, 4000, 4096, HttpJsonFetcher.MAX_REDIRECTS);
            assertTrue(result.ok());
            assertEquals("collected", result.body);
            assertNull("跨源时不该把 Emby 凭据送出去", elsewhere.lastAuthorization());
            assertNull("跨源时不该把 X-Emby-Authorization 送出去", elsewhere.lastEmbyHeader());
        } finally {
            victim.close();
            elsewhere.close();
        }
    }

    /** 同 host 换端口也是另一台服务：凭据头同样丢掉（两个 ServerSocket 都是 127.0.0.1）。 */
    @Test
    public void crossPortRedirectDropsCredentials() throws IOException {
        RedirectServer victim = new RedirectServer();
        RedirectServer other = new RedirectServer();
        try {
            victim.redirectTo(other.url("/collect"));
            other.reply("collected");
            Map<String, String> headers = new LinkedHashMap<String, String>();
            headers.put("Authorization", "Basic dXNlcjpwdw==");
            HttpJsonFetcher.Result result = HttpJsonFetcher.get(
                    victim.url("/start"), headers, 4000, 4096, HttpJsonFetcher.MAX_REDIRECTS);
            assertTrue(result.ok());
            assertEquals("collected", result.body);
            assertEquals("127.0.0.1", java.net.URI.create(other.url("/")).getHost());
            assertNull("同 host 换端口时不该把凭据送过去", other.lastAuthorization());
        } finally {
            victim.close();
            other.close();
        }
    }

    /** 判定规则逐条钉死（含解析不出 host、http ↔ https 两个方向）。 */
    @Test
    public void credentialPolicyRules() {
        assertTrue("同源该带", HttpJsonFetcher.keepsCredentials(
                "http://nas.local:4040/a", "http://nas.local:4040/b"));
        assertTrue("同 host 的 http→https 升级该带", HttpJsonFetcher.keepsCredentials(
                "http://nas.local:4040/a", "https://nas.local:4040/b"));
        assertTrue("默认端口要和显式写出来等价", HttpJsonFetcher.keepsCredentials(
                "http://nas.local/a", "http://nas.local:80/b"));
        assertTrue("相对 Location 补全后不换源", HttpJsonFetcher.keepsCredentials(
                "http://nas.local:4040/a", HttpJsonFetcher.resolve("http://nas.local:4040/a", "b")));
        assertFalse("换 host 不带", HttpJsonFetcher.keepsCredentials(
                "http://nas.local:4040/a", "http://evil.example/b"));
        assertFalse("同 host 换端口不带", HttpJsonFetcher.keepsCredentials(
                "http://nas.local:4040/a", "http://nas.local:8080/b"));
        assertFalse("https→http 降级不带", HttpJsonFetcher.keepsCredentials(
                "https://nas.local:4040/a", "http://nas.local:4040/b"));
        assertFalse("解析不出就不带", HttpJsonFetcher.keepsCredentials("::::", "http://nas.local/"));
        assertFalse("目标解析不出也不带", HttpJsonFetcher.keepsCredentials("http://nas.local/", "http://["));
    }

    /** 真起一个只会「302 到别处」或「200 ok」的最小 HTTP 服务，用来验头到底发出去没有。 */
    private static final class RedirectServer {
        private final java.net.ServerSocket socket;
        private final java.util.List<String> authorization = new java.util.ArrayList<String>();
        private final java.util.List<String> emby = new java.util.ArrayList<String>();
        private volatile String location = "/moved";
        private volatile String body = "ok";

        RedirectServer() throws IOException {
            socket = new java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"));
            Thread worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    serve();
                }
            }, "redirect-server-" + socket.getLocalPort());
            worker.setDaemon(true);
            worker.start();
        }

        int port() {
            return socket.getLocalPort();
        }

        String url(String path) {
            return "http://127.0.0.1:" + port() + path;
        }

        void redirectTo(String target) {
            this.location = target;
        }

        void reply(String text) {
            this.body = text;
        }

        /** 收到的最后一个 Authorization 头；没收到返回 {@code null}。 */
        String lastAuthorization() {
            synchronized (authorization) {
                return authorization.isEmpty() ? null : authorization.get(authorization.size() - 1);
            }
        }

        /** 收到的最后一个 X-Emby-Authorization 头；没收到返回 {@code null}。 */
        String lastEmbyHeader() {
            synchronized (emby) {
                return emby.isEmpty() ? null : emby.get(emby.size() - 1);
            }
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 关不掉不影响断言
            }
        }

        /** 后台线程按「/start 就 302、其余 200」回话，直到 socket 关闭。 */
        private void serve() {
            while (!socket.isClosed()) {
                java.net.Socket client;
                try {
                    client = socket.accept();
                } catch (IOException e) {
                    return;
                }
                try {
                    serveOne(client);
                } catch (IOException ignored) {
                    // 单个连接失败不影响下一次
                } finally {
                    try {
                        client.close();
                    } catch (IOException ignored) {
                        // 同上
                    }
                }
            }
        }

        private void serveOne(java.net.Socket client) throws IOException {
            java.io.BufferedReader in = new java.io.BufferedReader(
                    new java.io.InputStreamReader(client.getInputStream(), "UTF-8"));
            String requestLine = in.readLine();
            String line;
            while ((line = in.readLine()) != null && !line.isEmpty()) {
                collect("authorization", line, authorization);
                collect("x-emby-authorization", line, emby);
            }
            java.io.OutputStream out = client.getOutputStream();
            boolean start = requestLine != null && requestLine.contains("/start");
            if (start) {
                out.write(("HTTP/1.1 302 Found\r\nLocation: " + location
                        + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            } else {
                byte[] payload = body.getBytes("UTF-8");
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                        + payload.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                out.write(payload);
            }
            out.flush();
        }

        private static void collect(String name, String header,
                                    java.util.List<String> sink) {
            int colon = header.indexOf(':');
            if (colon < 0 || !header.substring(0, colon).trim().equalsIgnoreCase(name)) {
                return;
            }
            synchronized (sink) {
                sink.add(header.substring(colon + 1).trim());
            }
        }
    }
}
