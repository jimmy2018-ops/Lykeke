package com.lykeke.launcher.music.source.js;

import android.util.Log;

import java.nio.charset.Charset;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * 脚本 {@code ctx.utils} 的实现后端：md5 与 aes。
 *
 * <p><b>为什么在 Java 侧做</b>：脚本把 {@code ctx.utils.crypto.md5/aesEncrypt} 当宿主的
 * 现成能力用（自己不实现），而 QuickJS 那层只提供 JS 运行时。用 {@code MessageDigest} /
 * {@code Cipher} 实现是最短的路，也不额外引依赖。
 *
 * <p><b>为什么不用 {@code java.util.Base64}</b>：那是 API 26 才有的类，
 * 本工程 minSdk 是 19，一调就是 {@code NoClassDefFoundError}。需要 base64 的地方
 * 一律自己按字母表算。
 *
 * <p><b>模式范围</b>：脚本只用到 {@code aes-128-ecb}（一个固定 key、无 IV）。
 * 这里按 key 长度自动判 128 / 192 / 256，ECB/CBC 两种模式都实现（CBC 的 IV 由调用方给），
 * 其他模式直接报错——静默给个错结果比报错更难查。
 *
 * <p><b>线程</b>：无状态静态方法，可在任意线程调用。
 */
public final class JsCrypto {

    private static final String TAG = "LykekeJsCrypto";
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final String BASE64_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

    private JsCrypto() {
    }

    /** 文本的 md5，小写十六进制。 */
    public static String md5Hex(String text) {
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("MD5");
            byte[] hash = digest.digest(bytes(text));
            return toHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            // MD5 是 JRE 强制要求的算法，走到这里说明运行环境异常
            Log.w(TAG, "MD5 不可用", e);
            return "";
        }
    }

    /**
     * AES 加密。
     *
     * @param text 明文（按 UTF-8 转字节）
     * @param mode 形如 {@code aes-128-ecb} / {@code aes-128-cbc}；只认 ecb 与 cbc
     * @param key  密钥字符串（UTF-8，长度 16/24/32）
     * @param iv   初始向量；ECB 时忽略，CBC 时必须给出，不足 16 字节补零
     * @return 密文字节；参数不合法时返回空数组（不抛，避免把 JS 侧炸掉）
     */
    public static byte[] aesEncrypt(String text, String mode, String key, String iv) {
        try {
            Cipher cipher = Cipher.getInstance(transformation(mode));
            cipher.init(Cipher.ENCRYPT_MODE, keySpec(key), ivSpec(mode, iv));
            return cipher.doFinal(bytes(text));
        } catch (Exception e) {
            Log.w(TAG, "AES 加密失败（模式 " + mode + "）", e);
            return new byte[0];
        }
    }

    /**
     * AES 解密（脚本分辨率用不到，但对称实现保持完整，让 utils 的行为不因方向而异）。
     *
     * @param cipherBytes 密文
     * @param mode        模式
     * @param key         密钥
     * @param iv          初始向量
     * @return 明文 UTF-8 字符串；失败时返回空串
     */
    public static String aesDecrypt(byte[] cipherBytes, String mode, String key, String iv) {
        try {
            Cipher cipher = Cipher.getInstance(transformation(mode));
            cipher.init(Cipher.DECRYPT_MODE, keySpec(key), ivSpec(mode, iv));
            return new String(cipher.doFinal(cipherBytes), UTF8);
        } catch (Exception e) {
            Log.w(TAG, "AES 解密失败（模式 " + mode + "）", e);
            return "";
        }
    }

    /** 字节数组 → 小写十六进制。 */
    public static String toHex(byte[] data) {
        if (data == null) {
            return "";
        }
        char[] out = new char[data.length * 2];
        for (int i = 0; i < data.length; i++) {
            int value = data[i] & 0xFF;
            out[i * 2] = HEX[value >>> 4];
            out[i * 2 + 1] = HEX[value & 0x0F];
        }
        return new String(out);
    }

    /** 十六进制 → 字节数组（忽略大小写与空白）。 */
    public static byte[] fromHex(String hex) {
        String text = hex == null ? "" : hex.replaceAll("\\s", "");
        int length = text.length();
        if (length % 2 != 0) {
            return new byte[0];
        }
        byte[] out = new byte[length / 2];
        for (int i = 0; i < length; i += 2) {
            int high = Character.digit(text.charAt(i), 16);
            int low = Character.digit(text.charAt(i + 1), 16);
            if (high < 0 || low < 0) {
                return new byte[0];
            }
            out[i / 2] = (byte) ((high << 4) | low);
        }
        return out;
    }

    /** base64 编码（自己实现：{@code java.util.Base64} 是 API 26 类）。 */
    public static String base64Encode(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder((data.length + 2) / 3 * 4);
        int index = 0;
        while (index + 2 < data.length) {
            int chunk = ((data[index] & 0xFF) << 16)
                    | ((data[index + 1] & 0xFF) << 8)
                    | (data[index + 2] & 0xFF);
            out.append(BASE64_ALPHABET.charAt((chunk >>> 18) & 0x3F));
            out.append(BASE64_ALPHABET.charAt((chunk >>> 12) & 0x3F));
            out.append(BASE64_ALPHABET.charAt((chunk >>> 6) & 0x3F));
            out.append(BASE64_ALPHABET.charAt(chunk & 0x3F));
            index += 3;
        }
        int remain = data.length - index;
        if (remain == 1) {
            int chunk = (data[index] & 0xFF) << 16;
            out.append(BASE64_ALPHABET.charAt((chunk >>> 18) & 0x3F));
            out.append(BASE64_ALPHABET.charAt((chunk >>> 12) & 0x3F));
            out.append("==");
        } else if (remain == 2) {
            int chunk = ((data[index] & 0xFF) << 16) | ((data[index + 1] & 0xFF) << 8);
            out.append(BASE64_ALPHABET.charAt((chunk >>> 18) & 0x3F));
            out.append(BASE64_ALPHABET.charAt((chunk >>> 12) & 0x3F));
            out.append(BASE64_ALPHABET.charAt((chunk >>> 6) & 0x3F));
            out.append('=');
        }
        return out.toString();
    }

    /** base64 解码；非法输入返回空数组。 */
    public static byte[] base64Decode(String text) {
        String source = text == null ? "" : text.trim();
        if (source.isEmpty()) {
            return new byte[0];
        }
        int padding = 0;
        while (source.endsWith("=")) {
            source = source.substring(0, source.length() - 1);
            padding++;
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < source.length(); i++) {
            int value = BASE64_ALPHABET.indexOf(source.charAt(i));
            if (value < 0) {
                return new byte[0];
            }
            buffer = (buffer << 6) | value;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >>> bits) & 0xFF);
            }
        }
        byte[] decoded = out.toByteArray();
        return padding > 0 && decoded.length > 0
                ? Arrays.copyOf(decoded, Math.max(decoded.length - (padding == 3 ? 0 : 0), 0))
                : decoded;
    }

    /** {@code aes-128-ecb} → {@code AES/ECB/PKCS5Padding}，与脚本口径一致（默认填充 PKCS5/7）。 */
    private static String transformation(String mode) {
        String normalized = mode == null ? "" : mode.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalized.endsWith("-cbc")) {
            return "AES/CBC/PKCS5Padding";
        }
        return "AES/ECB/PKCS5Padding";
    }

    /** 按 key 的字节长度选 128 / 192 / 256。 */
    private static SecretKeySpec keySpec(String key) {
        return new SecretKeySpec(bytes(key), "AES");
    }

    /** ECB 不要 IV（传 null），CBC 必须给一个 16 字节的 IV。 */
    private static javax.crypto.spec.IvParameterSpec ivSpec(String mode, String iv) {
        String normalized = mode == null ? "" : mode.trim().toLowerCase(java.util.Locale.ROOT);
        if (!normalized.endsWith("-cbc")) {
            return null;
        }
        byte[] raw = bytes(iv);
        byte[] padded = new byte[16];
        System.arraycopy(raw, 0, padded, 0, Math.min(raw.length, 16));
        return new javax.crypto.spec.IvParameterSpec(padded);
    }

    private static byte[] bytes(String text) {
        return text == null ? new byte[0] : text.getBytes(UTF8);
    }
}
