package com.lykeke.launcher.lan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 局域网服务器单测：真起 {@link java.net.ServerSocket}（端口 0 由系统分配），
 * 真连 127.0.0.1 发请求，真写临时目录。这样路由、HTTP 解析、落盘是一条链验完的，
 * 而不是各写各的假替身。
 *
 * <p>不依赖任何 Android 桩：收件目录注入 {@link TemporaryFolder}，与 SD 卡解耦。
 *
 * {@code /t/<token>/...}，口令从 {@code listenUrl()} 里取（测试侧不自己造）。
 * 缺口令 / 错口令 / 补斜杠那一批断言在 {@link LanTransferTokenAuthTest}。
 */
public class LanTransferServerTest {

    private static final String UTF8 = "UTF-8";

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private LanTransferServer server;
    private LanTestClient client;
    private int port;
    /** 本次会话口令，从 {@code listenUrl()} 里取；测试侧不自己造口令。 */
    private String token;
    private RecordingListener events;

    @Before
    public void setUp() throws IOException {
        events = new RecordingListener();
        server = new LanTransferServer(folder.getRoot());
        server.start(0, events);
        String url = server.listenUrl();
        port = Integer.parseInt(url.substring(url.indexOf(':', 7) + 1, url.indexOf('/', 7)));
        token = url.substring(url.indexOf("/t/") + 3, url.length() - 1);
        client = new LanTestClient(port);
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    public void listensOnAssignedPort() {
        assertTrue(server.isRunning());
        assertTrue(server.listenUrl().startsWith("http://"));
        assertTrue(port > 0);
        assertTrue(events.errors.isEmpty());
    }

    /**
     *
     * <p>结尾那根斜杠是页内相对路径的解析基准，少了它整页按钮全 403。
     * 口令本身的字符集 / 长度 / 常量时间比较由 {@link LanTokenGateTest} 逐条钉死。
     */
    @Test
    public void listenUrlCarriesTokenPrefixAndEndsWithSlash() {
        String url = server.listenUrl();
        assertTrue("地址必须带 /t/<token>/ 前缀：" + url, url.contains("/t/" + token + "/"));
        assertTrue("地址必须以斜杠结尾（相对路径的解析基准）", url.endsWith("/"));
        assertEquals("口令长度固定 8 位", LanTokenGate.TOKEN_LENGTH, token.length());
    }

    @Test
    public void servesUploadPageUnderTheTokenPrefix() throws IOException {
        String response = client.request("GET", auth("/"), null, null);
        assertTrue(response.startsWith("HTTP/1.1 200"));
        String body = LanTestClient.bodyOf(response);
        assertTrue(body.contains("multipart/form-data"));
        assertTrue(body.contains("upload"));
        assertTrue(body.contains("list"));
        assertTrue(response.contains("charset=utf-8"));
    }

    @Test
    public void listsEmptyDirectoryAsJson() throws IOException {
        String body = LanTestClient.bodyOf(client.request("GET", auth("/list"), null, null));
        assertTrue(body.contains("\"ok\":true"));
        assertTrue(body.contains("\"received\":0"));
    }

    @Test
    public void receivesMultipartFileAndPersistsIt() throws IOException {
        byte[] content = "hello-car-unit".getBytes(UTF8);
        String boundary = "----lynkco-test";
        String response = client.request("POST", auth("/upload"),
                "multipart/form-data; boundary=" + boundary,
                LanTestClient.multipart(boundary, "song.mp3", content));

        assertTrue(response.startsWith("HTTP/1.1 200"));
        assertTrue(LanTestClient.bodyOf(response).contains("\"ok\":true"));

        File saved = new File(folder.getRoot(), "song.mp3");
        assertTrue(saved.isFile());
        assertEquals(content.length, saved.length());
        assertEquals(1, server.receivedCount());
        assertEquals(1, events.received.size());
        assertEquals("song.mp3", events.received.get(0));
        assertEquals("song.mp3", server.receivedFiles().get(0).name);
    }

    @Test
    public void receivesRawOctetStream() throws IOException {
        byte[] content = "raw-payload".getBytes(UTF8);
        String response = client.request("POST", auth("/upload?name=raw.bin"),
                "application/octet-stream", content);
        assertTrue(response.startsWith("HTTP/1.1 200"));
        File saved = new File(folder.getRoot(), "raw.bin");
        assertTrue(saved.isFile());
        assertEquals(content.length, saved.length());
    }

    @Test
    public void keepsBothFilesWhenNameRepeats() throws IOException {
        String boundary = "----dup";
        client.request("POST", auth("/upload"), "multipart/form-data; boundary=" + boundary,
                LanTestClient.multipart(boundary, "same.bin", "one".getBytes(UTF8)));
        client.request("POST", auth("/upload"), "multipart/form-data; boundary=" + boundary,
                LanTestClient.multipart(boundary, "same.bin", "two-two".getBytes(UTF8)));
        assertEquals(2, server.receivedCount());
    }

    @Test
    public void ignoresTemporaryPartFilesInListing() throws IOException {
        assertTrue(new File(folder.getRoot(), "half.part").createNewFile());
        assertEquals(0, server.receivedCount());
        assertFalse(LanTestClient.bodyOf(client.request("GET", auth("/list"), null, null))
                .contains("half.part"));
    }

    @Test
    public void returns404ForUnknownPathUnderValidToken() throws IOException {
        assertTrue("有效口令下的未知路径仍是 404",
                client.request("GET", auth("/nope"), null, null).startsWith("HTTP/1.1 404"));
    }

    @Test
    public void returns400WhenNoFileSubmitted() throws IOException {
        String response = client.request("POST", auth("/upload"),
                "multipart/form-data; boundary=x", LanTestClient.multipartFieldsOnly("x"));
        assertTrue(response.startsWith("HTTP/1.1 400"));
        assertTrue(LanTestClient.bodyOf(response).contains("\"ok\":false"));
    }

    @Test
    public void stopReleasesServer() {
        server.stop();
        assertFalse(server.isRunning());
    }

    @Test
    public void reportsErrorWhenPortAlreadyUsed() throws IOException {
        RecordingListener second = new RecordingListener();
        LanTransferServer other = new LanTransferServer(folder.getRoot());
        try {
            other.start(port, second);
            fail("同一端口重复监听必须失败");
        } catch (IOException expected) {
            assertFalse(second.errors.isEmpty());
        } finally {
            other.stop();
        }
    }

    @Test
    public void reportsErrorWhenStorageIsNotADirectory() throws IOException {
        File notADir = folder.newFile("blocked");
        RecordingListener failing = new RecordingListener();
        LanTransferServer broken = new LanTransferServer(notADir);
        try {
            broken.start(0, failing);
            fail("存储不可写时必须失败");
        } catch (IOException expected) {
            assertFalse(failing.errors.isEmpty());
        } finally {
            broken.stop();
        }
    }

    @Test
    public void sanitizeNameStripsTraversalAndControlChars() {
        assertEquals("passwd", LanFileName.sanitize("../../etc/passwd"));
        assertEquals("evil.bin", LanFileName.sanitize("C:\\tmp\\evil.bin"));
        assertNotNull(LanFileName.sanitize(".."));
        assertEquals("upload.bin", LanFileName.sanitize("   "));
    }

    @Test
    public void uniqueFileNeverOverwritesTheOldOne() throws IOException {
        File first = LanFileName.uniqueFile(folder.getRoot(), "song.mp3");
        assertTrue(first.createNewFile());
        File second = LanFileName.uniqueFile(folder.getRoot(), "song.mp3");
        assertEquals("song(1).mp3", second.getName());
        assertTrue(second.createNewFile());
        assertEquals("song(2).mp3",
                LanFileName.uniqueFile(folder.getRoot(), "song.mp3").getName());
    }


    @Test
    public void routeConstantsMatchTheContract() {
        assertEquals("/download", LanTransferServer.DOWNLOAD_PATH);
        assertEquals("/delete", LanTransferServer.DELETE_PATH);
        assertEquals("既有两条路由一字不改", "/upload", LanTransferServer.UPLOAD_PATH);
        assertEquals("/list", LanTransferServer.LIST_PATH);
    }

    @Test
    public void queryParamParsesTheDownloadName() {
        assertEquals("车载音乐.mp3", LanTransferServer.queryParam(
                "name=%E8%BD%A6%E8%BD%BD%E9%9F%B3%E4%B9%90.mp3", "name"));
        assertEquals("a b.mp3", LanTransferServer.queryParam("x=1&name=a%20b.mp3", "name"));
        assertEquals("../../foo", LanTransferServer.queryParam("name=..%2F..%2Ffoo", "name"));
        assertNull(LanTransferServer.queryParam("other=1", "name"));
        assertNull(LanTransferServer.queryParam(null, "name"));
    }

    @Test
    public void downloadsTheFileByteForByte() throws IOException {
        byte[] content = "id3-bytes-中文".getBytes(UTF8);
        File file = new File(folder.getRoot(), "song.mp3");
        assertTrue(file.createNewFile());
        LanTestClient.writeBytes(file, content);

        byte[] response = client.requestBytes("GET", auth("/download?name=song.mp3"), null, null);
        String head = new String(LanTestClient.headBytesOf(response), UTF8);
        assertTrue(head.startsWith("HTTP/1.1 200"));
        assertTrue(head.contains("Content-Type: application/octet-stream"));
        assertTrue(head.contains("Content-Length: " + content.length));
        assertTrue(head.contains("filename*=UTF-8''song.mp3"));
        assertArrayEquals("下载内容必须与源文件逐字节相同",
                content, LanTestClient.bodyBytesOf(response));
    }

    @Test
    public void downloadPercentDecodesChineseFileName() throws IOException {
        LanTestClient.writeBytes(new File(folder.getRoot(), "歌.mp3"), "abc".getBytes(UTF8));
        String response = client.request("GET", auth("/download?name=%E6%AD%8C.mp3"), null, null);
        assertTrue(response.startsWith("HTTP/1.1 200"));
        assertEquals("abc", LanTestClient.bodyOf(response));
    }

    @Test
    public void downloadRejectsTraversalWithoutTouchingAnything() throws IOException {
        File outside = folder.newFile("secret.txt");
        LanTestClient.writeBytes(outside, "top-secret".getBytes(UTF8));
        File inner = folder.newFolder("sub");
        File innerFile = new File(inner, "inner.txt");
        LanTestClient.writeBytes(innerFile, "inner".getBytes(UTF8));

        String[] attacks = {
                "/download?name=..%2Fsecret.txt", "/download?name=%2Fetc%2Fpasswd",
                "/download?name=..", "/download?name=sub%2Finner.txt",
                "/download?name=", "/download",
        };
        for (String attack : attacks) {
            assertTrue(attack + " 必须 404",
                    client.request("GET", auth(attack), null, null).startsWith("HTTP/1.1 404"));
        }
        assertTrue("被拒绝的请求不许碰任何文件", outside.isFile());
        assertTrue(new File(inner, "inner.txt").isFile());
    }

    @Test
    public void downloadMissingFileIs404() throws IOException {
        assertTrue(client.request("GET", auth("/download?name=nope.bin"), null, null)
                .startsWith("HTTP/1.1 404"));
    }

    @Test
    public void deleteRemovesTheFileAndItDisappearsFromTheList() throws IOException {
        File file = folder.newFile("gone.bin");
        LanTestClient.writeBytes(file, "bye".getBytes(UTF8));
        assertTrue(LanTestClient.bodyOf(client.request("GET", auth("/list"), null, null))
                .contains("gone.bin"));

        String response = client.request("POST", auth("/delete?name=gone.bin"), null, null);
        assertTrue(response.startsWith("HTTP/1.1 200"));
        assertTrue(LanTestClient.bodyOf(response).contains("\"ok\":true"));
        assertFalse("文件必须真的被删掉", file.exists());
        assertFalse("清单里也必须消失",
                LanTestClient.bodyOf(client.request("GET", auth("/list"), null, null))
                        .contains("gone.bin"));
    }

    @Test
    public void deleteRejectsTraversalAndKeepsEveryFile() throws IOException {
        File outside = folder.newFile("keep.txt");
        LanTestClient.writeBytes(outside, "keep".getBytes(UTF8));
        File inner = folder.newFolder("keepdir");
        File innerFile = new File(inner, "inner.txt");
        LanTestClient.writeBytes(innerFile, "inner".getBytes(UTF8));

        String[] attacks = {
                "/delete?name=..%2Fkeep.txt", "/delete?name=%2Fkeep.txt",
                "/delete?name=..", "/delete?name=keepdir", "/delete?name=",
                "/delete?name=keepdir%2Finner.txt",
        };
        for (String attack : attacks) {
            assertTrue(attack + " 必须 404",
                    client.request("POST", auth(attack), null, null).startsWith("HTTP/1.1 404"));
        }
        assertTrue("目录外的文件必须原样在", outside.isFile());
        assertTrue("收件目录不能删", inner.isDirectory());
        assertTrue("子目录里的文件也不许删", innerFile.isFile());
    }

    @Test
    public void deleteOnlyAcceptsPost() throws IOException {
        File file = folder.newFile("prefetch.bin");
        LanTestClient.writeBytes(file, "x".getBytes(UTF8));
        assertTrue("GET 删除会被浏览器预取误删，必须 404",
                client.request("GET", auth("/delete?name=prefetch.bin"), null, null)
                        .startsWith("HTTP/1.1 404"));
        assertTrue("文件必须还在", file.isFile());
    }

    @Test
    public void deleteRefusesTemporaryPartFiles() throws IOException {
        File part = folder.newFile("ongoing.bin.part");
        assertTrue(client.request("POST", auth("/delete?name=ongoing.bin.part"), null, null)
                .startsWith("HTTP/1.1 404"));
        assertTrue("正在写的临时文件不许删", part.isFile());
    }

    @Test
    public void downloadOfLargeFileStreamsInChunks() throws IOException {
        byte[] content = new byte[200_000];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i % 251);
        }
        LanTestClient.writeBytes(new File(folder.getRoot(), "big.bin"), content);
        byte[] response = client.requestBytes("GET", auth("/download?name=big.bin"), null, null);
        assertArrayEquals("大文件也必须逐字节一致（流式写出不许截断）",
                content, LanTestClient.bodyBytesOf(response));
    }

    // ---------------- 测试工具 ----------------

    /** 把相对路由拼成本次会话的带口令路径：{@code auth("/list")} → {@code /t/<token>/list}。 */
    private String auth(String route) {
        return "/t/" + token + route;
    }

    /** 记录回调的监听器，替代 Mockito，避免额外依赖。 */
    private static final class RecordingListener implements ILanTransferServer.Listener {

        final List<String> received = new ArrayList<String>();
        final List<String> errors = new ArrayList<String>();

        @Override
        public void onStarted(String url) {
        }

        @Override
        public void onFileReceived(String name, long size) {
            received.add(name);
        }

        @Override
        public void onError(String reason) {
            errors.add(reason);
        }

        @Override
        public void onStopped() {
        }
    }

    private static void assertArrayEquals(String message, byte[] expected, byte[] actual) {
        assertEquals(message + "（长度）", expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            if (expected[i] != actual[i]) {
                fail(message + "：第 " + i + " 个字节不同");
            }
        }
    }
}
