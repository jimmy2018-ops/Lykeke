package com.lykeke.launcher.desktop;

import android.app.Activity;

/**
 * Dock 系统栏沉浸式控制器契约（P0，对应差距表 §2.3「Dock 控制器」）。
 *
 * <p>桌面要铺满整块车机屏幕，系统状态栏与导航栏必须让位。本接口是这条能力的唯一出口：
 * 上层只关心「隐藏 / 恢复 / 当前是否已隐藏」，不关心底下用的是哪套系统 API。
 *
 * <p>实现方 {@link DockBarController} 在 domain 层只做分档判定，窗口标志位的实际写入
 * 交给 ui 层，因此本契约里出现 {@link Activity} 只是把它当作「要操作的目标窗口句柄」
 * 往下传，不代表本层碰 {@code android.view}。
 *
 * <p>分档：沉浸式属 {@link com.lykeke.launcher.domain.ICapabilityGate#FEATURE_BASE}，
 * API 19 起全档通用，不需要按车机型号或系统版本另开分支。
 */
public interface IDockBarController {

    /**
     * 隐藏系统状态栏与导航栏，进入桌面沉浸式。
     *
     * <p>重复调用是安全的：桌面从后台回到前台、窗口重建后都应重新调用一次，
     * 因为系统会在切走应用时把标志位清掉。
     *
     * @param activity 目标窗口所属 Activity；为 null 时不做任何事，实现方不得抛异常
     */
    void applyImmersive(Activity activity);

    /**
     * 恢复系统状态栏与导航栏。
     *
     * <p>幂等：未隐藏过时调用也不会出错。离开桌面、进入需要系统栏的页面时调用。
     *
     * @param activity 目标窗口所属 Activity；为 null 时不做任何事，实现方不得抛异常
     */
    void clearImmersive(Activity activity);

    /**
     * 当前是否已处于沉浸式。
     *
     * <p>只反映本控制器最近一次成功调用窗口操作的结果，不读系统状态、不落盘。
     *
     * @return true 表示状态栏与导航栏已被本控制器隐藏
     */
    boolean isApplied();
}
