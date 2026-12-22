package com.lykeke.launcher.test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.Test;

/**
 * 平台能力组合判定单测（架构文档 §7 第6步）。
 *
 * <p>手写 mock {@link IPlatformProbe}（不依赖 Mockito/Robolectric），注入预设 true/false，
 * 验证 can() 双轨判定：v1 的 12 个版本能力完全不受 probe 影响；平台特有能力
 * （FEATURE_CAR_CONTROL 等）需 API 版本够 && 接口探测到，probe 未注入时一律 false。
 */
public class CapabilityGatePlatformTest {

    /** 各接口返回预设值的 mock 探测。 */
    private static final class StubProbe implements IPlatformProbe {
        private final boolean vehicleSdk;
        private final boolean xui;
        private final boolean androidCar;
        private final boolean navi;
        private final boolean open;

        StubProbe(boolean vehicleSdk, boolean xui, boolean androidCar,
                  boolean navi, boolean open) {
            this.vehicleSdk = vehicleSdk;
            this.xui = xui;
            this.androidCar = androidCar;
            this.navi = navi;
            this.open = open;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return vehicleSdk;
        }

        @Override
        public int vehicleSdkCandidateIndex() {
            return vehicleSdk ? 0 : IPlatformProbe.VEHICLE_SDK_NONE;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return vehicleSdk ? "com.ecarx.sdk.vehicle.VehicleAPI" : null;
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return xui;
        }

        @Override
        public boolean hasAndroidCar() {
            return androidCar;
        }

        @Override
        public boolean hasNaviBinder() {
            return navi;
        }

        @Override
        public boolean hasOpenService() {
            return open;
        }

        /**
         *
         * <p>收音机能力单独由 {@code RadioGateTest} 覆盖（它自己带一个可注入的假探测），
         * 在这里也开一个开关会让五个位置的含义再漂一层——那些用例断言的是
         * 「平台能力双轨判定」，收音机不属于这一段。
         */
        @Override
        public boolean hasRadioService() {
            return false;
        }

        @Override
        public boolean canToggle360Camera() {
            return false;
        }

        @Override
        public boolean canVoiceCommand() {
            return false;
        }

        @Override
        public boolean canDriveMode() {
            return false;
        }


        @Override
        public int naviCastOutlet() {
            return IPlatformProbe.NAVI_CAST_NONE;
        }

        @Override
        public String vehicleType() {
            return "stub";
        }

        @Override
        public PlatformType platformType() {
            return PlatformType.UNKNOWN;
        }
    }

    private static final int SDK_ALL_ON = 34;

    // ---- FEATURE_CAR_CONTROL（需 hasEcarxVehicleSdk）----

    @Test
    public void carControlTrueWhenVehicleSdkTrue() {
        StubProbe probe = new StubProbe(true, false, false, false, false);
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON, probe);
        assertTrue(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
    }

    @Test
    public void carControlFalseWhenVehicleSdkFalse() {
        StubProbe probe = new StubProbe(false, false, false, false, false);
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON, probe);
        assertFalse(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
    }

    // ---- FEATURE_DASHBOARD_CAST（需 hasEcarxXuiAdaptapi）----

    @Test
    public void dashboardCastTrueWhenXuiTrue() {
        StubProbe probe = new StubProbe(false, true, false, false, false);
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON, probe);
        assertTrue(gate.can(ICapabilityGate.FEATURE_DASHBOARD_CAST));
    }

    @Test
    public void dashboardCastFalseWhenXuiFalse() {
        StubProbe probe = new StubProbe(false, false, false, false, false);
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON, probe);
        assertFalse(gate.can(ICapabilityGate.FEATURE_DASHBOARD_CAST));
    }

    // ---- 其余平台能力 ----导航 / 开放服务 / android.car

    @Test
    public void naviBinderRequiresNaviTrue() {
        CapabilityGate gateNo = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(false, false, false, false, false));
        assertFalse(gateNo.can(ICapabilityGate.FEATURE_NAVI_BINDER));

        CapabilityGate gateYes = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(false, false, false, true, false));
        assertTrue(gateYes.can(ICapabilityGate.FEATURE_NAVI_BINDER));
    }

    @Test
    public void openServiceRequiresOpenTrue() {
        CapabilityGate gateNo = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(false, false, false, false, false));
        assertFalse(gateNo.can(ICapabilityGate.FEATURE_OPEN_SERVICE));

        CapabilityGate gateYes = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(false, false, false, false, true));
        assertTrue(gateYes.can(ICapabilityGate.FEATURE_OPEN_SERVICE));
    }

    @Test
    public void androidCarRequiresAndroidCarTrue() {
        CapabilityGate gateNo = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(false, false, false, false, false));
        assertFalse(gateNo.can(ICapabilityGate.FEATURE_ANDROID_CAR));

        CapabilityGate gateYes = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(false, false, true, false, false));
        assertTrue(gateYes.can(ICapabilityGate.FEATURE_ANDROID_CAR));
    }

    // ---- probe 未注入时，平台能力一律 false（宁可置灰）----

    @Test
    public void allPlatformFeaturesFalseWhenProbeNull() {
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON);
        assertFalse(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
        assertFalse(gate.can(ICapabilityGate.FEATURE_DASHBOARD_CAST));
        assertFalse(gate.can(ICapabilityGate.FEATURE_NAVI_BINDER));
        assertFalse(gate.can(ICapabilityGate.FEATURE_OPEN_SERVICE));
        assertFalse(gate.can(ICapabilityGate.FEATURE_ANDROID_CAR));
    }

    // ---- 低 API：即使接口探测到，太小不够也不放行（API 版本够 && 接口探测到 双条件）----

    @Test
    public void platformFeatureFalseOnApiTooLowEvenIfProbeTrue() {
        // API 17 < MIN_BASE(19)：接口探测到也不放行
        StubProbe probe = new StubProbe(true, true, true, true, true);
        CapabilityGate gate = CapabilityGate.forTest(17, probe);
        assertFalse(gate.can(ICapabilityGate.FEATURE_CAR_CONTROL));
        assertFalse(gate.can(ICapabilityGate.FEATURE_DASHBOARD_CAST));
        assertFalse(gate.can(ICapabilityGate.FEATURE_ANDROID_CAR));
    }

    // ---- v1 能力不受 probe 影响 ----

    @Test
    public void v1BaseUnaffectedByProbe() {
        // 任意 probe（含全 true/全 false/null），FEATURE_BASE 在 API 19 恒 true
        assertTrue(CapabilityGate.forTest(19,
                new StubProbe(false, false, false, false, false))
                .can(ICapabilityGate.FEATURE_BASE));
        assertTrue(CapabilityGate.forTest(19).can(ICapabilityGate.FEATURE_BASE));
    }

    @Test
    public void v1BleScanModernStillFollowsSdkNotProbe() {
        // v1 版本能力仍只看 SDK_INT：全 false probe 也不影响 BLE_SCAN_MODERN 在 API 21 为 true
        StubProbe allFalse = new StubProbe(false, false, false, false, false);
        assertTrue(CapabilityGate.forTest(21, allFalse)
                .can(ICapabilityGate.FEATURE_BLE_SCAN_MODERN));
        assertFalse(CapabilityGate.forTest(19, allFalse)
                .can(ICapabilityGate.FEATURE_BLE_SCAN_MODERN));
    }

    @Test
    public void v1RuntimePermStillFollowsSdkNotProbe() {
        StubProbe allFalse = new StubProbe(false, false, false, false, false);
        assertTrue(CapabilityGate.forTest(23, allFalse)
                .can(ICapabilityGate.FEATURE_RUNTIME_PERM));
        assertFalse(CapabilityGate.forTest(19, allFalse)
                .can(ICapabilityGate.FEATURE_RUNTIME_PERM));
    }

    @Test
    public void v1HotspotTetherUnaffectedByProbe() {
        StubProbe allFalse = new StubProbe(false, false, false, false, false);
        assertTrue(CapabilityGate.forTest(21, allFalse)
                .can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
        assertFalse(CapabilityGate.forTest(26, allFalse)
                .can(ICapabilityGate.FEATURE_HOTSPOT_TETHER));
    }

    // ---- reasonOf 文案 ----

    @Test
    public void platformReasonNonEmpty() {
        CapabilityGate yes = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(true, true, true, true, true));
        CapabilityGate no = CapabilityGate.forTest(SDK_ALL_ON);
        int[] features = {
                ICapabilityGate.FEATURE_CAR_CONTROL,
                ICapabilityGate.FEATURE_DASHBOARD_CAST,
                ICapabilityGate.FEATURE_NAVI_BINDER,
                ICapabilityGate.FEATURE_OPEN_SERVICE,
                ICapabilityGate.FEATURE_ANDROID_CAR
        };
        for (int feature : features) {
            String yesReason = yes.reasonOf(feature);
            String noReason = no.reasonOf(feature);
            assertNotNull(yesReason);
            assertNotNull(noReason);
            assertFalse(yesReason.trim().isEmpty());
            assertFalse(noReason.trim().isEmpty());
            assertFalse("平台文案不得出现技术术语: " + noReason, noReason.contains("API"));
            assertFalse("平台文案不得出现技术术语: " + noReason, noReason.contains("SDK"));
        }
    }

    @Test
    public void platformUnknownValueReasonGeneric() {
        // 100-104 之外、但 >=100 的未知值，reasonOf 走通用文案且不抛
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON);
        String reason = gate.reasonOf(999);
        assertNotNull(reason);
        assertFalse(reason.trim().isEmpty());
        assertTrue(reason.contains("不可用"));
        assertFalse(gate.can(999));
    }

    @Test
    public void gapFeature13To99IsGreyed() {
        // 架构把 13~99 留空：一律置灰，不进 v1 也不进平台判定
        CapabilityGate gate = CapabilityGate.forTest(SDK_ALL_ON,
                new StubProbe(true, true, true, true, true));
        assertFalse(gate.can(50));
        assertTrue(gate.can(ICapabilityGate.FEATURE_BASE));
    }
}