package com.lykeke.launcher.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import com.lykeke.launcher.log.AppLog;

import java.io.File;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 *
 * <p>为什么必须在「交给系统安装器之前」拦：一旦拉起安装器，装不装得成由用户和系统决定，
 * 本应用拿不到任何回调（理由见 {@link InstallOutcome}）。而以下三种情况系统给的
 * 错误提示对车主毫无意义，必须由我们先说人话：
 *
 * <ul>
 *   <li><b>签名不一致</b>——系统报 {@code INSTALL_FAILED_UPDATE_INCOMPATIBLE}。
 *       真实原因通常是「先装过别人用另一把钥匙签的同名包」，唯一出路是卸载重装，
 *       而卸载会带走全部配置。必须由我们明确提示，不能让车主对着系统错误号猜。</li>
 *   <li><b>降级</b>——系统报 {@code INSTALL_FAILED_VERSION_DOWNGRADE}。
 *       更新链路上出现降级只有两种可能：发布清单被人改过，或者本地缓存了旧包。
 *       两种都不该装。</li>
 *   <li><b>包名不符</b>——下载到的是别人家的 APK。系统报
 *       {@code INSTALL_FAILED_INVALID_APK} 或干脆装成另一个应用。</li>
 * </ul>
 *
 * <p><b>平台差异</b>：
 * <ul>
 *   <li>API 28+ 用 {@code GET_SIGNING_CERTIFICATES}（含密钥轮换历史），
 *       比对时按<b>集合</b>比——轮换后的包会同时带着新旧两张证书；</li>
 *   <li>API 19~27 只有 {@code GET_SIGNATURES}，取第一张证书的 SHA-256 比。</li>
 *   两条路径都把证书算成 SHA-256 小写十六进制再比，不直接比 {@link Signature#toByteArray()}
 *   ——字节序在不同 ROM 上不保证一致，摘要才稳。
 *
 * <p>两个上下文（「本机已装的包」与「待装的新包」）各由什么提供：
 * <ul>
 *   <li>本机包：{@link #installDigest()} / {@link #installedVersionCode()}，读自己；</li>
 *   <li>新包：{@link #archiveDigest()} / {@link #archiveVersionCode()}，
 *       用 {@code getPackageArchiveInfo} 只读解析，<b>不执行</b>该 APK 的任何代码。</li>
 * </ul>
 * 单测通过 {@link #ApkArchiveProbe} 注入替身，不依赖真实 APK 文件。
 *
 * 会让用户从下载目录里挑包安装，其中「包名与本应用相同」的那一个就是本应用的升级包，
 * 必须照样过这三道校验。但把本类和它的错误码整片开成 public，等于让全工程都能绕过
 * {@code update} 包自己拼一条校验链——那是第二种口径的开始。所以对外只在
 * {@link SelfUpgradeCheck} 留一个方法、一套码，页面只能从那里过。
 */
final class ApkInstallGuard {

    private static final String TAG = "LykekeUpdate";

    /** 包名与本应用不符。 */
    static final int ERR_PACKAGE_MISMATCH = 1;

    /** 新包拿不到签名（解析失败 / 固件裁了接口）。 */
    static final int ERR_ARCHIVE_UNREADABLE = 2;

    /**
     * 新旧签名不一致，必须卸载重装。
     *
     * <p>这是本轮最要紧的一条：它给出的是「能怎么办」，不是一个错误号。
     */
    static final int ERR_SIGNATURE_MISMATCH = 3;

    /** 新包 versionCode 不大于当前，拒绝降级。 */
    static final int ERR_NOT_UPGRADE = 4;

    /**
     * 读「待装的新包」的元数据。
     *
     * <p>抽成接口是为了让单测直接喂版本号与证书摘要，不去造一个真 APK。
     */
    interface ApkArchiveProbe {
        /**
         * @param apk 待装的安装包
         * @return 解析结果；解析失败返回 null
         */
        ArchiveInfo probe(File apk);
    }

    /** 一个待装 APK 的包名 / versionCode / 签名证书集合（全部只读）。 */
    static final class ArchiveInfo {
        final String packageName;
        final long versionCode;
        final List<String> signerDigests;

        ArchiveInfo(String packageName, long versionCode, List<String> signerDigests) {
            this.packageName = packageName == null ? "" : packageName;
            this.versionCode = versionCode;
            this.signerDigests = signerDigests == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<String>(signerDigests));
        }
    }

    /** 一次校验的结论：{@link #OK} 或某个 ERR_*。 */
    static final int OK = 0;

    /**
     * 读「本机已装的包」、以及跑三道校验的<b>纯逻辑</b>。
     *
     * <p>抽成 {@link Context} 的接口替身，是为了让三道校验的顺序与判定能 JVM 单测——
     * 那三条恰恰是最不能靠人眼盯的地方（签名比对写反了不会崩，只会静默放行）。
     *
     * <p>成员只有三个读操作，没有任何写：本类不装包、不改包、不发起网络。
     */
    interface InstalledAppProbe {
        /** @return 本应用包名；拿不到时返回空串 */
        String packageName();

        /** @return 本机已装包的 versionCode；读不到返回 0 */
        long versionCode();

        /** @return 本机已装包的证书 SHA-256 集合；读不到返回空列表 */
        List<String> signerDigests();
    }

    private final ApkArchiveProbe archiveProbe;
    private final InstalledAppProbe installedProbe;

    /**
     * 生产构造。
     *
     * @param context 任意 Context（内部持应用 Context）
     */
    ApkInstallGuard(Context context) {
        this(new SystemInstalledAppProbe(context), new SystemArchiveProbe(context));
    }

    /**
     * 可注入构造：单测与后续替换平台实现用。
     *
     * @param installedProbe 本机已装包探针
     * @param archiveProbe   待装包探针
     */
    ApkInstallGuard(InstalledAppProbe installedProbe, ApkArchiveProbe archiveProbe) {
        this.installedProbe = installedProbe;
        this.archiveProbe = archiveProbe;
    }

    /**
     * 三道校验一次性过一遍：包名 → 签名 → versionCode。
     *
     * <p>顺序有讲究：包名最先（最便宜且最致命），签名次之（不一致时 versionCode
     * 再大也没用），versionCode 最后。
     *
     * @param apk 待装安装包
     * @return {@link #OK} 表示可以交给系统安装器
     */
    int check(File apk) {
        if (apk == null || !apk.isFile()) {
            return ERR_ARCHIVE_UNREADABLE;
        }
        ArchiveInfo archive = archiveProbe.probe(apk);
        if (archive == null) {
            return ERR_ARCHIVE_UNREADABLE;
        }
        String ownPackage = installedProbe.packageName();
        if (ownPackage == null || ownPackage.isEmpty()
                || !ownPackage.equals(archive.packageName)) {
            AppLog.w(TAG, "安装包包名与本应用不符，拒绝安装");
            return ERR_PACKAGE_MISMATCH;
        }
        List<String> installed = installedProbe.signerDigests();
        if (archive.signerDigests.isEmpty() || installed == null || installed.isEmpty()) {
            // 拿不到签名就无法证明「装上去不会变成另一个应用」，一律拦下
            return ERR_ARCHIVE_UNREADABLE;
        }
        if (!signersMatch(installed, archive.signerDigests)) {
            AppLog.w(TAG, "安装包签名与本机不一致，需卸载重装");
            return ERR_SIGNATURE_MISMATCH;
        }
        if (archive.versionCode <= installedProbe.versionCode()) {
            AppLog.w(TAG, "安装包 versionCode 未递增，拒绝降级");
            return ERR_NOT_UPGRADE;
        }
        return OK;
    }

    /**
     * 新旧签名是否存在<b>至少一张</b>共同证书。
     *
     * <p>为什么不是「集合完全相等」：签名密钥轮换（API 28+）之后，新包会同时带
     * 新证书与旧证书，而本机装的旧版只有旧证书。按「有交集即可」判，
     * 轮换场景与普通升级都能通过；真正的冒名包与我们没有任何共同证书，照样拦下。
     */
    static boolean signersMatch(List<String> installed, List<String> archive) {
        if (installed == null || archive == null) {
            return false;
        }
        for (String candidate : archive) {
            if (candidate != null && !candidate.isEmpty() && installed.contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    // ---------------- 本机侧：生产探针实现 ----------------

    /**
     * 生产探针：读本应用自己（{@code getPackageInfo}）。
     *
     * {@link #ApkInstallGuard(Context)} <b>在任何版本上都会构造</b>，所以标注在一张
     * 「所有版本都会加载的类」上没有运行时意义，只是骗 lint 闭嘴。真正 API 28 才有的
     * 方法引用必须全部关进 {@link Api28}（那个类在 19 上连装载都不会发生）。
     *
     * <p>{@code GET_SIGNING_CERTIFICATES} 是 API 28 才有的常量，因此两个分支各写完整，
     * 不做「共用一个 flags 变量」——低版本上不去试探不存在的接口。
     */
    private static final class SystemInstalledAppProbe implements InstalledAppProbe {

        private final Context context;

        SystemInstalledAppProbe(Context context) {
            Context app = context == null ? null : context.getApplicationContext();
            this.context = app != null ? app : context;
        }

        @Override
        public String packageName() {
            return context == null ? "" : context.getPackageName();
        }

        @Override
        public long versionCode() {
            if (context == null) {
                return 0L;
            }
            try {
                PackageInfo info = context.getPackageManager()
                        .getPackageInfo(context.getPackageName(), 0);
                if (info == null) {
                    return 0L;
                }
                // API 28 起有 long 版；低版本只有 int 版，本项目 versionCode 远小于 2^31
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? Api28.longVersionCodeOf(info) : info.versionCode;
            } catch (Exception e) {
                AppLog.w(TAG, "读取本机 versionCode 失败: " + e.getClass().getSimpleName());
                return 0L;
            }
        }

        @Override
        public List<String> signerDigests() {
            if (context == null) {
                return Collections.emptyList();
            }
            try {
                PackageManager pm = context.getPackageManager();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    return Api28.signerDigestsOf(pm, context.getPackageName());
                }
                PackageInfo info = pm.getPackageInfo(context.getPackageName(),
                        PackageManager.GET_SIGNATURES);
                return digestsOfLegacy(info == null ? null : info.signatures);
            } catch (Exception e) {
                AppLog.w(TAG, "读取本机签名失败: " + e.getClass().getSimpleName());
                return Collections.emptyList();
            }
        }
    }

    /** API 19~27：只有一张（实际是数组，多签名时多张）证书。 */
    private static List<String> digestsOfLegacy(Signature[] signatures) {
        List<String> digests = new ArrayList<String>();
        addDigests(digests, signatures);
        return digests;
    }

    private static void addDigests(List<String> out, Signature[] signatures) {
        if (signatures == null) {
            return;
        }
        for (Signature signature : signatures) {
            String digest = sha256Of(signature);
            if (!digest.isEmpty() && !out.contains(digest)) {
                out.add(digest);
            }
        }
    }

    /** 证书字节的 SHA-256（小写十六进制）；失败返回空串。 */
    static String sha256Of(Signature signature) {
        if (signature == null) {
            return "";
        }
        try {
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

    /** 生产探针：{@code getPackageArchiveInfo} 只读解析，不执行 APK 里的任何代码。 */
    private static final class SystemArchiveProbe implements ApkArchiveProbe {

        private final Context context;

        SystemArchiveProbe(Context context) {
            this.context = context;
        }

        @Override
        public ArchiveInfo probe(File apk) {
            if (context == null || apk == null || !apk.isFile()) {
                return null;
            }
            try {
                PackageManager pm = context.getPackageManager();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    return Api28.probeArchive(pm, apk);
                }
                // API 19~27：只有 GET_SIGNATURES
                PackageInfo info = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                        PackageManager.GET_SIGNATURES);
                if (info == null) {
                    return null;
                }
                return new ArchiveInfo(info.packageName, info.versionCode,
                        digestsOfLegacy(info.signatures));
            } catch (Exception e) {
                AppLog.w(TAG, "解析待装安装包失败: " + e.getClass().getSimpleName());
                return null;
            }
        }
    }

    /**
     * API 28 才有的那一整套方法引用（{@code getLongVersionCode} /
     * {@code GET_SIGNING_CERTIFICATES} / {@code SigningInfo}）的唯一落点。
     *
     * <p><b>为什么必须是一个独立的嵌套类，而不是在调用点外面套
     * 在<b>类校验期</b>就解析整个方法体的方法引用，不看分支走不走得到。原来的写法
     * （三元表达式 {@code SDK_INT >= P ? info.getLongVersionCode() : info.versionCode}、
     * 以及 {@code SystemArchiveProbe.probeApi28} 内联在同一个类里）在 19 上实测打印：
     *
     * <pre>
     * Could not find method android.content.pm.PackageInfo.getLongVersionCode,
     *   referenced from method ...ApkInstallGuard$SystemInstalledAppProbe.versionCode
     * Could not find method android.content.pm.PackageInfo.getLongVersionCode,
     *   referenced from method ...ApkInstallGuard$SystemArchiveProbe.probeApi28
     * </pre>
     *
     * <p>多数 ROM 把这条降级成警告，但它是「靠固件宽容」而不是靠代码正确；某些固件会把它
     * 升级成 {@code NoSuchMethodError}（{@code Error}，外层 {@code catch (Exception)} 接不住）。
     * 收进本类之后，19 上这个类<b>连装载都不会发生</b>，与
     * {@code data/PackageArchiveProbe.Api28} 完全同一口径。
     */
    @android.annotation.TargetApi(Build.VERSION_CODES.P)
    private static final class Api28 {

        private Api28() {
        }

        /** {@code PackageInfo#getLongVersionCode}（API 28+）。 */
        static long longVersionCodeOf(PackageInfo info) {
            return info.getLongVersionCode();
        }

        /** 读本机已装包的证书集合（{@code GET_SIGNING_CERTIFICATES}，API 28+）。 */
        static List<String> signerDigestsOf(PackageManager pm, String packageName)
                throws android.content.pm.PackageManager.NameNotFoundException {
            PackageInfo info = pm.getPackageInfo(packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES);
            return digestsOfSigningInfo(info);
        }

        /** 解析待装安装包的元数据（{@code GET_SIGNING_CERTIFICATES} + long 版本号，API 28+）。 */
        static ArchiveInfo probeArchive(PackageManager pm, File apk) {
            PackageInfo info = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            if (info == null) {
                return null;
            }
            return new ArchiveInfo(info.packageName, info.getLongVersionCode(),
                    digestsOfSigningInfo(info));
        }

        /**
         * 取「当前签名者 + 历史签名者」的全部证书（API 28+）。
         *
         * <p>轮换过的包会同时带新旧证书：本机装的旧版只有旧证书，按「有交集即可」判就够。
         */
        static List<String> digestsOfSigningInfo(PackageInfo info) {
            if (info == null || info.signingInfo == null) {
                return Collections.emptyList();
            }
            List<String> digests = new ArrayList<String>();
            addDigests(digests, info.signingInfo.getApkContentsSigners());
            addDigests(digests, info.signingInfo.getSigningCertificateHistory());
            return digests;
        }
    }
}
