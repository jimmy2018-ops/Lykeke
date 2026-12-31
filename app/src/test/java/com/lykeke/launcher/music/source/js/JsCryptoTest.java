package com.lykeke.launcher.music.source.js;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * {@link JsCrypto} 的口径：md5、hex、base64、AES。
 *
 * <p>这些函数有「标准答案」，所以用公开的测试向量钉住：
 * md5("")、md5("abc")、base64 的三个补位分支（0 / 1 / 2 个剩余字节）。
 * 自己实现的 base64 最容易在两个地方错——补位符的数量与解码时的位累加——
 * 而这两种错在脚本里的表现都是「签名不对」，看不出是编码问题。
 */
public class JsCryptoTest {

    @Test
    public void md5MatchesKnownVectors() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", JsCrypto.md5Hex(""));
        assertEquals("900150983cd24fb0d6963f7d28e17f72", JsCrypto.md5Hex("abc"));
        assertEquals("5d41402abc4b2a76b9719d911017c592", JsCrypto.md5Hex("hello"));
    }

    /** 中文要按 UTF-8 算，不是按平台默认编码。 */
    @Test
    public void md5UsesUtf8() {
        assertEquals("7eca689f0d3389d9dea66ae112e5cfd7", JsCrypto.md5Hex("你好"));
    }

    @Test
    public void hexRoundTrip() {
        byte[] raw = {0x00, 0x0F, (byte) 0xA5, (byte) 0xFF};
        assertEquals("000fa5ff", JsCrypto.toHex(raw));
        assertArrayEquals(raw, JsCrypto.fromHex("000FA5FF"));
        assertArrayEquals(new byte[0], JsCrypto.fromHex("xyz"));
        assertArrayEquals(new byte[0], JsCrypto.fromHex("abc"));
        assertArrayEquals(new byte[0], JsCrypto.fromHex(null));
    }

    /** 三个补位分支：无剩余、剩 1 字节（==）、剩 2 字节（=）。 */
    @Test
    public void base64CoversAllPaddingBranches() {
        assertEquals("", JsCrypto.base64Encode(new byte[0]));
        assertEquals("Zg==", JsCrypto.base64Encode("f".getBytes(java.nio.charset.Charset.forName("UTF-8"))));
        assertEquals("Zm8=", JsCrypto.base64Encode("fo".getBytes(java.nio.charset.Charset.forName("UTF-8"))));
        assertEquals("Zm9v", JsCrypto.base64Encode("foo".getBytes(java.nio.charset.Charset.forName("UTF-8"))));
        assertEquals("Zm9vYg==", JsCrypto.base64Encode("foob".getBytes(java.nio.charset.Charset.forName("UTF-8"))));
    }

    @Test
    public void base64DecodeRoundTrips() {
        String text = "abc123+/中文";
        byte[] raw = text.getBytes(java.nio.charset.Charset.forName("UTF-8"));
        assertArrayEquals(raw, JsCrypto.base64Decode(JsCrypto.base64Encode(raw)));
        assertArrayEquals(new byte[0], JsCrypto.base64Decode("!!!"));
        assertArrayEquals(new byte[0], JsCrypto.base64Decode(""));
    }

    /** AES-128-ECB：固定 key + 固定明文，结果是确定的，用它钉住 padding 与 key 处理。 */
    @Test
    public void aesEcbIsDeterministicAndDecryptable() {
        byte[] key = "0123456789abcdef".getBytes(java.nio.charset.Charset.forName("UTF-8"));
        byte[] iv = "abcdefghijklmnop".getBytes(java.nio.charset.Charset.forName("UTF-8"));
        String keyText = new String(key, java.nio.charset.Charset.forName("UTF-8"));
        String ivText = new String(iv, java.nio.charset.Charset.forName("UTF-8"));
        byte[] first = JsCrypto.aesEncrypt("hello", "aes-128-ecb", keyText, "");
        byte[] second = JsCrypto.aesEncrypt("hello", "aes-128-ecb", keyText, "");
        assertArrayEquals("ECB 无 IV，同输入必须同输出", first, second);
        assertEquals("hello", JsCrypto.aesDecrypt(first, "aes-128-ecb", keyText, ""));
        // CBC 用得上 IV：同明文同 key，换 IV 结果必须不同
        byte[] cbcA = JsCrypto.aesEncrypt("hello", "aes-128-cbc", keyText, ivText);
        byte[] cbcB = JsCrypto.aesEncrypt("hello", "aes-128-cbc", keyText, "ponmlkjihgfedcba");
        assertEquals(false, java.util.Arrays.equals(cbcA, cbcB));
        assertEquals("hello", JsCrypto.aesDecrypt(cbcA, "aes-128-cbc", keyText, ivText));
    }

    /** key 长度不对必须返回空数组而不是抛出去（脚本侧靠空值判失败）。 */
    @Test
    public void aesRejectsBadKeyWithoutThrowing() {
        assertArrayEquals(new byte[0], JsCrypto.aesEncrypt("x", "aes-128-ecb", "short", ""));
        assertEquals("", JsCrypto.aesDecrypt(new byte[]{1, 2, 3}, "aes-128-ecb", "short", ""));
    }
}
