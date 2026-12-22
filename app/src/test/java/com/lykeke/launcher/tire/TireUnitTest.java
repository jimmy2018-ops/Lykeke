package com.lykeke.launcher.tire;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.desktop.CardStateMapper;

import org.junit.Test;

/**
 *
 * <p><b>守三件事</b>：
 * <ol>
 *   <li><b>换算必须是纯函数且数值对</b>：1 bar = 14.5038 psi = 100 kPa。
 *       三个单位来回换一圈必须回到原点（容差内），否则界面上换个单位数字就漂了。</li>
 *   <li><b>只复用一处常量</b>：{@link CardStateMapper#PSI_PER_BAR} 早就存在，
 *       本轮的 {@code TireSettings} 与 {@code TireHost} 都不许另写一份 14.5038。</li>
 *   <li><b>单位循环不丢档</b>：bar → psi → kPa → bar，三档循环回到原处。</li>
 * </ol>
 *
 * <p><b>为什么不测落盘</b>：落盘走 {@code StorageRepository}（要 {@code SharedPreferences}），
 * 那部分由 {@code TireSettingsUnitTest} 用内存实现另测。本类只钉纯函数。
 */
public class TireUnitTest {

    /** psi 换算的容差：float 单精度下 14.5038 的往返误差在这个量级。 */
    private static final float EPS = 0.001f;

    // ---------------- 1. 换算数值 ----------------

    /** 1 bar 换到 psi 必须是 14.5038（派单给定的定义值）。 */
    @Test
    public void oneBarIsFourteenPointFiveZeroThreeEightPsi() {
        assertEquals(14.5038f, CardStateMapper.convertBarTo(1f, CardStateMapper.UNIT_PSI), EPS);
    }

    /** 1 bar 换到 kPa 必须是 100。 */
    @Test
    public void oneBarIsHundredKPa() {
        assertEquals(100f, CardStateMapper.convertBarTo(1f, CardStateMapper.UNIT_KPA), EPS);
    }

    /** bar → bar 原样，一个字节都不动。 */
    @Test
    public void barToBarIsIdentity() {
        assertEquals(2.5f, CardStateMapper.convertBarTo(2.5f, CardStateMapper.UNIT_BAR), 0f);
    }

    /** 典型胎压 2.5 bar 的三个单位读数：2.5 / 36.3 / 250。 */
    @Test
    public void typicalPressureReadsCorrectlyInAllThreeUnits() {
        assertEquals(2.5f, CardStateMapper.convertBarTo(2.5f, CardStateMapper.UNIT_BAR), EPS);
        assertEquals(36.2595f, CardStateMapper.convertBarTo(2.5f, CardStateMapper.UNIT_PSI), 0.01f);
        assertEquals(250f, CardStateMapper.convertBarTo(2.5f, CardStateMapper.UNIT_KPA), EPS);
    }

    /** 反向换算也要对：14.5038 psi 必须回到 1 bar。 */
    @Test
    public void psiConvertsBackToBar() {
        assertEquals(1f, CardStateMapper.convertToBar(14.5038f, CardStateMapper.UNIT_PSI), EPS);
        assertEquals(1f, CardStateMapper.convertToBar(100f, CardStateMapper.UNIT_KPA), EPS);
    }

    /**
     * 三档来回换一圈必须回到原点。
     *
     * <p>这是「换个单位数字会不会漂」的直接检验：只要有一处常量写错或用了整数除法，
     * 这条在容差内就对不上。
     */
    @Test
    public void roundTripThroughEveryUnitReturnsToTheStart() {
        float[] samples = {1.8f, 2.0f, 2.5f, 2.8f, 3.0f};
        int[] units = {CardStateMapper.UNIT_BAR, CardStateMapper.UNIT_PSI, CardStateMapper.UNIT_KPA};
        for (float sample : samples) {
            for (int unit : units) {
                float there = CardStateMapper.convertBarTo(sample, unit);
                float back = CardStateMapper.convertToBar(there, unit);
                assertEquals("单位 " + unit + " 的往返漂了 " + sample, sample, back, 0.0001f);
            }
        }
    }

    /** 两个非 bar 单位之间直接换：1 psi ≈ 6.8948 kPa。 */
    @Test
    public void psiAndKPaConvertDirectly() {
        float kpa = CardStateMapper.convertPressure(1f, CardStateMapper.UNIT_PSI,
                CardStateMapper.UNIT_KPA);
        assertEquals(6.8948f, kpa, 0.001f);
    }

    // ---------------- 2. 非法入参不编造 ----------------

    /** 非法单位原样返回，不抛异常、不改值。 */
    @Test
    public void invalidUnitLeavesTheValueAlone() {
        assertEquals(2.5f, CardStateMapper.convertBarTo(2.5f, 99), 0f);
        assertEquals(2.5f, CardStateMapper.convertToBar(2.5f, -1), 0f);
        assertEquals(2.5f, CardStateMapper.convertPressure(2.5f, 99, 1), 0f);
    }

    /** 三个单位的标签各不相同，且都不是占位符。 */
    @Test
    public void everyUnitHasItsOwnLabel() {
        String bar = CardStateMapper.unitLabel(CardStateMapper.UNIT_BAR);
        String psi = CardStateMapper.unitLabel(CardStateMapper.UNIT_PSI);
        String kpa = CardStateMapper.unitLabel(CardStateMapper.UNIT_KPA);
        assertEquals("bar", bar);
        assertEquals("psi", psi);
        assertEquals("kPa", kpa);
        assertFalse(bar.equals(psi));
        assertFalse(psi.equals(kpa));
        assertFalse(bar.equals(kpa));
    }

    // ---------------- 3. 单位循环 ----------------

    /** bar → psi → kPa → bar，三档循环回到原处。 */
    @Test
    public void unitCycleWrapsAroundAfterThreeSteps() {
        int bar = CardStateMapper.UNIT_BAR;
        int psi = CardStateMapper.UNIT_PSI;
        int kpa = CardStateMapper.UNIT_KPA;

        assertEquals(psi, TireUnitOrder.nextUnit(bar));
        assertEquals(kpa, TireUnitOrder.nextUnit(psi));
        assertEquals("第三档必须回到 bar，否则方向键按三下回不到原处", bar,
                TireUnitOrder.nextUnit(kpa));
    }

    /** 非法当前单位一律回到出厂档 bar，不留在非法值上。 */
    @Test
    public void illegalUnitFallsBackToBar() {
        assertEquals(CardStateMapper.UNIT_BAR, TireUnitOrder.nextUnit(99));
        assertEquals(CardStateMapper.UNIT_BAR, TireUnitOrder.nextUnit(-1));
    }

    /** 三档走一圈恰好三次，不漏也不重复。 */
    @Test
    public void oneFullCycleTouchesExactlyThreeDistinctUnits() {
        boolean[] seen = new boolean[3];
        int unit = CardStateMapper.UNIT_BAR;
        for (int i = 0; i < 3; i++) {
            unit = TireUnitOrder.nextUnit(unit);
            assertTrue("循环里出现了非法单位 " + unit, CardStateMapper.isValidUnit(unit));
            seen[unit] = true;
        }
        for (int i = 0; i < seen.length; i++) {
            assertTrue("第 " + i + " 档没被走到", seen[i]);
        }
    }
}
