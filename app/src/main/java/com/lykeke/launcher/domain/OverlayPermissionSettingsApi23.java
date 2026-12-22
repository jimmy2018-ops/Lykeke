package com.lykeke.launcher.domain;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;

/**
 * 「显示在其他应用上层」授权页的隔离宿主（仅 API 23+ 加载）。
 *
 * <p><b>这个类存在的唯一理由</b>：{@code Settings.ACTION_MANAGE_OVERLAY_PERMISSION} 是
 * <b>API 23</b> 才有的常量，而「按包授权」那一页本身在 19~22 上根本不存在（那三档是
 * 装机预授权模型，没有可授权的页面）。把它关进独立类、且与
 * {@link OverlayPermissionApi23}（同一个 API 门槛的查询侧）成对，低版本的 Dalvik
 * 理由与写法见 {@link OverlayPermission} 类头。
 *
 * <p><b>不要直接调用本类</b>：入口是 {@link OverlayPermission#openSettings(Context)}，
 * 它负责版本判定与「本机到底有没有这一页」的实测。
 *
 * <p><b>为什么 URI 带 {@code package:}</b>：不带包名打开的是「全部应用」的清单，
 * 用户还得在一长串里找本应用；带包名直达本应用那一格，车机固件裁页时也更可能命中。
 */
final class OverlayPermissionSettingsApi23 {

    private OverlayPermissionSettingsApi23() {
    }

    /** 本应用的悬浮窗授权页。只在 {@code SDK_INT >= 23} 时被调。 */
    @SuppressLint("NewApi")
    @TargetApi(android.os.Build.VERSION_CODES.M)
    static Intent intent(Context context) {
        return new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + context.getPackageName()));
    }
}
