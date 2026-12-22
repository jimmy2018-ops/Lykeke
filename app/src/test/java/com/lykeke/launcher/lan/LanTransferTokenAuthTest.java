package com.lykeke.launcher.lan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

/**
 *
 * <p>覆盖派单 A3 的 curl 矩阵在 JVM 上的等价版本：
 * 缺口令 403 / 错口令 403 / 少斜杠 302 / 有效口令下四条路由 200 /
 * <b>缺口令调 delete 后文件仍在</b>（这一条是整轮最要紧的断言）/
 * 停服重启口令变化 / 403 页面不回显任何口令或路径。
 *
 * <p>与 {@link LanTransferServerTest} 分开成两个类：那个类验「路由本身还对」，
 * 这个类验「有没有口令这道门」，两者改一个不该让另一个跟着红一片。
 */
public class LanTransferTokenAuthTest {

    private static final String UTF8 = "UTF-8";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private LanTransferServer server;
    private LanTestClient client;
    private int port;
    private String token;

    @Before
    public void setUp() throws IOException {
        startServer();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    // ---------------- 门：该拦的拦住 ----------------

    /** 没有任何前缀的根路径一律 403——不是 404，也不是「顺手给个上传页」。 */
    @Test
    public void bareRootIsForbidden() throws IOException {
        String response = client.request("GET", "/", null, null);
        assertTrue("GET / 必须 403：" + firstLine(response), response.startsWith("HTTP/1.1 403"));
        assertFalse("403 不许把上传页漏出去", response.contains("multipart/form-data"));
    }

    @Test
    public void wrongTokenIsForbidden() throws IOException {
        String wrong = shift(token);
        for (String route : new String[]{"/", "/list", "/upload", "/download?name=a.bin",
                "/delete?name=a.bin"}) {
            String response = client.request("GET", "/t/" + wrong + route, null, null);
            assertTrue("错口令 " + route + " 必须 403：" + firstLine(response),
                    response.startsWith("HTTP/1.1 403"));
        }
    }

    /**
     * 缺口令时调 delete：403 且<b>文件仍在</b>。
     *
     * <p>这是本轮存在的理由。只回 403 但已经删了文件，等于什么都没修。
     */
    @Test
    public void deleteWithoutTokenKeepsTheFile() throws IOException {
        File file = folder.newFile("precious.bin");
        LanTestClient.writeBytes(file, "keep-me".getBytes(UTF8));

        String response = client.request("POST", "/delete?name=precious.bin", null, null);
        assertTrue("无口令删除必须 403：" + firstLine(response), response.startsWith("HTTP/1.1 403"));
        assertTrue("文件必须原样还在", file.isFile());
        assertEquals("keep-me", new String(readAll(file), UTF8));

        String wrong = client.request("POST", "/t/" + shift(token) + "/delete?name=precious.bin",
                null, null);
        assertTrue("错口令删除也必须 403", wrong.startsWith("HTTP/1.1 403"));
        assertTrue("错口令同样不许碰文件", file.isFile());
    }

    /** 缺口令时调 download：403 且不返回文件字节。 */
    @Test
    public void downloadWithoutTokenDoesNotLeakBytes() throws IOException {
        File file = folder.newFile("secret.bin");
        LanTestClient.writeBytes(file, "top-secret-body".getBytes(UTF8));

        byte[] response = client.requestBytes("GET", "/download?name=secret.bin", null, null);
        String head = new String(LanTestClient.headBytesOf(response), UTF8);
        assertTrue("无口令下载必须 403：" + head, head.startsWith("HTTP/1.1 403"));
        String body = new String(LanTestClient.bodyBytesOf(response), UTF8);
        assertFalse("正文里一个字节都不许出现", body.contains("top-secret-body"));
    }

    /**
     * 403 页面不许回显收到的路径，也不许出现口令。
     *
     * <p>把试错反馈写回页面，等于替猜口令的人省一轮。
     */
    @Test
    public void forbiddenPageEchoesNothingBack() throws IOException {
        String response = client.request("GET", "/t/" + shift(token) + "/download?name=a.bin",
                null, null);
        String body = LanTestClient.bodyOf(response);
        assertFalse("不许回显路径", body.contains("/t/"));
        assertFalse("不许回显口令", body.contains(token) || body.contains(shift(token)));
        assertFalse("不许回显文件名", body.contains("a.bin"));
        assertTrue("要给一句人话", body.contains("二维码"));
    }

    // ---------------- 门：该放的放过 ----------------

    /** 前缀对但少了结尾斜杠：302 到带斜杠的地址，Location 是相对路径。 */
    @Test
    public void missingTrailingSlashRedirects() throws IOException {
        String response = client.request("GET", "/t/" + token, null, null);
        assertTrue("必须 302：" + firstLine(response), response.startsWith("HTTP/1.1 302"));
        String head = response.substring(0, response.indexOf("\r\n\r\n") + 4);
        assertTrue("Location 必须补上结尾斜杠", head.contains("Location: /t/" + token + "/\r\n"));
    }

    @Test
    public void validTokenServesUploadPage() throws IOException {
        String response = client.request("GET", "/t/" + token + "/", null, null);
        assertTrue(response.startsWith("HTTP/1.1 200"));
        assertTrue(LanTestClient.bodyOf(response).contains("multipart/form-data"));
    }

    /** 有效口令下四条路由全通：上传 200 且落盘、清单可见、下载 200 内容一致、删除 200 文件消失。 */
    @Test
    public void validTokenAllowsTheWholeRoundTrip() throws IOException {
        byte[] content = "round-trip".getBytes(UTF8);
        String boundary = "----token";
        String upload = client.request("POST", "/t/" + token + "/upload",
                "multipart/form-data; boundary=" + boundary,
                LanTestClient.multipart(boundary, "trip.bin", content));
        assertTrue(upload.startsWith("HTTP/1.1 200"));
        File saved = new File(folder.getRoot(), "trip.bin");
        assertTrue("上传必须真落盘", saved.isFile());

        String list = client.request("GET", "/t/" + token + "/list", null, null);
        assertTrue(LanTestClient.bodyOf(list).contains("trip.bin"));

        byte[] download = client.requestBytes("GET", "/t/" + token + "/download?name=trip.bin",
                null, null);
        assertTrue(new String(LanTestClient.headBytesOf(download), UTF8)
                .startsWith("HTTP/1.1 200"));
        assertEquals("下载内容必须与上传一致",
                new String(content, UTF8),
                new String(LanTestClient.bodyBytesOf(download), UTF8));

        String delete = client.request("POST", "/t/" + token + "/delete?name=trip.bin", null, null);
        assertTrue(delete.startsWith("HTTP/1.1 200"));
        assertFalse("删除后文件必须消失", saved.exists());
    }

    // ---------------- 口令生命周期 ----------------

    /** 停服再开：口令必须换一把（旧书签失效是有意的）。 */
    @Test
    public void tokenChangesAcrossRestart() throws IOException {
        String first = token;
        String firstUrl = server.listenUrl();
        server.stop();
        assertFalse("停服后 running 为 false", server.isRunning());

        startServer();
        assertNotEquals("重启后口令必须变化", first, token);
        assertNotEquals("重启后地址必须变化", firstUrl, server.listenUrl());
        assertEquals("新口令长度照旧", LanTokenGate.TOKEN_LENGTH, token.length());
    }

    /** 停服后旧口令立即失效：拿旧口令再请求，必须 403。 */
    @Test
    public void stopInvalidatesTheOldToken() throws IOException {
        String oldToken = token;
        int oldPort = port;
        server.stop();
        startServer();

        // 新服务器可能落在别的端口；旧端口上若还有服务，也一定是新口令
        LanTestClient probe = new LanTestClient(port);
        String response = probe.request("GET", "/t/" + oldToken + "/list", null, null);
        assertTrue("旧口令必须失效（端口 " + port + " / 旧端口 " + oldPort + "）",
                response.startsWith("HTTP/1.1 403"));
    }

    // ---------------- 工具 ----------------

    /** 起一台新服务器并从 {@code listenUrl()} 里取出端口与口令。 */
    private void startServer() throws IOException {
        server = new LanTransferServer(folder.getRoot());
        server.start(0, null);
        String url = server.listenUrl();
        port = Integer.parseInt(url.substring(url.indexOf(':', 7) + 1, url.indexOf('/', 7)));
        token = url.substring(url.indexOf("/t/") + 3, url.length() - 1);
        client = new LanTestClient(port);
    }

    /** 造一个「长度相同但确实不同」的口令：把首字符换成字符集里的另一个。 */
    private static String shift(String original) {
        char head = original.charAt(0);
        char other = LanTokenGate.ALPHABET.charAt(
                (LanTokenGate.ALPHABET.indexOf(head) + 1) % LanTokenGate.ALPHABET.length());
        return other + original.substring(1);
    }

    private static byte[] readAll(File file) throws IOException {
        return java.nio.file.Files.readAllBytes(file.toPath());
    }

    private static String firstLine(String response) {
        int end = response.indexOf("\r\n");
        return end < 0 ? response : response.substring(0, end);
    }
}
