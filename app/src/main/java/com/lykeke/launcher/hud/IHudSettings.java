package com.lykeke.launcher.hud;

/**
 * HUD 配置契约（domain 层，P2-1，对应 docs/ARCHITECTURE.md §2.11）。
 *
 * <p>补的是这一段缺口：{@link HudSettings} 有地址读写方法，但从来没人调过写入，
 * 而 {@code desktop/HudHost.start()} 第一句就是「没地址就返回」，
 * 于是桌面上的 HUD 永远不连接。本接口让用户在设置页选的设备真正落盘，
 * 桌面据此自动连。
 *
 * <p>实现见 {@link HudSettingsStore}：它<b>内部委托</b>既有的 {@link HudSettings}
 * 读写地址，不另存一份。地址格式校验只有一份（{@link HudSettingsStore#isValidAddress}）。
 */
public interface IHudSettings {

    /** 读当前配置快照，永不返回 null。 */
    HudConfig load();

    /**
     * 保存配置并立即 commit() 落盘。
     *
     * @return true 已落盘；false 入参非法（地址格式不对），一个字段都不写
     */
    boolean save(HudConfig config);

    /** 清空全部 HUD 配置（等于「不用 HUD」），立即落盘。 */
    void clear();

    /**
     * 当前这台车机实际会走哪条通道。
     *
     * <p>与 {@code HudController} 的选路同一套判定，但本方法<b>只回答不连接</b>，
     * 供设置页显示「本机将走 BLE / SPP / 不支持」。
     *
     * @return {@link #CHANNEL_SPP} / {@link #CHANNEL_BLE} / {@link #CHANNEL_NONE}
     */
    int effectiveChannel();

    int CHANNEL_NONE = 0;
    int CHANNEL_SPP = 1;
    int CHANNEL_BLE = 2;

    /** 配置快照（不可变）。 */
    final class HudConfig {
        /** SPP 通道设备地址；空串表示未配。 */
        public final String sppAddress;
        /** BLE 通道设备地址；空串表示未配。 */
        public final String bleAddress;
        /** 用户显式关掉 HUD 自动连（不删地址，只是别连）。 */
        public final boolean autoConnect;

        /**
         * @param sppAddress  SPP 地址，null 当空串
         * @param bleAddress  BLE 地址，null 当空串
         * @param autoConnect 是否允许桌面自动连
         */
        public HudConfig(String sppAddress, String bleAddress, boolean autoConnect) {
            this.sppAddress = trim(sppAddress);
            this.bleAddress = trim(bleAddress);
            this.autoConnect = autoConnect;
        }

        private static String trim(String value) {
            return value == null ? "" : value.trim();
        }
    }
}
