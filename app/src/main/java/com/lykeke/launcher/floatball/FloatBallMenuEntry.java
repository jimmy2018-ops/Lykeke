package com.lykeke.launcher.floatball;

import android.util.Log;

/**
 *
 * <p><b>它解决什么问题</b>：常驻窗口带 {@code FLAG_NOT_FOCUSABLE}，<b>一个按键都收不到</b>；
 * 而菜单里的「切换成小宠物」是外观切换在没有触摸屏时的唯一入口。于是方控动作
 * {@code ACTION_TOGGLE_FLOATBALL_MENU} 需要一个「不经窗口焦点、直接从进程里叫菜单」的出口。
 *
 * <p><b>为什么单独一个类</b>：{@code FloatBallService} 已经贴着单文件门槛，
 * 「取实例 + 判在屏 + 兜异常」这三句自带三条理由，塞回服务必顶穿红线。
 * 服务那边只剩一句 {@code return FloatBallMenuEntry.toggle();}。
 *
 * <p><b>安全边界</b>：
 * <ol>
 *   <li><b>不建球</b>：服务没起来就返回 false，<b>绝不</b>为了叫菜单把服务拉起来——
 *       用户关掉的球不该因为按了个键又冒出来；</li>
 *   <li><b>不崩</b>：实例可能被系统回收、窗口可能已被摘掉、{@code toggleMenu} 途中可能抛，
 *       三种情形一律返回 false；</li>
 *   <li><b>不改菜单行为</b>：真正的开合仍由 {@code FloatBallService#toggleMenu()} 决定，
 *       与点气泡那颗按钮走的是同一段代码，本类不加任何判断。</li>
 * </ol>
 *
 * <p><b>主线程</b>：两条调用通道（桌面 {@code onKeyDown} 与全局方控广播 / 无障碍过滤）
 * 都已在主线程，所以这里不另投 {@code post}——多投一次会让连按时「开两次」。
 */
final class FloatBallMenuEntry {

    private static final String TAG = "FloatBall";

    private FloatBallMenuEntry() {
    }

    /**
     * 开 / 关一次菜单。
     *
     * @param current 当前服务实例；null 表示服务没起（或已被系统回收）
     * @return true 表示真的翻了一次；false 表示球不在屏（服务没起 / 用户关掉 / 窗口被摘）
     */
    static boolean toggle(FloatBallService current) {
        if (current == null || !current.windowAdded()) {
            return false;      // 球不在屏：什么都不做，也不去拉起服务
        }
        try {
            current.toggleMenu();
            return true;
        } catch (RuntimeException e) {
            // 窗口在处理途中被系统摘掉（悬浮窗权限被撤 / 进程正在收尾）：不让一次按键带崩桌面
            Log.w(TAG, "toggle menu failed", e);
            return false;
        }
    }
}
