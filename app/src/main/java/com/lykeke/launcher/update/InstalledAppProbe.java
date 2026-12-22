package com.lykeke.launcher.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p>{@link PackageInfo#lastUpdateTime} 是 Android 1.0 就有的字段，表示本包
 * 最近一次被安装或替换时的<b>系统时间</b>。覆盖升级之后它必然变大，所以
 * 「装前记一笔、装后再读一次」就是本工程能拿到的、唯一可复现的安装成功证据
 * （为什么不用广播 / PackageInstaller 回调，见 {@link InstallOutcome} 的类注释）。
 *
 * <p><b>读不到就返回 0</b>，由 {@link InstallOutcome#evaluate} 判成「证明不了装成」。
 * 这里不允许猜：某些车机固件裁过 {@code PackageManager} 的查询接口，那一刻
 * 「读不到」是事实，说成「没装成」也比说成「装成了」安全。
 *
 * <p>分层：本类在 {@code update} 包内，与 {@link ApkInstaller} 同一性质——
 * 直接调系统 API 的平台层实现，上层只认 {@link InstallResultTracker.Probe} 接口。
 */
final class InstalledAppProbe implements InstallResultTracker.Probe {

    private static final String TAG = "LykekeUpdate";

    private final Context context;

    /**
     * @param context 任意 Context；内部持应用 Context
     */
    InstalledAppProbe(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        this.context = app != null ? app : context;
    }

    @Override
    public long lastUpdateTimeMs() {
        if (context == null) {
            return 0L;
        }
        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageInfo(context.getPackageName(), 0);
            return info == null ? 0L : info.lastUpdateTime;
        } catch (Exception e) {
            AppLog.w(TAG, "读取本包安装时间失败: " + e.getClass().getSimpleName());
            return 0L;
        }
    }
}
