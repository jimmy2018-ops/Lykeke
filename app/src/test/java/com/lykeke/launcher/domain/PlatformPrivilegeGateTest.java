package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>守的是三件事</b>：
 * <ol>
 *   <li><b>路由正确</b>：三条必须落在「只问探针」那一段——与 107 同一路由、不比版本、
 *       不受车型档收窄。落错了会静默置灰（有特权的车上也永远用不了）；</li>
 *   <li><b>没有特权时一律 false</b>：探针没注入时也 false，宁可置灰也不误放行；</li>
 *   <li><b>三句降级文案各说各的</b>：三条的降级路径完全不同（系统安装器 / 通知使用权 /
 *       引导页），合成一句「不支持」等于什么都没说。</li>
 * </ol>
 *
 * <p>这是纯 JVM 测试，不碰 Android：能力门的判定是「版本 int + 探针布尔」的纯函数，
 * 探针是 {@link ProbeStub} 这个只回答三条权限位的假实现。
 */
public class PlatformPrivilegeGateTest {

    // ---------------- 1. 编号与位置 ----------------

    /** 108 / 109 / 110：接在 107 之后，不复用旧号、不撞号。 */
    @Test
    public void numberedAfterHostEmbedWithoutReuse() {
        assertEquals("静默安装编号", 108, ICapabilityGate.FEATURE_SILENT_INSTALL);
        assertEquals("媒体直读编号", 109, ICapabilityGate.FEATURE_MEDIA_CONTROL);
        assertEquals("默认桌面编号", 110, ICapabilityGate.FEATURE_DEFAULT_HOME);

        assertNotEquals(ICapabilityGate.FEATURE_SILENT_INSTALL,
                ICapabilityGate.FEATURE_MEDIA_CONTROL);
        assertNotEquals(ICapabilityGate.FEATURE_MEDIA_CONTROL,
                ICapabilityGate.FEATURE_DEFAULT_HOME);
        assertNotEquals(ICapabilityGate.FEATURE_SILENT_INSTALL,
                ICapabilityGate.FEATURE_DEFAULT_HOME);
        for (int feature : new int[]{ICapabilityGate.FEATURE_SILENT_INSTALL,
                ICapabilityGate.FEATURE_MEDIA_CONTROL, ICapabilityGate.FEATURE_DEFAULT_HOME}) {
            assertTrue("新号必须接在 107 之后：" + feature,
                    feature > ICapabilityGate.FEATURE_HOST_EMBED);
            assertNotEquals("14 是早期迭代的空号，新能力不许复用", 14, feature);
        }
    }

    /** 三条都不许落进版本能力段：那一段只比 {@code SDK_INT}，放进去会被无条件判死。 */
    @Test
    public void noneOfThemSitsInsideTheVersionSegment() {
        for (int feature : new int[]{ICapabilityGate.FEATURE_SILENT_INSTALL,
                ICapabilityGate.FEATURE_MEDIA_CONTROL, ICapabilityGate.FEATURE_DEFAULT_HOME}) {
            assertTrue("落在版本段外才谈得上「只问探针」：" + feature,
                    feature > ICapabilityGate.FEATURE_VERSION_LAST);
        }
    }

    // ---------------- 2. 只问探针：与版本无关 ----------------

    /**
     * 每一个系统版本上：探针说有就有、说没有就没有。
     *
     * <p>覆盖 17 / 19 / 21 / 26 / 34 五档，包含本工程的硬件下限 19 与常见高版本。
     * 若某一条误落进版本段，API 19 那两行会立刻红。
     */
    @Test
    public void allThreeFollowTheProbeOnEveryApiLevel() {
        int[] features = {ICapabilityGate.FEATURE_SILENT_INSTALL,
                ICapabilityGate.FEATURE_MEDIA_CONTROL, ICapabilityGate.FEATURE_DEFAULT_HOME};
        for (int sdk : new int[]{17, 19, 21, 26, 34}) {
            for (int feature : features) {
                assertTrue("API " + sdk + " 上有授权就该放行（第 " + feature + " 位）",
                        CapabilityGate.forTest(sdk, new ProbeStub(true, true, true))
                                .can(feature));
                assertFalse("API " + sdk + " 上没授权就该置灰（第 " + feature + " 位）",
                        CapabilityGate.forTest(sdk, new ProbeStub(false, false, false))
                                .can(feature));
            }
        }
    }

    /** 三条各自独立：只给其中一条，另外两条不许被顺带点亮。 */
    @Test
    public void theThreePrivilegesAreIndependent() {
        CapabilityGate onlySilent =
                CapabilityGate.forTest(26, new ProbeStub(true, false, false));
        assertTrue(onlySilent.can(ICapabilityGate.FEATURE_SILENT_INSTALL));
        assertFalse("静默安装的授权不许顺带点亮媒体直读",
                onlySilent.can(ICapabilityGate.FEATURE_MEDIA_CONTROL));
        assertFalse("静默安装的授权不许顺带点亮默认桌面",
                onlySilent.can(ICapabilityGate.FEATURE_DEFAULT_HOME));

        CapabilityGate onlyMedia =
                CapabilityGate.forTest(26, new ProbeStub(false, true, false));
        assertTrue(onlyMedia.can(ICapabilityGate.FEATURE_MEDIA_CONTROL));
        assertFalse(onlyMedia.can(ICapabilityGate.FEATURE_SILENT_INSTALL));
        assertFalse(onlyMedia.can(ICapabilityGate.FEATURE_DEFAULT_HOME));

        CapabilityGate onlyHome =
                CapabilityGate.forTest(26, new ProbeStub(false, false, true));
        assertTrue(onlyHome.can(ICapabilityGate.FEATURE_DEFAULT_HOME));
        assertFalse(onlyHome.can(ICapabilityGate.FEATURE_SILENT_INSTALL));
        assertFalse(onlyHome.can(ICapabilityGate.FEATURE_MEDIA_CONTROL));
    }

    /** 探针没注入时一律 false：宁可置灰也不误放行（与 canByPlatform 同一口径）。 */
    @Test
    public void unboundProbeKeepsEverythingGreyed() {
        CapabilityGate bare = CapabilityGate.forTest(34);
        assertFalse(bare.can(ICapabilityGate.FEATURE_SILENT_INSTALL));
        assertFalse(bare.can(ICapabilityGate.FEATURE_MEDIA_CONTROL));
        assertFalse(bare.can(ICapabilityGate.FEATURE_DEFAULT_HOME));
    }

    // ---------------- 3. 不受车型档收窄 ----------------

    /**
     * 用户在车型设置里选 CS11（五项平台能力全关）也不该改掉这三条的结论。
     *
     * <p>{@link CarModelGate#isPlatformFeature} 的区间是 100~104；108~110 在它之外，
     * 所以收窄门只做转发。这条钉住「编号别顺手挪进那个区间」。
     */
    @Test
    public void carModelTierNeverNarrowsThem() {
        CarModelGate gated = new CarModelGate(
                CapabilityGate.forTest(26, new ProbeStub(true, true, true)), CarModelTier.CS11);
        assertTrue(gated.can(ICapabilityGate.FEATURE_SILENT_INSTALL));
        assertTrue(gated.can(ICapabilityGate.FEATURE_MEDIA_CONTROL));
        assertTrue(gated.can(ICapabilityGate.FEATURE_DEFAULT_HOME));
        gated.retier(CarModelTier.E01);
        assertTrue(gated.can(ICapabilityGate.FEATURE_DEFAULT_HOME));
    }

    // ---------------- 4. 文案 ----------------

    /**
     * 三条的正反两句各不相同，且反面那句点出了「降级到什么」。
     *
     * <p>只写「不可用」会让用户以为功能坏了；实际三条都还有现成的退路。
     */
    @Test
    public void eachPrivilegeExplainsWhatHappensInstead() {
        CapabilityGate none =
                CapabilityGate.forTest(26, new ProbeStub(false, false, false));
        CapabilityGate all =
                CapabilityGate.forTest(26, new ProbeStub(true, true, true));

        String silentNo = none.reasonOf(ICapabilityGate.FEATURE_SILENT_INSTALL);
        String mediaNo = none.reasonOf(ICapabilityGate.FEATURE_MEDIA_CONTROL);
        String homeNo = none.reasonOf(ICapabilityGate.FEATURE_DEFAULT_HOME);

        assertFalse("三句降级说明不许一样", silentNo.equals(mediaNo));
        assertFalse("三句降级说明不许一样", mediaNo.equals(homeNo));
        assertFalse("三句降级说明不许一样", silentNo.equals(homeNo));

        assertTrue("静默安装的降级要提到系统安装器：" + silentNo, silentNo.contains("安装器"));
        assertTrue("媒体直读的降级要提到通知使用权：" + mediaNo, mediaNo.contains("通知使用权"));
        assertTrue("默认桌面的降级要提到手动选择：" + homeNo, homeNo.contains("手动"));

        for (String no : new String[]{silentNo, mediaNo, homeNo}) {
            assertTrue("缺授权时要说清是平台签名的事：" + no, no.contains("平台签名"));
            assertFalse("文案不许出现 API 字样：" + no, no.contains("API"));
            assertFalse("文案不许出现 SDK 字样：" + no, no.contains("SDK"));
        }

        String silentYes = all.reasonOf(ICapabilityGate.FEATURE_SILENT_INSTALL);
        assertNotEquals("可用与不可用不能共用同一句", silentNo, silentYes);
        assertFalse("可用时不许再说「没有平台签名授权」",
                silentYes.contains("没有平台签名授权"));
    }

    // ---------------- 5. 媒体会话授权的纯逻辑 ----------------

    /**
     * 没有平台签名时<b>只有一次尝试</b>，且那一次就是通知监听器那条——与加本功能之前一致。
     *
     * <p>这条是「现有路径一行都不许退化」最直接的证据：数组长度 1、内容是监听器、
     * 后面调用的 {@code addOnActiveSessionsChangedListener(..., listener, handler)}
     * 就是既有那一次调用。
     */
    @Test
    public void withoutPrivilegeOnlyTheNotificationListenerPathExists() {
        int[] order = MediaSessionAccess.attemptOrder(false);
        assertEquals("没有特权时只该有一条路", 1, order.length);
        assertEquals(MediaSessionAccess.AUTH_NOTIFICATION_LISTENER, order[0]);
        assertTrue("那一条必须传监听器组件名",
                MediaSessionAccess.needsListenerComponent(MediaSessionAccess.AUTH_NOTIFICATION_LISTENER));
        assertTrue("那一条确实要求通知使用权",
                MediaSessionAccess.requiresNotificationListener(
                        MediaSessionAccess.AUTH_NOTIFICATION_LISTENER));
    }

    /** 有特权时先试特权（传 null 组件名、不要求通知使用权），失败再退回监听器。 */
    @Test
    public void withPrivilegeThePlatformPathComesFirstThenListener() {
        int[] order = MediaSessionAccess.attemptOrder(true);
        assertEquals("有特权时是「先特权、后监听器」两条", 2, order.length);
        assertEquals(MediaSessionAccess.AUTH_PRIVILEGED, order[0]);
        assertEquals(MediaSessionAccess.AUTH_NOTIFICATION_LISTENER, order[1]);
        assertFalse("特权那条不传监听器组件名（传 null 是文档允许的）",
                MediaSessionAccess.needsListenerComponent(MediaSessionAccess.AUTH_PRIVILEGED));
        assertFalse("特权那条不需要通知使用权",
                MediaSessionAccess.requiresNotificationListener(
                        MediaSessionAccess.AUTH_PRIVILEGED));
    }

    // ---------------- 工具 ----------------

    /** 只回答三条新权限位的探针；其余一律「没有」。 */
    private static final class ProbeStub implements IPlatformProbe {

        private final boolean silentInstall;
        private final boolean mediaControl;
        private final boolean defaultHome;

        ProbeStub(boolean silentInstall, boolean mediaControl, boolean defaultHome) {
            this.silentInstall = silentInstall;
            this.mediaControl = mediaControl;
            this.defaultHome = defaultHome;
        }

        @Override
        public boolean hasSilentInstallPrivilege() {
            return silentInstall;
        }

        @Override
        public boolean hasMediaControlPrivilege() {
            return mediaControl;
        }

        @Override
        public boolean hasDefaultHomePrivilege() {
            return defaultHome;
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
