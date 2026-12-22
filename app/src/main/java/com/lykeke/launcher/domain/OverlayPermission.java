package com.lykeke.launcher.domain;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.lykeke.launcher.log.AppLog;

/**
 * 悬浮窗权限查询（API 19 安全入口）。
 *
 * <p><b>为什么需要这个类</b>：{@code Settings.canDrawOverlays(Context)} 是 <b>API 23</b>
 * 新增的静态方法。本工程 minSdk 19，若直接在业务类里写
 * {@code if (SDK_INT >= 23) return Settings.canDrawOverlays(c);}，<b>逻辑是对的</b>，
 * 但 Dalvik 在<b>加载那个业务类</b>时就会做方法解析，日志里留下一条：
 *
 * <pre>
 * I/dalvikvm: Could not find method android.provider.Settings.canDrawOverlays,
 *             referenced from method com.lykeke.launcher.floatball.FloatBallService.hasOverlayPermission
 * </pre>
 *
 * 上跑出来了。它意味着「本类在低版本上有一处引用是解析不了的」——不同厂商的 Dalvik/ART
 * 对解析失败的容忍度不一样，稳妥做法是<b>让低版本根本不加载那个引用</b>。
 *
 * <p><b>怎么做</b>：把 API 23 的调用挪进独立顶层类 {@link OverlayPermissionApi23}。
 * Java 的类加载是惰性的，{@code SDK_INT < 23} 时那个类<b>永远不会被触碰</b>，
 * 它的方法解析也就不会发生，警告自然消失。
 *
 * <p><b>语义</b>：低版本（19~22）没有「悬浮窗授权」这个模型，悬浮窗靠
 * {@code TYPE_SYSTEM_ALERT} 装机预授权，所以查询结果应为 {@code true}。
 * 需要「低版本视为未授权」的调用方请自行判版本，不要用本类——那是另一套语义
 * （见 {@code pip/AndroidWindowHost#canDrawOverlays}）。
 *
 * （{@link #canDrawOverlays}），没有一处打开 {@code ACTION_MANAGE_OVERLAY_PERMISSION}——
 * 于是 Android 6+ 新装用户看到的是「悬浮球与桌宠一起消失」，界面上零解释、零出路
 * 低版本一律返回 false（那三档没有可授权的页面，也不该弹提示）。
 */
public final class OverlayPermission {

    private static final String TAG = "OverlayPermission";

    /** {@link #canDrawOverlays} 在低版本上的返回值：19~22 视为已授权。 */
    private static final boolean GRANTED_BELOW_M = true;

    private OverlayPermission() {
    }

    /**
     * 本应用此刻能不能画悬浮窗。
     *
     * @param context 任何可用的 {@code Context}；为 {@code null} 时按未授权处理
     * @return API 23+ 问系统；19~22 一律 {@code true}（装机预授权模型）
     */
    public static boolean canDrawOverlays(Context context) {
        if (context == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return GRANTED_BELOW_M;
        }
        return OverlayPermissionApi23.canDrawOverlays(context);
    }

    /**
     * 本机有没有「显示在其他应用上层」的授权页（只探测，不打开）。
     *
     * <p><b>为什么要先探一次</b>：部分车机固件把这一页裁掉了。此时按钮不能变成
     * 「点了没反应」——探测判到没有，界面就改成给手动路径（设置 → 应用 → 本应用 → 权限），
     * 而不是给一个死按钮。
     *
     * @param context 任何可用的 {@code Context}；为 {@code null} 时按「没有」处理
     * @return true 表示这台设备上真有这一页；19~22 恒 false（那三档没有授权模型）
     */
    public static boolean hasSettingsPage(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false;
        }
        try {
            return OverlayPermissionSettingsApi23.intent(context)
                    .resolveActivity(context.getPackageManager()) != null;
        } catch (RuntimeException e) {
            // 定制 ROM 的 PackageManager 会抛 SecurityException / 各种 Runtime：
            // 探测失败按「没有」处理，界面走手动路径，绝不崩
            AppLog.w(TAG, "探测悬浮窗授权页失败: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 打开「显示在其他应用上层」授权页。
     *
     * <p><b>只打开系统页面，不改任何设置</b>：本工程没有 {@code WRITE_SECURE_SETTINGS}
     * 之外的后门，也不该替用户点那个开关。
     *
     * @param context 任何可用的 {@code Context}；为 {@code null} 时返回 false
     * @return true 表示真的把系统页起来了；false 表示这一档没有该页面（用户应看到手动路径）
     */
    public static boolean openSettings(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false;
        }
        try {
            Intent intent = OverlayPermissionSettingsApi23.intent(context);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (intent.resolveActivity(context.getPackageManager()) == null) {
                AppLog.w(TAG, "本机没有悬浮窗授权页");
                return false;
            }
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "打开悬浮窗授权页失败: " + e.getClass().getSimpleName());
            return false;
        }
    }


    /**
     * 授权状态三档（设置页常驻状态行的唯一取值口）。
     *
     * <p><b>与 {@link #canDrawOverlays} 的差别</b>：那个方法在 19~22 上返回 {@code true}
     * 是<b>我们这边的默认假设</b>（装机预授权模型），够悬浮球自己决定启停用；
     * 但把它写成给用户看的一句话就成了谎——用户读到的是「系统说可以」，
     * 而系统根本没被问过（那一档没有按应用查询的接口）。
     * 同理，定制固件把 {@code Settings.canDrawOverlays} 实现成抛异常时我们也拿不到答案。
     * 两种情况一起进 {@link OverlayPermissionState#UNKNOWN}。
     *
     * @param context 任意 Context；null 时返回 {@link OverlayPermissionState#UNKNOWN}
     * @return {@link OverlayPermissionState#GRANTED} / {@code DENIED} / {@code UNKNOWN}
     */
    public static int stateOf(Context context) {
        if (context == null || Build.VERSION.SDK_INT < OverlayPermissionState.QUERY_API_LEVEL) {
            // 这一档没有可查询的接口：「没授权」与「问不了」不是一回事，照实说问不了
            return OverlayPermissionState.UNKNOWN;
        }
        try {
            return OverlayPermissionState.of(true, canDrawOverlays(context));
        } catch (RuntimeException e) {
            // 定制 ROM 的 Settings 会抛 SecurityException：
            // 那说明我们<b>拿不到</b>答案，不是「没授权，去翻开关」
            AppLog.w(TAG, "查询悬浮窗授权失败: " + e.getClass().getSimpleName());
            return OverlayPermissionState.UNKNOWN;
        }
    }

    /**
     * 未授权时「去授权」该落到哪一页（三档降级，判据在 {@link OverlayPermissionState}）。
     *
     * <p>两次探测都在这里做（不缓存）：用户可能刚在系统里把某一页停用，
     * 而这条状态行每次页面可见都会重画一次，代价是两次 {@code resolveActivity}。
     *
     * @param context 任意 Context；null 时按「一条路都没有」处理
     * @return {@link OverlayPermissionState#TARGET_OVERLAY_PAGE} /
     *         {@code TARGET_APP_DETAILS} / {@code TARGET_NONE}
     */
    public static int grantTargetOf(Context context) {
        return OverlayPermissionState.grantTargetOf(stateOf(context),
                hasSettingsPage(context), hasAppDetailsPage(context));
    }

    /**
     * 打开 {@link #grantTargetOf} 给出的那一页。
     *
     * <p><b>只打开系统页面，不改任何设置</b>——与 {@link #openSettings} 同一条红线。
     *
     * @param context 任意 Context；null 或目标页起不来时返回 false
     * @param target  {@link #grantTargetOf} 的返回值
     * @return true 表示真的把系统页起来了
     */
    public static boolean openGrantTarget(Context context, int target) {
        if (context == null) {
            return false;
        }
        if (target == OverlayPermissionState.TARGET_OVERLAY_PAGE) {
            return openSettings(context);
        }
        if (target != OverlayPermissionState.TARGET_APP_DETAILS) {
            return false;
        }
        try {
            Intent intent = appDetailsIntent(context);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (intent.resolveActivity(context.getPackageManager()) == null) {
                AppLog.w(TAG, "本机没有应用详情页");
                return false;
            }
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "打开应用详情页失败: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** 本机有没有「应用详情」页（降级目标存不存在，只探测不打开）。 */
    private static boolean hasAppDetailsPage(Context context) {
        if (context == null) {
            return false;
        }
        try {
            return appDetailsIntent(context).resolveActivity(context.getPackageManager()) != null;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "探测应用详情页失败: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * 本应用的应用详情页。
     *
     * <p>{@code ACTION_APPLICATION_DETAILS_SETTINGS} 自 API 1 起就有，不需要版本隔离；
     * 带 {@code package:} 直达本应用那一页（不带包名打开的是应用列表）。
     */
    private static Intent appDetailsIntent(Context context) {
        return new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:" + context.getPackageName()));
    }
}
