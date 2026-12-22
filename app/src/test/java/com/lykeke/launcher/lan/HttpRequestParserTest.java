package com.lykeke.launcher.lan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;

/**
 * HTTP 请求头解析单测。
 *
 * <p>覆盖三条真实链路：手机浏览器 GET 上传页、POST multipart 上传、
 * POST octet-stream 上传；以及畸形请求必须报错而不是把服务带崩。
 */
public class HttpRequestParserTest {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static HttpRequestParser.Head parse(String raw) throws IOException {
        InputStream in = new ByteArrayInputStream(raw.getBytes(UTF8));
        return HttpRequestParser.parse(in);
    }

    @Test
    public void parsesMethodPathAndHeaders() throws IOException {
        HttpRequestParser.Head head = parse(
                "GET /list HTTP/1.1\r\nHost: 192.168.1.20:18080\r\nAccept: */*\r\n\r\n");
        assertEquals("GET", head.method());
        assertEquals("/list", head.path());
        assertNull(head.query());
        assertEquals("192.168.1.20:18080", head.header("host"));
    }

    @Test
    public void splitsQueryStringFromPath() throws IOException {
        HttpRequestParser.Head head = parse("GET /list?x=1&y=2 HTTP/1.1\r\n\r\n");
        assertEquals("/list", head.path());
        assertEquals("x=1&y=2", head.query());
    }

    @Test
    public void uppercasesMethodAndMatchesHeaderCaseInsensitively() throws IOException {
        HttpRequestParser.Head head = parse("post /upload HTTP/1.1\r\nCONTENT-LENGTH: 12\r\n\r\n");
        assertEquals("POST", head.method());
        assertEquals(12L, head.contentLength());
    }

    @Test
    public void missingContentLengthIsMinusOne() throws IOException {
        HttpRequestParser.Head head = parse("GET / HTTP/1.1\r\n\r\n");
        assertEquals(-1L, head.contentLength());
        assertEquals("", head.contentType());
        assertNull(head.header("content-type"));
    }

    @Test
    public void rejectsMalformedRequestLine() {
        try {
            parse("GARBAGE\r\n\r\n");
            fail("畸形请求行必须报错");
        } catch (IOException expected) {
            assertTrue(expected.getMessage() != null);
        }
    }

    @Test
    public void rejectsEmptyRequest() {
        try {
            parse("\r\n\r\n");
            fail("空请求必须报错");
        } catch (IOException expected) {
            assertTrue(expected.getMessage() != null);
        }
    }

    @Test
    public void readsMultipartContentTypeAndBoundary() throws IOException {
        HttpRequestParser.Head head = parse(
                "POST /upload HTTP/1.1\r\n"
                + "Content-Type: multipart/form-data; boundary=----abc123\r\n"
                + "Content-Length: 99\r\n\r\n");
        assertEquals("multipart/form-data; boundary=----abc123", head.contentType());
        assertEquals("----abc123", HttpRequestParser.headerParameter(head.contentType(), "boundary"));
        assertEquals(99L, head.contentLength());
    }

    @Test
    public void headerParameterDoesNotConfuseNameWithFilename() {
        String disposition = "Content-Disposition: form-data; filename=\"song.mp3\"; name=\"file\"";
        assertEquals("file", HttpRequestParser.headerParameter(disposition, "name"));
        assertEquals("song.mp3", HttpRequestParser.headerParameter(disposition, "filename"));
    }

    @Test
    public void headerParameterSupportsUnquotedValues() {
        String contentType = "multipart/form-data; boundary=abc";
        assertEquals("abc", HttpRequestParser.headerParameter(contentType, "boundary"));
        assertNull(HttpRequestParser.headerParameter(contentType, "charset"));
    }

    @Test
    public void normalizesAbsoluteFormTarget() throws IOException {
        HttpRequestParser.Head head = parse("GET http://192.168.1.20:18080/list HTTP/1.1\r\n\r\n");
        assertEquals("/list", head.path());
    }
}
