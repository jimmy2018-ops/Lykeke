package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.hud.HudSettingsStore;
import com.lykeke.launcher.hud.IHudSettings;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * HUD 设置页的状态判定单测（P2-1）。
 *
 * <p>派单要求「不测 Android View 本身」，所以这里只测 {@link HudSettingsDraft}
 * （纯 Java 草稿）与页面暴露的纯判定：通道切换、选设备、自动连开关、清除。
 * 页面构造在 JVM 上需要 android View，故不实例化页面；落盘链路
 * （save / clear / effectiveChannel）由 {@code HudSettingsStoreTest} 覆盖，本类不重复测。
 */
public class HudSettingsPageTest {

    private static final String SPP = "AA:BB:CC:DD:EE:01";
    private static final String BLE = "AA:BB:CC:DD:EE:02";

    private InMemorySharedPreferences prefs;
    private HudSettingsStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        store = new HudSettingsStore(new FakePort(),
                SettingsStores.adapt(new StorageRepository(prefs)),
                CapabilityGate.forTest(21));
    }

    // ---------------- 建草稿 ----------------

    @Test
    public void draftFromEmptyConfigHasNoDeviceAndAutoOn() {
        HudSettingsDraft draft = HudSettingsDraft.from(store.load());

        assertEquals(IHudSettings.CHANNEL_SPP, draft.channel());
        assertEquals("", draft.currentAddress());
        assertFalse(draft.hasDevice());
        assertTrue("出厂默认自动连", draft.autoConnect());
    }

    @Test
    public void draftFromNullConfigIsTheSameAsEmpty() {
        HudSettingsDraft draft = HudSettingsDraft.from(null);

        assertFalse(draft.hasDevice());
        assertTrue(draft.autoConnect());
        assertEquals("", draft.sppAddress());
        assertEquals("", draft.bleAddress());
    }

    @Test
    public void draftPicksBleChannelWhenBleAddressStored() {
        HudSettingsDraft draft = HudSettingsDraft.from(
                new IHudSettings.HudConfig(SPP, BLE, true));

        assertEquals("已存 BLE 地址时默认停在该通道", IHudSettings.CHANNEL_BLE, draft.channel());
        assertEquals(BLE, draft.currentAddress());
    }

    // ---------------- 选通道 ----------------

    @Test
    public void switchingChannelChangesWhichAddressIsCurrent() {
        HudSettingsDraft draft = new HudSettingsDraft(
                IHudSettings.CHANNEL_SPP, SPP, "", true);

        assertEquals(SPP, draft.currentAddress());
        draft.selectChannel(IHudSettings.CHANNEL_BLE);
        assertEquals("切到 BLE 后当前地址是 BLE 通道的（还没选就是空）", "", draft.currentAddress());
    }

    @Test
    public void illegalChannelFallsBackToSpp() {
        HudSettingsDraft draft = new HudSettingsDraft(
                IHudSettings.CHANNEL_SPP, "", "", true);

        draft.selectChannel(99);
        assertEquals("非法通道不能进草稿", IHudSettings.CHANNEL_SPP, draft.channel());
    }

    // ---------------- 选设备 ----------------

    @Test
    public void selectingDeviceOnSppChannelClearsBle() {
        HudSettingsDraft draft = new HudSettingsDraft(
                IHudSettings.CHANNEL_BLE, "", BLE, true);

        draft.selectChannel(IHudSettings.CHANNEL_SPP);
        draft.selectDevice(SPP);

        assertEquals(SPP, draft.sppAddress());
        assertEquals("一台 HUD 只走一条通道，另一条要清空", "", draft.bleAddress());
        assertTrue(draft.isSelected(SPP));
        assertFalse(draft.isSelected(BLE));
    }

    @Test
    public void selectingDeviceOnBleChannelClearsSpp() {
        HudSettingsDraft draft = new HudSettingsDraft(
                IHudSettings.CHANNEL_SPP, SPP, "", true);

        draft.selectChannel(IHudSettings.CHANNEL_BLE);
        draft.selectDevice(BLE);

        assertEquals(BLE, draft.bleAddress());
        assertEquals("", draft.sppAddress());
        assertTrue(draft.hasDevice());
    }

    @Test
    public void draftTrimsDeviceAddress() {
        HudSettingsDraft draft = new HudSettingsDraft(
                IHudSettings.CHANNEL_SPP, "", "", true);

        draft.selectDevice("  " + SPP + "  ");
        assertEquals(SPP, draft.sppAddress());
    }

    // ---------------- 自动连 ----------------

    @Test
    public void togglingAutoConnectFlipsTheSwitch() {
        HudSettingsDraft draft = HudSettingsDraft.from(null);

        assertTrue(draft.autoConnect());
        draft.toggleAutoConnect();
        assertFalse(draft.autoConnect());
        draft.toggleAutoConnect();
        assertTrue(draft.autoConnect());
    }

    @Test
    public void toConfigCarriesEverythingToTheContract() {
        HudSettingsDraft draft = new HudSettingsDraft(
                IHudSettings.CHANNEL_BLE, "", "", true);
        draft.selectDevice(BLE);
        draft.toggleAutoConnect();

        IHudSettings.HudConfig config = draft.toConfig();
        assertEquals("", config.sppAddress);
        assertEquals(BLE, config.bleAddress);
        assertFalse(config.autoConnect);
    }

    // ---------------- 清除 ----------------

    @Test
    public void resetGoesBackToNoDeviceAndAutoOn() {
        HudSettingsDraft draft = new HudSettingsDraft(
                IHudSettings.CHANNEL_BLE, "", BLE, false);

        draft.reset();

        assertFalse(draft.hasDevice());
        assertTrue(draft.autoConnect());
        assertEquals(IHudSettings.CHANNEL_SPP, draft.channel());
        assertEquals("", draft.currentAddress());
    }

    // ---------------- 保存前置判定 ----------------

    @Test
    public void draftWithoutDeviceHasNothingToSave() {
        HudSettingsDraft draft = HudSettingsDraft.from(null);
        assertFalse("没选设备时保存要拦下来", draft.hasDevice());
    }

    @Test
    public void selectedDevicePassesTheSingleValidation() {
        HudSettingsDraft draft = HudSettingsDraft.from(null);
        draft.selectDevice(SPP);
        assertTrue("选中的地址必须过唯一校验",
                HudSettingsStore.isValidAddress(draft.currentAddress()));
    }

    /** 地址出口桩。 */
    private static final class FakePort implements HudSettingsStore.AddressPort {
        String spp = "";
        String ble = "";

        @Override
        public String sppAddress() {
            return spp;
        }

        @Override
        public String bleAddress() {
            return ble;
        }

        @Override
        public boolean setSppAddress(String address) {
            spp = address;
            return true;
        }

        @Override
        public boolean setBleAddress(String address) {
            ble = address;
            return true;
        }
    }
}
