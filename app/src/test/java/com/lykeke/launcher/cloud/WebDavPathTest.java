package com.lykeke.launcher.cloud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * WebDAV 路径与地址校验的单测（用户要求的"路径穿越"用例全部在这里）。
 *
 * <p>这块是 {@code cloud} 包唯一的**越权入口**：拼错一段就可能从 {@code /music}
 * 跑到 {@code /}，或者被服务端/中间人带去别的目录。因此全部做成纯函数，逐条钉死。
 */
public class WebDavPathTest {

    // ---------------- 拼接与父目录 ----------------

    @Test
    public void childAppendsUnderDir() {
        assertEquals("/music/a.mp3", WebDavPath.child("/music", "a.mp3"));
        assertEquals("/a.mp3", WebDavPath.child("/", "a.mp3"));
        assertEquals("/a/b/c.mp3", WebDavPath.child("/a/b", "c.mp3"));
    }

    @Test
    public void childRejectsNamesWithSeparator() {
        assertNull("条目名里不许出现斜杠（否则等于让服务端自己拼路径）",
                WebDavPath.child("/music", "../etc/passwd"));
        assertNull(WebDavPath.child("/music", "a/b"));
        assertNull(WebDavPath.child("/music", ".."));
        assertNull(WebDavPath.child("/music", "."));
        assertNull(WebDavPath.child("/music", ""));
        assertNull(WebDavPath.child("/music", null));
    }

    @Test
    public void parentWalksUpAndStopsAtRoot() {
        assertEquals("/music", WebDavPath.parent("/music/rock"));
        assertEquals("/", WebDavPath.parent("/music"));
        assertEquals("/", WebDavPath.parent("/"));
    }

    // ---------------- 规范化 ----------------

    @Test
    public void normalizeCollapsesSeparatorsAndDots() {
        assertEquals("/a/b", WebDavPath.normalize("/a//b/"));
        assertEquals("/a/b", WebDavPath.normalize("/a/./b"));
        assertEquals("/", WebDavPath.normalize(""));
        assertEquals("/", WebDavPath.normalize(null));
        assertEquals("/a", WebDavPath.normalize("a"));
    }

    @Test
    public void normalizeResolvesDotDotWithinRoot() {
        assertEquals("/b", WebDavPath.normalize("/a/../b"));
        assertEquals("/b", WebDavPath.normalize("/a/../../b"));
    }

    @Test
    public void normalizeDropsDotDotAboveRoot() {
        // RFC 3986 口径：绝对路径上越过根的 .. 直接丢弃，不报错。
        // 真正的越权守卫是 isInside，不是这里。
        assertEquals("/", WebDavPath.normalize("/a/../.."));
        assertEquals("/etc/passwd", WebDavPath.normalize("../../etc/passwd"));
    }

    // ---------------- 越权守卫（关键） ----------------

    @Test
    public void isInsideAcceptsDescendants() {
        assertTrue(WebDavPath.isInside("/music", "/music/rock/a.mp3"));
        assertTrue("根目录自身算在根里", WebDavPath.isInside("/music", "/music"));
        assertTrue("根配成 / 时一切都在里面", WebDavPath.isInside("/", "/anything"));
    }

    @Test
    public void isInsideRejectsSiblingWithSharedPrefix() {
        assertFalse("前缀相同但不是子目录：/musicrock 不在 /music 里",
                WebDavPath.isInside("/music", "/musicrock/a.mp3"));
        assertFalse(WebDavPath.isInside("/music", "/other/a.mp3"));
        assertFalse(WebDavPath.isInside("/music", "/"));
    }

    @Test
    public void isInsideRejectsOnBadInput() {
        assertFalse(WebDavPath.isInside(null, "/a"));
        assertFalse(WebDavPath.isInside("/a", null));
    }

    // ---------------- PROPFIND 请求路径 ----------------

    @Test
    public void propfindHrefGetsTrailingSlash() {
        assertEquals("/music/", WebDavPath.propfindHref("/music"));
        assertEquals("/", WebDavPath.propfindHref("/"));
        assertEquals("/a/b/", WebDavPath.propfindHref("/a/b"));
    }

    // ---------------- href 还原 ----------------

    @Test
    public void fromHrefHandlesAbsoluteUrl() {
        assertEquals("/music/a.mp3",
                WebDavPath.fromHref("https://nas.local:5006/dav/music/a.mp3", "/dav"));
    }

    @Test
    public void fromHrefHandlesAbsolutePath() {
        assertEquals("/music/a.mp3", WebDavPath.fromHref("/dav/music/a.mp3", "/dav"));
    }

    @Test
    public void fromHrefDecodesPercentEncoding() {
        assertEquals("/music/周杰伦.mp3",
                WebDavPath.fromHref("/dav/music/%E5%91%A8%E6%9D%B0%E4%BC%A6.mp3", "/dav"));
        assertEquals("/a b.mp3", WebDavPath.fromHref("/dav/a%20b.mp3", "/dav"));
    }

    @Test
    public void fromHrefKeepsPlusLiteral() {
        // 文件名里的 + 是字面量，不是空格（URLDecoder 会解错，所以本类自己解）
        assertEquals("/a+b.mp3", WebDavPath.fromHref("/dav/a+b.mp3", "/dav"));
    }

    @Test
    public void fromHrefStripsQueryAndFragment() {
        assertEquals("/a.mp3", WebDavPath.fromHref("/dav/a.mp3?token=1", "/dav"));
        assertEquals("/a.mp3", WebDavPath.fromHref("/dav/a.mp3#frag", "/dav"));
    }

    @Test
    public void fromHrefWithoutBaseKeepsFullPath() {
        assertEquals("/music/a.mp3", WebDavPath.fromHref("/music/a.mp3", ""));
        assertEquals("/music/a.mp3", WebDavPath.fromHref("/music/a.mp3", null));
    }

    @Test
    public void fromHrefRejectsGarbage() {
        assertNull(WebDavPath.fromHref(null, "/dav"));
        assertNull(WebDavPath.fromHref("", "/dav"));
    }

    // ---------------- 显示名 ----------------

    @Test
    public void nameOfReturnsLastSegment() {
        assertEquals("a.mp3", WebDavPath.nameOf("/music/rock/a.mp3"));
        assertEquals("/", WebDavPath.nameOf("/"));
    }

    @Test
    public void isRootRecognizesRoot() {
        assertTrue(WebDavPath.isRoot("/"));
        assertTrue(WebDavPath.isRoot(""));
        assertFalse(WebDavPath.isRoot("/music"));
    }
}
