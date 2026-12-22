package com.lykeke.launcher.cloud;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * WebDAV 密码的加解密编解码（domain 层纯 Java，零 {@code android.*}）。
 *
 * <p><b>方案</b>：设备指纹绑定 + PBKDF2 派生 + 认证加密。完整论证见
 * {@code docs/WebDAV 密码存储方案.md}；与代码直接相关的三条：
 * <ol>
 *   <li><b>输入是指纹不是用户口令</b>：派生函数吃的是 32 字节设备指纹（高熵），
 *       PBKDF2 在这里的作用是拉伸而非替代随机性，迭代次数取 10 000（方案 §5.4）；</li>
 *   <li><b>密文格式 {@code <版本>:<Base64(iv||salt||body)>}</b>：版本前缀是<strong>算法选择器</strong>，
 *       读到不认识的前缀一律当"没有密码"，不猜、不崩；</li>
 *   <li><b>纯 Java</b>：{@code javax.crypto} 在 JVM 与 Android 上行为一致，
 *       因此本类可以在 JVM 单测里跑<strong>真的</strong>加解密，不是打桩。</li>
 * </ol>
 *
 * <h3>为什么有两套算法（{@code v1} / {@code v1c}）</h3>
 *
 * <p>这是真实坑，不是过度设计：
 * <ul>
 *   <li>{@code AES/GCM/NoPadding} 在 Android 上要传 IV 时，<b>API 21+</b> 的 Conscrypt
 *       只认 {@code GCMParameterSpec}（API 21 新增），<b>API 19</b> 的 BouncyCastle 只认
 *       {@code IvParameterSpec}；而 JVM（JDK 9+）同样<b>拒绝</b> {@code IvParameterSpec}。
 *       两个极端都不接受同一个参数类型，**没有一种写法同时通吃**；</li>
 *   <li>GCM 的 IV 参数形态由 {@link GcmParameterSupport} 实测后缓存（见该类的类注释：
 *       API 19 上 {@code GCMParameterSpec} 的类在、但 BC 的实现不认它，必须真 init 一次）；</li>
 *   <li>若 {@code AES/GCM} 真的拿不到，降级到 {@code v1c}：AES-256-CBC + HMAC-SHA256
 *       （**先加密后 MAC**，encrypt-then-MAC）。CBC 不提供完整性校验，所以 MAC 不是可选项；
 *       两者共用同一把派生密钥的前 32 字节做 AES、后 32 字节做 MAC；
 *       CBC 的 IV 必须 16 字节，由 {@link #cbcIv(byte[])} 从密文里的 12 字节补齐。</li>
 * </ul>
 *
 * <p><b>明文纪律</b>：明文只允许出现在本类与 {@link WebDavAuth} 的<strong>局部变量</strong>里。
 * 本类不持有任何字段保存明文；调用方用完须 {@link #wipe(char[])}。
 */
public final class CloudCredentialCodec {

    /** 算法版本：AES-256-GCM（首选）。 */
    public static final String VERSION_GCM = "v1";

    /** 算法版本：AES-256-CBC + HMAC-SHA256（GCM 不可用时降级）。 */
    public static final String VERSION_CBC_HMAC = "v1c";

    /** 算法版本：单轮 SHA-256 派生 + GCM（PBKDF2 不可用时的降级派生）。 */
    public static final String VERSION_GCM_NO_PBKDF2 = "v1s";

    /** 算法版本：单轮 SHA-256 派生 + CBC/HMAC。 */
    public static final String VERSION_CBC_NO_PBKDF2 = "v1cs";

    /** IV 长度：12 字节（GCM 推荐 96 bit；CBC 也复用，够用且省空间）。 */
    private static final int IV_BYTES = 12;

    /** 盐长度：128 bit。 */
    private static final int SALT_BYTES = 16;

    /** 派生密钥长度：512 bit = AES 256 + HMAC 256。 */
    private static final int KEY_BITS = 512;

    /** PBKDF2 迭代次数；理由见方案 §5.4。 */
    static final int PBKDF2_ITERATIONS = 10000;

    /** HMAC 输出长度（截断到 128 bit 足够，且省 16 字节密文）。 */
    private static final int MAC_BYTES = 16;

    /** CBC 的 IV 长度；与 GCM 的 12 字节不同，由 {@link #cbcIv(byte[])} 补齐。 */
    private static final int CBC_IV_BYTES = 16;

    /**
     * CBC IV 补齐时写在第 16 字节的固定标记。
     *
     * <p>前 12 字节仍是每次加密新取的随机值，因此 <b>IV 每次都不重复</b>——
     * CBC 唯一的要求就是这个；最后 4 字节只作格式标识，不承载随机性。
     */
    private static final byte CBC_IV_MARKER = 0x4B;

    private static final Charset UTF8 = Charset.forName("UTF-8");

    /** 安全随机源；{@link SecureRandom} 本身线程安全。 */
    private static final SecureRandom RANDOM = new SecureRandom();

    private CloudCredentialCodec() {
    }

    /**
     * 加密。
     *
     * @param password  明文密码；null / 空串返回 null（表示"应当删除该键"）
     * @param deviceKey 32 字节设备指纹（派生函数的主输入）
     * @return 密文串；加密失败返回 null
     */
    public static String encrypt(char[] password, byte[] deviceKey) {
        if (password == null || password.length == 0 || deviceKey == null || deviceKey.length == 0) {
            return null;
        }
        byte[] iv = new byte[IV_BYTES];
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(iv);
        RANDOM.nextBytes(salt);
        byte[] plain = plainBytes(password);
        try {
            byte[] derived = derivePbkdf2(deviceKey, salt);
            boolean pbkdf2 = derived != null;
            if (!pbkdf2) {
                derived = deriveFallback(deviceKey, salt);
            }
            if (derived == null) {
                return null;
            }
            String version;
            byte[] body = aesGcm(Cipher.ENCRYPT_MODE, derived, iv, plain);
            if (body != null) {
                version = pbkdf2 ? VERSION_GCM : VERSION_GCM_NO_PBKDF2;
            } else {
                body = cbcHmac(Cipher.ENCRYPT_MODE, derived, iv, plain);
                if (body == null) {
                    return null;
                }
                version = pbkdf2 ? VERSION_CBC_HMAC : VERSION_CBC_NO_PBKDF2;
            }
            return version + ":" + Base64Codec.encode(concat(iv, salt, body));
        } catch (RuntimeException e) {
            return null;
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    /**
     * 解密。
     *
     * <p><b>任何失败都返回 null</b>（＝"没有密码"），绝不抛异常：
     * 换车机、密文被篡改、版本不认识、Base64 坏了、tag 不对——对界面的语义完全一样，
     * 都是"请重新输入密码"。把异常抛到 UI 上只会变成一次崩溃。
     *
     * @param cipher    密文串
     * @param deviceKey 32 字节设备指纹（必须与加密时相同）
     * @return 明文密码；任何失败返回 null
     */
    public static char[] decrypt(String cipher, byte[] deviceKey) {
        if (cipher == null || cipher.isEmpty() || deviceKey == null || deviceKey.length == 0) {
            return null;
        }
        int colon = cipher.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        Algorithm algorithm = Algorithm.ofVersion(cipher.substring(0, colon));
        if (algorithm == null) {
            return null;                     // 不认识的版本：当作没有密码
        }
        byte[] raw = Base64Codec.decode(cipher.substring(colon + 1));
        if (raw == null || raw.length <= IV_BYTES + SALT_BYTES) {
            return null;
        }
        byte[] iv = Arrays.copyOfRange(raw, 0, IV_BYTES);
        byte[] salt = Arrays.copyOfRange(raw, IV_BYTES, IV_BYTES + SALT_BYTES);
        byte[] body = Arrays.copyOfRange(raw, IV_BYTES + SALT_BYTES, raw.length);
        try {
            byte[] derived = algorithm.pbkdf2
                    ? derivePbkdf2(deviceKey, salt)
                    : deriveFallback(deviceKey, salt);
            if (derived == null) {
                return null;
            }
            byte[] plain = algorithm.gcm
                    ? aesGcm(Cipher.DECRYPT_MODE, derived, iv, body)
                    : cbcHmac(Cipher.DECRYPT_MODE, derived, iv, body);
            if (plain == null) {
                return null;                 // 认证失败 = 指纹不匹配或密文被改过
            }
            char[] out = new String(plain, UTF8).toCharArray();
            Arrays.fill(plain, (byte) 0);
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 版本前缀对应的算法组合。
     *
     * <p>把「哪个前缀 = 哪种算法」收成一张小表，而不是在解密里写四级 {@code else if}：
     * 分支一多，将来新增版本时最容易漏掉的正是这里。
     */
    private static final class Algorithm {
        static final Algorithm GCM_PBKDF2 = new Algorithm(true, true);
        static final Algorithm CBC_HMAC_PBKDF2 = new Algorithm(false, true);
        static final Algorithm GCM_FALLBACK = new Algorithm(true, false);
        static final Algorithm CBC_HMAC_FALLBACK = new Algorithm(false, false);

        final boolean gcm;
        final boolean pbkdf2;

        private Algorithm(boolean gcm, boolean pbkdf2) {
            this.gcm = gcm;
            this.pbkdf2 = pbkdf2;
        }

        /**
         * @param version 版本前缀
         * @return 对应算法；不认识的版本返回 null
         */
        static Algorithm ofVersion(String version) {
            if (VERSION_GCM.equals(version)) {
                return GCM_PBKDF2;
            }
            if (VERSION_CBC_HMAC.equals(version)) {
                return CBC_HMAC_PBKDF2;
            }
            if (VERSION_GCM_NO_PBKDF2.equals(version)) {
                return GCM_FALLBACK;
            }
            if (VERSION_CBC_NO_PBKDF2.equals(version)) {
                return CBC_HMAC_FALLBACK;
            }
            return null;
        }
    }

    /**
     * 派生设备指纹。
     *
     * @param deviceFields   设备字段（{@code Build.*} 七项 + 序列号等），元素允许含 null
     * @param signatureDigest 应用签名摘要（可为 null）
     * @return 32 字节指纹；{@code MessageDigest} 不可用时返回 null
     */
    public static byte[] deviceKey(byte[][] deviceFields, byte[] signatureDigest) {
        MessageDigest md = sha256();
        if (md == null) {
            return null;
        }
        md.update("lykeke-cloud-v1".getBytes(UTF8));
        if (deviceFields != null) {
            for (byte[] field : deviceFields) {
                md.update((byte) 0x1F);
                if (field != null) {
                    md.update(field);
                }
            }
        }
        md.update((byte) 0x1F);
        if (signatureDigest != null) {
            md.update(signatureDigest);
        }
        return md.digest();
    }

    /** 清零明文密码数组（调用方在保存 / 使用完立即调用）。 */
    public static void wipe(char[] secret) {
        if (secret != null) {
            Arrays.fill(secret, '\0');
        }
    }

    /**
     * 本机加密算法报告（给设置页显示"本机走哪套"，也便于设备取证）。
     *
     * @return {@code GCM} / {@code CBC-HMAC}
     */
    public static String cipherSuiteDescription() {
        return aesGcm(Cipher.ENCRYPT_MODE, new byte[64], new byte[IV_BYTES], new byte[1]) != null
                ? "GCM" : "CBC-HMAC";
    }

    // ---------------- 内部 ----------------

    /** PBKDF2-HMAC-SHA1；不可用时返回 null 表示"请走降级路径"。 */
    private static byte[] derivePbkdf2(byte[] deviceKey, byte[] salt) {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1");
            PBEKeySpec spec = new PBEKeySpec(
                    toHex(deviceKey).toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS);
            try {
                SecretKey key = factory.generateSecret(spec);
                return key.getEncoded();
            } finally {
                spec.clearPassword();
            }
        } catch (Exception e) {
            return null;
        }
    }

    /** 降级派生：单轮 SHA-256(deviceKey || salt) 扩到 64 字节。仅在 PBKDF2 不可用时使用。 */
    private static byte[] deriveFallback(byte[] deviceKey, byte[] salt) {
        MessageDigest md = sha256();
        if (md == null) {
            return null;
        }
        md.update(deviceKey);
        md.update(salt);
        byte[] first = md.digest();
        md.reset();
        md.update(deviceKey);
        md.update(salt);
        md.update((byte) 0x02);
        byte[] second = md.digest();
        return concat(first, second);
    }

    /** AES-GCM；失败返回 null。IV 参数形态由 {@link GcmParameterSupport} 实测得出。 */
    private static byte[] aesGcm(int mode, byte[] key, byte[] iv, byte[] input) {
        int kind = GcmParameterSupport.kind();
        if (kind == GcmParameterSupport.UNAVAILABLE) {
            return null;                     // 本平台连 GCM 都造不出来：交给 CBC 分支
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(Arrays.copyOf(key, 32), "AES"),
                    GcmParameterSupport.spec(kind, iv));
            return cipher.doFinal(input);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * AES-256-CBC + HMAC-SHA256（先加密后 MAC，encrypt-then-MAC）。
     *
     * <p>密钥拆分：派生出的 64 字节里，前 32 字节做 AES key，后 32 字节做 HMAC key。
     * 输出 {@code ciphertext || MAC(前16字节)}；解密时先验 MAC 再解密——
     * 顺序不能反，否则会允许选择密文攻击。
     */
    private static byte[] cbcHmac(int mode, byte[] key, byte[] iv, byte[] input) {
        try {
            byte[] aesKey = Arrays.copyOfRange(key, 0, 32);
            byte[] macKey = Arrays.copyOfRange(key, 32, 64);
            byte[] cbcIv = cbcIv(iv);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(mode, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(cbcIv));
            if (mode == Cipher.ENCRYPT_MODE) {
                byte[] body = cipher.doFinal(input);
                byte[] mac = hmac(macKey, concat(cbcIv, body));
                return mac == null ? null : concat(body, Arrays.copyOf(mac, MAC_BYTES));
            }
            if (input.length <= MAC_BYTES) {
                return null;
            }
            byte[] body = Arrays.copyOfRange(input, 0, input.length - MAC_BYTES);
            byte[] given = Arrays.copyOfRange(input, input.length - MAC_BYTES, input.length);
            byte[] expected = hmac(macKey, concat(cbcIv, body));
            if (expected == null || !constantTimeEquals(given, Arrays.copyOf(expected, MAC_BYTES))) {
                return null;
            }
            return cipher.doFinal(body);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 密文里的 12 字节 IV 补成 CBC 要求的 16 字节。
     *
     * <p><b>为什么需要补</b>：密文格式是 GCM 与 CBC 共用的，头部固定 12 字节 IV；
     * 而 CBC 的 IV 必须正好 16 字节，传 12 字节会直接
     * {@code InvalidAlgorithmParameterException: expected IV length of 16}
     *
     * <p><b>安全性</b>：前 12 字节仍是每加密新取的随机值，IV 不会重复（CBC 的全部要求）；
     * 第 13 字节是固定标记 {@link #CBC_IV_MARKER}，第 14~16 字节补零，只作格式标识。
     */
    private static byte[] cbcIv(byte[] iv) {
        byte[] out = new byte[CBC_IV_BYTES];
        int copy = Math.min(iv.length, CBC_IV_BYTES - 1);
        System.arraycopy(iv, 0, out, 0, copy);
        out[copy] = CBC_IV_MARKER;           // 紧随随机段之后的固定标记，不覆盖随机字节
        return out;
    }

    private static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 单测入口：用给定派生密钥与 12 字节 IV 走一次 CBC 加密。
     *
     * <p>生产路径在 GCM 可用时走不到 CBC，但 API 19 实车走的就是它——这条入口让
     * {@code cbcRoundTripWorks} 能在 JVM 上直接钉住「12 字节 IV 必须补到 16」。
     *
     * @param derived 64 字节派生密钥
     * @param iv      密文头里的 12 字节 IV
     * @param plain   明文
     * @return 密文 + MAC；失败返回 null
     */
    static byte[] cbcForTest(byte[] derived, byte[] iv, byte[] plain) {
        return cbcHmac(Cipher.ENCRYPT_MODE, derived, iv, plain);
    }

    /**
     * 单测入口：CBC 解密（与 {@link #cbcForTest} 配对）。
     *
     * @param derived 64 字节派生密钥
     * @param iv      密文头里的 12 字节 IV
     * @param body    密文 + MAC
     * @return 明文；MAC 不匹配 / 解密失败返回 null
     */
    static byte[] cbcOpenForTest(byte[] derived, byte[] iv, byte[] body) {
        return cbcHmac(Cipher.DECRYPT_MODE, derived, iv, body);
    }

    /** 定长比较（防时序侧信道）；长度不同直接 false。 */
    static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length; i++) {
            diff |= a[i] ^ b[i];
        }
        return diff == 0;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            return null;
        }
    }

    /** char[] → UTF-8 字节（不经过 String，减少明文在堆上多留一份）。 */
    private static byte[] plainBytes(char[] password) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(password.length * 3);
        for (char c : password) {
            byte[] raw = String.valueOf(c).getBytes(UTF8);
            out.write(raw, 0, raw.length);
        }
        return out.toByteArray();
    }

    private static byte[] concat(byte[]... parts) {
        int total = 0;
        for (byte[] part : parts) {
            total += part.length;
        }
        byte[] out = new byte[total];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, out, offset, part.length);
            offset += part.length;
        }
        return out;
    }

    private static String toHex(byte[] raw) {
        StringBuilder sb = new StringBuilder(raw.length * 2);
        for (byte b : raw) {
            int v = b & 0xFF;
            if (v < 16) {
                sb.append('0');
            }
            sb.append(Integer.toHexString(v));
        }
        return sb.toString();
    }
}
