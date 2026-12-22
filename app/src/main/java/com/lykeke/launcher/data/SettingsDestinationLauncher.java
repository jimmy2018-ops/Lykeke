package com.lykeke.launcher.data;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

import com.lykeke.launcher.domain.SettingsDestination;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p><b>为什么跳转要单独一个类</b>：与 {@link UsageAccessLauncher}、{@link HomeSettingsLauncher}
 * 同一分工——{@code startActivity} 属平台适配，放在 UI 层会让「这一页到底存不存在」
 * 这段判定没法单测，也会让 UI 层散落一堆 {@code Settings.ACTION_*} 字符串。
 *
 * <p><b>每项都先探测再打开</b>（派单硬要求「不能点了没反应」）：
 * {@link #probe} 用 {@code PackageManager.resolveActivity} 问一次这台固件认不认这个 action，
 * 认不出就返回 {@link #PROBE_MISSING}，界面据此置灰并写出「本机没有这一页，请手动走……」。
 * <b>探测与打开用同一份 Intent</b>，不会出现「探测说有、点下去没开」的两套判据。
 *
 * <p><b>版本差异只在两处，且都用系统版本就地判</b>：
 * <ul>
 *   <li>{@code ACTION_INTERNAL_STORAGE_SETTINGS}：API 29 上被拆成「应用存储」与
 *       「设备存储」，旧常量仍存在但可能解析不到；29+ 先试新页，失败再退回旧常量；</li>
 *   <li>「未知来源」与「通知使用权」：前者 API 26 起按应用授权、后者 API 22 起才有专页。
 *       低版本走各自的退路（安全设置页 / 应用详情页）。</li>
 * </ul>
 * 这些分支放在平台层是允许的（项目约定 §4「版本分档口径裁决」：平台适配层可以直接调
 * 系统 API 分重载），业务层仍不碰 {@code Build.VERSION}。
 *
 * <p><b>不新增权限、不改任何系统设置</b>：本类只打开系统的页面，用户自己在那里改。
 * 「打开页面」这一半，两种模式共用这里的 {@link #probe} 与 {@link #open}。）
 */
public final class SettingsDestinationLauncher {

    private static final String TAG = "SettingsDirect";

    /** 探测结果：本机有这个页面。 */
    public static final int PROBE_PRESENT = 0;

    /** 探测结果：本机固件没有这个页面。 */
    public static final int PROBE_MISSING = 1;

    /** 探测结果：探测过程本身出错（抛异常），按「不一定有」处理但允许用户试一次。 */
    public static final int PROBE_ERROR = 2;

    private SettingsDestinationLauncher() {
    }

    /**
     * 问一句「这台机器认不认这个页面」。
     *
     * @param activity 宿主页；null 时返回 {@link #PROBE_ERROR}
     * @param dest     目标设置项
     * @return {@link #PROBE_PRESENT} / {@link #PROBE_MISSING} / {@link #PROBE_ERROR}
     */
    public static int probe(Activity activity, SettingsDestination dest) {
        if (activity == null || dest == null) {
            return PROBE_ERROR;
        }
        try {
            Intent intent = intentFor(dest, activity);
            if (intent == null) {
                return PROBE_MISSING;
            }
            return intent.resolveActivity(activity.getPackageManager()) != null
                    ? PROBE_PRESENT : PROBE_MISSING;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "probe " + dest + " failed: " + e.getClass().getSimpleName());
            return PROBE_ERROR;
        }
    }

    /**
     * 打开目标的系统设置页。
     *
     * @param activity 宿主页；null 或正在结束时返回 false
     * @param dest     目标设置项
     * @return true 表示真的把系统页起来了；false 表示本机没有（调用方必须自己给文字路径）
     */
    public static boolean open(Activity activity, SettingsDestination dest) {
        if (activity == null || activity.isFinishing() || dest == null) {
            return false;
        }
        Intent intent = intentFor(dest, activity);
        if (intent == null) {
            return false;
        }
        try {
            if (intent.resolveActivity(activity.getPackageManager()) == null) {
                return false;
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "open " + dest + " failed: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 某一项对应哪个系统页面；本机根本没有可用的候选时返回 null。
     *
     * <p>拆出来是为了让「探测」与「打开」共用同一份构造——两处各写一遍
     * 迟早会出现「探测用 A、点开用 B」的错位。
     */
    private static Intent intentFor(SettingsDestination dest, Activity activity) {
        switch (dest) {
            case HOME:
                return homeIntent();
            case ACCESSIBILITY:
                return plain(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            case UNKNOWN_SOURCES:
                return unknownSourcesIntent(activity);
            case NOTIFICATIONS:
                return notificationsIntent(activity);
            case STORAGE:
                return storageIntent();
            case ADB:
                return developerOptionsIntent();
            default:
                return null;
        }
    }

    /** 默认桌面：API 21+ 有专页，低版本由界面退回 HOME 选择器（{@code HomeSettingsLauncher}）。 */
    private static Intent homeIntent() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            return null;             // 低版本没有这一页，界面会改走选择器并写清路径
        }
        return plain(Settings.ACTION_HOME_SETTINGS);
    }

    /**
     * 未知来源安装。
     *
     * <p>API 26 起是「按应用授权」页，需要带上本应用包名，否则打开的是通用列表；
     * 之前是全局的安全设置页。两条都不可用时返回 null。
     */
    private static Intent unknownSourcesIntent(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent perApp = plain(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            perApp.setData(android.net.Uri.parse("package:" + activity.getPackageName()));
            return perApp;
        }
        return plain(Settings.ACTION_SECURITY_SETTINGS);
    }

    /**
     * 通知使用权。
     *
     * <p>API 22 起有专页；更低的版本没有这个 action，退到本应用的「应用详情」页——
     * 那里至少能看到「通知」这一项，用户自己勾。
     */
    private static Intent notificationsIntent(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            return plain(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
        }
        Intent detail = plain(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        detail.setData(android.net.Uri.parse("package:" + activity.getPackageName()));
        return detail;
    }

    /**
     * 存储。
     *
     * <p>{@code ACTION_INTERNAL_STORAGE_SETTINGS} 自 API 3 起就有；API 29 起系统把它
     * 并进了「设备存储」之外的新页面，但<b>这个 action 仍被 Settings 接受</b>
     * （deprecated 只是「可能有更细的新页」，不是「不复存在」）。
     *
     * <p><b>解析不到时不退到设置首页</b>：退到首页正是差距表 #154 批评的「点了只是打开设置」。
     * 宁可让界面置灰并写出「请在设置里找『存储』」，也不给一次假的「打开成功」。
     */
    private static Intent storageIntent() {
        return plain(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
    }

    /**
     *
     * <p><b>为什么是开发者选项而不是设置首页</b>：{@code adb_enabled} 那个开关在 AOSP 里
     * 只出现在 {@code DevelopmentSettingsDashboardFragment} 里。{@code ACTION_APPLICATION_DEVELOPMENT_SETTINGS}
     * 自 API 3 起就有，且是唯一一个能<b>直接</b>落到那一页的公开 action——
     * {@code ACTION_SETTINGS} 首页在多数车机固件上根本没有「开发者选项」这个词。
     *
     * <p><b>没有特权时这是唯一出路</b>：{@link com.lykeke.launcher.domain.SystemSwitch#modeOf}
     *
     * <p><b>不退到设置首页</b>：与 {@link #storageIntent()} 同一条裁决——退到首页正是
     * 差距表 #154 批评的「点了只是打开设置」。解析不到时界面置灰并写出手动路径。
     */
    private static Intent developerOptionsIntent() {
        return plain(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
    }

    /** 只带 action 的裸 Intent（不设 data、不设 component）。 */
    private static Intent plain(String action) {
        return new Intent(action);
    }
}
