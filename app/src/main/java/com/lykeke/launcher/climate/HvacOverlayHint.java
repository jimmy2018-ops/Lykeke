package com.lykeke.launcher.climate;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p><b>为什么要有这个类</b>：空调面板是 {@code WindowManager} 悬浮窗，没有
 * {@code AppLog.w(..., "无悬浮窗权限，空调面板不弹出")} 就 {@code return}——
 * 日志落在应用自己的文件里，用户看到的是「点温度格什么都没发生」。
 * 车机上「点了没反应」等于「坏了」。
 *
 * <p><b>两种提示，按宿主能力选</b>：
 * <ul>
 *   <li>宿主是 {@link Activity}（桌面底栏、快捷格）：弹系统 {@link AlertDialog}——
 *       文字能写全，还带一个「去开启」直达系统授权页；</li>
 *   <li>宿主不是 Activity（悬浮 Dock 的 Service）：{@code AlertDialog} 在 Service 上会
 *       {@code BadTokenException}，此时退成 {@link Toast}，至少让用户知道是怎么回事。</li>
 * </ul>
 * <b>不静默返回</b>在任何一条路径上都不成立。
 *
 * <p><b>只打开系统页面，不改任何设置</b>：{@code ACTION_MANAGE_OVERLAY_PERMISSION}
 * 是 API 23 常量，但它只是编译期内联的字符串，低版本 Dalvik 不会去解析任何方法，
 * 不会重现「{@code canDrawOverlays} 解析警告」那一类问题。API 19~22 本来就走不到这里
 * （{@link com.lykeke.launcher.domain.OverlayPermission} 在那几档返回已授权）。
 *
 * <p><b>日志脱敏</b>：只记「弹过提示」，不写设备标识。
 */
public final class HvacOverlayHint {

    private static final String TAG = "HvacOverlayHint";

    private HvacOverlayHint() {
    }

    /**
     * 告诉用户「要授权才能开面板」，并给一个直达系统设置的入口。
     *
     * @param context 点击发生的宿主；null 时只记日志（无处可显）
     */
    public static void show(Context context) {
        if (context == null) {
            return;
        }
        Activity activity = activityOf(context);
        if (activity != null && !activity.isFinishing() && showDialog(activity)) {
            return;
        }
        toast(context);
    }

    /**
     * 授权页 Intent（探测与打开共用这一份，避免「说有、点不开」）。
     *
     * @param context 用于取包名
     * @return 先试悬浮窗授权页，构造不出来时退到本应用详情页
     */
    static Intent settingsIntent(Context context) {
        String pkg = context.getPackageName();
        try {
            Intent overlay = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + pkg));
            return overlay;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "构造悬浮窗授权页失败: " + e.getClass().getSimpleName());
            return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + pkg));
        }
    }

    /**
     * 打开授权页。
     *
     * @return true 表示真的把系统页起来了；false 表示本机没有这一页（此时用户已看到文字路径）
     */
    static boolean openSettings(Context context) {
        if (context == null) {
            return false;
        }
        Intent intent = settingsIntent(context);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (intent.resolveActivity(context.getPackageManager()) == null) {
                AppLog.w(TAG, "本机没有悬浮窗授权页");
                return false;
            }
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            // 部分定制 ROM 会拦住这个跳转：不崩，用户已经在对话框里看到了手动路径
            AppLog.w(TAG, "打开悬浮窗授权页失败: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** 弹对话框；宿主不是 Activity / 系统不给窗口令牌时返回 false 交给 Toast 兜底。 */
    private static boolean showDialog(final Activity activity) {
        try {
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.hvac_overlay_permission_title)
                    .setMessage(R.string.hvac_overlay_permission_body)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.hvac_overlay_permission_open,
                            new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    openSettings(activity);
                                }
                            })
                    .show();
            AppLog.w(TAG, "已提示用户开启悬浮窗权限（对话框）");
            return true;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "弹授权对话框失败: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** Toast 兜底：没有窗口令牌也要把话说出去，车机上「点了没反应」等于坏掉。 */
    private static void toast(Context context) {
        try {
            Toast.makeText(context.getApplicationContext(),
                    R.string.hvac_overlay_permission_body, Toast.LENGTH_LONG).show();
            AppLog.w(TAG, "已提示用户开启悬浮窗权限（Toast）");
        } catch (RuntimeException e) {
            // Toast 也可能因为窗口令牌失效抛异常，绝不能因此把桌面带崩
            AppLog.w(TAG, "弹授权提示失败: " + e.getClass().getSimpleName());
        }
    }

    /** 顺着 {@link ContextWrapper} 往上找 Activity；不是 Activity 宿主就返回 null。 */
    private static Activity activityOf(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == null || base == current) {
                return null;
            }
            current = base;
        }
        return current instanceof Activity ? (Activity) current : null;
    }
}
