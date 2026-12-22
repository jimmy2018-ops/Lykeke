package com.lykeke.launcher.hud;

import android.bluetooth.BluetoothDevice;
import android.content.Context;

/**
 *
 * <p>把 {@link HudScanner} 契约转手给既有的 {@link BleHudChannel#startScan}。
 * 设备名读不到时交空串而不是丢掉这一台 —— 4.4 上 BLE 的名字要另发一条扫描响应包，
 * 广播包里经常没有。
 *
 * <p><b>为什么要 Context</b>：{@code BleHudChannel} 的构造要应用上下文
 * （它用它查蓝牙权限）。原先传 null 会在 {@code hasScanPermission()} 里空指针，
 * 这条路径只有真机才会走到，所以必须在构造时就拿到。
 *
 * <p><b>只扫 BLE 广播</b>：SPP 设备没有广播可扫，只能从「已配对列表」里出现，
 * 因此弹层同时展示已配对设备与本轮扫到的设备 —— 两只来源合起来才是完整候选集。
 *
 * <p><b>一个实例只服务一次扫描</b>：{@link #stop()} 之后不可复用，
 * 复用会让上一轮的回调与这一轮并存，同一台设备重复进列表。
 */
public final class HudBleScanner implements HudScanner {

    private final Context context;
    private BleHudChannel channel;
    private Callback callback;

    /**
     * @param context 任意 Context，内部只取应用上下文
     */
    public HudBleScanner(Context context) {
        this.context = context == null ? null : context.getApplicationContext();
    }

    @Override
    public void start(Callback cb) {
        stop();
        this.callback = cb;
        if (context == null) {
            fail("蓝牙不可用：缺少上下文");
            return;
        }
        channel = new BleHudChannel(context);
        channel.startScan(new BleHudChannel.ScanListener() {
            @Override
            public void onDevice(BluetoothDevice device) {
                if (callback != null && device != null) {
                    callback.onDevice(device.getAddress(), nameOf(device));
                }
            }

            @Override
            public void onFailed(String reason) {
                fail(reason);
            }
        });
    }

    @Override
    public void stop() {
        if (channel != null) {
            channel.stopScan();
            channel = null;
        }
        callback = null;
    }

    /** 失败：只回报一次，并把回调清掉，免得后续重复上报。 */
    private void fail(String reason) {
        Callback cb = callback;
        callback = null;
        if (cb != null) {
            cb.onFailed(reason);
        }
    }

    /** 设备名：部分固件在无权限时会抛 SecurityException，这里兜住当作无名。 */
    private static String nameOf(BluetoothDevice device) {
        try {
            return device.getName();
        } catch (SecurityException ignored) {
            return "";
        }
    }
}
