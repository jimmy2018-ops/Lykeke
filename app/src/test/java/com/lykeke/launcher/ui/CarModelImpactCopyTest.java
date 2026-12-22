package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.CarModelTier;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

/**
 *
 * <p><b>为什么文案也值得单测</b>：说明段里有四项能力要逐个写名字。如果两项
 * 都退化成同一句（比如都落到「这项能力」），用户看到「这项能力：现在收回」
 * 根本不知道丢的是什么——那这行说明就白写了。
 *
 * <p>本类不 inflate 布局、不建 View：只验那段纯映射（{@link CarModelSettingsPage#capabilityLabelOf}）。
 */
public class CarModelImpactCopyTest {

    /** 参与判定的四项平台能力，与 {@code CarModelTier#diff} 的顺序一致。 */
    private static final int[] PLATFORM_FEATURES = {
            ICapabilityGate.FEATURE_CAR_CONTROL,
            ICapabilityGate.FEATURE_DASHBOARD_CAST,
            ICapabilityGate.FEATURE_NAVI_BINDER,
            ICapabilityGate.FEATURE_OPEN_SERVICE,
    };

    /**
     * <b>四项能力各有各的名字，都不落到通用名上。</b>
     *
     * <p>这是「说明写清楚了」的最低门槛：名字撞车就等于没写。
     */
    @Test
    public void everyPlatformCapabilityHasItsOwnLabel() {
        Set<Integer> seen = new HashSet<Integer>();
        for (int feature : PLATFORM_FEATURES) {
            int label = CarModelSettingsPage.capabilityLabelOf(feature);
            assertTrue("能力 " + feature + " 没有文案", label != 0);
            assertNotEquals("能力 " + feature + " 退化成通用名，用户分不清是哪一项",
                    R.string.car_model_impact_unknown_capability, label);
            assertTrue("能力 " + feature + " 的文案与别项重复", seen.add(label));
        }
    }

    /** 不认识的常量落到通用名，不编一个假名字。 */
    @Test
    public void unknownCapabilityFallsBackToTheGenericLabel() {
        assertEquals(R.string.car_model_impact_unknown_capability,
                CarModelSettingsPage.capabilityLabelOf(999));
        assertEquals(R.string.car_model_impact_unknown_capability,
                CarModelSettingsPage.capabilityLabelOf(-1));
    }

    /**
     * 版本能力（1~17 段）不该走到这张表上——它们不是车型档收窄的对象。
     *
     * <p>这条只是把「本表只覆盖四项平台能力」这件事说清楚：拿版本能力去查
     * 只会得到通用名，而调用点（{@code CarModelTier#diff}）本来也不会这么问。
     */
    @Test
    public void versionCapabilitiesAreNotPartOfThisTable() {
        assertEquals(R.string.car_model_impact_unknown_capability,
                CarModelSettingsPage.capabilityLabelOf(ICapabilityGate.FEATURE_BASE));
        assertEquals(R.string.car_model_impact_unknown_capability,
                CarModelSettingsPage.capabilityLabelOf(ICapabilityGate.FEATURE_RUNTIME_PERM));
    }

    /** 五档里每一档都要有自解释的名字（不是「档位 1 / 2 / 3」）。 */
    @Test
    public void everyTierHasItsOwnReadableLabel() {
        Set<Integer> seen = new HashSet<Integer>();
        for (CarModelTier tier : CarModelTier.values()) {
            int label = CarModelSettingsPage.labelOf(tier);
            assertTrue("档位 " + tier + " 没有文案", label != 0);
            assertTrue("档位 " + tier + " 的文案与别档重复", seen.add(label));
        }
    }

    /** null 档位按出厂档处理，不崩。 */
    @Test
    public void nullTierFallsBackToAuto() {
        assertEquals(CarModelSettingsPage.labelOf(CarModelTier.AUTO),
                CarModelSettingsPage.labelOf(null));
    }
}
