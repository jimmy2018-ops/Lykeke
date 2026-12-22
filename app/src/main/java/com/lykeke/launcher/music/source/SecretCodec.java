package com.lykeke.launcher.music.source;

import java.io.UnsupportedEncodingException;

/**
 * 密码落盘前的混淆（<b>不是加密</b>）。
 *
 * <p>先把话说清楚：<b>这不是加密，只是混淆</b>。密钥就写在本类里、随 APK 一起发出去，
 * 任何人把 APK 解开都能读到它、照着还原。它挡不住一个手上握着这台车机的人。
 *
 * <p><b>那为什么够用</b>——威胁模型按「谁会看到这个文件」来排，三种情况它都挡得住：
 * <ol>
 *   <li><b>落在偏好文件里的明文</b>：{@code /data/data/…/shared_prefs/*.xml} 在 root 机器上
 *       随手就能 {@code cat}。混淆之后至少不会一眼看到密码，截屏、日志、粘贴配置时也不会
 *       顺手带出去；</li>
 *   <li><b>备份与迁移</b>：用户把整个应用目录拷到电脑上发给人看，明文密码会跟着走；</li>
 *   <li><b>误把配置打进日志或崩溃报告</b>：本类保证「落盘形态」永远是一串
 *       {@code ob1.} 开头的 Base64，即使被打印出来也不含明文。</li>
 * </ol>
 *
 * <p><b>为什么不做得更强</b>：真正的加密要求密钥不与应用在一起，而车机没有可信硬件
 * （没有 Keystore 的硬件 backing、没有用户登录口令可派生）。用 {@code AndroidKeyStore}
 * 做的话，密钥还是躺在同一块闪存上，攻击者拿到 root 后一样能读——多一层 API 只换来
 * 「看起来安全」，还把本类从「能在 JVM 上单测」变成「只能在真机上测」。
 * 所以这里选择诚实：<b>混淆，不冒充加密</b>，并在代码、文档、交付结论里都写明。
 *
 * <p><b>落盘形态</b>：{@code ob1.} + Base64(8 字节随机盐 ‖ 密文)。
 * 每次写入都换新盐，于是同一个密码两次落盘的字节不同（看不出「两个来源用了同一个密码」）。
 *
 * <p><b>向后兼容</b>：没有 {@code ob1.} 前缀的值一律按<b>历史明文</b>原样返回。
 * 老版本写下的配置因此不会被本轮改动弄失效（读得出来就能正常登录），
 * 下次保存时自然升级成混淆形态。
 *
 * <p><b>纯函数，零 {@code android.*}</b>：可 JVM 单测。
 */
public final class SecretCodec {

    /** 落盘前缀。改了它就是换格式，必须同时提供升级路径。 */
    public static final String PREFIX = "ob1.";

    /** 盐长度（字节）。 */
    static final int SALT_BYTES = 8;

    /**
     * 混淆密钥。
     *
     * <p><b>它是公开的</b>——反编译 APK 就能读到。放在这里只是为了让偏好文件里不再是明文，
     * 不承担任何机密职责。真正的机密（平台签名口令、发布密钥）从不经过本类。
     *
     * 已经存进车机的云盘密码是用它算出来的。改掉它 = 老用户存过的密码全部解不开，
     * 表现为「升级后云盘突然连不上，还得重新输一遍密码」。用户看不到这串盐，
     * 所以不拿「名字一致」去换「用户重新配一次服务器」。理由见
     */
    private static final String KEY = "lynkco.music.source.v1";

    private SecretCodec() {
    }

    /**
     * 把密码混淆成落盘形态。
     *
     * @param plain 明文密码；{@code null} 或空串返回空串（空密码不落盘任何内容）
     * @return {@code ob1.} 开头的 Base64；输入为空时返回空串
     */
    public static String encode(String plain) {
        if (plain == null || plain.isEmpty()) {
            return "";
        }
        byte[] salt = randomSalt();
        byte[] secret = utf8(plain);
        byte[] cipher = new byte[secret.length];
        byte[] pad = keystream(salt, secret.length);
        for (int k = 0; k < secret.length; k++) {
            cipher[k] = (byte) (secret[k] ^ pad[k]);
        }
        byte[] payload = new byte[salt.length + cipher.length];
        System.arraycopy(salt, 0, payload, 0, salt.length);
        System.arraycopy(cipher, 0, payload, salt.length, cipher.length);
        return PREFIX + base64(payload);
    }

    /**
     * 还原密码。
     *
     * @param stored 落盘值；可以是 {@code null}、空串、历史明文或 {@code ob1.} 形态
     * @return 明文密码；空输入返回空串；形态损坏（截断 / 非 Base64 / 盐缺失）也返回空串，
     *         由调用方按「没配密码」处理——抛异常会在冷启动读配置时把整个音乐页弄崩
     */
    public static String decode(String stored) {
        if (stored == null || stored.isEmpty()) {
            return "";
        }
        if (!isObfuscated(stored)) {
            return stored;                        // 历史明文：原样返回，下次保存时升级
        }
        byte[] payload = unBase64(stored.substring(PREFIX.length()));
        if (payload == null || payload.length <= SALT_BYTES) {
            return "";
        }
        byte[] salt = new byte[SALT_BYTES];
        System.arraycopy(payload, 0, salt, 0, SALT_BYTES);
        int length = payload.length - SALT_BYTES;
        byte[] pad = keystream(salt, length);
        byte[] plain = new byte[length];
        for (int k = 0; k < length; k++) {
            plain[k] = (byte) (payload[SALT_BYTES + k] ^ pad[k]);
        }
        return fromUtf8(plain);
    }

    /**
     * 这个落盘值是不是混淆形态。
     *
     * @param stored 落盘值
     * @return {@code true} 表示需要 {@link #decode} 还原；历史明文返回 {@code false}
     */
    public static boolean isObfuscated(String stored) {
        return stored != null && stored.startsWith(PREFIX);
    }

    /** 8 字节随机盐（{@code java.util.Random} 足够：盐只需「每次不同」，不需要密码学强度）。 */
    static byte[] randomSalt() {
        byte[] salt = new byte[SALT_BYTES];
        new java.util.Random().nextBytes(salt);
        return salt;
    }

    /**
     * 由盐推出的密钥流：{@code md5(KEY ‖ salt ‖ 计数器)} 反复拼接。
     *
     * <p>用 md5 只是因为它到处都有、够快；这里的强度要求与「盐每次不同」一条，
     * 不承担任何密码学职责。
     */
    static byte[] keystream(byte[] salt, int length) {
        byte[] out = new byte[length];
        int filled = 0;
        int counter = 0;
        while (filled < length) {
            byte[] block = md5(utf8(KEY), salt, new byte[]{(byte) counter});
            int take = Math.min(block.length, length - filled);
            System.arraycopy(block, 0, out, filled, take);
            filled += take;
            counter++;
        }
        return out;
    }

    /** 三段拼接后做 MD5。 */
    private static byte[] md5(byte[] a, byte[] b, byte[] c) {
        byte[] joined = new byte[a.length + b.length + c.length];
        System.arraycopy(a, 0, joined, 0, a.length);
        System.arraycopy(b, 0, joined, a.length, b.length);
        System.arraycopy(c, 0, joined, a.length + b.length, c.length);
        try {
            return java.security.MessageDigest.getInstance("MD5").digest(joined);
        } catch (Exception e) {
            // 极少数裁剪过的运行时：退化成 hashCode，仍然稳定，不会抛给界面
            return String.valueOf(new String(joined).hashCode()).getBytes();
        }
    }

    /** UTF-8 编码。 */
    private static byte[] utf8(String text) {
        try {
            return text.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            return text.getBytes();
        }
    }

    /** UTF-8 解码；非法字节序列退化成替换字符，不抛。 */
    private static String fromUtf8(byte[] bytes) {
        try {
            return new String(bytes, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return new String(bytes);
        }
    }

    /** Base64 编码（标准字母表、不换行）。不用 {@code android.util.Base64}：那是平台类。 */
    static String base64(byte[] bytes) {
        final String table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder sb = new StringBuilder((bytes.length + 2) / 3 * 4);
        int i = 0;
        while (i + 2 < bytes.length) {
            int triple = ((bytes[i] & 0xFF) << 16) | ((bytes[i + 1] & 0xFF) << 8) | (bytes[i + 2] & 0xFF);
            sb.append(table.charAt((triple >> 18) & 0x3F));
            sb.append(table.charAt((triple >> 12) & 0x3F));
            sb.append(table.charAt((triple >> 6) & 0x3F));
            sb.append(table.charAt(triple & 0x3F));
            i += 3;
        }
        int rest = bytes.length - i;
        if (rest == 1) {
            int triple = (bytes[i] & 0xFF) << 16;
            sb.append(table.charAt((triple >> 18) & 0x3F));
            sb.append(table.charAt((triple >> 12) & 0x3F));
            sb.append("==");
        } else if (rest == 2) {
            int triple = ((bytes[i] & 0xFF) << 16) | ((bytes[i + 1] & 0xFF) << 8);
            sb.append(table.charAt((triple >> 18) & 0x3F));
            sb.append(table.charAt((triple >> 12) & 0x3F));
            sb.append(table.charAt((triple >> 6) & 0x3F));
            sb.append('=');
        }
        return sb.toString();
    }

    /**
     * Base64 解码。
     *
     * @param text 编码串
     * @return 字节数组；遇到任何非法字符 / 长度不对返回 {@code null}（不抛）
     */
    static byte[] unBase64(String text) {
        if (text == null || text.isEmpty()) {
            return new byte[0];                   // 空串是「零字节」，不是「坏数据」
        }
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == '=') {
            end--;
        }
        if (end % 4 == 1) {
            return null;                          // 4k+1 个有效字符不可能是合法 Base64
        }
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(end * 3 / 4 + 3);
        int buffer = 0;
        int bits = 0;
        for (int k = 0; k < end; k++) {
            int value = valueOf(text.charAt(k));
            if (value < 0) {
                return null;
            }
            buffer = (buffer << 6) | value;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >> bits) & 0xFF);
            }
        }
        return out.toByteArray();
    }

    /** Base64 字符 → 6 位值；非法字符返回 -1。 */
    private static int valueOf(char c) {
        if (c >= 'A' && c <= 'Z') {
            return c - 'A';
        }
        if (c >= 'a' && c <= 'z') {
            return c - 'a' + 26;
        }
        if (c >= '0' && c <= '9') {
            return c - '0' + 52;
        }
        if (c == '+') {
            return 62;
        }
        if (c == '/') {
            return 63;
        }
        return -1;
    }
}
