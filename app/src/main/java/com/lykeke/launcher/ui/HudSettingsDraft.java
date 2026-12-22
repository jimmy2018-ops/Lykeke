package com.lykeke.launcher.ui;

import com.lykeke.launcher.hud.IHudSettings;

/**
 * HUD 设置页的编辑草稿（纯 Java，零 android import，可单测）。
 *
 * 改版前必须先拆）。状态判定不该藏在 View 里——那既测不了，也容易被下一次改版
 * 顺手改出第二套校验。</p>
 *
 * <p>只做四件事：通道切换（非法值回落 SPP）、选设备（写当前通道、清另一条）、
 * 自动连开关取反、导出 {@link IHudSettings.HudConfig}。</p>
 *
 * <p><b>兼容</b>：对外形态与拆分前完全一致（构造参数、方法名、{@code static}
 * 工具方法），{@code HudSettingsPageTest} 一条断言都不用改。</p>
 */
public final class HudSettingsDraft {

    private int channel;
    private String sppAddress;
    private String bleAddress;
    private boolean autoConnect;

    /**
     * @param channel     当前编辑的通道，非法值回落 {@link IHudSettings#CHANNEL_SPP}
     * @param sppAddress  SPP 地址，null 当空串
     * @param bleAddress  BLE 地址，null 当空串
     * @param autoConnect 是否允许桌面自动连
     */
    public HudSettingsDraft(int channel, String sppAddress, String bleAddress, boolean autoConnect) {
        this.channel = normalizeChannel(channel);
        this.sppAddress = normalize(sppAddress);
        this.bleAddress = normalize(bleAddress);
        this.autoConnect = autoConnect;
    }

    /** 按已落盘配置建草稿；配置为 null 时是「全空 + 自动连开」。 */
    public static HudSettingsDraft from(IHudSettings.HudConfig config) {
        if (config == null) {
            return new HudSettingsDraft(IHudSettings.CHANNEL_SPP, "", "", true);
        }
        int channel = config.bleAddress.isEmpty()
                ? IHudSettings.CHANNEL_SPP : IHudSettings.CHANNEL_BLE;
        return new HudSettingsDraft(channel, config.sppAddress, config.bleAddress, config.autoConnect);
    }

    public int channel() {
        return channel;
    }

    public String sppAddress() {
        return sppAddress;
    }

    public String bleAddress() {
        return bleAddress;
    }

    public boolean autoConnect() {
        return autoConnect;
    }

    /** 当前通道上已选的地址；未选返回空串。 */
    public String currentAddress() {
        return channel == IHudSettings.CHANNEL_BLE ? bleAddress : sppAddress;
    }

    /** 是否已经选了设备。 */
    public boolean hasDevice() {
        return !sppAddress.isEmpty() || !bleAddress.isEmpty();
    }

    /** 该地址是否是当前通道上已选中的那台。 */
    public boolean isSelected(String address) {
        return !normalize(address).isEmpty() && currentAddress().equals(normalize(address));
    }

    /** 切通道；非法值回落 SPP，不让草稿进入一个不存在的状态。 */
    public void selectChannel(int channel) {
        this.channel = normalizeChannel(channel);
    }

    /** 选中设备：写进当前通道，另一条清空 —— 一台 HUD 只走一条通道。 */
    public void selectDevice(String address) {
        String value = normalize(address);
        if (channel == IHudSettings.CHANNEL_BLE) {
            bleAddress = value;
            sppAddress = "";
        } else {
            sppAddress = value;
            bleAddress = "";
        }
    }

    public void toggleAutoConnect() {
        autoConnect = !autoConnect;
    }

    /** 清空到「不用 HUD」：两条地址都空，开关回到默认的自动连。 */
    public void reset() {
        sppAddress = "";
        bleAddress = "";
        autoConnect = true;
        channel = IHudSettings.CHANNEL_SPP;
    }

    /** 导出给契约的快照；空串表示该通道未配。 */
    public IHudSettings.HudConfig toConfig() {
        return new IHudSettings.HudConfig(sppAddress, bleAddress, autoConnect);
    }

    static int normalizeChannel(int channel) {
        return channel == IHudSettings.CHANNEL_BLE ? IHudSettings.CHANNEL_BLE
                : IHudSettings.CHANNEL_SPP;
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
