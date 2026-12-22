package com.lykeke.launcher.cloud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * WebDAV 地址校验、认证头与 XML 解析的单测。
 *
 * <p>覆盖三类硬安全问题：①只允许 http(s) ②换主机丢凭证 ③XXE 不读本机文件。
 */
public class WebDavSecurityTest {

    // ---------------- 地址校验 ----------------

    @Test
    public void httpsIsAccepted() {
        assertEquals("https://nas.local:5006/dav",
                WebDavAuth.normalizeBaseUrl("https://nas.local:5006/dav/", false));
        assertEquals("https://nas.local",
                WebDavAuth.normalizeBaseUrl("https://nas.local", false));
    }

    @Test
    public void plainHttpRequiresExplicitOptIn() {
        assertNull("默认不许明文 http（Basic 认证会裸奔）",
                WebDavAuth.normalizeBaseUrl("http://nas.local/dav", false));
        assertEquals("http://nas.local/dav",
                WebDavAuth.normalizeBaseUrl("http://nas.local/dav", true));
    }

    @Test
    public void dangerousSchemesAreRejected() {
        String[] bad = {
                "file:///etc/passwd", "content://media/external/audio",
                "javascript:alert(1)", "data:text/html,<script>",
                "ftp://nas/a", "nas.local/dav", "//nas.local/dav"
        };
        for (String url : bad) {
            assertNull("必须拒绝：" + url, WebDavAuth.normalizeBaseUrl(url, true));
        }
    }

    @Test
    public void userInfoInUrlIsRejected() {
        // 地址里塞 user:pass@ 的写法一律拒绝：凭证只走 Authorization 头
        assertNull(WebDavAuth.normalizeBaseUrl("https://user:pwd@nas.local/dav", false));
    }

    @Test
    public void emptyOrHostlessIsRejected() {
        assertNull(WebDavAuth.normalizeBaseUrl("", false));
        assertNull(WebDavAuth.normalizeBaseUrl(null, false));
        assertNull(WebDavAuth.normalizeBaseUrl("https:///dav", false));
        assertNull(WebDavAuth.normalizeBaseUrl("https://", false));
    }

    // ---------------- 同源判定（换主机丢凭证的判据） ----------------

    @Test
    public void sameOriginDetectsHostChange() {
        assertTrue(WebDavAuth.sameOrigin("https://nas/dav/a", "https://nas/other/b"));
        assertFalse("换主机必须判为跨源，认证头要丢",
                WebDavAuth.sameOrigin("https://nas/a", "https://evil/a"));
    }

    @Test
    public void sameOriginDetectsSchemeChange() {
        assertFalse("http → https 也是跨源（端口/协议变了）",
                WebDavAuth.sameOrigin("http://nas/a", "https://nas/a"));
    }

    @Test
    public void sameOriginDetectsPortChange() {
        assertFalse(WebDavAuth.sameOrigin("https://nas:5006/a", "https://nas:443/a"));
    }

    @Test
    public void sameOriginHandlesBadInput() {
        assertFalse(WebDavAuth.sameOrigin(null, "https://nas/a"));
        assertFalse(WebDavAuth.sameOrigin("not-a-url", "https://nas/a"));
    }

    // ---------------- Basic 认证头 ----------------

    @Test
    public void basicHeaderEncodesUserAndPassword() {
        // base64("alice:s3cr3t") = YWxpY2U6czNjcjN0
        assertEquals("Basic YWxpY2U6czNjcjN0",
                WebDavAuth.basicHeader("alice", "s3cr3t".toCharArray()));
    }

    @Test
    public void basicHeaderNeedsBothParts() {
        assertNull("匿名（没用户名）不带头", WebDavAuth.basicHeader("", "x".toCharArray()));
        assertNull("没密码不带头", WebDavAuth.basicHeader("alice", null));
        assertNull(WebDavAuth.basicHeader("alice", new char[0]));
        assertNull(WebDavAuth.basicHeader(null, "x".toCharArray()));
    }

    @Test
    public void basicHeaderHandlesChinesePassword() {
        String header = WebDavAuth.basicHeader("user", "密码".toCharArray());
        assertTrue(header != null && header.startsWith("Basic "));
        // 解回来应当是 "user:密码"
        String decoded = new String(Base64Codec.decode(header.substring(6)),
                java.nio.charset.Charset.forName("UTF-8"));
        assertEquals("user:密码", decoded);
    }

    // ---------------- 请求地址拼接 ----------------

    @Test
    public void urlEncodesPathSegments() {
        assertEquals("https://nas/dav/music/%E5%91%A8%E6%9D%B0%E4%BC%A6.mp3",
                WebDavAuth.url("https://nas/dav", "/music/周杰伦.mp3"));
        assertEquals("https://nas/dav/a%20b.mp3",
                WebDavAuth.url("https://nas/dav", "/a b.mp3"));
    }

    @Test
    public void urlKeepsSlashSeparators() {
        assertEquals("https://nas/dav/music/rock/a.mp3",
                WebDavAuth.url("https://nas/dav", "/music/rock/a.mp3"));
        assertEquals("https://nas/dav/", WebDavAuth.url("https://nas/dav", "/"));
    }

    @Test
    public void urlRejectsBadInput() {
        assertNull(WebDavAuth.url(null, "/a"));
        assertNull(WebDavAuth.url("", "/a"));
    }

    // ---------------- PROPFIND 解析 ----------------

    private static String multistatus() {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<D:multistatus xmlns:D=\"DAV:\">"
                + "<D:response>"
                + "<D:href>/dav/music/</D:href>"
                + "<D:propstat><D:prop>"
                + "<D:resourcetype><D:collection/></D:resourcetype>"
                + "<D:getlastmodified>Sun, 06 Nov 1994 08:49:37 GMT</D:getlastmodified>"
                + "</D:prop></D:propstat></D:response>"
                + "<D:response>"
                + "<D:href>/dav/music/a.mp3</D:href>"
                + "<D:propstat><D:prop>"
                + "<D:resourcetype/>"
                + "<D:getcontentlength>5242880</D:getcontentlength>"
                + "</D:prop></D:propstat></D:response>"
                + "</D:multistatus>";
    }

    @Test
    public void parsesDirectoryAndFile() {
        java.util.List<WebDavPropfind.Item> items = WebDavPropfind.parse(multistatus(), 0);
        assertEquals(2, items.size());
        assertTrue("collection 必须判为目录", items.get(0).collection);
        assertFalse(items.get(1).collection);
        assertEquals("/dav/music/a.mp3", items.get(1).href);
        assertEquals(5242880L, items.get(1).contentLength);
    }

    @Test
    public void parsesHttpDate() {
        java.util.List<WebDavPropfind.Item> items = WebDavPropfind.parse(multistatus(), 0);
        assertEquals(784111777000L, items.get(0).lastModifiedMs);
    }

    @Test
    public void honoursItemLimit() {
        java.util.List<WebDavPropfind.Item> items = WebDavPropfind.parse(multistatus(), 1);
        assertEquals(1, items.size());
    }

    @Test
    public void emptyOrBrokenXmlGivesEmptyList() {
        assertTrue(WebDavPropfind.parse(null, 0).isEmpty());
        assertTrue(WebDavPropfind.parse("", 0).isEmpty());
        assertTrue(WebDavPropfind.parse("not xml at all", 0).isEmpty());
        assertTrue(WebDavPropfind.parse("<D:multistatus", 0).isEmpty());
    }

    @Test
    public void lowercaseNamespacePrefixAlsoWorks() {
        // AList 用小写 d、rclone 用大写 D，两种都必须认
        String xml = "<d:multistatus xmlns:d=\"DAV:\"><d:response>"
                + "<d:href>/dav/a.mp3</d:href></d:response></d:multistatus>";
        assertEquals(1, WebDavPropfind.parse(xml, 0).size());
    }

    @Test
    public void noNamespaceAlsoWorks() {
        String xml = "<multistatus><response><href>/a.mp3</href></response></multistatus>";
        assertEquals(1, WebDavPropfind.parse(xml, 0).size());
    }

    // ---------------- XXE：结构性免疫 ----------------

    @Test
    public void externalEntityIsNotExpanded() {
        String xxe = "<?xml version=\"1.0\"?>"
                + "<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>"
                + "<D:multistatus xmlns:D=\"DAV:\"><D:response>"
                + "<D:href>/dav/&xxe;.mp3</D:href>"
                + "</D:response></D:multistatus>";
        java.util.List<WebDavPropfind.Item> items = WebDavPropfind.parse(xxe, 0);
        assertEquals(1, items.size());
        String href = items.get(0).href;
        assertFalse("绝不能把本机文件内容读进来", href.contains("root:"));
        assertFalse(href.contains("/bin/"));
        // 实体没被展开，原样留着字面量——这正是"不实现实体展开"的证明
        assertTrue("未定义的实体应原样保留：" + href, href.contains("xxe"));
    }

    @Test
    public void predefinedEntitiesAreDecoded() {
        String xml = "<multistatus><response>"
                + "<href>/a&amp;b.mp3</href></response></multistatus>";
        java.util.List<WebDavPropfind.Item> items = WebDavPropfind.parse(xml, 0);
        assertEquals("/a&b.mp3", items.get(0).href);
    }

    @Test
    public void numericCharReferenceIsDecoded() {
        String xml = "<multistatus><response>"
                + "<href>/a&#46;mp3</href></response></multistatus>";
        java.util.List<WebDavPropfind.Item> items = WebDavPropfind.parse(xml, 0);
        assertEquals("/a.mp3", items.get(0).href);
    }

    @Test
    public void commentsAreSkipped() {
        String xml = "<multistatus><!-- <response><href>/fake.mp3</href></response> -->"
                + "<response><href>/real.mp3</href></response></multistatus>";
        java.util.List<WebDavPropfind.Item> items = WebDavPropfind.parse(xml, 0);
        assertEquals(1, items.size());
        assertEquals("/real.mp3", items.get(0).href);
    }
}
