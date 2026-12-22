package com.lykeke.launcher.lan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.Charset;

/**
 *
 * <p>守的是「头必须与文件内容一一对应」：{@code Content-Length} 差一个字节，
 * 浏览器就会把文件截断或一直等到超时；{@code Content-Disposition} 写错，
 * 中文名到手机上就是乱码或被浏览器改名成 {@code download}。
 *
 * <p>另外守一条硬约束：本方法<b>只出头</b>。一旦有人把正文也塞进来，
 * 老车机读几百 MB 的文件就会直接 OOM——那是本轮最不能出现的回归。
 */
public class HttpResponderTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    @Test
    public void downloadHeadCarriesBinaryTypeAndExactLength() {
        String head = head(HttpResponder.downloadHead("song.mp3", 4096));
        assertTrue(head.startsWith("HTTP/1.1 200 OK"));
        assertTrue("下载一律按二进制流，浏览器才会落盘而不是内联渲染",
                head.contains("Content-Type: application/octet-stream"));
        assertTrue("长度必须与文件实际字节数一致", head.contains("Content-Length: 4096"));
    }

    @Test
    public void downloadHeadUsesAttachmentDisposition() {
        String head = head(HttpResponder.downloadHead("song.mp3", 1));
        assertTrue("attachment 才会触发下载而不是在浏览器里打开",
                head.contains("Content-Disposition: attachment;"));
        assertTrue("文件名走 RFC 5987 的 filename* 形式",
                head.contains("filename*=UTF-8''song.mp3"));
    }

    @Test
    public void downloadHeadPercentEncodesChineseNames() {
        String head = head(HttpResponder.downloadHead("车载音乐.mp3", 1));
        // 「车载音乐」的 UTF-8 字节是 E8 BD A6 E8 BD BD E9 9F B3 E4 B9 90
        assertTrue("中文名必须按 UTF-8 字节做百分号编码，不许乱码也不许截断",
                head.contains("filename*=UTF-8''%E8%BD%A6%E8%BD%BD%E9%9F%B3%E4%B9%90.mp3"));
        assertFalse("头部只能出现 ASCII，不能直接塞原始中文",
                head.contains("车载音乐"));
    }

    @Test
    public void downloadHeadEncodesReservedCharacters() {
        String head = head(HttpResponder.downloadHead("a b?c*d'e%.txt", 1));
        // RFC 5987 的 attr-char 只有字母数字与 !#$&+-.^_`|~，其余一律 %XX
        assertTrue("空格、?、*、'、% 都必须编码，否则头部语法会被这些字符破坏",
                head.contains("filename*=UTF-8''a%20b%3Fc%2Ad%27e%25.txt"));
    }

    @Test
    public void downloadHeadKeepsUnreservedCharacters() {
        String head = head(HttpResponder.downloadHead("A-z_0.9~.mp3", 1));
        assertTrue("attr-char 里的安全字符不许被编码，否则名字不可读",
                head.contains("filename*=UTF-8''A-z_0.9~.mp3"));
    }

    @Test
    public void negativeLengthIsTreatedAsZero() {
        String head = head(HttpResponder.downloadHead("empty.bin", -1));
        assertTrue("长度非法按 0 出，宁可空文件也不许发一个负数给客户端",
                head.contains("Content-Length: 0"));
    }

    @Test
    public void nullOrBlankNameFallsBackToDownload() {
        assertTrue(head(HttpResponder.downloadHead(null, 1))
                .contains("filename*=UTF-8''download"));
        assertTrue(head(HttpResponder.downloadHead("   ", 1))
                .contains("filename*=UTF-8''download"));
    }

    @Test
    public void downloadHeadHasNoBody() {
        byte[] raw = HttpResponder.downloadHead("song.mp3", 4096);
        String text = new String(raw, UTF8);
        assertTrue("必须以空行结束头部，正文由服务器流式写出", text.endsWith("\r\n\r\n"));
        assertEquals("只出头：任何正文都不许在这里出现（老车机内存上限 80MB）",
                text.indexOf("\r\n\r\n") + 4, raw.length);
    }

    // ---------------- 上传页：下载 / 删除两个动作 ----------------

    @Test
    public void uploadPageOffersDownloadAndDelete() {
        String page = HttpResponder.uploadPage();
        assertTrue("清单每条要有下载动作", page.contains("download?name="));
        assertTrue("清单每条要有删除动作", page.contains("delete?name="));
        assertTrue("删除必须是 POST，GET 会被浏览器预取误删",
                page.contains("{method:'POST'}"));
        assertTrue("名字必须经 encodeURIComponent，否则中文与空格会把路径拼坏",
                page.contains("encodeURIComponent"));
    }

    @Test
    public void uploadPageKeepsUploadFormAndList() {
        String page = HttpResponder.uploadPage();
        assertTrue("既有上传表单一个字不许丢", page.contains("enctype='multipart/form-data'"));
        assertTrue(page.contains("action='upload'"));
        assertTrue(page.contains("fetch('list')"));
        assertTrue("页面仍是 UTF-8 中文", page.contains("<meta charset='utf-8'>"));
    }

    /**
     *
     * <p>页面开在 {@code /t/<token>/} 下，相对路径会被浏览器按当前目录解析、自动带口令；
     * 一旦有人手写 {@code '/list'} 这种绝对路径，口令前缀当场丢掉、整页 403。
     * 这条断言比「写对了」更重要的是拦住「又有人去拼绝对路径」。
     */
    @Test
    public void uploadPageUsesRelativePathsOnly() {
        String page = HttpResponder.uploadPage();
        String[] absolute = {"'/list'", "'/upload'", "'/download?name='", "'/delete?name='",
                "action='/upload'", "href='/", "fetch('/"};
        for (String bad : absolute) {
            assertFalse("页面里不许出现绝对路径 " + bad + "（会丢掉口令前缀）",
                    page.contains(bad));
        }
    }

    /**
     * 403 页：一句人话 + 去向说明，<b>不回显收到的路径、不含任何口令参数</b>。
     *
     * <p>把试错的路径或口令写回页面，等于给正在猜口令的人一份进度反馈。
     */
    @Test
    public void forbiddenPageLeaksNoPathAndNoToken() {
        byte[] raw = HttpResponder.forbiddenPage();
        String page = new String(raw, UTF8);
        assertTrue("必须是 403", page.startsWith("HTTP/1.1 403 Forbidden"));
        assertTrue("要给一句人话说明该怎么办", page.contains("二维码"));
        assertFalse("不许把口令参数写进页面", page.contains("token="));
        assertFalse("不许回显收到的路径", page.contains("/t/"));
    }

    /** 302：只给 Location 相对路径，正文为空；车机 IP 会变，服务端不在这里再算一次自己是谁。 */
    @Test
    public void redirectCarriesRelativeLocationAndNoBody() {
        String head = head(HttpResponder.redirect("/t/abcd2345/"));
        assertTrue(head.startsWith("HTTP/1.1 302 Found"));
        assertTrue(head.contains("Location: /t/abcd2345/\r\n"));
        assertTrue(head.contains("Content-Length: 0"));
        assertTrue(head.endsWith("\r\n\r\n"));
    }

    // ---------------- 既有公有成员行为不变 ----------------

    @Test
    public void jsonAndErrorJsonKeepTheirShape() {
        String ok = head(HttpResponder.json("{\"ok\":true}"));
        assertTrue(ok.startsWith("HTTP/1.1 200 OK"));
        assertTrue(ok.contains("Content-Type: application/json; charset=utf-8"));

        String notFound = head(HttpResponder.json(404, HttpResponder.errorJson(null)));
        assertTrue(notFound.startsWith("HTTP/1.1 404 Not Found"));
        assertTrue("reason 为 null 时回落成「未知错误」，不许出现 null 字面量",
                notFound.contains("\"reason\":\"") && !notFound.contains("\"reason\":null"));
    }

    @Test
    public void htmlContentLengthCountsUtf8Bytes() {
        String page = new String(HttpResponder.html("中文页面"), UTF8);
        int declared = Integer.parseInt(page.replaceAll("(?s).*Content-Length: (\\d+).*", "$1"));
        assertEquals("中文按字节算长度，否则页面会被截断", "中文页面".getBytes(UTF8).length, declared);
    }

    /** 取响应文本（头 + 可能的空正文）。 */
    private static String head(byte[] raw) {
        return new String(raw, UTF8);
    }
}
