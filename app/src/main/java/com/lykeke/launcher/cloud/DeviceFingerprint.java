package com.lykeke.launcher.cloud;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import java.security.MessageDigest;

/**
 * 设备指纹的来源（数据与平台层：这是 {@code cloud} 包里唯一碰 {@code android.os.Build}
 * 与 {@code PackageManager} 的地方）。
 *
 * <p><b>为什么要单独一个类</b>：{@link CloudCredentialCodec} 是纯 Java 的（可 JVM 单测），
 * 指纹从哪来必须由平台层喂进去。把 {@code Build} 的读取塞进 Codec 会让它立刻不可测。
 *
 * <p><b>字段选择</b>：只用 {@code Build} 的七个静态字段 + 序列号（取不到用常量）
 * 与应用签名摘要——这七项在车机 ROM 上都是编译期常量，不会因为换 SIM 卡、换蓝牙配对
 * 而变。**不收**MAC 地址 / ANDROID_ID / IMEI：前者 API 23+ 返回假值、
 * 后两者要权限且属于隐私标识（{@code 项目约定.md} §3 日志脱敏红线）。
 *
 * <p><b>签名摘要怎么取</b>：
 * <ul>
 *   <li>API 28+：{@code GET_SIGNING_CERTIFICATES} + {@code getApkContentsSigners()}</li>
 *   <li>API 19~27：{@code GET_SIGNATURES}</li>
 *   <li>两条都失败：返回 null，{@link CloudCredentialCodec#deviceKey} 会跳过它，
 *       指纹只由设备字段构成——<b>不因为取签名失败就拒绝存密码</b></li>
 * </ul>
 */
public final class DeviceFingerprint {

    private DeviceFingerprint() {
    }

    /**
     * 造出设备指纹。
     *
     * @param context 任意 Context；null 时只用 {@code Build} 字段
     * @return 32 字节指纹；连 {@code MessageDigest} 都拿不到时返回 null
     */
    public static byte[] of(Context context) {
        byte[][] fields = deviceFields();
        return CloudCredentialCodec.deviceKey(fields, signatureDigest(context));
    }

    /**
     * 参与指纹的设备字段。
     *
     * @return 字段数组；每项都不为 null（取不到时给空数组）
     */
    static byte[][] deviceFields() {
        return new byte[][]{
                utf8(Build.BOARD),
                utf8(Build.BRAND),
                utf8(Build.DEVICE),
                utf8(Build.HARDWARE),
                utf8(Build.MANUFACTURER),
                utf8(Build.MODEL),
                utf8(Build.PRODUCT),
                utf8(serial())
        };
    }

    /**
     * 序列号：{@code Build.SERIAL} 在 API 26+ 需要 {@code READ_PHONE_STATE}，
     * 拿不到时这里直接给常量而不是抛异常。
     *
     * @return 序列号或 {@code "no-serial"}
     */
    @SuppressWarnings("deprecation")
    private static String serial() {
        try {
            String serial = Build.SERIAL;
            return serial == null || serial.isEmpty() || "unknown".equals(serial)
                    ? "no-serial" : serial;
        } catch (Throwable ignored) {
            return "no-serial";
        }
    }

    /**
     * 签名摘要：第一个证书的 SHA-256（32 字节）。
     *
     * @param context 任意 Context
     * @return 摘要；取不到返回 null
     */
    static byte[] signatureDigest(Context context) {
        if (context == null) {
            return null;
        }
        try {
            Context app = context.getApplicationContext();
            Context base = app != null ? app : context;
            PackageManager pm = base.getPackageManager();
            if (pm == null) {
                return null;
            }
            String pkg = base.getPackageName();
            Signature[] signatures = readSignatures(pm, pkg);
            if (signatures == null || signatures.length == 0 || signatures[0] == null) {
                return null;
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(signatures[0].toByteArray());
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 按版本取签名数组；任何异常返回 null。 */
    @SuppressWarnings("deprecation")
    private static Signature[] readSignatures(PackageManager pm, String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                if (info != null && info.signingInfo != null) {
                    return info.signingInfo.getApkContentsSigners();
                }
            }
            PackageInfo legacy = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
            return legacy == null ? null : legacy.signatures;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static byte[] utf8(String value) {
        return value == null ? new byte[0]
                : value.getBytes(java.nio.charset.Charset.forName("UTF-8"));
    }
}
