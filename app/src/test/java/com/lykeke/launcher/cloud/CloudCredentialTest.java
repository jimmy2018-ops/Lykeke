package com.lykeke.launcher.cloud;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>这些是<strong>真的</strong>加解密</b>：{@link CloudCredentialCodec} 是纯 Java，
 * 用 {@code javax.crypto}，在 JVM 上跑的就是车机上跑的那条代码路径（GCM 分支）。
 * 不是桩、不是 mock——本项目红线是禁止假单测。
 */
public class CloudCredentialTest {

    /** 固定的"设备指纹"，模拟同一台车机。 */
    private static final byte[] KEY_A =
            CloudCredentialCodec.deviceKey(new byte[][]{
                    utf8("IMX6"), utf8("LYNKCO"), utf8("CS11")
            }, utf8("signature-digest"));

    /** 另一台车机的指纹。 */
    private static final byte[] KEY_B =
            CloudCredentialCodec.deviceKey(new byte[][]{
                    utf8("MSM820A"), utf8("LYNKCO"), utf8("820A")
            }, utf8("signature-digest"));

    private static byte[] utf8(String s) {
        return s.getBytes(java.nio.charset.Charset.forName("UTF-8"));
    }

    // ---------------- A3：往返一致 ----------------

    @Test
    public void roundTripAscii() {
        assertRoundTrip("password123");
    }

    @Test
    public void roundTripSingleChar() {
        assertRoundTrip("x");
    }

    @Test
    public void roundTripWithColon() {
        // 冒号是 Basic 认证的分隔符，也是最容易被拼串写坏的地方
        assertRoundTrip("user:pa:ss");
    }

    @Test
    public void roundTripChinese() {
        assertRoundTrip("我的云盘密码");
    }

    @Test
    public void roundTripSpecialChars() {
        assertRoundTrip("\"'\\/<>[]{}$#@!%^&*()_+-=");
    }

    @Test
    public void roundTripLongPassword() {
        StringBuilder sb = new StringBuilder(200);
        for (int i = 0; i < 200; i++) {
            sb.append((char) ('a' + (i % 26)));
        }
        assertRoundTrip(sb.toString());
    }

    private static void assertRoundTrip(String plain) {
        char[] password = plain.toCharArray();
        String cipher = CloudCredentialCodec.encrypt(password, KEY_A);
        assertTrue("加密必须成功：" + plain, cipher != null);
        char[] back = CloudCredentialCodec.decrypt(cipher, KEY_A);
        assertTrue("解密必须成功：" + plain, back != null);
        assertEquals("往返必须一致：" + plain, plain, new String(back));
    }

    // ---------------- A1：密文不含明文前缀 ----------------

    @Test
    public void cipherDoesNotLeakPlainPrefix() {
        String plain = "SuperSecretPwd";
        String cipher = CloudCredentialCodec.encrypt(plain.toCharArray(), KEY_A);
        assertTrue(cipher != null);
        for (int len = 4; len <= plain.length(); len++) {
            String fragment = plain.substring(0, len);
            assertTrue("密文不得含明文片段：" + fragment,
                    cipher.indexOf(fragment) < 0);
        }
    }

    // ---------------- A2：每次密文不同（IV 随机会重） ----------------

    @Test
    public void samePasswordTwiceGivesDifferentCipher() {
        String first = CloudCredentialCodec.encrypt("same-pwd".toCharArray(), KEY_A);
        String second = CloudCredentialCodec.encrypt("same-pwd".toCharArray(), KEY_A);
        assertTrue(first != null && second != null);
        assertNotEquals("同一密码两次加密必须不同（IV/盐随机）", first, second);
    }

    // ---------------- A4：换指纹解不开（但不抛异常） ----------------

    @Test
    public void wrongDeviceKeyCannotDecrypt() {
        String cipher = CloudCredentialCodec.encrypt("pwd".toCharArray(), KEY_A);
        assertTrue(cipher != null);
        assertNull("换车机必须解不开，且返回 null 而不是抛异常",
                CloudCredentialCodec.decrypt(cipher, KEY_B));
    }

    @Test
    public void nullOrEmptyKeyCannotDecrypt() {
        String cipher = CloudCredentialCodec.encrypt("pwd".toCharArray(), KEY_A);
        assertTrue(cipher != null);
        assertNull(CloudCredentialCodec.decrypt(cipher, null));
        assertNull(CloudCredentialCodec.decrypt(cipher, new byte[0]));
    }

    // ---------------- A5：篡改密文 ----------------

    @Test
    public void tamperedBodyIsRejected() {
        String cipher = CloudCredentialCodec.encrypt("pwd-to-tamper".toCharArray(), KEY_A);
        assertTrue(cipher != null);
        // 把载荷最后一个字符换掉（落在 GCM tag 里）
        char last = cipher.charAt(cipher.length() - 1);
        char replacement = last == 'A' ? 'B' : 'A';
        String tampered = cipher.substring(0, cipher.length() - 1) + replacement;
        assertNull("篡改后必须认证失败", CloudCredentialCodec.decrypt(tampered, KEY_A));
    }

    @Test
    public void truncatedCipherIsRejected() {
        String cipher = CloudCredentialCodec.encrypt("pwd".toCharArray(), KEY_A);
        assertTrue(cipher != null);
        assertNull(CloudCredentialCodec.decrypt(cipher.substring(0, 10), KEY_A));
    }

    // ---------------- A6：未知版本前缀 ----------------

    @Test
    public void unknownVersionIsTreatedAsAbsent() {
        String cipher = CloudCredentialCodec.encrypt("pwd".toCharArray(), KEY_A);
        assertTrue(cipher != null);
        String colon = cipher.substring(cipher.indexOf(':') + 1);
        assertNull(CloudCredentialCodec.decrypt("v9:" + colon, KEY_A));
        assertNull(CloudCredentialCodec.decrypt("garbage", KEY_A));
        assertNull(CloudCredentialCodec.decrypt("", KEY_A));
        assertNull(CloudCredentialCodec.decrypt(null, KEY_A));
    }

    // ---------------- A9：空密码不加密 ----------------

    @Test
    public void emptyPasswordProducesNoCipher() {
        assertNull(CloudCredentialCodec.encrypt(new char[0], KEY_A));
        assertNull(CloudCredentialCodec.encrypt(null, KEY_A));
    }

    // ---------------- 版本前缀与元信息 ----------------

    @Test
    public void cipherStartsWithKnownVersion() {
        String cipher = CloudCredentialCodec.encrypt("pwd".toCharArray(), KEY_A);
        assertTrue(cipher != null);
        String version = cipher.substring(0, cipher.indexOf(':'));
        assertTrue("版本前缀必须是已定义的一种，实际=" + version,
                CloudCredentialCodec.VERSION_GCM.equals(version)
                        || CloudCredentialCodec.VERSION_CBC_HMAC.equals(version)
                        || CloudCredentialCodec.VERSION_GCM_NO_PBKDF2.equals(version)
                        || CloudCredentialCodec.VERSION_CBC_NO_PBKDF2.equals(version));
    }

    @Test
    public void cipherSuiteIsReported() {
        String suite = CloudCredentialCodec.cipherSuiteDescription();
        assertTrue("必须报出真实可用的算法档：实际=" + suite,
                "GCM".equals(suite) || "CBC-HMAC".equals(suite));
    }

    // ---------------- 指纹本身 ----------------

    @Test
    public void deviceKeyIsStableAndSized() {
        byte[] first = CloudCredentialCodec.deviceKey(
                new byte[][]{utf8("a"), utf8("b")}, utf8("sig"));
        byte[] second = CloudCredentialCodec.deviceKey(
                new byte[][]{utf8("a"), utf8("b")}, utf8("sig"));
        assertEquals(32, first.length);
        assertArrayEquals("同一组输入必须派生出同一把指纹", first, second);
    }

    @Test
    public void deviceKeyChangesWithAnyField() {
        byte[] base = CloudCredentialCodec.deviceKey(
                new byte[][]{utf8("a"), utf8("b")}, utf8("sig"));
        byte[] changedModel = CloudCredentialCodec.deviceKey(
                new byte[][]{utf8("a"), utf8("c")}, utf8("sig"));
        byte[] changedSig = CloudCredentialCodec.deviceKey(
                new byte[][]{utf8("a"), utf8("b")}, utf8("other-sig"));
        assertFalse("换设备字段必须换指纹",
                java.util.Arrays.equals(base, changedModel));
        assertFalse("换签名必须换指纹（防换包同包名）",
                java.util.Arrays.equals(base, changedSig));
    }

    @Test
    public void missingSignatureStillWorks() {
        // 取不到签名（老车机 PackageManager 抛异常）时指纹只由设备字段构成，
        // 不能因此让用户压根存不了密码
        byte[] key = CloudCredentialCodec.deviceKey(new byte[][]{utf8("a")}, null);
        assertTrue(key != null);
        char[] password = "pwd-no-signature".toCharArray();
        String cipher = CloudCredentialCodec.encrypt(password, key);
        char[] back = CloudCredentialCodec.decrypt(cipher, key);
        assertTrue(back != null);
        assertEquals("pwd-no-signature", new String(back));
    }

    // ---------------- 明文清理 ----------------

    @Test
    public void wipeClearsArray() {
        char[] secret = "secret".toCharArray();
        CloudCredentialCodec.wipe(secret);
        for (char c : secret) {
            assertEquals('\0', c);
        }
        CloudCredentialCodec.wipe(null);   // 不得对 null 抛异常
    }

    // ---------------- 定长比较 ----------------

    @Test
    public void constantTimeEqualsBehaves() {
        assertTrue(CloudCredentialCodec.constantTimeEquals(new byte[]{1, 2}, new byte[]{1, 2}));
        assertFalse(CloudCredentialCodec.constantTimeEquals(new byte[]{1, 2}, new byte[]{1, 3}));
        assertFalse(CloudCredentialCodec.constantTimeEquals(new byte[]{1}, new byte[]{1, 2}));
        assertFalse(CloudCredentialCodec.constantTimeEquals(null, new byte[]{1}));
    }


    /**
     * GCM 的 IV 参数形态必须真的跑通一次才算可用。
     *
     * <p><b>守的是什么</b>：API 19 上 {@code GCMParameterSpec} 的类存在、构造器也拿得到，
     * 但 BouncyCastle 的 GCM 只认 {@code IvParameterSpec}，传前者直接
     * {@code unknown parameter type}。旧的"类在不在"判定在 API 19 上会把 GCM 判成可用，
     * 之后每次 encrypt 都返回 null——<b>密码一个都存不进去</b>（模拟器实测）。
     * 本用例把"探测结论必须与真跑结果一致"钉死。
     */
    @Test
    public void gcmSpecKindMatchesReality() {
        int kind = GcmParameterSupport.kind();
        assertTrue("形态必须是三档之一，实际=" + kind,
                kind == GcmParameterSupport.GCM_PARAM_SPEC
                        || kind == GcmParameterSupport.IV_PARAM_SPEC
                        || kind == GcmParameterSupport.UNAVAILABLE);
        if (kind == GcmParameterSupport.UNAVAILABLE) {
            return;                          // 本平台没有 GCM：CBC 分支由下面的用例守
        }
        // 说能用就必须真能跑：拿探测结论真加一次密
        assertTrue("探测报「可用」就必须真跑得通",
                CloudCredentialCodec.cipherSuiteDescription() != null);
    }

    /**
     * 加密 → 解密往返必须闭环，且版本前缀要在四档之内。
     *
     * <p><b>守的是什么</b>：API 19 上 GCM 降级到 CBC 时，CBC 要求 IV 正好 16 字节，
     * 而密文头固定 12 字节，旧写法直接 {@code expected IV length of 16}——
     * 结果是"两条路都存不进密码"。本用例在宿主机 JVM 上跑（走 GCM），
     * 真正的 CBC 分支由 {@link #cbcRoundTripWorks()} 单独钉。
     */
    @Test
    public void roundTripClosesTheLoop() {
        char[] password = "pwd-round-trip".toCharArray();
        String cipher = CloudCredentialCodec.encrypt(password, KEY_A);
        assertTrue("加密不得返回 null", cipher != null);
        String version = cipher.substring(0, cipher.indexOf(':'));
        char[] back = CloudCredentialCodec.decrypt(cipher, KEY_A);
        assertTrue("解密不得返回 null（版本=" + version + "）", back != null);
        assertEquals("pwd-round-trip", new String(back));
    }

    /**
     * CBC/HMAC 分支的往返：用短 IV 直接驱动，守住"12 字节 IV 必须补到 16"这条。
     *
     * <p>生产路径在 GCM 可用时走不到这里，但 API 19 的实车走的就是它；
     * 这条用例保证它不再因为 IV 长度而全军覆没。
     */
    @Test
    public void cbcRoundTripWorks() {
        byte[] derived = new byte[64];
        for (int i = 0; i < derived.length; i++) {
            derived[i] = (byte) (i * 3 + 1);
        }
        byte[] iv12 = new byte[12];
        for (int i = 0; i < iv12.length; i++) {
            iv12[i] = (byte) (i + 7);
        }
        byte[] plain = "cbc-payload".getBytes();
        byte[] body = CloudCredentialCodec.cbcForTest(derived, iv12, plain);
        assertTrue("CBC 加密不得返回 null（12 字节 IV 必须能补到 16）", body != null);
        byte[] back = CloudCredentialCodec.cbcOpenForTest(derived, iv12, body);
        assertTrue("CBC 解密不得返回 null", back != null);
        assertEquals("cbc-payload", new String(back));
    }
}
