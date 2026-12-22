package com.lykeke.launcher.daynight;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 日夜模式系统广播入口（data/平台层，对应 docs/ARCHITECTURE.md 3.4 节数据流末端）。
 *
 * <p>只做两件事，不做任何业务判断：
 * <ol>
 *   <li>{@link DayNightController#ACTION_SWITCH}：切换闹钟到点，让控制器重算一次模式并排下一次；</li>
 *   <li>{@code ACTION_BOOT_COMPLETED}：熄火断电期间错过的切换点，开机后按配置重新挂上闹钟。</li>
 * </ol>
 *
 * <p>控制器不存在时什么都不做：广播接收器不该为了一个日夜切换把整个桌面进程拉起来，
 * 首屏 Activity 自己 start 时会按落盘配置补上这一次切换。
 *
 * <p>本类不读配置、不碰闹钟、不判系统版本，全部交回 domain 层的
 * {@link DayNightController}，符合「data 层只做系统广播转接」的分层要求。
 */
public class DayNightReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        DayNightController controller = DayNightController.peekInstance();
        if (controller == null) {
            // 进程没活着：开机广播只在 Application 已建好时才走到这里，
            // 直接拿单例重新装配，避免下次开机漏排闹钟
            if (!Intent.ACTION_BOOT_COMPLETED.equals(action)) {
                return;
            }
            controller = DayNightController.getInstance(context);
        }
        if (DayNightController.ACTION_SWITCH.equals(action)) {
            controller.onAlarmFired();
            return;
        }
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            controller.reschedule();
        }
    }
}
