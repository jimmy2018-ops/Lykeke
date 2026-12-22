package com.lykeke.launcher.domain;

import java.security.MessageDigest;
import java.util.Locale;

/**
 * 字符串摘要工具（domain 层，纯 Java，零 Android 依赖）。
 *
 * <p>本工程有两处需要「把一段字符串压成稳定的短标识」：封面缓存的文件名、
 * 歌词缓存的文件名。两处曾各抄一份同样的 MD5 实现，
 * 收敛到这里，改算法只需要改一个地方。
 *
 * <p>失败语义是「绝不抛异常」：系统 MD5 不可用时退化为 {@code hashCode} 的
 * 8 位十六进制。缓存文件名只要稳定唯一即可，退化后仍满足这个要求；
 * 而抛异常会把「缓存写不进去」升级成崩溃，得不偿失。
 * 需要真正密码学强度的地方（例如发布包校验）不要用本类，见 {@code update.ApkIntegrity}。
 */
public final class HexDigest {

    /** 十六进制小写查表；避免每次拼接都走 {@code Character.forDigit} 的分支。 */
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /** 退化路径的格式化模板：定长 8 位小写十六进制。 */
    private static final String FALLBACK_FORMAT = "%08x";

    private HexDigest() {
    }

    /**
     * 计算 UTF-8 字符串的 32 位小写十六进制 MD5。
     *
     * @param raw 原文；为 null 时返回空串（调用方据此判断「没有可用的标识」）
     * @return 32 位小写十六进制；MD5 不可用时退回 hashCode 的 8 位十六进制
     */
    public static String md5(String raw) {
        if (raw == null) {
            return "";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] bytes = digest.digest(raw.getBytes("UTF-8"));
            char[] out = new char[bytes.length * 2];
            for (int i = 0; i < bytes.length; i++) {
                int value = bytes[i] & 0xFF;
                out[i * 2] = HEX[value >>> 4];
                out[i * 2 + 1] = HEX[value & 0x0F];
            }
            return new String(out);
        } catch (Exception e) {
            // MD5 或 UTF-8 不可用（极少数裁剪过的运行时）：退化为定长 hashCode，
            // 仍旧稳定、仍旧小写，下游缓存命名不受影响，也不把异常抛给界面
            return String.format(Locale.US, FALLBACK_FORMAT, raw.hashCode());
        }
    }
}
