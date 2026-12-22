package com.lykeke.launcher.domain.ambient;

/**
 * Zone 键编码器：将 zone 的原始 key 编码为存储用键名的一部分。
 *
 * <p>编码规则（ARCHITECTURE.md §2.24.5A）：
 * <ul>
 *   <li>取 zone key 的 Java UTF-16 code unit（char）</li>
 *   <li>格式化为 4 位小写十六进制（不足补前导 0）</li>
 *   <li>前缀 "0x"</li>
 * </ul>
 *
 * <p>示例：
 * <ul>
 *   <li>"a" → code unit=97(0x61) → "0x0061"</li>
 *   <li>"Z" → code unit=90(0x5a) → "0x005a"</li>
 *   <li>"中" → code unit=20013(0x4e2d) → "0x4e2d"</li>
 * </ul>
 *
 * <p>本类纯工具，无状态，线程安全。
 */
public final class ZoneKeyEncoder {

    private ZoneKeyEncoder() {
    }

    /**
     * 编码 zone key 为 4 位小写十六进制字符串。
     *
     * @param zoneKey zone 的原始 key（非 null，非空）
     * @return 例如 "0x0061"
     * @throws IllegalArgumentException 若 zoneKey 为 null 或空字符串
     */
    public static String encode(String zoneKey) {
        if (zoneKey == null || zoneKey.isEmpty()) {
            throw new IllegalArgumentException("zoneKey must not be null or empty");
        }
        // 取第一个 UTF-16 code unit（Java char）。
        // 不能用 codePointAt：增补字符（surrogate pair）会得到 > 0xFFFF 的码点，
        // 与「固定 4 位小写 hex」的存储键格式冲突（§2.24.5A）。
        int codeUnit = zoneKey.charAt(0);
        return String.format("0x%04x", codeUnit);
    }

    /**
     * 解码编码后的 zone key 回原始 zone（仅用于测试/调试）。
     *
     * @param encodedZoneKey 例如 "0x0061"
     * @return 原始 zone key 字符串
     * @throws IllegalArgumentException 若格式错误
     */
    public static String decode(String encodedZoneKey) {
        if (encodedZoneKey == null || !encodedZoneKey.startsWith("0x")) {
            throw new IllegalArgumentException("encodedZoneKey must start with '0x': " + encodedZoneKey);
        }
        String hex = encodedZoneKey.substring(2);
        if (hex.length() != 4) {
            throw new IllegalArgumentException("Invalid hex in encodedZoneKey: " + encodedZoneKey);
        }
        try {
            int codeUnit = Integer.parseInt(hex, 16);
            return String.valueOf((char) codeUnit);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid hex in encodedZoneKey: " + encodedZoneKey, e);
        }
    }
}
