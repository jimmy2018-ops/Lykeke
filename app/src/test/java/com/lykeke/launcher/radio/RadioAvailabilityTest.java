package com.lykeke.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;
import com.lykeke.launcher.domain.IPlatformProbe;
import com.lykeke.launcher.domain.PlatformType;

import org.junit.Test;

/**
 *
 * <p>派单要求「服务不存在 → 该来源不可用并说明，不许崩」。本测试把这句话拆成两组：
 * <ol>
 *   <li><b>能力门</b>（{@link CapabilityGate}）：本车机有没有那个服务，
 *       决定收音机来源该不该出现在界面上；</li>
 *   <li><b>四档判定</b>（{@link RadioAvailability}）：包在 / 绑上 / 描述符对得上
 *       三件事组合出四种状态，每一种都要有自己的人话说明。</li>
 * </ol>
 *
 * <p>全部纯 JVM：探测用手写假实现（工程无 Mockito / Robolectric，照既有口径手写），
 * 不碰 Android 框架。
 */
public class RadioAvailabilityTest {

    /** 可注入「有没有收音机服务」的假探测。 */
    private static final class StubProbe implements IPlatformProbe {
        private final boolean radio;

        StubProbe(boolean radio) {
            this.radio = radio;
        }

        @Override
        public boolean hasRadioService() {
            return radio;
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
        public boolean canToggle360Camera() {
            return false;
        }

        @Override
        public boolean canVoiceCommand() {
            return false;
        }

        @Override
        public boolean canDriveMode() {
            return true;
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

    // ---------------- 1. 四档判定 ----------------

    @Test
    public void noServiceIsUnsupported() {
        int level = RadioAvailability.levelOf(false, false, false);
        assertEquals(RadioAvailability.LEVEL_UNSUPPORTED, level);
        assertFalse("没有服务的车机上不许能控", RadioAvailability.canControl(level));
    }

    /** 包不在时，后面两个入参一律不看：没装的东西谈「绑没绑上」没有意义。 */
    @Test
    public void missingServiceShortCircuitsTheOtherTwoInputs() {
        assertEquals(RadioAvailability.LEVEL_UNSUPPORTED,
                RadioAvailability.levelOf(false, true, true));
        assertEquals(RadioAvailability.LEVEL_UNSUPPORTED,
                RadioAvailability.levelOf(false, true, false));
    }

    @Test
    public void servicePresentButNotBoundIsIdle() {
        int level = RadioAvailability.levelOf(true, false, false);
        assertEquals(RadioAvailability.LEVEL_IDLE, level);
        assertFalse("还没绑上不许能控", RadioAvailability.canControl(level));
    }

    @Test
    public void boundWithMatchingDescriptorIsReady() {
        int level = RadioAvailability.levelOf(true, true, true);
        assertEquals(RadioAvailability.LEVEL_READY, level);
        assertTrue(RadioAvailability.canControl(level));
    }

    /**
     * 绑上了但描述符不符：判 MISMATCH，且<b>不许能控</b>。
     *
     * <p>这一档是「防止拿垃圾读数当真相」的唯一闸门：无脑 transact 一个不认识的服务，
     * 对方回的任意 int 都会被界面当成频率显示出来。
     */
    @Test
    public void boundWithWrongDescriptorIsMismatchAndNotControllable() {
        int level = RadioAvailability.levelOf(true, true, false);
        assertEquals(RadioAvailability.LEVEL_MISMATCH, level);
        assertFalse("接口不匹配时必须停用这一档", RadioAvailability.canControl(level));
    }

    @Test
    public void canControlOnlyForReady() {
        assertTrue(RadioAvailability.canControl(RadioAvailability.LEVEL_READY));
        assertFalse(RadioAvailability.canControl(RadioAvailability.LEVEL_IDLE));
        assertFalse(RadioAvailability.canControl(RadioAvailability.LEVEL_UNSUPPORTED));
        assertFalse(RadioAvailability.canControl(RadioAvailability.LEVEL_MISMATCH));
        assertFalse("未知等级不许放行", RadioAvailability.canControl(999));
    }

    // ---------------- 2. 文案 ----------------

    @Test
    public void everyLevelHasItsOwnHumanReadableHint() {
        int[] levels = {
                RadioAvailability.LEVEL_UNSUPPORTED, RadioAvailability.LEVEL_IDLE,
                RadioAvailability.LEVEL_READY, RadioAvailability.LEVEL_MISMATCH
        };
        String fallback = RadioAvailability.hintOf(999);
        for (int level : levels) {
            String hint = RadioAvailability.hintOf(level);
            assertNotNull(hint);
            assertFalse("等级 " + level + " 没有说明", hint.trim().isEmpty());
            assertNotEquals("等级 " + level + " 只剩兜底文案", fallback, hint);
            assertFalse("说明里不该出现技术术语: " + hint, hint.contains("Binder"));
            assertFalse("说明里不该出现接口名: " + hint, hint.contains("IRadioSvc"));
        }
    }

    /** 「没装服务」这一档不给建议：让用户去重试一个不存在的东西是推卸责任。 */
    @Test
    public void unsupportedOffersNoAdvice() {
        assertEquals("", RadioAvailability.adviceOf(RadioAvailability.LEVEL_UNSUPPORTED));
    }

    @Test
    public void transientFailuresOfferAdvice() {
        assertFalse(RadioAvailability.adviceOf(RadioAvailability.LEVEL_IDLE).isEmpty());
        assertFalse(RadioAvailability.adviceOf(RadioAvailability.LEVEL_MISMATCH).isEmpty());
        assertEquals("已连上时不用给建议", "", RadioAvailability.adviceOf(RadioAvailability.LEVEL_READY));
        assertEquals("未知等级也不给建议", "", RadioAvailability.adviceOf(999));
    }

    // ---------------- 3. 能力门 ----------------

    @Test
    public void capabilityIsTrueOnlyWhenTheProbeSeesTheService() {
        assertTrue(CapabilityGate.forTest(26, new StubProbe(true))
                .can(ICapabilityGate.FEATURE_RADIO_SERVICE));
        assertFalse(CapabilityGate.forTest(26, new StubProbe(false))
                .can(ICapabilityGate.FEATURE_RADIO_SERVICE));
    }

    /** 探针没注入时一律置灰：宁可置灰也不误放行。 */
    @Test
    public void capabilityIsFalseWithoutAProbe() {
        assertFalse(CapabilityGate.forTest(34).can(ICapabilityGate.FEATURE_RADIO_SERVICE));
    }

    /** 收音机不是版本能力：API 19（硬件下限）到 34，判定只跟探针走。 */
    @Test
    public void capabilityDoesNotDependOnTheApiLevel() {
        for (int sdk : new int[]{19, 21, 23, 26, 28, 34}) {
            assertTrue("API " + sdk + " 上探到了就该放行",
                    CapabilityGate.forTest(sdk, new StubProbe(true))
                            .can(ICapabilityGate.FEATURE_RADIO_SERVICE));
            assertFalse("API " + sdk + " 上没探到就该置灰",
                    CapabilityGate.forTest(sdk, new StubProbe(false))
                            .can(ICapabilityGate.FEATURE_RADIO_SERVICE));
        }
    }

    /**
     * 编号 18 落在版本段之后、平台段之前——这条位置是有意义的。
     *
     * <p>落在版本段内会被当成「比 SDK_INT」而永远置灰；落在 100 段会被车型档收窄。
     */
    @Test
    public void featureNumberSitsBetweenTheTwoSegments() {
        assertTrue("不许落在版本能力段内（那一段只比版本号）",
                ICapabilityGate.FEATURE_RADIO_SERVICE > ICapabilityGate.FEATURE_VERSION_LAST);
        assertTrue("不许落进车型档能收窄的平台段",
                ICapabilityGate.FEATURE_RADIO_SERVICE < ICapabilityGate.FEATURE_CAR_CONTROL);
        assertNotEquals("14 号是早期迭代留下的空号，不许复用",
                14, ICapabilityGate.FEATURE_RADIO_SERVICE);
        assertEquals("新号从 18 起", 18, ICapabilityGate.FEATURE_RADIO_SERVICE);
    }

    /** 业务功能点登记到收音机能力上，而不是 BASE。 */
    @Test
    public void businessFeatureMapsToTheRadioCapability() {
        assertEquals(ICapabilityGate.FEATURE_RADIO_SERVICE,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_RADIO_SOURCE));
        assertTrue(FeatureFlags.requires(FeatureFlags.FEATURE_RADIO_SOURCE,
                ICapabilityGate.FEATURE_RADIO_SERVICE));
        assertFalse("不许被登记成基础能力", FeatureFlags.requires(
                FeatureFlags.FEATURE_RADIO_SOURCE, ICapabilityGate.FEATURE_BASE));
    }

    /** 收音机来源在「没有服务」的车上必须真的置灰——这是整条链路最外那道闸。 */
    @Test
    public void radioSourceIsGreyedOutOnMachinesWithoutTheService() {
        ICapabilityGate noRadio = CapabilityGate.forTest(26, new StubProbe(false));
        assertFalse("没有收音机服务的车机上，这条来源必须不可用",
                noRadio.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_RADIO_SOURCE)));

        ICapabilityGate withRadio = CapabilityGate.forTest(26, new StubProbe(true));
        assertTrue(withRadio.can(FeatureFlags.capabilityOf(FeatureFlags.FEATURE_RADIO_SOURCE)));
    }

    /** 正反两句文案不能一样，且都不许出现技术术语。 */
    @Test
    public void reasonTextDistinguishesPresentFromAbsent() {
        CapabilityGate present = CapabilityGate.forTest(26, new StubProbe(true));
        CapabilityGate absent = CapabilityGate.forTest(26, new StubProbe(false));

        String yes = present.reasonOf(ICapabilityGate.FEATURE_RADIO_SERVICE);
        String no = absent.reasonOf(ICapabilityGate.FEATURE_RADIO_SERVICE);

        assertNotNull(yes);
        assertNotNull(no);
        assertNotEquals("可用与不可用不能共用一句话", yes, no);
        assertFalse("文案不许出现 API: " + no, no.contains("API"));
        assertFalse("文案不许出现 SDK: " + no, no.contains("SDK"));
        assertFalse("文案不许出现接口名: " + no, no.contains("IRadioSvc"));
        assertTrue("不可用时要说清是「没有这个服务」: " + no, no.contains("收音机"));
    }

    /** 新能力不许撞上已登记的其它能力。 */
    @Test
    public void newCapabilityDoesNotCollideWithExistingOnes() {
        int[] existing = {
                ICapabilityGate.FEATURE_BASE, ICapabilityGate.FEATURE_BLE_SCAN_MODERN,
                ICapabilityGate.FEATURE_RUNTIME_PERM, ICapabilityGate.FEATURE_NOTIF_CHANNEL,
                ICapabilityGate.FEATURE_APP_WIDGET, ICapabilityGate.FEATURE_ADAPTIVE_ICON,
                ICapabilityGate.FEATURE_HUD_BLE, ICapabilityGate.FEATURE_FOREGROUND_SERVICE,
                ICapabilityGate.FEATURE_PICTURE_IN_PICTURE,
                ICapabilityGate.FEATURE_INSTALL_PACKAGES_PERM,
                ICapabilityGate.FEATURE_FILE_PROVIDER, ICapabilityGate.FEATURE_HOTSPOT_TETHER,
                ICapabilityGate.FEATURE_BLUR_SCRIPT, ICapabilityGate.FEATURE_MEDIA_SESSION,
                ICapabilityGate.FEATURE_RECENT_TASKS_LEGACY,
                ICapabilityGate.FEATURE_RECENT_TASKS_MODERN,
                ICapabilityGate.FEATURE_CAR_CONTROL, ICapabilityGate.FEATURE_DASHBOARD_CAST,
                ICapabilityGate.FEATURE_NAVI_BINDER, ICapabilityGate.FEATURE_OPEN_SERVICE,
                ICapabilityGate.FEATURE_ANDROID_CAR
        };
        for (int feature : existing) {
            assertNotEquals("收音机能力与既有能力 " + feature + " 撞号",
                    feature, ICapabilityGate.FEATURE_RADIO_SERVICE);
        }
    }

    /** 业务功能点全表里必须有它，且编号不与既有功能点撞。 */
    @Test
    public void businessFeatureIsRegisteredExactlyOnce() {
        int hits = 0;
        for (int feature : FeatureFlags.businessFeatures()) {
            if (feature == FeatureFlags.FEATURE_RADIO_SOURCE) {
                hits++;
            }
        }
        assertEquals("收音机来源必须且只能在业务功能点表里出现一次", 1, hits);
        assertNotEquals("不许与首页引导撞号",
                FeatureFlags.FEATURE_HOME_GUIDE, FeatureFlags.FEATURE_RADIO_SOURCE);
    }
}
