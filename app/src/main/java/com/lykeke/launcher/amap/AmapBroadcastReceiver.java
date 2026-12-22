package com.lykeke.launcher.amap;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * 高德地图车机版标准广播监听器。
 * 捕获 AUTONAVI_STANDARD_BROADCAST_SEND 并交由 AmapBridge 进行协议解包。
 */
public class AmapBroadcastReceiver extends BroadcastReceiver {

    private final AmapBridge bridge;

    public AmapBroadcastReceiver() {
        this.bridge = null;
    }

    public AmapBroadcastReceiver(AmapBridge bridge) {
        this.bridge = bridge;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !AmapBridge.ACTION_AMAP_SEND.equals(intent.getAction())) {
            return;
        }
        Bundle extras = intent.getExtras();
        if (extras == null) {
            return;
        }
        AmapBridge target = bridge != null ? bridge : AmapBridge.getInstance(context);
        target.dispatchAmapIntent(extras);
    }
}
