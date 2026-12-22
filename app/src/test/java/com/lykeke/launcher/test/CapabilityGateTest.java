package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 * 多平台能力门单测（P10）。
 *
 * <p>覆盖 CS11 安卓车机（API 19）到 API 34 的能力边界：19 / 21 / 23 / 26 四条门槛
 * 与一条向上兼容，外加未知能力值的人话兜底。全部通过 {@link CapabilityGate#forTest(int)}
 * 注入系统版本号，不依赖运行测试的机器。
 */
public class CapabilityGateTest {

    /** 十一个能力常量集中一处，方便逐项断言。 */
    private static final int[] ALL_CAPABILITIES = {
            ICapabilityGate.FEATURE_BASE,
            ICapabilityGate.FEATURE_BLE_SCAN_MODERN,
            ICapabilityGate.FEATURE_RUNTIME_PERM,
            ICapabilityGate.FEATURE_NOTIF_CHANNEL,
            ICapabilityGate.FEATURE_APP_WIDGET,
            ICapabilityGate.FEATURE_ADAPTIVE_ICON,
            ICapabilityGate.FEATURE_HUD_BLE,
            ICapabilityGate.FEATURE_FOREGROUND_SERVICE,
            ICapabilityGate.FEATURE_PICTURE_IN_PICTURE,
            ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM,
            ICapabilityGate.FEATURE_FILE_PROVIDER
    };

    /** 全部六个能力都具备的系统版本。 */
    private static final int SDK_ALL_ON = 34;

    // ---- 版本边界 ----

    @Test
    public void api19OnlyBaseAvailable() {
        CapabilityGate gate = CapabilityGate.forTest(19);
        assertTrue(gate.can(ICapabilityGate.FEATURE_BASE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_BLE_SCAN_MODERN));
        assertFalse(gate.can(ICapabilityGate.FEATURE_RUNTIME_PERM));
        assertFalse(gate.can(ICapabilityGate.FEATURE_NOTIF_CHANNEL));
        assertFalse(gate.can(ICapabilityGate.FEATURE_APP_WIDGET));
        assertFalse(gate.can(ICapabilityGate.FEATURE_ADAPTIVE_ICON));
        assertFalse(gate.can(ICapabilityGate.FEATURE_HUD_BLE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_FOREGROUND_SERVICE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_PICTURE_IN_PICTURE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM));
        assertFalse(gate.can(ICapabilityGate.FEATURE_FILE_PROVIDER));
        assertEquals(19, gate.sdkInt());
    }

    @Test
    public void api21UnlocksModernBleScan() {
        CapabilityGate gate = CapabilityGate.forTest(21);
        assertTrue(gate.can(ICapabilityGate.FEATURE_BASE));
        assertTrue(gate.can(ICapabilityGate.FEATURE_BLE_SCAN_MODERN));
        assertTrue(gate.can(ICapabilityGate.FEATURE_HUD_BLE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_RUNTIME_PERM));
        assertFalse(gate.can(ICapabilityGate.FEATURE_NOTIF_CHANNEL));
    }

    @Test
    public void api23UnlocksRuntimePermission() {
        CapabilityGate gate = CapabilityGate.forTest(23);
        assertTrue(gate.can(ICapabilityGate.FEATURE_BLE_SCAN_MODERN));
        assertTrue(gate.can(ICapabilityGate.FEATURE_RUNTIME_PERM));
        assertFalse(gate.can(ICapabilityGate.FEATURE_NOTIF_CHANNEL));
        assertFalse(gate.can(ICapabilityGate.FEATURE_APP_WIDGET));
        assertFalse(gate.can(ICapabilityGate.FEATURE_ADAPTIVE_ICON));
        // 应用自更新的两道新门槛：API 24 的 FileProvider、API 26 的安装授权
        assertFalse(gate.can(ICapabilityGate.FEATURE_FILE_PROVIDER));
        assertFalse(gate.can(ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM));
    }

    @Test
    public void api24UnlocksFileProviderButNotInstallPermission() {
        CapabilityGate gate = CapabilityGate.forTest(24);
        assertTrue("API 24 起跨应用共享文件要用 content:// URI",
                gate.can(ICapabilityGate.FEATURE_FILE_PROVIDER));
        assertFalse("安装未知应用授权要等到 API 26",
                gate.can(ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM));
    }

    @Test
    public void api26UnlocksEverything() {
        CapabilityGate gate = CapabilityGate.forTest(26);
        for (int capability : ALL_CAPABILITIES) {
            assertTrue("能力 " + capability + " 在 API 26 上应可用", gate.can(capability));
        }
    }

    @Test
    public void api34StaysFullyAvailable() {
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON);
        for (int capability : ALL_CAPABILITIES) {
            assertTrue("能力 " + capability + " 在 API 34 上应可用", gate.can(capability));
        }
    }

    @Test
    public void api18ExtremeLowStillKeepsBase() {
        CapabilityGate gate = CapabilityGate.forTest(18);
        assertTrue("API 18 这种低于硬件下限的版本也不能让基础功能挂掉",
                gate.can(ICapabilityGate.FEATURE_BASE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_BLE_SCAN_MODERN));
        assertFalse(gate.can(ICapabilityGate.FEATURE_RUNTIME_PERM));
    }

    // ---- 未知能力值 ----

    @Test
    public void unknownCapabilityReturnsFalseWithoutException() {
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON);
        assertFalse(gate.can(0));
        assertFalse(gate.can(-1));
        assertFalse(gate.can(999));
        assertFalse(gate.can(9999));
    }

    @Test
    public void unknownCapabilityReasonIsGenericAndNonEmpty() {
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON);
        String reason = gate.reasonOf(9999);
        assertNotNull(reason);
        assertFalse(reason.trim().isEmpty());
        assertTrue(reason.contains("不可用"));
    }

    // ---- 文案质量 ----

    @Test
    public void everyCapabilityHasNonEmptyReason() {
        CapabilityGate[] gates = {
                CapabilityGate.forTest(19),
                CapabilityGate.forTest(23),
                CapabilityGate.forTest(SDK_ALL_ON)
        };
        for (CapabilityGate gate : gates) {
            for (int capability : ALL_CAPABILITIES) {
                String reason = gate.reasonOf(capability);
                assertNotNull("能力 " + capability + " 的文案不能为 null", reason);
                assertFalse("能力 " + capability + " 的文案不能是空串", reason.trim().isEmpty());
            }
        }
    }

    @Test
    public void reasonsContainNoTechnicalTerms() {
        CapabilityGate[] gates = {
                CapabilityGate.forTest(19),
                CapabilityGate.forTest(21),
                CapabilityGate.forTest(23),
                CapabilityGate.forTest(26),
                CapabilityGate.forTest(SDK_ALL_ON)
        };
        for (CapabilityGate gate : gates) {
            for (int capability : ALL_CAPABILITIES) {
                String reason = gate.reasonOf(capability);
                assertFalse("文案不得出现 API 字样: " + reason, reason.contains("API"));
                assertFalse("文案不得出现 SDK 字样: " + reason, reason.contains("SDK"));
            }
            assertFalse(gate.unsupportedToast().contains("API"));
            assertFalse(gate.unsupportedToast().contains("SDK"));
        }
    }

    @Test
    public void everyRegisteredCapabilityHasItsOwnReasonText() {
        CapabilityGate gate = CapabilityGate.forTest(19);
        String fallback = gate.reasonOf(9999);
        for (int capability : ALL_CAPABILITIES) {
            assertNotEquals("能力 " + capability + " 只剩兜底文案，多半是能力登记表错位",
                    fallback, gate.reasonOf(capability));
        }
    }

    @Test
    public void unsupportedToastIsNonEmpty() {
        CapabilityGate gate = CapabilityGate.forTest(19);
        assertNotNull(gate.unsupportedToast());
        assertFalse(gate.unsupportedToast().trim().isEmpty());
    }

    // ---- 业务功能点台账 ----

    @Test
    public void unknownBusinessFeatureFallsBackToBase() {
        assertEquals(ICapabilityGate.FEATURE_BASE, FeatureFlags.capabilityOf(123456));
        assertEquals(ICapabilityGate.FEATURE_BASE, FeatureFlags.capabilityOf(0));
        assertEquals(ICapabilityGate.FEATURE_BASE, FeatureFlags.capabilityOf(-1));
        assertTrue(FeatureFlags.requires(123456, ICapabilityGate.FEATURE_BASE));
    }

    @Test
    public void everyRegisteredBusinessFeatureIsResolvable() {
        int[] features = FeatureFlags.businessFeatures();
        assertTrue("至少登记 10 个业务功能点", features.length >= 10);
        // 不在这个名单里、又落到版本段之外的业务功能点一律判不通过——
        // 这条守的是「业务入口别被车型档静默收窄」，不是「多多益善」。
        int[] versionOnly = {
                ICapabilityGate.FEATURE_RADIO_SERVICE,          // 只问探针（早期迭代）
                ICapabilityGate.FEATURE_AUDIO_FOCUS_MODERN,     // 只比版本（早期迭代）
                ICapabilityGate.FEATURE_VIRTUAL_DISPLAY,        // 只比版本（早期迭代 #148）
                // 与厂商接口无关，也不受车型档收窄
                ICapabilityGate.FEATURE_NAV_BAR_REPLACE,
                // 与厂商接口无关，也不受车型档收窄
                ICapabilityGate.FEATURE_IMMERSIVE_POLICY,
        };
        for (int businessFeature : features) {
            int capability = FeatureFlags.capabilityOf(businessFeature);
            // 白名单口径：业务功能点可以落到「版本能力段」的任一档，也可以落到
            // 上面那三个「只比版本 / 只问探针」的能力上。仍然不许落到车型档能收窄的
            // 100 段——那些是平台特有能力，业务入口不该被车型档收窄而静默消失。
            boolean known = capability >= ICapabilityGate.FEATURE_BASE
                    && capability <= ICapabilityGate.FEATURE_VERSION_LAST
                    || contains(versionOnly, capability);
            assertTrue("业务功能点 " + businessFeature + " 落到了未登记的能力 " + capability,
                    known);
            assertTrue(FeatureFlags.requires(businessFeature, capability));
            assertFalse(FeatureFlags.requires(businessFeature, capability + 100));
        }
    }

    /** 名单查找（白名单用例专用）。 */
    private static boolean contains(int[] values, int target) {
        for (int value : values) {
            if (value == target) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void registeredBusinessFeaturesMatchTheirCapability() {
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_MUSIC_FULL_PAGE));
        assertEquals(ICapabilityGate.FEATURE_BLE_SCAN_MODERN,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_HUD_BLE));
        assertEquals(ICapabilityGate.FEATURE_APP_WIDGET,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_FLOAT_WINDOW));
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_VIDEO_WALLPAPER));
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_LAN_TRANSFER));
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_DAYNIGHT_LIGHT));
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_APP_UPDATE));
        assertEquals(ICapabilityGate.FEATURE_BASE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_AMBIENT_LIGHT));
    }

    @Test
    public void baseFeaturesSurviveOnApi19() {
        CapabilityGate gate = CapabilityGate.forTest(19);
        assertTrue(gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_MUSIC_FULL_PAGE)));
        assertTrue(gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_VIDEO_WALLPAPER)));
        assertTrue(gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_LAN_TRANSFER)));
        assertTrue(gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_DAYNIGHT_LIGHT)));
        assertTrue("应用更新入口在 API 19 上要能打开（只是安装环节有差异）",
                gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_APP_UPDATE)));
        assertFalse(gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_HUD_BLE)));
        assertFalse(gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_FLOAT_WINDOW)));
        assertTrue("氛围灯入口在 API 19 上要能打开（页面只展示待适配状态）",
                gate.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_AMBIENT_LIGHT)));
    }

    // ---- 单例 ----

    @Test
    public void getInstanceIsStableAndReflectsRealSdk() {
        CapabilityGate first = CapabilityGate.getInstance();
        assertNotNull(first);
        assertTrue("getInstance 必须返回同一个单例", first == CapabilityGate.getInstance());
        assertTrue("create() 读到的系统版本号必须与 Build.VERSION.SDK_INT 一致",
                first.sdkInt() == android.os.Build.VERSION.SDK_INT);
        // 真实车机上 API 19 起 FEATURE_BASE 恒可用，这条在单例上同样成立
        assertTrue(first.can(ICapabilityGate.FEATURE_BASE));
    }
}
