package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * 字符串摘要单测（纯 JVM）。
 *
 * <p>已知向量取自 RFC 1321 附录 A.5 的标准测试集，是 MD5 实现唯一可靠的正确性锚点；
 * 中文向量按 UTF-8 编码手算（{@code "中文" = E4 B8 AD E6 96 87}），
 * 断言写死这个值就等于同时锁住「按 UTF-8 取字节」这条隐含约定。
 */
public class HexDigestTest {

    @Test
    public void emptyStringMatchesKnownVector() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", HexDigest.md5(""));
    }

    @Test
    public void abcMatchesKnownVector() {
        assertEquals("900150983cd24fb0d6963f7d28e17f72", HexDigest.md5("abc"));
    }

    @Test
    public void nullReturnsEmptyString() {
        assertEquals("", HexDigest.md5(null));
    }

    @Test
    public void outputIsAlwaysLowercase32Chars() {
        String[] samples = {"", "a", "abc", "https://example.com/cover.jpg", "128kbps|晴天|周杰伦"};
        for (String sample : samples) {
            String digest = HexDigest.md5(sample);
            assertEquals("长度恒为 32", 32, digest.length());
            assertEquals("恒小写", digest.toLowerCase(java.util.Locale.US), digest);
        }
    }

    @Test
    public void chineseTextHashedAsUtf8() {
        assertEquals("a7bac2239fcdcb3a067903d8077c4a07", HexDigest.md5("中文"));
    }

    @Test
    public void repeatedCallsReturnSameValue() {
        String first = HexDigest.md5("url|https://example.com/a.jpg");
        String second = HexDigest.md5("url|https://example.com/a.jpg");
        assertEquals("同一输入两次调用结果相同", first, second);
    }

    @Test
    public void differentInputsProduceDifferentDigests() {
        assertTrue(!HexDigest.md5("url|a").equals(HexDigest.md5("url|b")));
        assertTrue("前缀不同必须区分开",
                !HexDigest.md5("url|x").equals(HexDigest.md5("file|x")));
    }
}
