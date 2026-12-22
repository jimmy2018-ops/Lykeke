package com.lykeke.launcher.data;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import com.lykeke.launcher.files.ArchiveProbe;

import java.io.File;

/**
 *
 * <p><b>只读解析，不执行</b>：{@code PackageManager.getPackageArchiveInfo} 读的是
 * ZIP 里的 {@code AndroidManifest.xml}，不会加载 APK 的任何代码，也不需要装它。
 * 因此本类<b>不需要</b>任何签名特权：普通签名的车机上也照样能列出清单与版本。
 *
 * <p><b>版本号只有一个口径</b>：API 28 起有 {@code getLongVersionCode()}，更低只有
 * {@code int versionCode}。两档都从 {@link #codeOf} 取，与
 * {@code update/ApkInstallGuard.SystemArchiveProbe} 同一个读法，否则会出现
 * 「清单上显示 v1、装进去是 v2」。
 *
 * <h3>为什么 API 28 那一档要单独一个嵌套类</h3>
 * 方法引用，不管那个分支运行时走不走得到。把 {@code info.getLongVersionCode()} 直接写在
 * {@code if (SDK_INT >= P) {...}} 里，19 上会打印
 * {@code Could not find method android.content.pm.PackageInfo.getLongVersionCode}
 * ——在绝大多数 ROM 上它只是一条警告，但那是靠运气；某些固件会把它升级成
 * {@code NoSuchMethodError} 而直接崩。放进只在 28+ 才会加载的嵌套类里，
 * 19 上那个类连装载都不会发生。这与 {@code ApkInstallGuard} 的处理完全一致，
 * 全工程同一口径。
 */
public final class PackageArchiveProbe implements ArchiveProbe {

    private final Context context;

    /**
     * @param context 任意 Context（内部持应用 Context）
     */
    public PackageArchiveProbe(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
    }

    @Override
    public Version probe(File apk) {
        if (context == null || apk == null || !apk.isFile()) {
            return Version.UNKNOWN;
        }
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (info == null) {
                return Version.UNKNOWN;
            }
            return new Version(info.packageName, info.versionName, codeOf(info));
        } catch (RuntimeException broken) {
            // 包坏了 / 厂商 ROM 抛的运行时异常：一律按「读不到」处理，绝不让整页崩
            return Version.UNKNOWN;
        }
    }

    /**
     * 取版本号。
     *
     * <p>判据在这里只出现一次：高版本交给 {@link Api28}（那个类的加载本身就在
     * {@code SDK_INT >= P} 之后才会发生），低版本直接读 int 字段。
     *
     * @param info 已解析出的包信息
     * @return 版本号；读不到时 {@link PackageInfo#versionCode} 的默认值 0
     */
    private static long codeOf(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return Api28.longCodeOf(info);
        }
        return info.versionCode;
    }

    /**
     * API 28+ 才加载的分支。
     *
     * <p><b>为什么必须是嵌套类</b>：见类注释「为什么 API 28 那一档要单独一个嵌套类」。
     * 它一旦被内联进 {@link #codeOf}，19 上的校验器就会去找
     * {@code getLongVersionCode}——那条方法在 19 上根本不存在。
     */
    @android.annotation.TargetApi(Build.VERSION_CODES.P)
    private static final class Api28 {

        private Api28() {
        }

        /** {@code PackageInfo#getLongVersionCode}（API 28+）。 */
        static long longCodeOf(PackageInfo info) {
            return info.getLongVersionCode();
        }
    }
}
