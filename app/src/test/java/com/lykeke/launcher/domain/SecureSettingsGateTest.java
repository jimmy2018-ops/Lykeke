package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>守四件事</b>：
 * <ol>
 *   <li><b>路由正确</b>：两条必须落在「只问探针」那一段——与 107/108 同一路由、
 *       不比版本、不受车型档收窄。落错了会静默置灰（有平台签名的车上也永远用不了）；</li>
 *   <li><b>没有权限时一律 false</b>：探针没注入时也 false，宁可置灰也不误放行。
 *       这一条是「无特权时行为不变」在能力门这一侧的证据；</li>
 *   <li><b>两条互相独立</b>：拿到系统设置写权限不许顺带点亮前台识别，
 *       反之亦然——两件事的 ROM 信任面相同，但用途完全不同；</li>
 *   <li><b>降级文案点明退到哪</b>：系统开关退到「打开系统页面自己改」，
 *       前台识别退到「按老口径处理」。</li>
 * </ol>
 *
 * <p>纯 JVM：能力门的判定是「版本 int + 探针布尔」的纯函数。
 */
public class SecureSettingsGateTest {

    // ---------------- 1. 编号与位置 ----------------

    /** 111 / 112 接在 110 之后，不复用旧号、不撞号。 */
    @Test
    public void numberedAfterTheFirstWave() {
        assertEquals("系统开关编号", 111, ICapabilityGate.FEATURE_SECURE_SETTINGS);
        assertEquals("前台识别编号", 112, ICapabilityGate.FEATURE_REAL_GET_TASKS);
        assertNotEquals(ICapabilityGate.FEATURE_SECURE_SETTINGS,
                ICapabilityGate.FEATURE_REAL_GET_TASKS);

        for (int feature : new int[]{ICapabilityGate.FEATURE_SECURE_SETTINGS,
                ICapabilityGate.FEATURE_REAL_GET_TASKS}) {
            assertTrue("新号必须接在 110 之后：" + feature,
                    feature > ICapabilityGate.FEATURE_DEFAULT_HOME);
            assertNotEquals("14 是早期迭代的空号，新能力不许复用", 14, feature);
        }
    }

    /** 两条都不许落进版本能力段：那一段只比 {@code SDK_INT}，放进去会被无条件判死。 */
    @Test
    public void neitherSitsInsideTheVersionSegment() {
        for (int feature : new int[]{ICapabilityGate.FEATURE_SECURE_SETTINGS,
                ICapabilityGate.FEATURE_REAL_GET_TASKS}) {
            assertTrue("落在版本段外才谈得上「只问探针」：" + feature,
                    feature > ICapabilityGate.FEATURE_VERSION_LAST);
        }
    }

    // ---------------- 2. 只问探针：与版本无关 ----------------

    /**
     * 每一个系统版本上：探针说有就有、说没有就没有。
     *
     * <p>覆盖 19 / 21 / 22 / 26 / 34 五档，包含本工程的硬件下限 19
     * 与「21 是两种前台手段之间的空档」那一档。
     */
    @Test
    public void bothFollowTheProbeOnEveryApiLevel() {
        for (int sdk : new int[]{19, 21, 22, 26, 34}) {
            CapabilityGate granted =
                    CapabilityGate.forTest(sdk, new ProbeStub(true, true));
            assertTrue("API " + sdk + " 上有系统设置写权限就该放行",
                    granted.can(ICapabilityGate.FEATURE_SECURE_SETTINGS));
            assertTrue("API " + sdk + " 上有前台识别权限就该放行",
                    granted.can(ICapabilityGate.FEATURE_REAL_GET_TASKS));

            CapabilityGate denied =
                    CapabilityGate.forTest(sdk, new ProbeStub(false, false));
            assertFalse("API " + sdk + " 上没权限就该置灰",
                    denied.can(ICapabilityGate.FEATURE_SECURE_SETTINGS));
            assertFalse("API " + sdk + " 上没权限就该置灰",
                    denied.can(ICapabilityGate.FEATURE_REAL_GET_TASKS));
        }
    }

    /** 探针没注入时一律 false：宁可置灰也不误放行（与 canByPlatform 同一口径）。 */
    @Test
    public void unboundProbeKeepsEverythingGreyed() {
        CapabilityGate bare = CapabilityGate.forTest(34);
        assertFalse(bare.can(ICapabilityGate.FEATURE_SECURE_SETTINGS));
        assertFalse(bare.can(ICapabilityGate.FEATURE_REAL_GET_TASKS));
    }

    /** 两条互相独立：只给一条，另一条不许被顺带点亮。 */
    @Test
    public void theTwoAreIndependent() {
        CapabilityGate onlySecure =
                CapabilityGate.forTest(26, new ProbeStub(true, false));
        assertTrue(onlySecure.can(ICapabilityGate.FEATURE_SECURE_SETTINGS));
        assertFalse("写系统设置的授权不许顺带点亮前台识别",
                onlySecure.can(ICapabilityGate.FEATURE_REAL_GET_TASKS));

        CapabilityGate onlyForeground =
                CapabilityGate.forTest(26, new ProbeStub(false, true));
        assertTrue(onlyForeground.can(ICapabilityGate.FEATURE_REAL_GET_TASKS));
        assertFalse("前台识别的授权不许顺带点亮写系统设置",
                onlyForeground.can(ICapabilityGate.FEATURE_SECURE_SETTINGS));
    }

    // ---------------- 3. 不受车型档收窄 ----------------

    /**
     * 用户在车型设置里选 CS11（五项平台能力全关）也不该改掉这两条的结论。
     *
     * <p>{@link CarModelGate#isPlatformFeature} 的区间是 100~104；111/112 在它之外，
     * 所以收窄门只做转发。这条钉住「编号别顺手挪进那个区间」。
     */
    @Test
    public void carModelTierNeverNarrowsThem() {
        CarModelGate gated = new CarModelGate(
                CapabilityGate.forTest(26, new ProbeStub(true, true)), CarModelTier.CS11);
        assertTrue(gated.can(ICapabilityGate.FEATURE_SECURE_SETTINGS));
        assertTrue(gated.can(ICapabilityGate.FEATURE_REAL_GET_TASKS));
        gated.retier(CarModelTier.E01);
        assertTrue(gated.can(ICapabilityGate.FEATURE_SECURE_SETTINGS));
        assertTrue(gated.can(ICapabilityGate.FEATURE_REAL_GET_TASKS));
    }

    // ---------------- 4. 文案 ----------------

    /**
     * <b>两条的反面文案点明「退到哪」，且不许与第一波的五句撞车。</b>
     *
     * <p>只写「不可用」会让用户以为连系统页面都打不开了；实际两条都有现成退路。
     */
    @Test
    public void eachFailureSaysWhereItFallsBackTo() {
        CapabilityGate none = CapabilityGate.forTest(26, new ProbeStub(false, false));
        CapabilityGate all = CapabilityGate.forTest(26, new ProbeStub(true, true));

        String secureNo = none.reasonOf(ICapabilityGate.FEATURE_SECURE_SETTINGS);
        String foregroundNo = none.reasonOf(ICapabilityGate.FEATURE_REAL_GET_TASKS);
        assertNotEquals("两条降级说明不许一样", secureNo, foregroundNo);

        assertTrue("系统开关的降级要提到「跳到系统页面」：" + secureNo,
                secureNo.contains("系统页面"));
        assertTrue("前台识别的降级要提到「按老口径」：" + foregroundNo,
                foregroundNo.contains("老口径"));

        for (String no : new String[]{secureNo, foregroundNo}) {
            assertTrue("缺授权时要说清是平台签名的事：" + no, no.contains("平台签名"));
            assertFalse("文案不许出现 API 字样：" + no, no.contains("API"));
            assertFalse("文案不许出现 SDK 字样：" + no, no.contains("SDK"));
        }

        // 与第一波五句逐句不同：五句合起来是「七件事」，撞车等于少说了一件
        String[] firstWave = {
                none.reasonOf(ICapabilityGate.FEATURE_SILENT_INSTALL),
                none.reasonOf(ICapabilityGate.FEATURE_MEDIA_CONTROL),
                none.reasonOf(ICapabilityGate.FEATURE_DEFAULT_HOME),
        };
        for (String other : firstWave) {
            assertNotEquals("第二波的文案不许与第一波撞车", secureNo, other);
            assertNotEquals("第二波的文案不许与第一波撞车", foregroundNo, other);
        }

        assertNotEquals("可用与不可用不能共用同一句", secureNo,
                all.reasonOf(ICapabilityGate.FEATURE_SECURE_SETTINGS));
        assertNotEquals("可用与不可用不能共用同一句", foregroundNo,
                all.reasonOf(ICapabilityGate.FEATURE_REAL_GET_TASKS));
        assertFalse("可用时不许再说「没有平台签名授权」",
                all.reasonOf(ICapabilityGate.FEATURE_SECURE_SETTINGS)
                        .contains("没有平台签名授权"));
    }

    // ---------------- 工具 ----------------

    /** 只回答两条新权限位的探针；其余一律「没有」。 */
    private static final class ProbeStub implements IPlatformProbe {

        private final boolean secureSettings;
        private final boolean realGetTasks;

        ProbeStub(boolean secureSettings, boolean realGetTasks) {
            this.secureSettings = secureSettings;
            this.realGetTasks = realGetTasks;
        }

        @Override
        public boolean hasSecureSettingsPrivilege() {
            return secureSettings;
        }

        @Override
        public boolean hasRealGetTasksPrivilege() {
            return realGetTasks;
        }

        @Override
        public boolean hasEcarxVehicleSdk() {
            return false;
        }

        @Override
        public int vehicleSdkCandidateIndex() {
            return VEHICLE_SDK_NONE;
        }

        @Override
        public String vehicleSdkCandidateClassName() {
            return null;
        }

        @Override
        public boolean hasEcarxXuiAdaptapi() {
            return false;
        }

        @Override
        public boolean hasAndroidCar() {
            return false;
        }

        @Override
        public boolean hasNaviBinder() {
            return false;
        }

        @Override
        public boolean hasOpenService() {
            return false;
        }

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
            return NAVI_CAST_NONE;
        }

        @Override
        public String vehicleType() {
            return "unknown";
        }

        @Override
        public PlatformType platformType() {
            return PlatformType.UNKNOWN;
        }
    }
}
