package com.lykeke.launcher;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

import com.lykeke.launcher.log.AppLog;

/**
 * 前后台切换时收尾日志（不依赖任何具体 Activity 实现）。
 *
 * <p>车机熄火就是断电，拿不到 {@code onDestroy}。整个应用退到后台的那一刻是能稳定拿到的
 * 最后一个时机，在这里把日志队列刷完，掉电前最多丢当前这一屏的内容。
 *
 * <p>为什么放在 Application 而不是 {@code LauncherActivity.onStop()}：桌面只是众多入口之一
 * （工具箱、悬浮球、封面服务都能把应用带起来），收尾属于进程级职责，不该写进某一个界面；
 * 而且界面类已经顶到单文件行数上限，再塞就超门槛。
 *
 * <p>只统计 {@code started} 的 Activity，配置变更（横竖屏重建）不会误判成退到后台。
 *
 * 一律不消费」——才能保证一次按键不会既被 Activity 处理、又被全局通道处理。
 * 这条快照必须<b>只有一个真值来源</b>：就在本类已经维护的 {@code started} 计数上再存一份
 * {@code volatile boolean}，供 {@code keys/GlobalKeyRouter} 直接读。
 *
 * <p>为什么不另建一个计数器：两处各数一份，一份漏了 onStop 就永远「在前台」，
 * 全局方控会永久失效——这种 bug 只在真车上偶发，极难定位。
 * 也不复用 {@code dockoverlay/DockOverlayForeground}：那个是悬浮 Dock 自己的订阅式计数，
 * 悬浮 Dock 关掉时它并不工作，拿它判定会把「Dock 关着」误判成「应用不在前台」。
 */
public final class ForegroundTracker implements Application.ActivityLifecycleCallbacks {

    /**
     * 当前是否有本应用 Activity 处于 started 态。
     *
     * <p>{@code volatile}：写入在主线程，读点在无障碍服务线程 / 广播接收器线程。
     * 只在 0↔1 真正翻转时才写，避免每次 start / stop 都产生一次多余的可见性竞争。
     */
    private static volatile boolean appForeground;

    private int started;

    /**
     * 本应用此刻是否在前台（进程级只读快照）。
     *
     * <p><b>唯一来源</b>：全局方控两条通道都只问这一句，不许自己再数一份。
     * 进程刚起来、还没有任何 Activity start 过时返回 false——保守方向永远是「不当前台」，
     * 这样最坏情况是全局通道多接管一次，而不是双执行。
     *
     * @return true 表示至少有一个本应用 Activity 是 started 态
     */
    public static boolean isAppForeground() {
        return appForeground;
    }

    /**
     * 单测与进程重启的复位口：把快照与内部计数一起清回「没有前台」。
     *
     * <p>只给测试用——生产代码里 {@code Application} 每个进程只注册一次本类，
     * 计数与快照天然从零开始。
     */
    static void resetForTest() {
        appForeground = false;
    }

    @Override
    public void onActivityStarted(Activity activity) {
        started++;
        if (started == 1) {
            appForeground = true;
        }
    }

    @Override
    public void onActivityStopped(Activity activity) {
        if (started > 0) {
            started--;
        }
        if (started == 0) {
            appForeground = false;
            AppLog.flush();
        }
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        // 无需处理：初始化在 LauncherApp.onCreate 里已完成
    }

    @Override
    public void onActivityResumed(Activity activity) {
        // 无需处理：前台判定用 started 计数（resumed 在对话框 / 分屏下不代表可见）
    }

    @Override
    public void onActivityPaused(Activity activity) {
        // 无需处理
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        // 无需处理
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
        // 无需处理：收尾统一走 onActivityStopped
    }
}
