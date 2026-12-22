package com.lykeke.launcher.data;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

import com.lykeke.launcher.files.ApkDelete;
import com.lykeke.launcher.files.ApkEntry;
import com.lykeke.launcher.files.ApkScanner;
import com.lykeke.launcher.files.FileBrowserPage;
import com.lykeke.launcher.files.InstallResult;
import com.lykeke.launcher.files.StorageAccess;
import com.lykeke.launcher.update.ApkInstaller;
import com.lykeke.launcher.update.SelfUpgradeCheck;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p><b>它是页面与平台之间唯一的一层</b>：页面只认
 * {@link FileBrowserPage.Actions} 那七个方法，本类把它们翻成
 * {@code ApkRootPicker} / {@code ApkScanner} / {@code ApkDelete} / {@code ApkInstaller}
 * / {@code SelfUpgradeCheck} 的调用。<b>页面因此不认识任何一个 {@code update} 包里的类</b>，
 * 也不认识 {@code Environment}。
 *
 * <h3>装一个包的分两段，顺序不能反</h3>
 * <ol>
 *   <li><b>先问</b>「这是不是本应用的升级包」：{@link InstallPolicy} 判路由。
 *       只有 {@link InstallPolicy#SELF_UPGRADE} 才过 {@link SelfUpgradeCheck}
 *       （包名 / 签名 / versionCode 三道，与 {@code UpdateManager} 同一套校验）；
 *       签名不符就<b>在这里停下</b>，不交给系统安装器。</li>
 *   <li><b>再交</b>给 {@link ApkInstaller}：它是全工程唯一的装机入口
 *       （系统安装器 / 平台签名静默两条路由由它自己判）。本类不 {@code startActivity}
 *       拼安装 Intent，也不直接开 {@code PackageInstaller} 会话。</li>
 * </ol>
 *
 * <p><b>不绕过 {@code ApkInstallGuard} 的方式</b>：不是「所有包都过一次」——
 * 第三方包过那道校验必然被第 1 条（包名不符）拦下，等于这页只能装本应用升级包。
 * 正确做法是 {@link InstallPolicy} 把两条路分开、各走各的校验：
 * 自升级包过本工程的三道，第三方包由<b>系统包管理器</b>在安装时自己验签名。
 * 这不是绕过，是校验主体不同。
 *
 * <h3>权限</h3>
 * <p>API 23+ 的 {@code READ_EXTERNAL_STORAGE} 是运行时权限，四档判定在
 * {@link StorageAccess}（纯逻辑）。本类只做三件平台的事：读现在授予了没有、
 * 发起一次 {@code requestPermissions}、打开本应用详情页。
 */
public final class FileBrowserActions implements FileBrowserPage.Actions {

    /** 权限申请的请求码。 */
    static final int REQ_STORAGE = 42;

    /** 需要读的那个权限（只读，不申请写——写已经由清单里的 WRITE_ 覆盖）。 */
    private static final String PERM_READ = "android.permission.READ_EXTERNAL_STORAGE";

    private final Activity host;
    private final Context app;
    private final ApkScanner scanner;
    private final ApkInstaller installer;

    /**
     * @param host 宿主 Activity（申请运行时权限必须它；null 时权限一律按「已授予」走，
     *             页面仍能用，只是不再申请）
     */
    public FileBrowserActions(Activity host) {
        this.host = host;
        this.app = host == null ? null : host.getApplicationContext();
        Context safe = app != null ? app : host;
        this.scanner = new ApkScanner(new PackageArchiveProbe(safe));
        this.installer = safe == null ? null : new ApkInstaller(safe, null);
    }

    @Override
    public List<ApkEntry> scan() {
        Context safe = app != null ? app : host;
        if (safe == null) {
            return new ArrayList<ApkEntry>();
        }
        return scanner.scan(ApkRootPicker.rootsOf(safe));
    }

    /**
     * 装一个包：装前分派 → 需要时过三道校验 → 交给唯一的装机入口。
     *
     * @param entry 待装条目
     * @return {@link InstallResult} 的码
     */
    @Override
    public int install(ApkEntry entry) {
        if (entry == null || host == null) {
            return InstallResult.FILE_GONE;
        }
        File apk = entry.file();
        if (apk == null || !apk.isFile()) {
            return InstallResult.FILE_GONE;
        }
        SelfUpgradeCheck check = new SelfUpgradeCheck(host);
        int route = com.lykeke.launcher.files.InstallPolicy.routeOf(
                entry, check.ownPackageName());
        if (!com.lykeke.launcher.files.InstallPolicy.canInstall(route)) {
            // 包名都没读到：连「装的是谁」都不知道，不发起安装
            return InstallResult.GUARD_UNREADABLE;
        }
        if (com.lykeke.launcher.files.InstallPolicy.needsSelfGuard(route)) {
            int guarded = check.check(apk);
            if (!SelfUpgradeCheck.allowsInstall(guarded)) {
                return mapGuard(guarded);
            }
        }
        if (installer == null) {
            return InstallResult.NO_INSTALLER;
        }
        return mapInstaller(installer.install(apk));
    }

    @Override
    public List<ApkDelete.Result> delete(List<File> batch) {
        return ApkDelete.delete(batch);
    }

    @Override
    public int storageState() {
        Context safe = app != null ? app : host;
        if (safe == null) {
            return StorageAccess.NEED_ASK;
        }
        boolean granted = storageGranted();
        int sdkInt = android.os.Build.VERSION.SDK_INT;
        return StorageAccess.stateOf(sdkInt, granted, StorageAccessLog.askedBefore(safe),
                StorageAccessLog.canAskAgain(host, PERM_READ));
    }

    @Override
    public void requestStoragePermission() {
        if (host == null) {
            return;
        }
        StorageAccessLog.markAsked(host);
        if (android.os.Build.VERSION.SDK_INT < StorageAccess.API_RUNTIME_PERMISSION) {
            return;
        }
        androidx.core.app.ActivityCompat.requestPermissions(host,
                new String[]{PERM_READ}, REQ_STORAGE);
    }

    @Override
    public void openAppSettings() {
        if (host == null) {
            return;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            intent.setData(Uri.parse("package:" + host.getPackageName()));
            host.startActivity(intent);
        } catch (RuntimeException absent) {
            // 极少数精简固件没有应用详情页：退回全局设置页，比什么都打不开强
            try {
                host.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (RuntimeException ignored) {
                // 两种都打不开：页面上的手动路径文案仍然在，不动它
            }
        }
    }

    // ---------------- 内部 ----------------

    /** 读「读取存储」现在授予了没有；API 19~22 恒 true（安装时授权）。 */
    private boolean storageGranted() {
        if (android.os.Build.VERSION.SDK_INT < StorageAccess.API_RUNTIME_PERMISSION) {
            return true;
        }
        try {
            return androidx.core.content.ContextCompat.checkSelfPermission(host, PERM_READ)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException broken) {
            return false;
        }
    }

    /** {@code SelfUpgradeCheck} 的码 → 本页的码。 */
    private static int mapGuard(int guardResult) {
        switch (guardResult) {
            case SelfUpgradeCheck.RESULT_SIGNATURE_MISMATCH:
                return InstallResult.GUARD_SIGNATURE;
            case SelfUpgradeCheck.RESULT_NOT_UPGRADE:
                return InstallResult.GUARD_DOWNGRADE;
            default:
                return InstallResult.GUARD_UNREADABLE;
        }
    }

    /** {@code ApkInstaller} 的码 → 本页的码。 */
    private static int mapInstaller(int code) {
        switch (code) {
            case ApkInstaller.OK:
                return InstallResult.OK_SYSTEM;
            case ApkInstaller.OK_SILENT:
                return InstallResult.OK_SILENT;
            case ApkInstaller.ERR_NO_PERMISSION:
                return InstallResult.DENIED_UNKNOWN_SOURCES;
            case ApkInstaller.ERR_NO_INSTALLER:
                return InstallResult.NO_INSTALLER;
            case ApkInstaller.ERR_URI:
                return InstallResult.URI_FAILED;
            case ApkInstaller.ERR_FILE:
                return InstallResult.FILE_GONE;
            default:
                return InstallResult.FAILED;
        }
    }
}
