package com.lykeke.launcher.hud;

import android.content.Context;

import com.lykeke.launcher.storage.StorageRepository;

/**
 * HUD 设备地址的落盘读写（domain 层配置入口）。
 *
 * <p>只存两个蓝牙地址：走 SPP 的已配对设备地址、走 BLE 的设备地址。
 * 落盘统一走 {@link StorageRepository}，它内部是 {@code commit()} 同步写 ——
 * 车机熄火即断电，异步写会丢配置。
 *
 * <p>这里不扫设备、不连蓝牙：地址由用户在工具箱里选定后写入，
 * 连接由 {@link HudController} 按能力门挑通道。
 */
public final class HudSettings {

    /** SPP 通道的已配对设备地址。 */
    public static final String KEY_SPP_ADDRESS = "hud_spp_address";
    /** BLE 通道的设备地址。 */
    public static final String KEY_BLE_ADDRESS = "hud_ble_address";

    private HudSettings() {
    }

    private static StorageRepository store(Context ctx) {
        return StorageRepository.getInstance(ctx);
    }

    /** 已保存的 SPP 地址；未配置返回空串而不是 null。 */
    public static String sppAddress(Context ctx) {
        return trim(store(ctx).getString(KEY_SPP_ADDRESS, ""));
    }

    /** 已保存的 BLE 地址；未配置返回空串。 */
    public static String bleAddress(Context ctx) {
        return trim(store(ctx).getString(KEY_BLE_ADDRESS, ""));
    }

    /** 写 SPP 地址；传空串表示清除。 */
    public static void setSppAddress(Context ctx, String address) {
        store(ctx).putString(KEY_SPP_ADDRESS, trim(address));
    }

    /** 写 BLE 地址；传空串表示清除。 */
    public static void setBleAddress(Context ctx, String address) {
        store(ctx).putString(KEY_BLE_ADDRESS, trim(address));
    }

    /** 是否配过任一通道的地址。没配就没必要发起连接。 */
    public static boolean hasAnyAddress(Context ctx) {
        return !sppAddress(ctx).isEmpty() || !bleAddress(ctx).isEmpty();
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }
}
