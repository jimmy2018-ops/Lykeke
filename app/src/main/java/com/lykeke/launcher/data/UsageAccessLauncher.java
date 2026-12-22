package com.lykeke.launcher.data;

import android.app.Activity;
import android.content.Intent;
import android.provider.Settings;

import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p><b>为什么跳转要单独一个类</b>：两处要跳同一页（Dock 按应用隐藏的设置段、
 * 将来的引导入口），而其中一处（{@code dockoverlay} 包）被既有的
 * {@code DockOverlayLayeringTest#packageNeverStartsActivitiesItself} 明令
 * <b>包内零 {@code startActivity}</b>——那条守则是「启动应用只走 LauncherManager」
 * 的执行体，本轮不改松它。把跳转收到平台层一处，守则不用动、实现也只有一份。
 *
 * <p><b>「使用情况访问」是什么</b>：{@code PACKAGE_USAGE_STATS} 的
 * protectionLevel 是 {@code signature|privileged|appop}，普通应用在清单里声明它
 * 之后仍要在「设置 → 特殊权限 → 使用情况访问」里手动允许一次，
 * 才真的能读 {@code UsageStatsManager}。这一次点击系统没有给应用任何回调，
 * 所以只能靠用户回来后再查一次（{@link AndroidForegroundProbe} 每次调用都查）。
 */
public final class UsageAccessLauncher {

    private static final String TAG = "UsageAccess";

    private UsageAccessLauncher() {
    }

    /**
     * 打开「使用情况访问」设置页。
     *
     * @param activity 宿主页；null 或正在结束时返回 false
     * @return true 表示真的把系统页起来了；false 表示本机没有这一页
     *         （固件裁掉 / 抛异常），调用方必须自己给文字路径
     */
    public static boolean open(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        try {
            Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (intent.resolveActivity(activity.getPackageManager()) == null) {
                return false;
            }
            activity.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "usage access page unavailable: " + e.getClass().getSimpleName());
            return false;
        }
    }
}
