package com.lykeke.launcher.radio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么要单独立一套</b>：取证文档 §9.1 把「频率单位未知」这条彻底关掉了——
 * 单位是 <b>kHz 整数</b>，FM 87500 就是 87.5 MHz、AM 531 就是 531 kHz。
 * 换算写错不会报错，只会显示一个「看着像真值」的错数（把 87500 当 MHz 显示成 87500.0）。
 * 这类错只有靠对着确切的字符串断言才拦得住。
 *
 * <p>验收要求的三条逐一对应：
 * <ol>
 *   <li>FM 87500 → "87.5"、108000 → "108.0"、AM 531 → "531"；</li>
 *   <li>步进校验：FM 87550 不合法、87500 合法；</li>
 *   <li>不合法的输入被<b>拒绝</b>并说明原因（而不是替用户对齐）。</li>
 * </ol>
 */
public class RadioFrequencyTest {

    // ---------------- 1. FM 换算（验收口径）----------------

    @Test
    public void fmConvertsToMegahertzWithOneDecimal() {
        assertEquals("87500 kHz 就是 87.5 MHz", "87.5",
                RadioFrequency.textOf(RadioBand.FM_ID, 87500));
        assertEquals("108000 kHz 就是 108.0 MHz——整数位不许丢", "108.0",
                RadioFrequency.textOf(RadioBand.FM_ID, 108000));
        assertEquals("98000 → 98.0", "98.0", RadioFrequency.textOf(RadioBand.FM_ID, 98000));
    }

    /** FM 全程 87500~108000 的每一档都要落在 "整数.十分位" 的形状上。 */
    @Test
    public void everyFmGridCellRendersAsOneDotOne() {
        for (int khz = RadioBand.FM_MIN; khz <= RadioBand.FM_MAX; khz += RadioBand.FM_STEP) {
            String text = RadioFrequency.textOf(RadioBand.FM_ID, khz);
            assertTrue("FM " + khz + " 的写法失真: " + text,
                    text.matches("\\d{2,3}\\.\\d"));
            assertEquals("换算不许改数值: " + text, khz,
                    parseBack(RadioFrequency.textOf(RadioBand.FM_ID, khz)));
        }
    }

    // ---------------- 2. AM 换算 ----------------

    @Test
    public void amStaysInKilohertzWithoutDecimals() {
        assertEquals("531", RadioFrequency.textOf(RadioBand.AM_ID, 531));
        assertEquals("999", RadioFrequency.textOf(RadioBand.AM_ID, 999));
        assertEquals("1629", RadioFrequency.textOf(RadioBand.AM_ID, 1629));
    }

    /** AM 的每一档都不许出现小数点（9 kHz 是个位数步进，小数点会误导）。 */
    @Test
    public void amNeverRendersADot() {
        for (int khz = RadioBand.AM_MIN; khz <= RadioBand.AM_MAX; khz += RadioBand.AM_STEP) {
            String text = RadioFrequency.textOf(RadioBand.AM_ID, khz);
            assertFalse("AM " + khz + " 不该带小数点: " + text, text.contains("."));
            assertEquals(text, khz, Integer.parseInt(text));
        }
    }

    // ---------------- 3. 带单位的显示 ----------------

    @Test
    public void displayAddsTheRightUnitPerBand() {
        assertEquals("87.5 MHz", RadioFrequency.displayOf(RadioBand.FM_ID, 87500));
        assertEquals("531 kHz", RadioFrequency.displayOf(RadioBand.AM_ID, 531));
    }

    /** 未知波段只给数字，不猜一个单位出来。 */
    @Test
    public void unknownBandGetsNoUnit() {
        assertEquals("12345", RadioFrequency.displayOf(7, 12345));
        assertEquals("12345", RadioFrequency.textOf(7, 12345));
    }

    /** 负数原样输出，不掩饰成 0（掩盖了就读不到「根本没读到」这个事实）。 */
    @Test
    public void negativeFrequencyIsNotMasked() {
        assertEquals("-1", RadioFrequency.textOf(RadioBand.FM_ID, -1));
        assertTrue(RadioFrequency.displayOf(RadioBand.AM_ID, -1).contains("-1"));
    }

    // ---------------- 4. 步进文案 ----------------

    @Test
    public void stepTextNamesTheRealStepPerBand() {
        assertEquals("FM 的一档是 0.1 MHz", "0.1 MHz", RadioFrequency.stepTextOf(RadioBand.FM_ID));
        assertEquals("AM 的一档是 9 kHz", "9 kHz", RadioFrequency.stepTextOf(RadioBand.AM_ID));
        assertEquals("未知波段没有步进文案", "", RadioFrequency.stepTextOf(7));
    }

    // ---------------- 5. 同一个频点两处显示必须一致 ----------------

    /**
     * 快照与站点条目用的是同一份换算。
     *
     * <p>页面上同一个频点会出现两次（顶部大读数、列表某一行），两处显示不一致时
     * 用户会怀疑是两个不同的台。
     */
    @Test
    public void snapshotAndStationAgreeOnTheSameFrequency() {
        RadioSnapshot snapshot = RadioSnapshot.of(RadioBand.FM_ID, 87500, RadioStatus.PLAYING);
        RadioStation station = RadioStation.of(87500, RadioBand.FM_ID, "", false);
        assertEquals(snapshot.frequencyText(),
                RadioFrequency.displayOf(RadioBand.FM_ID, 87500));
        assertEquals("87.5", station.frequencyText());
        assertTrue(snapshot.frequencyText().startsWith(station.frequencyText()));
    }

    // ---------------- 6. 步进校验（验收口径）----------------

    /**
     * FM 87550 不合法、87500 合法——这是本轮验收原文。
     *
     * <p>判据与服务端逐字对应：{@code freq <= max && freq >= min && freq % step == 0}。
     */
    @Test
    public void fmStepValidationRejectsOffGridAndAcceptsOnGrid() {
        assertFalse("87550 不在 100 的格上", RadioBand.isValidFrequency(RadioBand.FM_ID, 87550));
        assertTrue("87500 在格上", RadioBand.isValidFrequency(RadioBand.FM_ID, 87500));

        assertTrue(RadioBand.isValidFrequency(RadioBand.FM_ID, 87501 + 99));
        assertFalse(RadioBand.isValidFrequency(RadioBand.FM_ID, 87599));
    }

    @Test
    public void amStepValidationUsesNineKilohertz() {
        assertTrue(RadioBand.isValidFrequency(RadioBand.AM_ID, 531));
        assertTrue(RadioBand.isValidFrequency(RadioBand.AM_ID, 540));
        assertFalse("532 不是 9 的倍数", RadioBand.isValidFrequency(RadioBand.AM_ID, 532));
    }

    /** 越界优先于步进：108100 是 100 的倍数但仍然不合法。 */
    @Test
    public void outOfRangeIsRejectedEvenWhenOnGrid() {
        assertFalse(RadioBand.isValidFrequency(RadioBand.FM_ID, 108100));
        assertFalse(RadioBand.isValidFrequency(RadioBand.FM_ID, 87400));
        assertFalse("未知波段一律不合法", RadioBand.isValidFrequency(7, 98000));
    }

    // ---------------- 7. 拒绝原因 ----------------

    /** 合法输入没有原因（空串），否则界面会弹一句莫名其妙的话。 */
    @Test
    public void legalFrequencyHasNoReason() {
        assertEquals("", RadioBand.rejectReason(RadioBand.FM_ID, 98000));
        assertEquals("", RadioBand.rejectReason(RadioBand.AM_ID, 531));
    }

    @Test
    public void rejectReasonDistinguishesTheThreeFailures() {
        String offGrid = RadioBand.rejectReason(RadioBand.FM_ID, 87550);
        String tooLow = RadioBand.rejectReason(RadioBand.FM_ID, 80000);
        String tooHigh = RadioBand.rejectReason(RadioBand.FM_ID, 120000);
        String badBand = RadioBand.rejectReason(7, 98000);

        assertTrue("要说清是不在格上: " + offGrid, offGrid.contains("一档"));
        assertTrue("要说清是低于下限: " + tooLow, tooLow.contains("下限"));
        assertTrue("要说清是高于上限: " + tooHigh, tooHigh.contains("上限"));
        assertEquals("不支持的波段", badBand);

        assertFalse("三种原因不许重样", offGrid.equals(tooLow));
        assertFalse(offGrid.equals(tooHigh));
        assertFalse(tooLow.equals(tooHigh));
    }

    /** 原因里要带上具体的数字，不然用户不知道差多少。 */
    @Test
    public void rejectReasonCarriesTheRealNumbers() {
        assertTrue("越界的原因给换算后的值（用户认的就是 MHz）",
                RadioBand.rejectReason(RadioBand.FM_ID, 80000).contains("87.5"));
        assertTrue(RadioBand.rejectReason(RadioBand.FM_ID, 120000).contains("108.0"));
        assertTrue(RadioBand.rejectReason(RadioBand.AM_ID, 532).contains("9 kHz"));
        assertTrue("不在格上时给原始 kHz——FM 显示只留一位小数，87550 会被写成 87.5，"
                        + "正好是用户以为已经设好的那个值",
                RadioBand.rejectReason(RadioBand.FM_ID, 87550).contains("87550"));
    }

    // ---------------- 工具 ----------------

    /** "87.5" → 87500（反向验证换算没改数值）。 */
    private static int parseBack(String text) {
        int dot = text.indexOf('.');
        if (dot < 0) {
            return Integer.parseInt(text);
        }
        String whole = text.substring(0, dot);
        String frac = text.substring(dot + 1);
        int mhz = Integer.parseInt(whole) * 1000;
        int khz = Integer.parseInt(frac) * (1000 / pow10(frac.length()));
        return mhz + khz;
    }

    /** 10 的 n 次方（仅用于测试里的一位数解析）。 */
    private static int pow10(int n) {
        int value = 1;
        for (int i = 0; i < n; i++) {
            value *= 10;
        }
        return value;
    }
}
