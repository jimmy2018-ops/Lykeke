package com.lykeke.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>这些算术是「上下键调频」的全部正确性来源：服务只接受一个整数频率，
 * 合法区间与步进都在客户端算。算错的后果不是报错，而是<b>静默取整</b>——
 * 客户机上会看到「按了三下只跳两格」或「设了 87.55 显示 87.5」。
 *
 * <p>单位是 kHz：FM 87500 = 87.5 MHz，步进 100；AM 531 ~ 1629，步进 9。
 */
public class RadioBandTest {

    // ---------------- 1. 区间与步进 ----------------

    @Test
    public void fmRangeMatchesTheObservedValues() {
        assertEquals(0, RadioBand.FM_ID);
        assertEquals(87500, RadioBand.FM_MIN);
        assertEquals(108000, RadioBand.FM_MAX);
        assertEquals(100, RadioBand.FM_STEP);
    }

    @Test
    public void amRangeMatchesTheObservedValues() {
        assertEquals(1, RadioBand.AM_ID);
        assertEquals(531, RadioBand.AM_MIN);
        assertEquals(1629, RadioBand.AM_MAX);
        assertEquals(9, RadioBand.AM_STEP);
    }

    @Test
    public void onlyTwoBandsAreKnown() {
        assertEquals(2, RadioBand.BAND_IDS.length);
        assertTrue(RadioBand.isValidBand(RadioBand.FM_ID));
        assertTrue(RadioBand.isValidBand(RadioBand.AM_ID));
        assertFalse("2 不是已知波段", RadioBand.isValidBand(2));
        assertFalse(RadioBand.isValidBand(-1));
    }

    // ---------------- 2. 合法性判定 ----------------

    @Test
    public void fmGridAcceptsHundredsAndRejectsOthers() {
        assertTrue(RadioBand.isValidFrequency(RadioBand.FM_ID, 87500));
        assertTrue(RadioBand.isValidFrequency(RadioBand.FM_ID, 98000));
        assertTrue(RadioBand.isValidFrequency(RadioBand.FM_ID, 108000));

        assertFalse("87550 不在 100 的格上", RadioBand.isValidFrequency(RadioBand.FM_ID, 87550));
        assertFalse("低于下限", RadioBand.isValidFrequency(RadioBand.FM_ID, 87400));
        assertFalse("高于上限", RadioBand.isValidFrequency(RadioBand.FM_ID, 108100));
    }

    @Test
    public void amGridAcceptsMultiplesOfNine() {
        assertTrue(RadioBand.isValidFrequency(RadioBand.AM_ID, 531));
        assertTrue(RadioBand.isValidFrequency(RadioBand.AM_ID, 999));
        assertTrue(RadioBand.isValidFrequency(RadioBand.AM_ID, 1629));

        assertFalse("532 不是 9 的倍数", RadioBand.isValidFrequency(RadioBand.AM_ID, 532));
        assertFalse("低于下限", RadioBand.isValidFrequency(RadioBand.AM_ID, 522));
        assertFalse("高于上限", RadioBand.isValidFrequency(RadioBand.AM_ID, 1638));
    }

    /** 未知波段的频率一律不合法：拿 0 步进去除会抛 ArithmeticException。 */
    @Test
    public void unknownBandNeverHasAValidFrequency() {
        assertFalse(RadioBand.isValidFrequency(7, 98000));
        assertFalse(RadioBand.isValidFrequency(-1, 0));
        assertEquals(0, RadioBand.stepOf(7));
        assertEquals(0, RadioBand.minOf(7));
        assertEquals(0, RadioBand.maxOf(7));
    }

    // ---------------- 3. 上下调频 ----------------

    @Test
    public void stepMovesByExactlyOneGridCell() {
        assertEquals(98100, RadioBand.step(RadioBand.FM_ID, 98000, 1));
        assertEquals(97900, RadioBand.step(RadioBand.FM_ID, 98000, -1));
        assertEquals(98200, RadioBand.step(RadioBand.FM_ID, 98000, 2));
        assertEquals(540, RadioBand.step(RadioBand.AM_ID, 531, 1));
        assertEquals(1611, RadioBand.step(RadioBand.AM_ID, 1620, -1));
    }

    /**
     * 到头不绕回：FM 顶格再按上键仍停在 108000。
     *
     * <p>收音机是「频段扫描」的心智模型，绕回 87.5 会让人以为跑到了另一个台。
     */
    @Test
    public void stepClampsAtBothEdges() {
        assertEquals(RadioBand.FM_MAX, RadioBand.step(RadioBand.FM_ID, RadioBand.FM_MAX, 1));
        assertEquals(RadioBand.FM_MIN, RadioBand.step(RadioBand.FM_ID, RadioBand.FM_MIN, -1));
        assertEquals(RadioBand.AM_MAX, RadioBand.step(RadioBand.AM_ID, RadioBand.AM_MAX, 5));
        assertEquals(RadioBand.AM_MIN, RadioBand.step(RadioBand.AM_ID, RadioBand.AM_MIN, -5));
    }

    /** 步数极大也不许溢出成负数（用 long 中间量，不在 int 上加）。 */
    @Test
    public void hugeDeltaDoesNotOverflow() {
        assertEquals(RadioBand.FM_MAX, RadioBand.step(RadioBand.FM_ID, 98000, Integer.MAX_VALUE));
        assertEquals(RadioBand.FM_MIN, RadioBand.step(RadioBand.FM_ID, 98000, Integer.MIN_VALUE));
    }

    /** 未知波段原样返回，不猜一个值出来。 */
    @Test
    public void stepOnUnknownBandReturnsInputUnchanged() {
        assertEquals(12345, RadioBand.step(7, 12345, 1));
        assertEquals(87550, RadioBand.step(7, 87550, -3));
    }

    // ---------------- 4. 对齐 ----------------

    @Test
    public void alignRoundsDownToTheGrid() {
        assertEquals(87500, RadioBand.alignToGrid(RadioBand.FM_ID, 87550));
        assertEquals(87500, RadioBand.alignToGrid(RadioBand.FM_ID, 87599));
        assertEquals(87500, RadioBand.alignToGrid(RadioBand.FM_ID, 87500));
        assertEquals(531, RadioBand.alignToGrid(RadioBand.AM_ID, 535));
    }

    @Test
    public void alignClampsThenRounds() {
        assertEquals(RadioBand.FM_MIN, RadioBand.alignToGrid(RadioBand.FM_ID, 1));
        assertEquals(RadioBand.FM_MAX, RadioBand.alignToGrid(RadioBand.FM_ID, 999999));
    }

    /** 对齐结果自身必须是合法频率——这是「对齐」这个词的唯一检验。 */
    @Test
    public void alignedValuesAreAlwaysLegal() {
        int[] samples = {1, 87499, 87501, 88000, 98000, 107999, 108001, 999999};
        for (int sample : samples) {
            int aligned = RadioBand.alignToGrid(RadioBand.FM_ID, sample);
            assertTrue("对齐后仍非法: " + sample + " -> " + aligned,
                    RadioBand.isValidFrequency(RadioBand.FM_ID, aligned));
        }
    }

    @Test
    public void defaultLandingIsTheBandMinimum() {
        assertEquals(RadioBand.FM_MIN, RadioBand.defaultOf(RadioBand.FM_ID));
        assertEquals(RadioBand.AM_MIN, RadioBand.defaultOf(RadioBand.AM_ID));
    }

    @Test
    public void bandNamesAreHumanReadableAndNotEmpty() {
        assertEquals("FM", RadioBand.nameOf(RadioBand.FM_ID));
        assertEquals("AM", RadioBand.nameOf(RadioBand.AM_ID));
        String unknown = RadioBand.nameOf(9);
        assertNotNull(unknown);
        assertFalse("未知波段也要有名字，不许返回 null 或空串", unknown.trim().isEmpty());
        assertNotEquals("未知波段不许显示成 FM", "FM", unknown);
    }
}
