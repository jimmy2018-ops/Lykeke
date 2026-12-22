package com.lykeke.launcher.cloud;

/**
 * Base64 编解码（domain 层纯 Java，零 {@code android.*}）。
 *
 * <p><b>为什么不用 {@code android.util.Base64}</b>：它是 Android 类，JVM 单测里只有桩
 * （{@code returnDefaultValues = true} → 恒返回 null），用了它就没法给加密代码写真测试。
 * <b>为什么不用 {@code java.util.Base64}</b>：那是 <b>API 26</b> 才有的类，
 * 在 API 19 车机上 {@code NoClassDefFoundError}。
 *
 * <p>因此只有一条路：自己写。标准字母表、无换行、解码忽略空白与前缀 {@code data:}，
 * 解码失败返回 null（不抛异常）。
 */
final class Base64Codec {

    private static final char[] ALPHABET = {
            'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M',
            'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z',
            'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'i', 'j', 'k', 'l', 'm',
            'n', 'o', 'p', 'q', 'r', 's', 't', 'u', 'v', 'w', 'x', 'y', 'z',
            '0', '1', '2', '3', '4', '5', '6', '7', '8', '9', '+', '/'
    };

    /** 反查表：0~63 为合法值，-1 为非法。 */
    private static final int[] INDEX = new int[128];

    static {
        for (int i = 0; i < INDEX.length; i++) {
            INDEX[i] = -1;
        }
        for (int i = 0; i < ALPHABET.length; i++) {
            INDEX[ALPHABET[i]] = i;
        }
    }

    private Base64Codec() {
    }

    /**
     * 编码（无换行）。
     *
     * @param raw 原始字节
     * @return Base64 串；null / 空返回空串
     */
    static String encode(byte[] raw) {
        if (raw == null || raw.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder((raw.length + 2) / 3 * 4);
        for (int i = 0; i < raw.length; i += 3) {
            int b0 = raw[i] & 0xFF;
            int b1 = i + 1 < raw.length ? raw[i + 1] & 0xFF : 0;
            int b2 = i + 2 < raw.length ? raw[i + 2] & 0xFF : 0;
            sb.append(ALPHABET[b0 >>> 2]);
            sb.append(ALPHABET[((b0 & 0x03) << 4) | (b1 >>> 4)]);
            sb.append(i + 1 < raw.length ? ALPHABET[((b1 & 0x0F) << 2) | (b2 >>> 6)] : '=');
            sb.append(i + 2 < raw.length ? ALPHABET[b2 & 0x3F] : '=');
        }
        return sb.toString();
    }

    /**
     * 解码。忽略空白与 URL 安全变体（{@code -} / {@code _}）。
     *
     * @param text Base64 串
     * @return 原始字节；非法输入返回 null（不抛异常）
     */
    static byte[] decode(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        int len = text.length();
        byte[] out = new byte[len * 3 / 4 + 3];
        int outPos = 0;
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '=' || c == '\r' || c == '\n' || c == ' ' || c == '\t') {
                continue;
            }
            int value;
            if (c == '-') {
                value = 62;
            } else if (c == '_') {
                value = 63;
            } else if (c < 128) {
                value = INDEX[c];
            } else {
                return null;
            }
            if (value < 0) {
                return null;
            }
            buffer = (buffer << 6) | value;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[outPos++] = (byte) ((buffer >>> bits) & 0xFF);
            }
        }
        if (outPos == 0) {
            return null;
        }
        byte[] trimmed = new byte[outPos];
        System.arraycopy(out, 0, trimmed, 0, outPos);
        return trimmed;
    }
}
