package com.lykeke.launcher.hud;

import android.bluetooth.BluetoothDevice;

import java.util.ArrayList;
import java.util.List;

/**
 * 一台 HUD 候选设备（domain 层）。
 *
 * <p>只带两个字段：蓝牙地址（连接用）与设备名（给人看）。地址在界面上只显示后 6 位
 * （{@link BleHudChannel#shortAddr}），完整 MAC 不上界面、不进日志。
 *
 * <p>列表只取系统已配对设备：4.4 上 BLE 设备名经常拿不到，靠广播名匹配不可靠，
 * 而 HUD 一般是车机主动配过的那一台。
 */
public final class HudDevice {

    /** 蓝牙地址，连接时用。 */
    public final String address;

    /** 设备名；可能为空（系统没读到）。 */
    public final String name;

    public HudDevice(String address, String name) {
        this.address = address == null ? "" : address;
        this.name = name;
    }

    /** 已配对设备列表；无蓝牙适配器或无权限时返回空列表，不抛异常。 */
    public static List<HudDevice> bonded() {
        List<HudDevice> out = new ArrayList<HudDevice>();
        for (BluetoothDevice device : BleHudChannel.bondedDevices()) {
            out.add(new HudDevice(device.getAddress(), nameOf(device)));
        }
        return out;
    }

    /** 设备名：部分固件在无权限时会抛 SecurityException，这里兜住当作无名。 */
    private static String nameOf(BluetoothDevice device) {
        try {
            return device.getName();
        } catch (SecurityException ignored) {
            return null;
        }
    }

    /** 界面上显示的文本：设备名 + 地址后 6 位，不展示完整 MAC。 */
    @Override
    public String toString() {
        String shown = (name == null || name.isEmpty()) ? "未命名" : name;
        return shown + " · " + BleHudChannel.shortAddr(address);
    }
}
