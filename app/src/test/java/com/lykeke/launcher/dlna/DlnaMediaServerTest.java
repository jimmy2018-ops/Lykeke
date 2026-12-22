package com.lykeke.launcher.dlna;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.Charset;

/**
 * {@link DlnaMediaServer} 单测：token 路径、{@code Range} 切分、响应头构造。
 * 不碰真实 socket，只测纯静态函数。
 */
public class DlnaMediaServerTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    @Test
    public void tokenPathAndMatch() {
        assertEquals("/media/abc123", DlnaMediaServer.tokenPath("abc123"));
        assertTrue(DlnaMediaServer.isTokenPath("/media/abc123", "abc123"));
    }

    @Test
    public void tokenPathRejectsWrongToken() {
        assertFalse(DlnaMediaServer.isTokenPath("/media/abc123", "wrong"));
        assertFalse(DlnaMediaServer.isTokenPath("/media/abc123", ""));
        assertFalse(DlnaMediaServer.isTokenPath("/media/abc123", null));
        assertFalse(DlnaMediaServer.isTokenPath(null, "abc123"));
    }

    @Test
    public void parseRangeWithoutHeaderReturnsFull() {
        DlnaMediaServer.Range range = DlnaMediaServer.parseRange(null, 1000);
        assertFalse(range.partial);
        assertEquals(0L, range.start);
        assertEquals(999L, range.end);
        assertEquals(1000L, range.length);
    }

    @Test
    public void parseRangeOpenEnded() {
        DlnaMediaServer.Range range = DlnaMediaServer.parseRange("bytes=100-", 1000);
        assertTrue(range.partial);
        assertEquals(100L, range.start);
        assertEquals(999L, range.end);
        assertEquals(900L, range.length);
    }

    @Test
    public void parseRangeClosed() {
        DlnaMediaServer.Range range = DlnaMediaServer.parseRange("bytes=100-199", 1000);
        assertTrue(range.partial);
        assertEquals(100L, range.start);
        assertEquals(199L, range.end);
        assertEquals(100L, range.length);
    }

    @Test
    public void parseRangeSuffix() {
        DlnaMediaServer.Range range = DlnaMediaServer.parseRange("bytes=-100", 1000);
        assertTrue(range.partial);
        assertEquals(900L, range.start);
        assertEquals(999L, range.end);
        assertEquals(100L, range.length);
    }

    @Test
    public void parseRangeClipsEndBeyondSize() {
        DlnaMediaServer.Range range = DlnaMediaServer.parseRange("bytes=100-5000", 1000);
        assertEquals(999L, range.end);
        assertEquals(900L, range.length);
    }

    @Test
    public void parseRangeUnsatisfiableReturnsNull() {
        assertNull(DlnaMediaServer.parseRange("bytes=2000-", 1000));
        assertNull(DlnaMediaServer.parseRange("bytes=100-50", 1000));
        assertNull(DlnaMediaServer.parseRange("bytes=-0", 1000));
    }

    @Test
    public void parseRangeInvalidReturnsNull() {
        assertNull(DlnaMediaServer.parseRange("bytes=abc-", 1000));
    }

    @Test
    public void parseRangeIgnoresUnknownUnit() {
        DlnaMediaServer.Range range = DlnaMediaServer.parseRange("items=0-1", 1000);
        assertFalse(range.partial);
        assertEquals(1000L, range.length);
    }

    @Test
    public void responseHeadContainsContentRangeWhenPresent() {
        byte[] head = DlnaMediaServer.responseHead(206, "audio/mpeg", 100, "bytes 0-99/1000");
        String text = new String(head, UTF8);
        assertTrue(text.startsWith("HTTP/1.1 206 Partial Content\r\n"));
        assertTrue(text.contains("Content-Type: audio/mpeg\r\n"));
        assertTrue(text.contains("Content-Length: 100\r\n"));
        assertTrue(text.contains("Content-Range: bytes 0-99/1000\r\n"));
        assertTrue(text.contains("Accept-Ranges: bytes\r\n"));
        assertTrue(text.endsWith("Connection: close\r\n\r\n"));
    }

    @Test
    public void responseHeadWithoutContentRange() {
        byte[] head = DlnaMediaServer.responseHead(200, "audio/mpeg", 5, null);
        String text = new String(head, UTF8);
        assertTrue(text.startsWith("HTTP/1.1 200 OK\r\n"));
        assertFalse(text.contains("Content-Range"));
        assertTrue(text.contains("Accept-Ranges: bytes\r\n"));
    }

    @Test
    public void responseHeadFallsBackToOctetStream() {
        byte[] head = DlnaMediaServer.responseHead(404, null, 0, null);
        String text = new String(head, UTF8);
        assertTrue(text.contains("Content-Type: application/octet-stream\r\n"));
        assertTrue(text.startsWith("HTTP/1.1 404 Not Found\r\n"));
    }
}
