package com.lykeke.launcher.music.source;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link SecretCodec} 的 JVM 单测：往返、空值、超长、形态、坏数据。
 *
 * <p>本轮验收里「密码不明文落盘」靠这个类成立，因此这里既验行为（编码再解码拿得回来），
 * 也验<b>形态</b>（落盘串长得像什么、含不含明文）。
 */
public class SecretCodecTest {

    /** 普通密码往返。 */
    @Test
    public void roundTripAscii() {
        String stored = SecretCodec.encode("s3cret!");
        assertEquals("s3cret!", SecretCodec.decode(stored));
    }

    /** 中文与 emoji 往返（UTF-8 逐字节往返）。 */
    @Test
    public void roundTripUtf8() {
        String password = "密码带中文🔒";
        assertEquals(password, SecretCodec.decode(SecretCodec.encode(password)));
    }

    /** 空白与符号（含 Base64 字母表里的 + / = 与 JSON 里的 " \\）。 */
    @Test
    public void roundTripSpecialCharacters() {
        String password = "a b+c/d=e\"f\\g'h";
        assertEquals(password, SecretCodec.decode(SecretCodec.encode(password)));
    }

    /** 空串不进落盘（返回空串），不会写出一个空密码的密文。 */
    @Test
    public void emptyPasswordEncodesToEmpty() {
        assertEquals("", SecretCodec.encode(""));
        assertEquals("", SecretCodec.encode(null));
    }

    /** 空值解码成空串。 */
    @Test
    public void emptyDecodesToEmpty() {
        assertEquals("", SecretCodec.decode(null));
        assertEquals("", SecretCodec.decode(""));
    }

    /** 落盘形态带 {@code ob1.} 前缀，且<b>不含</b>明文。 */
    @Test
    public void storedFormHidesPlaintext() {
        String stored = SecretCodec.encode("MySecretPass");
        assertTrue(stored.startsWith(SecretCodec.PREFIX));
        assertFalse(stored.contains("MySecretPass"));
    }

    /** 同一个密码两次落盘的字节不同（盐每次都换）。 */
    @Test
    public void samePasswordDifferentCipher() {
        String first = SecretCodec.encode("same");
        String second = SecretCodec.encode("same");
        assertFalse(first.equals(second));
        assertEquals("same", SecretCodec.decode(first));
        assertEquals("same", SecretCodec.decode(second));
    }

    /** 超长密码（1 万字符）往返。 */
    @Test
    public void roundTripVeryLongPassword() {
        StringBuilder sb = new StringBuilder(10000);
        for (int k = 0; k < 10000; k++) {
            sb.append((char) ('a' + (k % 26)));
        }
        String password = sb.toString();
        assertEquals(password.length(),
                SecretCodec.decode(SecretCodec.encode(password)).length());
        assertEquals(password, SecretCodec.decode(SecretCodec.encode(password)));
    }

    /** 单字符密码（最短的非空输入，多块密钥流的边界）。 */
    @Test
    public void roundTripSingleCharacter() {
        assertEquals("x", SecretCodec.decode(SecretCodec.encode("x")));
    }

    /**
     * 历史明文原样返回。
     *
     * 否则用户升级一次 APK 就得把所有服务器密码重输一遍。
     */
    @Test
    public void legacyPlaintextIsReturnedAsIs() {
        assertEquals("oldPlain", SecretCodec.decode("oldPlain"));
        assertFalse(SecretCodec.isObfuscated("oldPlain"));
    }

    /** 只有前缀、后面是空的：当作没有密码，不抛。 */
    @Test
    public void prefixOnlyDecodesToEmpty() {
        assertEquals("", SecretCodec.decode(SecretCodec.PREFIX));
    }

    /** 前缀 + 非法 Base64：当作没有密码，不抛。 */
    @Test
    public void brokenBase64DecodesToEmpty() {
        assertEquals("", SecretCodec.decode(SecretCodec.PREFIX + "!!!!"));
    }

    /** 前缀 + 合法 Base64 但内容比盐还短：当作没有密码，不抛。 */
    @Test
    public void tooShortPayloadDecodesToEmpty() {
        assertEquals("", SecretCodec.decode(SecretCodec.PREFIX + "AAAA"));
    }

    /** 前缀 + 恰好只有盐、没有密文：解出空串，不抛。 */
    @Test
    public void saltOnlyPayloadDecodesToEmpty() {
        byte[] saltOnly = new byte[] {1, 2, 3, 4, 5, 6, 7, 8};
        assertEquals("", SecretCodec.decode(SecretCodec.PREFIX + SecretCodec.base64(saltOnly)));
    }

    /** 篡改一个字符：解出来的不会是原密码（先验形态，再验内容变了）。 */
    @Test
    public void tamperedCipherDoesNotReturnOriginal() {
        String stored = SecretCodec.encode("original");
        String body = stored.substring(SecretCodec.PREFIX.length());
        char last = body.charAt(body.length() - 1);
        char swapped = last == 'A' ? 'B' : 'A';
        String tampered = SecretCodec.PREFIX + body.substring(0, body.length() - 1) + swapped;
        assertFalse("original".equals(SecretCodec.decode(tampered)));
    }

    /** {@link SecretCodec#isObfuscated} 只认自己的前缀。 */
    @Test
    public void isObfuscatedOnlyMatchesOwnPrefix() {
        assertTrue(SecretCodec.isObfuscated(SecretCodec.encode("x")));
        assertFalse(SecretCodec.isObfuscated("v1:AAAA"));
        assertFalse(SecretCodec.isObfuscated(null));
    }

    /** 编码结果里不含换行（落盘串必须是单行，否则 JSON 里要额外转义）。 */
    @Test
    public void encodedFormIsSingleLine() {
        String stored = SecretCodec.encode("line\nbreak\r\ninside");
        assertFalse(stored.contains("\n"));
        assertEquals("line\nbreak\r\ninside", SecretCodec.decode(stored));
    }

    /** Base64 往返（编码器与解码器互为逆）。 */
    @Test
    public void base64RoundTripAllLengths() {
        for (int length = 0; length <= 10; length++) {
            byte[] raw = new byte[length];
            for (int k = 0; k < length; k++) {
                raw[k] = (byte) (k * 37 + 11);
            }
            byte[] back = SecretCodec.unBase64(SecretCodec.base64(raw));
            assertEquals(length, back == null ? -1 : back.length);
            for (int k = 0; k < length; k++) {
                assertEquals(raw[k], back[k]);
            }
        }
    }

    /** 密钥流：同一盐每次相同、不同盐不同（决定「一个密码一个盐」这条设计成立）。 */
    @Test
    public void keystreamDependsOnSalt() {
        byte[] salt = new byte[] {1, 2, 3, 4, 5, 6, 7, 8};
        byte[] other = new byte[] {8, 7, 6, 5, 4, 3, 2, 1};
        byte[] a = SecretCodec.keystream(salt, 40);
        byte[] b = SecretCodec.keystream(salt, 40);
        byte[] c = SecretCodec.keystream(other, 40);
        assertEquals(40, a.length);
        for (int k = 0; k < 40; k++) {
            assertEquals(a[k], b[k]);
        }
        boolean differs = false;
        for (int k = 0; k < 40; k++) {
            differs |= a[k] != c[k];
        }
        assertTrue(differs);
    }

    /** 密钥流长度可以为 0（空密码路径不会走到，但边界要不炸）。 */
    @Test
    public void keystreamHandlesZeroLength() {
        assertEquals(0, SecretCodec.keystream(new byte[] {1}, 0).length);
    }

    /** 随机盐每次不同，且长度固定。 */
    @Test
    public void randomSaltHasFixedLengthAndVaries() {
        byte[] first = SecretCodec.randomSalt();
        byte[] second = SecretCodec.randomSalt();
        assertEquals(SecretCodec.SALT_BYTES, first.length);
        assertEquals(SecretCodec.SALT_BYTES, second.length);
        boolean differs = false;
        for (int k = 0; k < first.length; k++) {
            differs |= first[k] != second[k];
        }
        assertTrue("两次随机盐不该总是相同", differs);
    }

    /** 非法的 Base64 长度（4k+1）被判为坏数据。 */
    @Test
    public void invalidBase64LengthRejected() {
        assertNull(SecretCodec.unBase64("A"));
        assertEquals(1, SecretCodec.unBase64("AA").length);
    }

    /** {@link SecretCodec#isObfuscated} 对历史明文与 {@code null} 都不认。 */
    @Test
    public void plainIsNotObfuscated() {
        assertFalse(SecretCodec.isObfuscated(""));
    }

    /** 常量字符串口径稳定：前缀改了会让所有已落盘密码读不出来，因此钉住。 */
    @Test
    public void prefixIsStable() {
        assertEquals("ob1.", SecretCodec.PREFIX);
    }

    /** 空表解码路径不返回 {@code null}（调用方会直接赋给 SourceConfig.password）。 */
    @Test
    public void decodeNeverReturnsNull() {
        assertTrue(SecretCodec.decode(null) != null);
        assertTrue(SecretCodec.decode("") != null);
        assertTrue(SecretCodec.decode(SecretCodec.PREFIX + "!@#$") != null);
    }

    /** {@link SecretCodec} 是工具类，不该被实例化（构造器私有）——静态入口仍可用。 */
    @Test
    public void staticApiIsUsable() {
        assertSame(String.class, SecretCodec.encode("a").getClass());
    }
}
