package com.lykeke.launcher.hud;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * HUD 配置单测（P2-1）。
 *
 * <p>跑在 JVM 上：地址走内存桩 {@link FakePort}（生产实现转手给既有 {@code HudSettings}），
 * 自动连开关走内存 SharedPreferences，但写入路径仍是 {@link StorageRepository} 的
 * 同步 commit —— 车机熄火断电前落盘这条红线靠它保证。
 *
 * <p>覆盖：地址校验唯一口径（合法大小写混写 / 非法 7 类）、save 非法输入一个字段都不写、
 * autoConnect 键缺失默认 true、effectiveChannel 与能力门四种组合、clear 清干净、
 * 推送后记住设备（写 SPP 并清 BLE、开关沿用用户设置）。
 */
public class HudSettingsStoreTest {

    private static final String SPP = "AA:BB:CC:DD:EE:01";
    private static final String BLE = "AA:BB:CC:DD:EE:02";

    private InMemorySharedPreferences prefs;
    private FakePort port;
    private HudSettingsStore store;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        port = new FakePort();
        store = new HudSettingsStore(port,
                SettingsStores.adapt(new StorageRepository(prefs)), gate(21));
    }

    // ---------------- 地址校验（唯一口径） ----------------

    @Test
    public void validAddressAcceptsUpperLowerAndMixed() {
        assertTrue(HudSettingsStore.isValidAddress("AA:BB:CC:DD:EE:FF"));
        assertTrue(HudSettingsStore.isValidAddress("aa:bb:cc:dd:ee:ff"));
        assertTrue("大小写混写也要认", HudSettingsStore.isValidAddress("aA:Bb:cC:Dd:Ee:fF"));
        assertTrue("数字与字母混排", HudSettingsStore.isValidAddress("00:11:22:33:44:55"));
    }

    @Test
    public void invalidAddressRejectsEveryMalformedShape() {
        assertFalse("null", HudSettingsStore.isValidAddress(null));
        assertFalse("空串", HudSettingsStore.isValidAddress(""));
        assertFalse("少一组", HudSettingsStore.isValidAddress("AA:BB:CC:DD:EE"));
        assertFalse("多一组", HudSettingsStore.isValidAddress("AA:BB:CC:DD:EE:FF:00"));
        assertFalse("非十六进制", HudSettingsStore.isValidAddress("GG:BB:CC:DD:EE:FF"));
        assertFalse("无冒号", HudSettingsStore.isValidAddress("AABBCCDDEEFF"));
        assertFalse("横杠分隔", HudSettingsStore.isValidAddress("AA-BB-CC-DD-EE-FF"));
        assertFalse("单组只一位", HudSettingsStore.isValidAddress("A:BB:CC:DD:EE:FF"));
        assertFalse("带空格", HudSettingsStore.isValidAddress("AA:BB:CC:DD:EE: FF"));
        assertFalse("全角冒号", HudSettingsStore.isValidAddress("AA：BB：CC：DD：EE：FF"));
    }

    // ---------------- save ----------------

    @Test
    public void saveValidConfigWritesBothAddressesAndSwitch() {
        assertTrue(store.save(new IHudSettings.HudConfig(SPP, BLE, false)));

        assertEquals(SPP, port.spp);
        assertEquals(BLE, port.ble);
        assertFalse("显式关掉要落盘", prefs.getBoolean(HudSettingsStore.KEY_AUTO_CONNECT, true));
    }

    @Test
    public void saveNormalizesToUpperCase() {
        assertTrue(store.save(new IHudSettings.HudConfig("aa:bb:cc:dd:ee:01", "", true)));
        assertEquals("同一台设备不能因大小写被当成两个地址", SPP, port.spp);
    }

    @Test
    public void saveIllegalAddressWritesNothingAtAll() {
        port.spp = SPP;
        port.ble = BLE;
        prefs.edit().putBoolean(HudSettingsStore.KEY_AUTO_CONNECT, true).commit();

        assertFalse("非法 SPP 地址必须拒绝", store.save(new IHudSettings.HudConfig("坏地址", "", false)));
        assertEquals("一个字段都不写：SPP 地址保持原样", SPP, port.spp);
        assertEquals("一个字段都不写：BLE 地址保持原样", BLE, port.ble);
        assertTrue("一个字段都不写：开关保持原样",
                prefs.getBoolean(HudSettingsStore.KEY_AUTO_CONNECT, true));
        assertFalse("开关也没被改成 false",
                prefs.contains(HudSettingsStore.KEY_AUTO_CONNECT)
                        && !prefs.getBoolean(HudSettingsStore.KEY_AUTO_CONNECT, true));
    }

    @Test
    public void saveIllegalBleAddressWritesNothingEither() {
        assertFalse(store.save(new IHudSettings.HudConfig(SPP, "AA:BB:CC:DD:EE", false)));
        assertEquals("SPP 也不许写", "", port.spp);
        assertEquals("", port.ble);
        assertFalse(prefs.contains(HudSettingsStore.KEY_AUTO_CONNECT));
    }

    @Test
    public void saveNullConfigIsRejected() {
        assertFalse(store.save(null));
        assertEquals("", port.spp);
    }

    @Test
    public void saveEmptyAddressMeansNotConfigured() {
        assertTrue("空串表示未配置，是合法输入", store.save(new IHudSettings.HudConfig("", "", true)));
        assertEquals("", port.spp);
        assertEquals("", port.ble);
    }

    // ---------------- autoConnect 默认值 ----------------

    @Test
    public void autoConnectDefaultsToTrueWhenKeyMissing() {
        assertTrue("键缺失按 true：旧用户升级不能因为新开关断掉自动连", store.load().autoConnect);
        assertFalse("确实没写过这个键", prefs.contains(HudSettingsStore.KEY_AUTO_CONNECT));
    }

    @Test
    public void autoConnectExplicitFalseIsHonoured() {
        store.save(new IHudSettings.HudConfig(SPP, "", false));
        assertFalse("显式 false 要生效", store.load().autoConnect);
    }

    @Test
    public void autoConnectExplicitTrueIsHonoured() {
        store.save(new IHudSettings.HudConfig(SPP, "", true));
        assertTrue(store.load().autoConnect);
    }

    // ---------------- load ----------------

    @Test
    public void loadNeverReturnsNullAndMirrorsStoredValues() {
        assertNotNull(store.load());
        assertEquals("", store.load().sppAddress);
        assertEquals("", store.load().bleAddress);

        port.spp = SPP;
        port.ble = BLE;
        assertEquals(SPP, store.load().sppAddress);
        assertEquals(BLE, store.load().bleAddress);
    }

    @Test
    public void configTreatsNullAddressAsEmpty() {
        IHudSettings.HudConfig config = new IHudSettings.HudConfig(null, null, true);
        assertEquals("", config.sppAddress);
        assertEquals("", config.bleAddress);
    }

    // ---------------- effectiveChannel ----------------

    @Test
    public void effectiveChannelIsNoneWithoutAnyAddress() {
        assertEquals(IHudSettings.CHANNEL_NONE, store.effectiveChannel());
    }

    @Test
    public void effectiveChannelIsSppWithOnlySppAddress() {
        store.save(new IHudSettings.HudConfig(SPP, "", true));
        assertEquals(IHudSettings.CHANNEL_SPP, store.effectiveChannel());
    }

    @Test
    public void effectiveChannelPrefersBleWhenCapable() {
        store.save(new IHudSettings.HudConfig(SPP, BLE, true));
        assertEquals("有 BLE 能力且配了 BLE 地址，优先 BLE", IHudSettings.CHANNEL_BLE,
                store.effectiveChannel());
    }

    @Test
    public void effectiveChannelFallsBackToSppWithoutBleCapability() {
        store.save(new IHudSettings.HudConfig(SPP, BLE, true));
        HudSettingsStore api19 = new HudSettingsStore(port,
                SettingsStores.adapt(new StorageRepository(prefs)), gate(19));
        assertEquals("无 BLE 能力时回落 SPP", IHudSettings.CHANNEL_SPP, api19.effectiveChannel());
    }

    @Test
    public void effectiveChannelIsNoneWithOnlyBleAddressAndNoBleCapability() {
        store.save(new IHudSettings.HudConfig("", BLE, true));
        HudSettingsStore api19 = new HudSettingsStore(port,
                SettingsStores.adapt(new StorageRepository(prefs)), gate(19));
        assertEquals("只有 BLE 地址又不支持 BLE：没有可用通道", IHudSettings.CHANNEL_NONE,
                api19.effectiveChannel());
    }

    @Test
    public void channelOfHandlesNullInputs() {
        assertEquals(IHudSettings.CHANNEL_NONE, HudSettingsStore.channelOf(null, gate(21)));
        assertEquals(IHudSettings.CHANNEL_SPP,
                HudSettingsStore.channelOf(new IHudSettings.HudConfig(SPP, BLE, true), null));
    }

    // ---------------- clear ----------------

    @Test
    public void clearWipesAddressesAndSwitch() {
        store.save(new IHudSettings.HudConfig(SPP, BLE, false));
        store.clear();

        assertEquals("", port.spp);
        assertEquals("", port.ble);
        assertFalse("删键而不是写 true，回到「从未配置」", prefs.contains(HudSettingsStore.KEY_AUTO_CONNECT));
        assertTrue("清完读到的仍是默认自动连", store.load().autoConnect);
        assertEquals(IHudSettings.CHANNEL_NONE, store.effectiveChannel());
    }

    // ---------------- 推送后记住设备 ----------------

    @Test
    public void rememberPushedDeviceWritesSppAndClearsBle() {
        port.spp = "";
        port.ble = BLE;

        assertTrue(HudSettingsStore.rememberPushedDevice(store, SPP));
        assertEquals("推送固定走 SPP，要记住它", SPP, port.spp);
        assertEquals("一台 HUD 只走一条通道，旧 BLE 地址必须清掉", "", port.ble);
    }

    @Test
    public void rememberPushedDeviceKeepsUserAutoConnectChoice() {
        store.save(new IHudSettings.HudConfig("", "", false));
        HudSettingsStore.rememberPushedDevice(store, SPP);
        assertFalse("用户关掉的自动连不能被推送顺手打开", store.load().autoConnect);
    }

    @Test
    public void rememberPushedDeviceRejectsBadAddress() {
        assertFalse(HudSettingsStore.rememberPushedDevice(store, "AABBCC"));
        assertEquals("", port.spp);
        assertFalse(HudSettingsStore.rememberPushedDevice(null, SPP));
    }

    // ---------------- 桩 ----------------

    private static ICapabilityGate gate(int sdkInt) {
        return CapabilityGate.forTest(sdkInt);
    }

    /** 地址出口桩：内存里存两个地址，行为与 {@code HudSettings} 一致。 */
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
