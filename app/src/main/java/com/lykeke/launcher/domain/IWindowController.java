package com.lykeke.launcher.domain;

/**
 *
 * <hr>
 * <p><b>它把「能做的」与「做不到的」写在同一份契约里，这是重点</b>：
 * <ul>
 *   <li><b>能做</b>：本应用自己挂出去的那些 {@code WindowManager} 窗口——置顶、隐藏、透明度。
 *       三件事都是自己窗口 {@code LayoutParams} 里的字段，一次
 *       {@code updateViewLayout} 就生效，<b>不需要任何系统级权限</b>；</li>
 *   <li><b>做不到</b>：批量改系统窗口（状态栏 / 导航栏 / 别的应用的窗口）。那要
 *       {@code MANAGE_APP_TOKENS} / {@code INTERNAL_SYSTEM_WINDOW} 这类 {@code signature} 级权限。
 *       本工程<b>不申请</b>，所以做成探测器：把「这台车上到底拿到了哪一档」如实报给用户，
 *       而不是假装能改。</li>
 * </ul>
 *
 * <p><b>为什么探测结果要展示给用户</b>：车主看到的往往只是「这个 App 说它能置顶」。
 * 把「能置顶的是<b>它自己的</b>窗口，不是你的状态栏」写清楚，比在文档里写十遍都有用。
 *
 * <p>所有方法都不得抛异常；做不到时如实返回 false 并把原因写进 {@link #systemWindowReason()}。
 */
public interface IWindowController {

    /** 本应用能否置顶自己的窗口（三件事里最基础的一件）。 */
    boolean canRaiseOwnWindow();

    /**
     * 把本应用的一个窗口提到最前。
     *
     * @param windowId 窗口稳定标识
     * @return true 表示真的重挂到了最前
     */
    boolean raiseOwnWindow(String windowId);

    /**
     * 隐藏 / 显示本应用的一个窗口。
     *
     * @param windowId 窗口稳定标识
     * @param hidden   true 表示隐藏
     * @return true 表示窗口状态已改变
     */
    boolean setOwnWindowHidden(String windowId, boolean hidden);

    /**
     * 设置本应用窗口的透明度。
     *
     * <p>取值会被 {@link WindowLayerPolicy#clampAlpha(float)} 夹到
     * {@code [MIN_ALPHA, 1.0]}：低于下限的窗口在车机上等于「看不见但还在吃触摸」，
     * 那不是透明度，那是一个坑。
     *
     * @param windowId 窗口稳定标识
     * @param alpha    目标透明度
     * @return true 表示已生效
     */
    boolean setOwnWindowAlpha(String windowId, float alpha);

    /** 某个窗口此刻的透明度；不认识这个窗口时返回 1.0（不假装它被调暗了）。 */
    float alphaOf(String windowId);

    /** 某个窗口此刻是否被隐藏。 */
    boolean isHidden(String windowId);

    /**
     * 探测「能不能拿到 {@code TYPE_APPLICATION_OVERLAY} 以外的系统窗口类型」。
     *
     * @return 探测结果，永不为 null
     */
    SystemWindowProbe probeSystemWindows();

    /** 批量改系统窗口做不到的原因（人话）。可用时返回空串，绝不返回 null。 */
    String systemWindowReason();
}
