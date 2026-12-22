package com.lykeke.launcher.keys;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.KeyEvent;

/**
 * 媒体键广播通道的<b>探针</b>（仅 debug 源集，不进 release）。
 *
 * <p><b>它回答什么问题</b>：
 * 选出 API 19 车机上真能收到键的那一条。系统到底会不会把 {@code ACTION_MEDIA_BUTTON}
 * 广播给一个 manifest 接收器，只有真机能说清——本类就是那个测点：逐条写日志、
 * 不做任何动作、不写盘、不注册任何东西。
 *
 * <p><b>为什么不用生产代码测</b>：生产的 {@code GlobalKeyReceiver} 带开关判断、去重、
 * 策略判定，任何一环不满足都会静默放行，探针分不清「没收到键」和「收到了但放行」。
 * 本类只做一件事：收到就记一行。
 *
 * <p>启动方式：APK 装好后 {@code adb shell input keyevent 87}，看
 * {@code adb logcat -s KeyProbe}。
 */
public class MediaKeyProbeReceiver extends BroadcastReceiver {

    /** 探针日志标签：与生产日志分开，便于冒烟记录里单独取证。 */
    public static final String TAG = "KeyProbe";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) {
            return;
        }
        KeyEvent event = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (event == null) {
            Log.i(TAG, "media broadcast 收到但无 EXTRA_KEY_EVENT");
            return;
        }
        String action = event.getAction() == KeyEvent.ACTION_DOWN ? "DOWN" : "UP";
        Log.i(TAG, "media broadcast " + action + " code=" + event.getKeyCode()
                + " repeat=" + event.getRepeatCount());
    }
}
