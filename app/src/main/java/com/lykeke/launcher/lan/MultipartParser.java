package com.lykeke.launcher.lan;

import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.charset.Charset;

/**
 * 最小 multipart/form-data 解析（domain 层，纯 Java）。
 *
 * <p>只做一件事：按 boundary 把请求体切成若干 part，<b>边读边回调</b>，
 * 一个 part 的数据不落内存。这是「手机传大文件到老车机」的关键——
 * 内存只有几十 MB，先把整个 body 读进来必然 OOM。
 *
 * <p>不处理的（明确不做）：嵌套 multipart、RFC 5987 的 {@code filename*}、
 * quoted-printable/base64 传输编码。浏览器 {@code <input type="file">}
 * 发出的就是最简单的二进制 part，够用。
 *
 * <p>算法：把 body 限制在 Content-Length 内，逐块读入缓冲区，在缓冲区里
 * 找 {@code \r\n--boundary}；找不到完整分隔符时，把块尾「可能是分隔符前缀」
 * 的那几个字节 unread 回去，下一轮重新读，避免跨块边界漏判。
 */
public final class MultipartParser {

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static final int CHUNK = 8192;

    /** part 回调。实现方在回调里直接写文件，不要缓存整个 part。 */
    public interface PartSink {

        /** 一个 part 开始。表单普通字段的 filename 为 null。 */
        void onPartStart(String name, String filename, String contentType) throws IOException;

        /** part 数据块，仅在 off..off+len 范围内有效。 */
        void onData(byte[] buf, int off, int len) throws IOException;

        /** 一个 part 结束。 */
        void onPartEnd() throws IOException;
    }

    private final PushbackInputStream in;
    /** 扫描用的字节分隔符：{@code \r\n--boundary}。 */
    private final byte[] delimiter;
    /** 首个 boundary 行的文本形式：{@code --boundary}。 */
    private final String boundaryToken;

    private MultipartParser(InputStream raw, long contentLength, String boundary) {
        this.boundaryToken = "--" + boundary;
        this.delimiter = ("\r\n" + boundaryToken).getBytes(UTF8);
        int pushback = CHUNK + 64;
        this.in = new PushbackInputStream(new LimitedInputStream(raw, contentLength), pushback);
    }

    /**
     * 解析整个 multipart 体。
     *
     * @param raw           已定位到 body 起点的输入流
     * @param contentLength body 字节数；未知传负数（读到流结束为止）
     * @param boundary      Content-Type 里的 boundary 值
     */
    public static void parse(InputStream raw, long contentLength, String boundary, PartSink sink)
            throws IOException {
        if (raw == null || sink == null || boundary == null || boundary.isEmpty()) {
            throw new IOException("multipart 参数非法");
        }
        new MultipartParser(raw, contentLength, boundary).run(sink);
    }

    private void run(PartSink sink) throws IOException {
        if (!seekFirstBoundary()) {
            return;
        }
        while (true) {
            String[] meta = readPartHeaders();
            if (meta == null) {
                return;
            }
            sink.onPartStart(meta[0], meta[1], meta[2]);
            boolean last = copyPartBody(sink);
            sink.onPartEnd();
            if (last) {
                return;
            }
        }
    }

    /** 跳过前导（preamble），定位到第一个 boundary 行。 */
    private boolean seekFirstBoundary() throws IOException {
        String line;
        while ((line = HttpRequestParser.readLine(in)) != null) {
            if (boundaryToken.equals(line)) {
                return true;
            }
        }
        return false;
    }

    /** 读一个 part 的头部，返回 {name, filename, contentType}；流结束返回 null。 */
    private String[] readPartHeaders() throws IOException {
        String name = null;
        String filename = null;
        String contentType = null;
        String line;
        while ((line = HttpRequestParser.readLine(in)) != null && !line.isEmpty()) {
            String lower = line.toLowerCase(java.util.Locale.US);
            if (lower.startsWith("content-disposition:")) {
                name = HttpRequestParser.headerParameter(line, "name");
                filename = HttpRequestParser.headerParameter(line, "filename");
            } else if (lower.startsWith("content-type:")) {
                contentType = line.substring(line.indexOf(':') + 1).trim();
            }
        }
        if (line == null) {
            return null;
        }
        return new String[]{name, filename, contentType};
    }

    /**
     * 把当前 part 的数据推给 sink，直到遇到下一处 {@code \r\n--boundary}。
     *
     * @return true 表示这是最后一个 part（boundary 后跟 {@code --}）
     */
    private boolean copyPartBody(PartSink sink) throws IOException {
        byte[] buf = new byte[CHUNK];
        int n;
        while ((n = in.read(buf)) > 0) {
            int idx = indexOf(buf, 0, n, delimiter);
            if (idx >= 0) {
                sink.onData(buf, 0, idx);
                unreadTail(buf, idx + delimiter.length, n);
                return isLastBoundary();
            }
            int keep = partialSuffix(buf, 0, n);
            int write = n - keep;
            if (write > 0) {
                sink.onData(buf, 0, write);
            }
            if (keep > 0) {
                in.unread(buf, write, keep);
            }
        }
        // 流提前结束：当作最后一个 part，不吞异常也不无限等待
        return true;
    }

    /** 读完 boundary 后面的后缀行，判断是否终止符。 */
    private boolean isLastBoundary() throws IOException {
        String line = HttpRequestParser.readLine(in);
        return line == null || line.startsWith("--");
    }

    private void unreadTail(byte[] buf, int from, int end) throws IOException {
        if (from < end) {
            in.unread(buf, from, end - from);
        }
    }

    /** 在 data[off, off+len) 里找 pattern 首次出现的位置，找不到返回 -1。 */
    private static int indexOf(byte[] data, int off, int len, byte[] pattern) {
        int last = off + len - pattern.length;
        for (int i = off; i <= last; i++) {
            if (regionMatches(data, i, pattern)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean regionMatches(byte[] data, int start, byte[] pattern) {
        for (int i = 0; i < pattern.length; i++) {
            if (data[start + i] != pattern[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * 求块尾最长的「分隔符前缀」长度。
     * 例如分隔符是 {@code CRLF--abcd}，块尾恰好是 {@code CRLF--ab} 时返回 7，
     * 这几个字节不能写出去，要退回流里与下一块拼起来再判。
     */
    private int partialSuffix(byte[] buf, int off, int len) {
        int max = Math.min(delimiter.length - 1, len);
        for (int k = max; k > 0; k--) {
            if (regionMatches(buf, off + len - k, prefixOf(k))) {
                return k;
            }
        }
        return 0;
    }

    private byte[] prefixOf(int k) {
        byte[] prefix = new byte[k];
        System.arraycopy(delimiter, 0, prefix, 0, k);
        return prefix;
    }

    /** 把读取量限制在 Content-Length 内的包装流。 */
    private static final class LimitedInputStream extends InputStream {

        private final InputStream in;
        private long remaining;

        LimitedInputStream(InputStream in, long limit) {
            this.in = in;
            this.remaining = limit > 0 ? limit : Long.MAX_VALUE;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int b = in.read();
            if (b >= 0) {
                remaining--;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int want = (int) Math.min(len, remaining);
            int n = in.read(b, off, want);
            if (n > 0) {
                remaining -= n;
            }
            return n;
        }
    }
}
