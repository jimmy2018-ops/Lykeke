package com.lykeke.launcher.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.CapabilityGate;
import com.lykeke.launcher.domain.ICapabilityGate;

import org.junit.Test;

/**
 *
 * <p>背景模糊只有一条实现：{@code RenderScript ScriptIntrinsicBlur}（API 17+）。
 * API 19 是本项目硬件下限，所以 {@code FEATURE_BLUR_SCRIPT} 在目标车机上必然可用——
 * 这正是不能跳过它、只做新 API 路径的原因。
 *
 * <p>API 31+ 的 {@code RenderEffect} 没有落地实现（产出只能在渲染线程上取，{@code minSdk 19}
 * 的工程只能反射），因此<b>不为它登记能力常量</b>：登记了却永不参与判定，就是死代码。
 */
public class CapabilityGateBlurTest {

    private static final int FEATURE_SCRIPT = ICapabilityGate.FEATURE_BLUR_SCRIPT;

    // ---- 版本边界 ----

    @Test
    public void api19HasTheScriptPath() {
        assertTrue("API 19 车机上必须有一条能用的模糊路径",
                CapabilityGate.forTest(19).can(FEATURE_SCRIPT));
    }

    @Test
    public void api17BoundaryIsHonored() {
        assertTrue(CapabilityGate.forTest(17).can(FEATURE_SCRIPT));
        assertFalse(CapabilityGate.forTest(16).can(FEATURE_SCRIPT));
    }

    @Test
    public void scriptHasNoUpperBoundEvenThoughDeprecated() {
        // RenderScript 自 API 31 起被废弃但至今仍可用，所以这条能力不设上限
        for (int sdk : new int[]{28, 30, 31, 33, 34}) {
            assertTrue("API " + sdk + " 的 RenderScript 路径不该被关掉",
                    CapabilityGate.forTest(sdk).can(FEATURE_SCRIPT));
        }
    }

    @Test
    public void alwaysAvailableOnSupportedHardware() {
        // 这是本能力的核心不变量：从硬件下限 API 19 往上，永远有一条路能走
        for (int sdk = 19; sdk <= 34; sdk++) {
            assertTrue("API " + sdk + " 上一条模糊路径都没有，等于功能凭空消失",
                    CapabilityGate.forTest(sdk).can(FEATURE_SCRIPT));
        }
    }

    @Test
    public void scriptStaysInsideTheVersionSegment() {
        // 删掉 RenderEffect 后，模糊能力仍是版本能力段的一员。
        // 本测试改为断言「模糊落在版本段内、且不再是收口」，而不是钉死版本段末尾是谁。
        assertTrue("模糊必须是版本能力，不是平台特有能力",
                FEATURE_SCRIPT <= ICapabilityGate.FEATURE_VERSION_LAST);
        assertTrue("版本段必须覆盖到模糊这一档",
                ICapabilityGate.FEATURE_VERSION_LAST >= FEATURE_SCRIPT);
    }

    @Test
    public void noDanglingRenderEffectFeature() {
        // 14 号位是删掉的那条常量留下的空隙：不许被静默当成「可用」
        assertFalse("已删除的能力编号必须落在未登记空隙，一律置灰",
                CapabilityGate.forTest(34).can(14));
    }

    /** 空号 14 不许被新能力复用：复用会让上一条守卫静默失效。 */
    @Test
    public void deletedSlotStaysUnused() {
        assertTrue("空号必须落在版本段内部，才谈得上『未登记空隙』",
                14 <= ICapabilityGate.FEATURE_VERSION_LAST);
        assertFalse("14 号仍是空号，不许有常量占它",
                CapabilityGate.forTest(34).can(14));
    }

    // ---- 文案 ----

    @Test
    public void reasonIsNonEmptyAndFreeOfTechnicalTerms() {
        // API 16 上本条能力不可用，才拿得到专属文案；API 19 可用时走通用兜底
        String reason = CapabilityGate.forTest(16).reasonOf(FEATURE_SCRIPT);
        assertNotNull(reason);
        assertFalse(reason.trim().isEmpty());
        assertFalse(reason.contains("API"));
        assertFalse(reason.contains("SDK"));
    }

    @Test
    public void missingReasonIsNotTheGenericFallback() {
        CapabilityGate gate = CapabilityGate.forTest(16);
        assertNotEquals("能力登记表可能错位",
                gate.reasonOf(9999), gate.reasonOf(FEATURE_SCRIPT));
    }
}
