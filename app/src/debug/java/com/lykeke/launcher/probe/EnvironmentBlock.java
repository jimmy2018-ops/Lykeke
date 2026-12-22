package com.lykeke.launcher.probe;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.util.DisplayMetrics;

import java.security.MessageDigest;
import java.util.Locale;

/**
 * 自检页第四块：**环境**（仅 debug 源集）。
 *
 * <p><b>四件事</b>：系统版本 / API 级别 / 屏幕尺寸 / 密度；是不是平台签名；
 * 内存占用 / 可用存储。
 *
 * <p><b>「是不是平台签名」怎么判</b>：读本包自己的证书，算 SHA-256，
 * 与领克 / 吉利车机平台那一把（AOSP 公开测试密钥，
 * {@code c8a2e9bc…92ab8}，见 {@code docs/平台签名说明.md}）逐位比对。
 * <b>只读证书、不改包</b>——自检页不碰签名，只如实报「是 / 不是」。
 *
 * <p><b>为什么这一条最值钱</b>：用户拿到车机上装的是哪个包、
 * 有没有拿到平台特权，全靠这一行字回答。
 * 别的三块回答的是「功能能不能用」，这一块回答的是「这台车认不认我」。
 *
 * <p><b>内存 / 存储</b>：内存取本进程 RSS（{@code Debug.getMemoryInfo} 的 totalPss
 * 那一路，API 16+ 才有；API 19 起都有），存储取 {@code StatFs} 的可用空间。
 */
final class EnvironmentBlock extends SelfCheckBlock {

    /** 平台公签（AOSP 公开测试密钥）的证书 SHA-256，小写十六进制。 */
    private static final String PLATFORM_SHA256 =
            "c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8";

    /** 宿主上下文。 */
    private final Context context;

    /**
     * @param context 任意 Context
     */
    EnvironmentBlock(Context context) {
        this.context = context;
    }

    @Override
    String title() {
        return "④ 环境";
    }

    @Override
    String actionLabel() {
        return null;
    }

    @Override
    void onAction() {
        // 这一块全是只读，没有动作按钮（onAction 不会被调到）
    }

    @Override
    String report() {
        StringBuilder sb = new StringBuilder(320);
        sb.append("系统版本：").append(Build.VERSION.RELEASE)
                .append("（API ").append(Build.VERSION.SDK_INT).append("）").append('\n');
        sb.append("设备：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append('\n');
        sb.append("屏幕：").append(screenText()).append('\n');
        sb.append("平台签名：").append(signatureText()).append('\n');
        sb.append("内存：").append(memoryText()).append('\n');
        sb.append("可用存储：").append(storageText()).append('\n');
        return sb.toString();
    }

    /** 屏幕尺寸 + 密度。 */
    private String screenText() {
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return metrics.widthPixels + " × " + metrics.heightPixels
                + " px，密度 " + metrics.density + "（"
                + Math.round(metrics.density * 160f) + "dpi）";
    }

    /** 本包证书：是不是平台公签。 */
    private String signatureText() {
        String digest = ownCertificateSha256();
        if (digest.isEmpty()) {
            return "读不到本包证书";
        }
        if (PLATFORM_SHA256.equals(digest)) {
            return "是（平台公签，" + digest.substring(0, 16) + "…）";
        }
        return "否（不是平台公签，" + digest.substring(0, 16) + "…）";
    }

    /** 本包第一张证书的 SHA-256（小写十六进制）；读不到返回空串。 */
    @SuppressWarnings("deprecation")
    private String ownCertificateSha256() {
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageInfo(context.getPackageName(),
                    PackageManager.GET_SIGNATURES);
            if (info == null || info.signatures == null || info.signatures.length == 0) {
                return "";
            }
            Signature signature = info.signatures[0];
            if (signature == null) {
                return "";
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(signature.toByteArray());
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** 内存占用（本进程 RSS）。 */
    private String memoryText() {
        try {
            ActivityManager am = (ActivityManager) context
                    .getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return SelfCheckText.NONE;
            }
            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(info);
            return "本进程 "
                    + SelfCheckText.megabytes(android.os.Debug.getPss())
                    + " / 系统可用 " + SelfCheckText.megabytes(info.availMem);
        } catch (Exception e) {
            return SelfCheckText.NONE;
        }
    }

    /** 可用存储（内部共享存储 + 外部共享存储各一行）。 */
    private String storageText() {
        StringBuilder sb = new StringBuilder(64);
        sb.append("内部 ").append(freeOf(Environment.getDataDirectory().getPath()));
        try {
            java.io.File external = Environment.getExternalStorageDirectory();
            if (external != null) {
                sb.append("，外部 ").append(freeOf(external.getPath()));
            }
        } catch (Exception e) {
            // 外部存储拿不到就只报内部
        }
        return sb.toString();
    }

    /** 某个分区的可用空间。 */
    private static String freeOf(String path) {
        try {
            StatFs fs = new StatFs(path);
            return SelfCheckText.bytes(fs.getAvailableBytes());
        } catch (Exception e) {
            return SelfCheckText.NONE;
        }
    }

    /** API 级别（环境那一块与别处共用一句）。 */
    static String apiText() {
        return String.format(Locale.US, "%s / API %d", Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT);
    }
}
