package com.lykeke.launcher.domain;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 *
 * <p><b>守什么</b>：用户按完确认键之后要能读到「换这一档会变的地方」。
 * 这里有三个容易出错的地方，逐个钉住：
 * <ol>
 *   <li><b>说明与实际判定同源</b>：{@link CarModelTier#diff} 必须逐个问
 *       {@link CarModelTier#allowsPlatformFeature}，不许另写一份矩阵——
 *       两处各写一遍，迟早出现「说明写着能用车控、实际判定是关的」；</li>
 *   <li><b>只列真变化的项</b>：没变的能力不该出现在说明里，否则真正会丢的那一项被淹没；</li>
 *   <li><b>默认档零影响</b>：{@link CarModelTier#AUTO} 与任何档之间改回自动识别时，
 *       说明必须能说清「这次改回来放开了什么 / 收回了什么」。</li>
 * </ol>
 */
public class CarModelTierDeltaTest {

    /** 参与判定的四项平台能力，顺序与 {@code CarModelTier#diff} 一致。 */
    private static final int[] PLATFORM_FEATURES = {
            ICapabilityGate.FEATURE_CAR_CONTROL,
            ICapabilityGate.FEATURE_DASHBOARD_CAST,
            ICapabilityGate.FEATURE_NAVI_BINDER,
            ICapabilityGate.FEATURE_OPEN_SERVICE,
    };

    // ---------------- 1. 说明与判定同源 ----------------

    /**
     * <b>核心断言：allowedPlatformFeatures 的每一项都真的被 allowsPlatformFeature 放行。</b>
     *
     * <p>反方向也要成立：没进返回数组的项必须是被拒的。这两个方向合起来等于
     * 「这两个方法不可能各说各话」。
     */
    @Test
    public void allowedFeaturesAgreeWithTheJudgement() {
        for (CarModelTier tier : CarModelTier.values()) {
            int[] allowed = tier.allowedPlatformFeatures();
            Set<Integer> allowedSet = new HashSet<Integer>();
            for (int feature : allowed) {
                assertTrue("档 " + tier + " 返回的能力 " + feature + " 其实是被拒的",
                        tier.allowsPlatformFeature(feature));
                allowedSet.add(feature);
            }
            for (int feature : PLATFORM_FEATURES) {
                assertEquals("档 " + tier + " 的能力 " + feature + " 两处结论不一致",
                        tier.allowsPlatformFeature(feature), allowedSet.contains(feature));
            }
        }
    }

    /** 返回的数组里不许有重复项（重复说明判定被写了两遍）。 */
    @Test
    public void allowedFeaturesHaveNoDuplicates() {
        for (CarModelTier tier : CarModelTier.values()) {
            int[] allowed = tier.allowedPlatformFeatures();
            Set<Integer> seen = new HashSet<Integer>();
            for (int feature : allowed) {
                assertTrue("档 " + tier + " 重复列出了能力 " + feature, seen.add(feature));
            }
        }
    }

    /** 820A 放开三项（车控 / 仪表投屏 / 导航），E03 只放开开放服务，其余全无。 */
    @Test
    public void eachTierKeepsItsDocumentedCapabilityMatrix() {
        assertEquals(3, CarModelTier.A820A.allowedPlatformFeatures().length);
        assertEquals(1, CarModelTier.E03.allowedPlatformFeatures().length);
        assertEquals(ICapabilityGate.FEATURE_OPEN_SERVICE,
                CarModelTier.E03.allowedPlatformFeatures()[0]);
        assertEquals("CS11 在能力矩阵里五项全无",
                0, CarModelTier.CS11.allowedPlatformFeatures().length);
        assertEquals("E01 在能力矩阵里五项全无",
                0, CarModelTier.E01.allowedPlatformFeatures().length);
        assertEquals("AUTO 不干预，四项全放行",
                4, CarModelTier.AUTO.allowedPlatformFeatures().length);
    }

    // ---------------- 2. diff 只报变化 ----------------

    /** 同一档之间没有任何差别。 */
    @Test
    public void sameTierHasNoDeltas() {
        for (CarModelTier tier : CarModelTier.values()) {
            assertEquals("档 " + tier + " 与自己比不该有差别",
                    0, CarModelTier.diff(tier, tier).length);
        }
    }

    /**
     * <b>AUTO → CS11：四项全部收回。</b>
     *
     * <p>这是最典型的「用户选错档」场景：从「交给探针」改成「CS11」之后，
     * 车控 / 仪表投屏 / 导航 / 开放服务四项准入全部关掉。用户必须被告知这件事。
     */
    @Test
    public void autoToCs11LocksAllFour() {
        CarModelTier.Delta[] deltas = CarModelTier.diff(CarModelTier.AUTO, CarModelTier.CS11);
        assertEquals(4, deltas.length);
        for (CarModelTier.Delta delta : deltas) {
            assertTrue("AUTO → CS11 应当是收回，不是放开", delta.wasAllowed && !delta.nowAllowed);
            assertFalse(delta.isUnlocked());
        }
    }

    /** CS11 → AUTO：四项全部放开，方向相反。 */
    @Test
    public void cs11ToAutoUnlocksAllFour() {
        CarModelTier.Delta[] deltas = CarModelTier.diff(CarModelTier.CS11, CarModelTier.AUTO);
        assertEquals(4, deltas.length);
        for (CarModelTier.Delta delta : deltas) {
            assertFalse(delta.wasAllowed);
            assertTrue(delta.nowAllowed);
            assertTrue(delta.isUnlocked());
        }
    }

    /**
     * AUTO → 820A：只收回开放服务那一项（820A 矩阵里没有它）。
     *
     * <p>这条最能说明「只报变化」的价值：如果实现里把四项全列出来，用户会看到
     * 三行「没变化」加一行收回，真正要判断的那一行被淹没。
     */
    @Test
    public void autoTo820aOnlyReportsTheOneThatChanges() {
        CarModelTier.Delta[] deltas = CarModelTier.diff(CarModelTier.AUTO, CarModelTier.A820A);
        assertEquals(1, deltas.length);
        assertEquals(ICapabilityGate.FEATURE_OPEN_SERVICE, deltas[0].feature);
        assertFalse(deltas[0].nowAllowed);
    }

    /** E03 → 820A：一路收回、一路放开，两个方向都要能表达出来。 */
    @Test
    public void e03To820aReportsBothDirections() {
        CarModelTier.Delta[] deltas = CarModelTier.diff(CarModelTier.E03, CarModelTier.A820A);
        int unlocked = 0;
        int locked = 0;
        for (CarModelTier.Delta delta : deltas) {
            if (delta.isUnlocked()) {
                unlocked++;
            } else {
                locked++;
            }
        }
        assertEquals("E03 有的开放服务 820A 没有，应当收回一项", 1, locked);
        assertEquals("820A 有三项 E03 没有，应当放开三项", 3, unlocked);
    }

    /** CS11 → E03：只放开开放服务一项。 */
    @Test
    public void cs11ToE03UnlocksOnlyTheOpenService() {
        CarModelTier.Delta[] deltas = CarModelTier.diff(CarModelTier.CS11, CarModelTier.E03);
        assertEquals(1, deltas.length);
        assertEquals(ICapabilityGate.FEATURE_OPEN_SERVICE, deltas[0].feature);
        assertTrue(deltas[0].isUnlocked());
    }

    /** null 按 AUTO 处理：界面还没读到档位时不许炸，也不许算出一堆假差别。 */
    @Test
    public void nullIsTreatedAsAuto() {
        assertEquals(0, CarModelTier.diff(null, null).length);
        assertEquals(CarModelTier.diff(CarModelTier.AUTO, CarModelTier.CS11).length,
                CarModelTier.diff(null, CarModelTier.CS11).length);
        assertEquals(CarModelTier.diff(CarModelTier.CS11, CarModelTier.AUTO).length,
                CarModelTier.diff(CarModelTier.CS11, null).length);
    }

}
