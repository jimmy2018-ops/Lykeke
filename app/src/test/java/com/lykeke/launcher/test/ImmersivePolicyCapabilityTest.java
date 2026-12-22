package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.CarModelGate;
import com.lykeke.launcher.domain.CarModelTier;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>本类守住的那一条</b>：{@code immersive.status} 与 {@code immersive.navigation}
 * 这两条设置，只有在系统<b>真的有 {@code policy_control} 这套机制</b>时才可能生效。
 * 这套机制是 API 21（Android 5.0）才进 AOSP 的，API 19 的 WindowManagerService 里
 * 根本没有它——写了没人读，回读却一致，于是给的是假绿灯（实测依据见
 *
 * <p>所以这条能力门的门槛必须是 <b>21</b>，且 19 档必须判关。
 * 一旦有人「顺手」把门槛改成 19，19 档又会回到「写了、回读一致、状态栏不动」的老路。
 *
 * <p><b>为什么它不属于版本能力段</b>：{@link #theCapabilitySitsOutsideTheVersionSegment}
 * 钉住 119 与 {@code FEATURE_VERSION_LAST} 的关系。落进版本段会被无条件当成
 * 「{@code SDK_INT >= 门槛}」，判断就变了语义（与 18 / 19 / 105 / 106 / 118 同一处置）。
 */
public class ImmersivePolicyCapabilityTest {

    /** 四类目标车机的系统版本（见 {@code 项目约定.md} §1）。 */
    private static final int CS11_API = 19;

    /** E01 车机的系统版本。 */
    private static final int E01_API = 22;

    /** E03 与 820A 车机的系统版本。 */
    private static final int E03_820A_API = 28;

    /** API 19 上没有这套机制：这是 BUG-05 的根因，必须判关。 */
    @Test
    public void api19HasNoPolicyControlMechanism() {
        assertFalse("API 19 上 policy_control 机制不存在，门必须关",
                CapabilityGate.forTest(CS11_API)
                        .can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));
    }

    /** 门槛是 21：21 起一路开，22 / 28 / 34 都不能被误判成关。 */
    @Test
    public void api21AndAboveHaveTheMechanism() {
        for (int sdk : new int[]{21, 22, 28, 34}) {
            assertTrue("API " + sdk + " 上 policy_control 机制应存在",
                    CapabilityGate.forTest(sdk).can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));
        }
    }

    /** 能力编号落在版本段之外，且不复用任何旧号。 */
    @Test
    public void theCapabilitySitsOutsideTheVersionSegment() {
        assertTrue("119 必须在版本段收口 " + ICapabilityGate.FEATURE_VERSION_LAST + " 之后",
                ICapabilityGate.FEATURE_IMMERSIVE_POLICY > ICapabilityGate.FEATURE_VERSION_LAST);
        assertEquals("编号不许被改动（它在多处按字面记着）", 119,
                ICapabilityGate.FEATURE_IMMERSIVE_POLICY);
        assertNotEquals("不许与真位移折射撞号", ICapabilityGate.FEATURE_GLASS_REFRACTION,
                ICapabilityGate.FEATURE_IMMERSIVE_POLICY);
    }

    /**
     * 反面文案说的是「本机系统版本没有这个机制」，<b>不是</b>「版本较低」。
     *
     * <p>写成「版本较低」会让用户以为升级系统就能用，而 4.4 的车机升不到 5.0。
     */
    @Test
    public void unavailableReasonSaysTheMechanismIsMissing() {
        String reason = CapabilityGate.forTest(19)
                .reasonOf(ICapabilityGate.FEATURE_IMMERSIVE_POLICY);
        assertTrue("反面文案必须说清机制缺失：" + reason,
                reason.contains("本机系统版本没有这个机制"));
        assertFalse("不许拿「版本较低」当理由：" + reason, reason.contains("版本较低"));
        assertTrue("能开时给的必须是一句正向的话",
                CapabilityGate.forTest(28)
                        .reasonOf(ICapabilityGate.FEATURE_IMMERSIVE_POLICY).contains("支持"));
    }

    /**
     * 车型档四档映射复核：CS11（API 19）门关，E03 / 820A（API 28）门开。
     *
     * <p>这条守的是「能力门按系统版本判定、车型档不篡改版本事实」：
     * 档位只收窄平台能力（100 段），版本能力（含本条）一律转发实测结论。
     * 所以同一档位在不同系统版本上结论不同，同一版本在不同档位上结论相同。
     */
    @Test
    public void carModelTiersMatchTheTargetMachineVersions() {
        CarModelGate cs11 = new CarModelGate(CapabilityGate.forTest(CS11_API), CarModelTier.CS11);
        assertFalse("CS11（API 19）上这套机制不存在，门必须关",
                cs11.can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));

        for (CarModelTier tier : new CarModelTier[]{CarModelTier.E03, CarModelTier.A820A}) {
            CarModelGate gate = new CarModelGate(CapabilityGate.forTest(E03_820A_API), tier);
            assertTrue(tier + "（API 28）上这套机制存在，门必须开",
                    gate.can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));
        }

        // AUTO 档与 E01（API 22）同样按实测版本走，不受档位影响
        assertTrue("E01（API 22）在 AUTO 档上这套机制存在",
                new CarModelGate(CapabilityGate.forTest(E01_API), CarModelTier.AUTO)
                        .can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));
        assertFalse("CS11（API 19）在 AUTO 档上这套机制仍不存在",
                new CarModelGate(CapabilityGate.forTest(CS11_API), CarModelTier.AUTO)
                        .can(ICapabilityGate.FEATURE_IMMERSIVE_POLICY));
    }
}
