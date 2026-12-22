package com.lykeke.launcher.pip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 *
 * <p><b>为什么要逐档跑 19~34</b>：派单明确要求「虚拟屏能力门 19~34 逐档」。
 * 这条路上有三个不同的版本门槛（19 类存在、21 能 resize、26 能装他 App），
 * 任何一个写错都会落在某一段区间的中间——只测 19 / 26 / 34 三个点抓不到
 * 「21 写成了 22」这种错。所以这里用一个循环把 19~34 每个整数都跑一遍，
 * 断言的期望值来自 AOSP 的 api-versions.xml（写死在常量里，不是从被测代码里抄）。
 *
 * <p><b>为什么不测 {@code VirtualDisplayView} 的绘制</b>：本工程没有 Robolectric，
 * {@code Canvas} 在 JVM 上是空桩，断言不了任何东西。可测的部分全在
 * {@link RoundClipGeometry}（纯算术）与 {@link TouchMapping}（纯算术）里。
 */
public class VirtualDisplayTierTest {

    /** 建屏门槛（{@code VirtualDisplay#resize} since=21）。 */
    private static final int CREATE_SINCE = 21;

    /** 装他 App 的门槛（{@code ActivityOptions#setLaunchDisplayId} since=26）。 */
    private static final int LAUNCH_SINCE = 26;

    // ---------------- 1. 能力门逐档（19~34） ----------------

    /**
     * 能力门 105 在 19~34 每一档的结论都必须与 AOSP 的真实 API 级别对上。
     *
     * <p>这是本轮「按版本分档，不能一刀切」那条要求的落地证据：
     * 20 → false（建不出能改尺寸的屏）、21 → true（能建）、34 → true。
     */
    @Test
    public void capabilityFeatureIsOnExactlyFromTwentyOne() {
        for (int sdk = 19; sdk <= 34; sdk++) {
            boolean expected = sdk >= CREATE_SINCE;
            boolean actual = CapabilityGate.forTest(sdk).can(ICapabilityGate.FEATURE_VIRTUAL_DISPLAY);
            assertEquals("API " + sdk + " 的虚拟屏能力判定与平台事实不符", expected, actual);
        }
    }

    /** 三档划分逐档对：19~20 不可用、21~25 只能投自己、26+ 能装他 App。 */
    @Test
    public void tierIsCorrectOnEverySdkFromNineteenToThirtyFour() {
        for (int sdk = 19; sdk <= 34; sdk++) {
            int expected;
            if (sdk < CREATE_SINCE) {
                expected = VirtualDisplayTier.TIER_UNSUPPORTED;
            } else if (sdk < LAUNCH_SINCE) {
                expected = VirtualDisplayTier.TIER_SELF_CONTENT;
            } else {
                expected = VirtualDisplayTier.TIER_FOREIGN_APP;
            }
            assertEquals("API " + sdk + " 的档位判错", expected, VirtualDisplayTier.of(sdk));
        }
    }

    /** 两条门槛常量不能写反，也不能与平台事实差一。 */
    @Test
    public void thresholdConstantsMatchPublishedApiLevels() {
        assertEquals("建屏门槛必须是 21（resize 的 since）", CREATE_SINCE,
                VirtualDisplayTier.MIN_CREATE);
        assertEquals("装他 App 门槛必须是 26（setLaunchDisplayId 的 since）", LAUNCH_SINCE,
                VirtualDisplayTier.MIN_LAUNCH_DISPLAY_ID);
        assertTrue("门槛之间要有区间，否则三段会塌成两段",
                VirtualDisplayTier.MIN_CREATE < VirtualDisplayTier.MIN_LAUNCH_DISPLAY_ID);
    }

    /** 19 / 20 必须明确判不可用（派单：这一档不支持，要置灰并说明原因）。 */
    @Test
    public void api19And20AreExplicitlyUnsupported() {
        for (int sdk = 19; sdk <= 20; sdk++) {
            assertFalse("API " + sdk + " 不许判成能建屏",
                    VirtualDisplayTier.canCreate(sdk));
            assertFalse("API " + sdk + " 不许判成能装他 App",
                    VirtualDisplayTier.canEmbedForeignApp(sdk));
            assertEquals(VirtualDisplayTier.TIER_UNSUPPORTED, VirtualDisplayTier.of(sdk));
        }
    }

    /** 只有 26+ 那一档才算「真的把对方画面嵌进来了」。 */
    @Test
    public void onlyTheTopTierCountsAsEmbedding() {
        assertFalse(VirtualDisplayTier.canEmbedAppOf(VirtualDisplayTier.TIER_UNSUPPORTED));
        assertFalse(VirtualDisplayTier.canEmbedAppOf(VirtualDisplayTier.TIER_SELF_CONTENT));
        assertTrue(VirtualDisplayTier.canEmbedAppOf(VirtualDisplayTier.TIER_FOREIGN_APP));
    }

    /** 三档文案必须各不相同，而且不许出现 API / SDK 字样（给用户看的）。 */
    @Test
    public void everyTierHasItsOwnPlainLanguageReason() {
        String unsupported = VirtualDisplayTier.reasonOf(VirtualDisplayTier.TIER_UNSUPPORTED);
        String self = VirtualDisplayTier.reasonOf(VirtualDisplayTier.TIER_SELF_CONTENT);
        String foreign = VirtualDisplayTier.reasonOf(VirtualDisplayTier.TIER_FOREIGN_APP);
        assertNotNull(unsupported);
        assertNotNull(self);
        assertNotNull(foreign);
        assertFalse("不可用档的文案不能是空串", unsupported.trim().isEmpty());
        assertFalse(self.equals(unsupported));
        assertFalse(foreign.equals(self));
        for (String reason : new String[]{unsupported, self, foreign}) {
            assertFalse("文案不得出现 API 字样：" + reason, reason.contains("API"));
            assertFalse("文案不得出现 SDK 字样：" + reason, reason.contains("SDK"));
        }
    }

    /** 越界 / 负数档位按最低档处理（不返回 null、不抛）。 */
    @Test
    public void unknownTierFallsBackToTheLowest() {
        assertEquals(VirtualDisplayTier.reasonOf(VirtualDisplayTier.TIER_UNSUPPORTED),
                VirtualDisplayTier.reasonOf(-1));
        assertEquals(VirtualDisplayTier.reasonOf(VirtualDisplayTier.TIER_UNSUPPORTED),
                VirtualDisplayTier.reasonOf(99));
        assertFalse(VirtualDisplayTier.canEmbedAppOf(99));
    }

    // ---------------- 2. 业务功能点 ---------------

    /** 业务功能点 1031 必须落在能力 105 上，且不许与既有功能点撞号。 */
    @Test
    public void businessFeatureMapsToVirtualDisplayCapability() {
        assertEquals(1031, FeatureFlags.FEATURE_VIRTUAL_DISPLAY_EMBED);
        assertEquals(ICapabilityGate.FEATURE_VIRTUAL_DISPLAY,
                FeatureFlags.capabilityOf(FeatureFlags.FEATURE_VIRTUAL_DISPLAY_EMBED));
        int hits = 0;
        for (int feature : FeatureFlags.businessFeatures()) {
            if (feature == FeatureFlags.FEATURE_VIRTUAL_DISPLAY_EMBED) {
                hits++;
            }
        }
        assertEquals("业务功能点 1031 必须且只能在总表里出现一次", 1, hits);
    }

    /**
     * 105 这个编号的位置约束。
     *
     * <p>它必须<b>大于</b>平台段最后一个号（104）、又<b>不被</b>当成平台能力：
     * 一旦有人把 {@code CarModelGate#isPlatformFeature} 的上界从 104 抬上去，
     * 用户选错车型档就会把虚拟屏一起关掉——而虚拟屏跟车型毫无关系。
     */
    @Test
    public void capabilitySitsAfterPlatformSegmentButIsNotPlatformGated() {
        assertTrue("105 必须排在平台段之后（不复用旧号）",
                ICapabilityGate.FEATURE_VIRTUAL_DISPLAY > ICapabilityGate.FEATURE_ANDROID_CAR);
        // 用户在车型设置里选 CS11（五项平台能力全关）：虚拟屏仍按版本走
        com.lykeke.launcher.domain.CarModelGate gated =
                new com.lykeke.launcher.domain.CarModelGate(CapabilityGate.forTest(28),
                        com.lykeke.launcher.domain.CarModelTier.CS11);
        assertTrue("虚拟屏不该被车型档收窄——它只取决于系统版本",
                gated.can(ICapabilityGate.FEATURE_VIRTUAL_DISPLAY));
    }

    // ---------------- 3. 路由选择（三条路的真值表） ----------------

    /**
     * 路由真值表：三档 × freeform 有/无 = 六格，逐格断言。
     *
     * <p>重点看两格：21~25 档即使 freeform 可用也走 <b>自由窗口</b>（虚拟屏装不进别人），
     * 而 19~20 档 freeform 也没有时走 <b>全屏</b>（不许停在「什么都不做」）。
     */
    @Test
    public void routeTruthTableCoversEveryTierAndFreeformCombination() {
        assertEquals(VirtualDisplayRoute.ROUTE_VIRTUAL_DISPLAY,
                VirtualDisplayRoute.select(VirtualDisplayTier.TIER_FOREIGN_APP, true));
        assertEquals(VirtualDisplayRoute.ROUTE_VIRTUAL_DISPLAY,
                VirtualDisplayRoute.select(VirtualDisplayTier.TIER_FOREIGN_APP, false));
        assertEquals(VirtualDisplayRoute.ROUTE_FREEFORM_CARD,
                VirtualDisplayRoute.select(VirtualDisplayTier.TIER_SELF_CONTENT, true));
        assertEquals(VirtualDisplayRoute.ROUTE_FULL_SCREEN,
                VirtualDisplayRoute.select(VirtualDisplayTier.TIER_SELF_CONTENT, false));
        assertEquals(VirtualDisplayRoute.ROUTE_FREEFORM_CARD,
                VirtualDisplayRoute.select(VirtualDisplayTier.TIER_UNSUPPORTED, true));
        assertEquals(VirtualDisplayRoute.ROUTE_FULL_SCREEN,
                VirtualDisplayRoute.select(VirtualDisplayTier.TIER_UNSUPPORTED, false));
    }

    /** 降级链不许断：任何输入都落在三条路之一，越界档位也往全屏掉。 */
    @Test
    public void routeNeverReturnsAnUnknownValue() {
        for (int tier = -3; tier <= 5; tier++) {
            for (boolean freeform : new boolean[]{true, false}) {
                int route = VirtualDisplayRoute.select(tier, freeform);
                assertTrue("路由返回值越界：" + route,
                        route >= VirtualDisplayRoute.ROUTE_VIRTUAL_DISPLAY
                                && route <= VirtualDisplayRoute.ROUTE_FULL_SCREEN);
            }
        }
    }

    /** 只有虚拟屏那条路算「真内嵌」；自由窗口与全屏都不算。 */
    @Test
    public void onlyVirtualDisplayCounts() {
        assertTrue(VirtualDisplayRoute.isEmbedded(VirtualDisplayRoute.ROUTE_VIRTUAL_DISPLAY));
        assertFalse(VirtualDisplayRoute.isEmbedded(VirtualDisplayRoute.ROUTE_FREEFORM_CARD));
        assertFalse(VirtualDisplayRoute.isEmbedded(VirtualDisplayRoute.ROUTE_FULL_SCREEN));
    }

    /** 三条路的名字互不相同，越界值落到 full_screen。 */
    @Test
    public void routeNamesAreStableAndDistinct() {
        String embedded = VirtualDisplayRoute.nameOf(VirtualDisplayRoute.ROUTE_VIRTUAL_DISPLAY);
        String freeform = VirtualDisplayRoute.nameOf(VirtualDisplayRoute.ROUTE_FREEFORM_CARD);
        String full = VirtualDisplayRoute.nameOf(VirtualDisplayRoute.ROUTE_FULL_SCREEN);
        assertFalse(embedded.equals(freeform));
        assertFalse(freeform.equals(full));
        assertEquals(full, VirtualDisplayRoute.nameOf(999));
    }
}
