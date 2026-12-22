package com.lykeke.launcher.domain;

import android.annotation.SuppressLint;
import android.content.Context;
import android.provider.Settings;

/**
 * {@code Settings.canDrawOverlays} 的隔离宿主（仅 API 23+ 加载）。
 *
 * <p><b>这个类存在的唯一理由</b>：把 API 23 才有的方法引用关进一个独立的类文件，
 * 让 API 19~22 的 Dalvik <b>永远不加载它</b>，从而不产生
 * {@code Could not find method android.provider.Settings.canDrawOverlays} 的解析警告。
 *
 * <p><b>不要直接调用本类</b>——入口是 {@link OverlayPermission#canDrawOverlays(Context)}，
 * 它负责版本判定。直接调用会在低版本上抛 {@code NoClassDefFoundError}。
 *
 * <p><b>为什么不用 @RequiresApi 之类的注解</b>：本工程没有 androidx.annotation 依赖，
 * 且注解只是给 lint 看的，运行时保护仍要靠「类不被加载」这一事实。
 */
final class OverlayPermissionApi23 {

    private OverlayPermissionApi23() {
    }

    /** 只在 {@code SDK_INT >= 23} 时被调；低版本永远走不到这里。 */
    @SuppressLint("NewApi")
    @android.annotation.TargetApi(android.os.Build.VERSION_CODES.M)
    static boolean canDrawOverlays(Context context) {
        return Settings.canDrawOverlays(context);
    }
}
