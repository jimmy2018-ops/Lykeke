package com.lykeke.launcher.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import androidx.core.content.FileProvider;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import java.io.File;

/**
 * 引导安装（data 与平台层）。
 *
 * <p><b>默认形态</b>：本应用装不了「静默安装」时，只能把安装包交给系统的包安装器，
 * 由用户确认。做法是标准的 {@code Intent.ACTION_VIEW} +
 * {@code application/vnd.android.package-archive}。
 *
 * {@link ICapabilityGate#FEATURE_SILENT_INSTALL}（{@code INSTALL_PACKAGES}，
 * {@code signature|privileged} 级）时先试静默装；静默那条路<b>任何一步不顺就原地退回</b>
 * 下面的系统安装器路径，用户不会「点了没反应」。
 *
 * <p><b>没有那条权限时行为一字未变</b>：静默分支连调都不会被调到
 * （判据与顺序都在 {@link InstallRoute} 里，由 {@code InstallRouteTest} 逐条钉住）。
 * 装前的完整性 / 摘要 / 包名 / 签名 / versionCode 校验在 {@link UpdateManager#install()}
 * 里、在本类之前就跑完了——能静默不等于可以不防篡改，这条顺序不在本类手上。
 *
 * <p><b>系统版本差异</b>都问 {@link ICapabilityGate}，本类不判 {@code Build.VERSION.SDK_INT}：
 * <ul>
 *   <li>{@link ICapabilityGate#FEATURE_FILE_PROVIDER}（API 24+）：跨应用共享文件必须用
 *       {@code content://} URI，否则系统抛 FileUriExposedException；低版本用
 *       {@code Uri.fromFile}。共享路径见 {@code res/xml/file_paths.xml}。</li>
 *   <li>{@link ICapabilityGate#FEATURE_INSTALL_PACKAGES_PERM}（API 26+）：要用户先在系统
 *       设置里放行本应用「安装未知应用」；未放行时不硬弹安装器，而是返回
 *       {@link #ERR_NO_PERMISSION}，由界面用 {@link #unknownSourcesIntent()} 引导。
 *       低版本是安装时授权，无需这一步。</li>
 *   <li>{@link ICapabilityGate#FEATURE_SILENT_INSTALL}：平台签名那一档，只问探针。</li>
 * </ul>
 *
 * <p>只安装本应用自己的新版本，不安装任何第三方包。
 */
public class ApkInstaller implements UpdateManager.Installer {

    private static final String TAG = "LykekeUpdate";

    /** 已把安装包交给系统安装器，安装由用户确认。 */
    public static final int OK = 0;

    /**
     *
     * <p><b>为什么不复用 {@link #OK}</b>：这两件事在界面上是两句话——
     * 「已提交，装完自动生效」与「已打开安装器，请在安装器里确认」。合成一个码，
     * 用户在没有安装器的车机上会去找一个根本没出现的安装器。语义也要分开：
     * {@code OK} 只表示「安装器已打开」，本码表示「包已交给系统的包管理器」。
     */
    public static final int OK_SILENT = 5;

    /**
     * 静默那条路走不通（无平台签名 / 反射对不上 / 系统拒绝），需要退回系统安装器。
     *
     * <p>它是<b>内部状态码</b>，不会作为 {@link #install(File)} 的返回值出现——
     * 走到这一步时调用方已经接着走了系统安装器路径。出现在这里是因为
     * {@link InstallRoute} 要一个能表达「这次没成」的值。
     */
    public static final int ERR_SILENT_UNSUPPORTED = 6;

    /** 安装包文件不存在或不可读。 */
    public static final int ERR_FILE = 1;

    /** 用户还没放行「安装未知应用」，需要引导去系统设置。 */
    public static final int ERR_NO_PERMISSION = 2;

    /** 系统里没有能响应安装请求的安装器。 */
    public static final int ERR_NO_INSTALLER = 3;

    /** 生成共享 URI 失败（FileProvider 未配置或路径不在授权范围内）。 */
    public static final int ERR_URI = 4;

    /** APK 的系统 MIME 类型，公开常量，安装器据此识别。 */
    private static final String MIME_APK = "application/vnd.android.package-archive";

    /** FileProvider 授权名后缀，须与 AndroidManifest 中的 authorities 一致。 */
    private static final String AUTHORITY_SUFFIX = ".fileprovider";

    /** 未知来源设置页的包名参数前缀。 */
    private static final String PACKAGE_SCHEME = "package:";

    private final Context context;
    private final ICapabilityGate gate;

    /**
     * @param context 任意 Context（内部统一持应用 Context，避免泄漏页面）
     * @param gate    能力门；传 null 用进程单例
     */
    public ApkInstaller(Context context, ICapabilityGate gate) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
        this.gate = gate != null ? gate : CapabilityGate.getInstance();
    }

    @Override
    public int install(final File apk) {
        if (context == null || apk == null || !apk.isFile()) {
            return ERR_FILE;
        }
        // 「有没有那条权限」「先走哪条」「失败了退到哪」三件事全在 InstallRoute 一处，
        // 本方法只剩两条具体动作。
        final boolean silent = gate.can(ICapabilityGate.FEATURE_SILENT_INSTALL);
        return InstallRoute.install(silent,
                new InstallRoute.Attempt() {
                    @Override
                    public int attempt() {
                        return new SilentInstaller(context).install(apk);
                    }
                },
                new InstallRoute.Attempt() {
                    @Override
                    public int attempt() {
                        return installViaSystemInstaller(apk);
                    }
                });
    }

    /**
     *
     * <p>静默那条走不通时回到这里；没有平台签名的车机上，这里是<b>唯一</b>的路径，
     * 因此这里的行为变化就是全工程的行为变化。
     *
     * @param apk 待安装的包
     * @return {@link #OK} / {@link #ERR_NO_PERMISSION} / {@link #ERR_URI} / {@link #ERR_NO_INSTALLER}
     */
    private int installViaSystemInstaller(File apk) {
        if (!unknownSourcesAllowed()) {
            Log.w(TAG, "未获准安装未知应用，安装被拦下");
            return ERR_NO_PERMISSION;
        }
        Uri uri = apkUri(apk);
        if (uri == null) {
            return ERR_URI;
        }
        Intent intent = installIntent(uri);
        if (intent.resolveActivity(context.getPackageManager()) == null) {
            Log.w(TAG, "系统没有可用的包安装器");
            return ERR_NO_INSTALLER;
        }
        try {
            context.startActivity(intent);
            return OK;
        } catch (Exception e) {
            Log.w(TAG, "调起系统安装器失败: " + e.getClass().getSimpleName());
            return ERR_NO_INSTALLER;
        }
    }

    /**
     * 系统是否允许本应用安装未知来源的应用包。
     *
     * <p>「按应用授权未知应用」是 API 26 才引入的授权模型；API 19 车机把未知来源开关
     * 放在系统设置里全局控制，本应用查不到也无需查，安装时由系统弹窗自己拦，故恒视为已放行。
     *
     * @return 低版本（安装时授权）恒返回 true；高版本还未放行时返回 false
     */
    public boolean unknownSourcesAllowed() {
        if (context == null || gate == null) {
            return false;
        }
        if (!gate.can(ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM)) {
            return true;
        }
        return Api26.unknownSourcesAllowed(context);
    }

    /**
     * 「按应用授权未知应用」（API 26+）这一档，关进一个只在 26+ 才加载的独立类。
     *
     * {@code if (Build.VERSION.SDK_INT >= O) { return pm.canRequestPackageInstalls(); }}
     * ——判断本身是对的，但 API 19 的 Dalvik 在<b>类校验期</b>就解析整个方法体，
     * 于是开机就打印 {@code Could not find method
     * android.content.pm.PackageManager.canRequestPackageInstalls, referenced from method
     * ...ApkInstaller.unknownSourcesAllowed}。这条日志在多数 ROM 上只是警告，
     * 但「靠 ROM 宽容」不是可依赖的行为；某些固件会升级成 {@code NoSuchMethodError}
     * （{@code Error}，外层 {@code catch (Exception)} 接不住）。
     *
     * <p>关进嵌套类之后，19 上这个类连装载都不会发生——与
     * {@code data/PackageArchiveProbe.Api28}、{@code ApkInstallGuard} 同一口径。
     */
    @android.annotation.TargetApi(Build.VERSION_CODES.O)
    private static final class Api26 {

        private Api26() {
        }

        /** 系统是否已放行本应用安装未知来源包（API 26+）。 */
        static boolean unknownSourcesAllowed(Context context) {
            try {
                return context.getPackageManager().canRequestPackageInstalls();
            } catch (Exception e) {
                Log.w(TAG, "查询安装授权失败: " + e.getClass().getSimpleName());
                return false;
            }
        }
    }

    /**
     * 「安装未知应用」系统设置页。
     *
     * @return 需要放行的版本返回设置页 Intent；低版本无需放行时返回 null
     */
    @Override
    public Intent unknownSourcesIntent() {
        if (context == null || gate == null
                || !gate.can(ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM)) {
            return null;
        }
        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
        intent.setData(Uri.parse(PACKAGE_SCHEME + context.getPackageName()));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    /** 组装安装 Intent：显式 MIME + 读授权（content:// 时必需）。 */
    private Intent installIntent(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, MIME_APK);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (gate.can(ICapabilityGate.FEATURE_FILE_PROVIDER)) {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        return intent;
    }

    /** 安装包的 URI：高版本走 FileProvider，低版本走 file://。失败返回 null。 */
    private Uri apkUri(File apk) {
        if (!gate.can(ICapabilityGate.FEATURE_FILE_PROVIDER)) {
            return Uri.fromFile(apk);
        }
        try {
            return FileProvider.getUriForFile(context,
                    context.getPackageName() + AUTHORITY_SUFFIX, apk);
        } catch (Exception e) {
            Log.w(TAG, "生成安装包共享 URI 失败: " + e.getClass().getSimpleName());
            return null;
        }
    }
}
