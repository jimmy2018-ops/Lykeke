package com.lykeke.launcher;

import android.content.Context;

import androidx.multidex.MultiDex;

/**
 * 仅 debug 使用的 Application：在 API 19 上安装分包。
 *
 * <p><b>为什么需要它</b>：debug 不做 R8 收缩，全量 debug 源集（含十几个取证页）已经超过
 * 64K 方法。API 21+ 的系统自己会加载多个 DEX，但 API 19 不会——必须显式装一次。
 *
 * <p><b>为什么不改 {@link LauncherApp}</b>：那样 release 也会背上 multidex 的依赖与一次
 * 初始化。用 debug 源集里的子类 + debug 清单覆盖 {@code android:name} 是最小改动：
 * release 的 Application 与 DEX 布局一个字节都不变。
 *
 * <p><b>为什么在 {@code attachBaseContext} 里装</b>：这是分包的唯一正确时机——
 * {@code onCreate} 之前，任何类都可能已经被用到；晚一步就是
 * {@code ClassNotFoundException}。父类只做业务初始化，分包这一步由这里补。
 */
public class DebugLauncherApp extends LauncherApp {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        MultiDex.install(this);
    }
}
