package com.lykeke.launcher.data;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.core.app.ActivityCompat;

/**
 *
 * <p><b>为什么要记这一笔</b>：{@code shouldShowRequestPermissionRationale} 在
 * 「从没问过」与「问过并勾了不再询问」两种情况下都返回 false。只看它一个，
 * 页面就无法区分「该主动弹一次」与「弹了也不会出现，请走设置页」。
 * 所以「问过没有」必须自己记住；这是 {@code StorageAccess} 四档里的第三个入参。
 *
 * <p><b>为什么落盘而不是留在内存</b>：熄火即断电的车机上，内存里的标志一断电就没了。
 * 车主上次拒绝过、这次开机会被同一个框再问一次——拒绝过一次的人最烦的就是这个。
 * 落盘用 {@code commit()}（同步写），与全工程其它开关同一口径。
 *
 * <p><b>只记一个布尔</b>：不记次数、不记时间、不记任何身份信息。这条记录只用来回答
 * 「要不要主动弹框」，别的什么都不推断。
 */
public final class StorageAccessLog {

    /** 落盘键（与 {@code SettingsStores} 的命名口径一致）。 */
    private static final String KEY_ASKED = "storage_perm_asked";

    /**
     *
     * <p>用户看不到它；改掉等于换一个 SharedPreferences 文件，车上已记的
     * 「授过权没有」会变成没记过，于是升级后会再弹一次授权框。
     */
    private static final String PREFS = "lynkco_storage_access";

    private StorageAccessLog() {
    }

    /**
     * 这个进程之前问过没有。
     *
     * @param context 任意 Context；null 时返回 false（当作从没问过，宁可多问一次）
     */
    static boolean askedBefore(Context context) {
        SharedPreferences prefs = prefsOf(context, false);
        return prefs != null && prefs.getBoolean(KEY_ASKED, false);
    }

    /**
     * 现在还能不能再弹系统框。
     *
     * <p>API 23 以下没有这个概念，恒 false（那一档根本不会走到这里，
     * {@code StorageAccess.stateOf} 直接返回 {@code GRANTED}）。
     *
     * @param host 宿主 Activity；null 时返回 false
     * @param perm 权限名
     */
    static boolean canAskAgain(Activity host, String perm) {
        if (host == null) {
            return false;
        }
        try {
            return ActivityCompat.shouldShowRequestPermissionRationale(host, perm);
        } catch (RuntimeException broken) {
            return false;
        }
    }

    /**
     * 记一笔「已经问过」。
     *
     * <p>在 {@code requestPermissions} <b>之前</b>就写：用户可能直接按 Home 键走掉，
     * 那种情况系统不会回调，只在回调里写就永远记不上。
     *
     * @param context 任意 Context；null 时什么都不做
     */
    static void markAsked(Context context) {
        SharedPreferences prefs = prefsOf(context, true);
        if (prefs == null) {
            return;
        }
        prefs.edit().putBoolean(KEY_ASKED, true).commit();
    }

    /** 取记账文件；{@code create} 为 false 时不创建（只读路径不该留下空文件）。 */
    private static SharedPreferences prefsOf(Context context, boolean create) {
        Context app = context == null ? null : context.getApplicationContext();
        Context safe = app != null ? app : context;
        if (safe == null) {
            return null;
        }
        try {
            return safe.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (RuntimeException broken) {
            return null;
        }
    }
}
