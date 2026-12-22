package com.lykeke.launcher.desktop;

import android.content.Context;

import com.lykeke.launcher.pip.FloatWindowService;
import com.lykeke.launcher.pip.NavBridgeSubscriber;

/**
 * 导航悬浮小窗接线（桌面壳）。
 *
 * <p>桌面每收到一包高德引导信息就转一次手：只要当前在导航中，就确保
 * {@link FloatWindowService} 在跑。小窗的显隐、内容刷新与结束收尾全部由服务内部
 * 的 {@link NavBridgeSubscriber} 边沿触发完成，桌面不重复判状态。
 *
 * <p><b>为什么不做「开始沿」记忆</b>：对已在运行的服务重复 {@code startService}
 * 只是多一次 {@code onStartCommand}，不会重复加窗；反过来，导航结束后服务自行
 * 收窗退出，本方法也不会再把它拉起来（{@link NavBridgeSubscriber#isNavigating} 为 false）。
 * 因此无需在桌面保存导航状态，桌面接线就一行，冷启动路径也不受影响。
 */
public final class NavMiniWindowTrigger {

    private NavMiniWindowTrigger() {
    }

    /** 每次 {@code onGuideUpdate} 调用一次；非导航态为安全空操作。 */
    public static void onGuideUpdate(Context context, String nextRoad, int iconType, int remainDist) {
        if (NavBridgeSubscriber.isNavigating(nextRoad, iconType, remainDist)) {
            FloatWindowService.start(context);
        }
    }
}
