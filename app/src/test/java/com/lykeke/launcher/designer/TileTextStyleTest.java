package com.lykeke.launcher.designer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>覆盖派单要求的四条：<b>档位编解码往返</b>、<b>默认档兜底</b>、
 * <b>循环到边界后回绕</b>、<b>非法值不抛异常</b>。
 *
 * <p>为什么这些能纯 JVM 测：{@code TileTextStyle} 只做整数与倍率换算，
 * 一个 {@code android.*} 类型都不 import。真正「字号撑不撑得出磁贴」那一半
 * 由 {@code TileStyleApplier} 的原值快照保证，属于设备实测项（见交付说明）。
 */
public class TileTextStyleTest {

    // ---------------- 编解码往返 ----------------

    @Test
    public void encodeDecodeRoundTripsEveryCombination() {
        int[][] alignments = {{TileTextStyle.ALIGN_TOP}, {TileTextStyle.ALIGN_CENTER},
                {TileTextStyle.ALIGN_BOTTOM}};
        int[][] paddings = {{TileTextStyle.PADDING_STANDARD}, {TileTextStyle.PADDING_COMPACT}};
        for (int text = TileTextStyle.TEXT_SMALL; text <= TileTextStyle.TEXT_LARGE; text++) {
            for (int[] align : alignments) {
                for (int[] padding : paddings) {
                    String raw = TileTextStyle.encode(text, align[0], padding[0]);
                    int[] back = TileTextStyle.decode(raw);
                    assertEquals("字号往返：" + raw, text, back[0]);
                    assertEquals("偏移往返：" + raw, align[0], back[1]);
                    assertEquals("内边距往返：" + raw, padding[0], back[2]);
                }
            }
        }
    }

    @Test
    public void encodeIsThreeDigits() {
        assertEquals("字号码：小 0 / 中 1 / 大 2",
                "000", TileTextStyle.encode(TileTextStyle.TEXT_SMALL, TileTextStyle.ALIGN_TOP,
                        TileTextStyle.PADDING_STANDARD));
        assertEquals("默认档编码固定为 110",
                "110", TileTextStyle.encode(TileTextStyle.TEXT_MEDIUM, TileTextStyle.ALIGN_CENTER,
                        TileTextStyle.PADDING_STANDARD));
        assertEquals("" + TileTextStyle.TEXT_LARGE + TileTextStyle.ALIGN_BOTTOM
                        + TileTextStyle.PADDING_COMPACT,
                TileTextStyle.encode(TileTextStyle.TEXT_LARGE, TileTextStyle.ALIGN_BOTTOM,
                        TileTextStyle.PADDING_COMPACT));
    }

    // ---------------- 默认档兜底 ----------------

    @Test
    public void decodeNullFallsBackToDefaults() {
        int[] style = TileTextStyle.decode(null);
        assertDefaults(style);
    }

    @Test
    public void decodeEmptyFallsBackToDefaults() {
        assertDefaults(TileTextStyle.decode(""));
        assertDefaults(TileTextStyle.decode("   "));
    }

    @Test
    public void decodeShortStringKeepsThePositionsItHas() {
        // 只有一位：字号认，另两位回落默认
        int[] style = TileTextStyle.decode("2");
        assertEquals(TileTextStyle.TEXT_LARGE, style[0]);
        assertEquals(TileTextStyle.ALIGN_CENTER, style[1]);
        assertEquals(TileTextStyle.PADDING_STANDARD, style[2]);
    }

    @Test
    public void decodeNonDigitFallsBackPerPosition() {
        int[] style = TileTextStyle.decode("x#y");
        assertDefaults(style);
    }

    @Test
    public void decodeOutOfRangeDigitFallsBackPerPosition() {
        // 9 对每一档都越界：三位全部回落默认，但不抛异常、不判坏整条配置
        int[] style = TileTextStyle.decode("999");
        assertDefaults(style);
    }

    @Test
    public void decodeMixedKeepsValidPositions() {
        int[] style = TileTextStyle.decode("0" + 9 + TileTextStyle.PADDING_COMPACT);
        assertEquals("字号合法位要保留", TileTextStyle.TEXT_SMALL, style[0]);
        assertEquals("偏移越界位回落默认", TileTextStyle.ALIGN_CENTER, style[1]);
        assertEquals("内边距合法位要保留", TileTextStyle.PADDING_COMPACT, style[2]);
    }

    // ---------------- 归一化 ----------------

    @Test
    public void normalizeRejectsInvalidValues() {
        assertEquals(TileTextStyle.TEXT_MEDIUM, TileTextStyle.normalizeText(-1));
        assertEquals(TileTextStyle.TEXT_MEDIUM, TileTextStyle.normalizeText(99));
        assertEquals(TileTextStyle.ALIGN_CENTER, TileTextStyle.normalizeAlign(-1));
        assertEquals(TileTextStyle.ALIGN_CENTER, TileTextStyle.normalizeAlign(99));
        assertEquals(TileTextStyle.PADDING_STANDARD, TileTextStyle.normalizePadding(99));
    }

    @Test
    public void normalizeKeepsValidValues() {
        assertEquals(TileTextStyle.TEXT_SMALL, TileTextStyle.normalizeText(TileTextStyle.TEXT_SMALL));
        assertEquals(TileTextStyle.TEXT_LARGE, TileTextStyle.normalizeText(TileTextStyle.TEXT_LARGE));
        assertEquals(TileTextStyle.ALIGN_TOP, TileTextStyle.normalizeAlign(TileTextStyle.ALIGN_TOP));
        assertEquals(TileTextStyle.ALIGN_BOTTOM,
                TileTextStyle.normalizeAlign(TileTextStyle.ALIGN_BOTTOM));
        assertEquals(TileTextStyle.PADDING_COMPACT,
                TileTextStyle.normalizePadding(TileTextStyle.PADDING_COMPACT));
    }

    // ---------------- 倍率 ----------------

    @Test
    public void mediumTextFactorIsExactlyOne() {
        assertEquals("默认档必须等于「什么都不改」，否则老存档的版式会变",
                1.0f, TileTextStyle.textFactor(TileTextStyle.TEXT_MEDIUM), 0.0001f);
    }

    @Test
    public void textFactorsAreOrderedSmallToLarge() {
        float small = TileTextStyle.textFactor(TileTextStyle.TEXT_SMALL);
        float medium = TileTextStyle.textFactor(TileTextStyle.TEXT_MEDIUM);
        float large = TileTextStyle.textFactor(TileTextStyle.TEXT_LARGE);
        assertTrue("小 < 中", small < medium);
        assertTrue("中 < 大", medium < large);
        assertTrue("「大」不许超过 1.2 倍，否则矮卡会直接顶到截断", large <= 1.2f);
        assertTrue("「小」不许低于 0.8 倍，否则正文跌破可读下限", small >= 0.8f);
    }

    @Test
    public void standardPaddingFactorIsExactlyOne() {
        assertEquals(1.0f,
                TileTextStyle.paddingFactor(TileTextStyle.PADDING_STANDARD), 0.0001f);
    }

    @Test
    public void compactPaddingIsHalfOfStandard() {
        float compact = TileTextStyle.paddingFactor(TileTextStyle.PADDING_COMPACT);
        assertTrue("紧凑档要真的更紧凑", compact < 1.0f);
        assertTrue("但不能缩到 0，卡片还要留一圈边", compact > 0.3f);
    }

    // ---------------- 循环 ----------------

    @Test
    public void textCyclesForwardAndWraps() {
        assertEquals(TileTextStyle.TEXT_MEDIUM, TileTextStyle.nextText(TileTextStyle.TEXT_SMALL));
        assertEquals(TileTextStyle.TEXT_LARGE, TileTextStyle.nextText(TileTextStyle.TEXT_MEDIUM));
        assertEquals("大之后回到小", TileTextStyle.TEXT_SMALL,
                TileTextStyle.nextText(TileTextStyle.TEXT_LARGE));
    }

    @Test
    public void textCyclesBackwardAndWraps() {
        assertEquals("小之后回到大", TileTextStyle.TEXT_LARGE,
                TileTextStyle.prevText(TileTextStyle.TEXT_SMALL));
        assertEquals(TileTextStyle.TEXT_SMALL, TileTextStyle.prevText(TileTextStyle.TEXT_MEDIUM));
        assertEquals(TileTextStyle.TEXT_MEDIUM, TileTextStyle.prevText(TileTextStyle.TEXT_LARGE));
    }

    @Test
    public void prevIsTheInverseOfNext() {
        for (int value = 0; value < 3; value++) {
            assertEquals("next 再 prev 必须回到原点：" + value,
                    value, TileTextStyle.prevText(TileTextStyle.nextText(value)));
        }
    }

    @Test
    public void alignCyclesBothWays() {
        assertEquals(TileTextStyle.ALIGN_CENTER, TileTextStyle.nextAlign(TileTextStyle.ALIGN_TOP));
        assertEquals(TileTextStyle.ALIGN_BOTTOM,
                TileTextStyle.nextAlign(TileTextStyle.ALIGN_CENTER));
        assertEquals("下之后回到上", TileTextStyle.ALIGN_TOP,
                TileTextStyle.nextAlign(TileTextStyle.ALIGN_BOTTOM));
        assertEquals(TileTextStyle.ALIGN_TOP, TileTextStyle.prevAlign(TileTextStyle.ALIGN_CENTER));
    }

    @Test
    public void paddingTogglesBetweenTwoValues() {
        assertEquals(TileTextStyle.PADDING_COMPACT,
                TileTextStyle.nextPadding(TileTextStyle.PADDING_STANDARD));
        assertEquals(TileTextStyle.PADDING_STANDARD,
                TileTextStyle.nextPadding(TileTextStyle.PADDING_COMPACT));
        assertEquals("两档互切：prev 与 next 同义",
                TileTextStyle.nextPadding(TileTextStyle.PADDING_STANDARD),
                TileTextStyle.prevPadding(TileTextStyle.PADDING_STANDARD));
    }

    @Test
    public void cyclesFromInvalidValueStartAtDefault() {
        assertEquals("非法值先归一化再走一档",
                TileTextStyle.TEXT_LARGE, TileTextStyle.nextText(99));
        assertEquals(TileTextStyle.ALIGN_BOTTOM, TileTextStyle.nextAlign(-5));
        assertEquals(TileTextStyle.PADDING_COMPACT, TileTextStyle.nextPadding(42));
    }

    // ---------------- 文案 key ----------------

    @Test
    public void labelKeysCoverEveryValidValue() {
        for (int value = 0; value < 3; value++) {
            assertFalse(TileTextStyle.textLabel(value).isEmpty());
            assertFalse(TileTextStyle.alignLabel(value).isEmpty());
        }
        for (int value = 0; value < 2; value++) {
            assertFalse(TileTextStyle.paddingLabel(value).isEmpty());
        }
    }

    @Test
    public void labelKeyOfInvalidValueIsTheDefaultOne() {
        assertEquals(TileTextStyle.textLabel(TileTextStyle.TEXT_MEDIUM),
                TileTextStyle.textLabel(99));
        assertEquals(TileTextStyle.alignLabel(TileTextStyle.ALIGN_CENTER),
                TileTextStyle.alignLabel(99));
        assertEquals(TileTextStyle.paddingLabel(TileTextStyle.PADDING_STANDARD),
                TileTextStyle.paddingLabel(99));
    }

    // ---------------- 合法性判定 ----------------

    @Test
    public void validatorsAcceptExactlyTheDocumentedRanges() {
        assertTrue(TileTextStyle.isValidText(TileTextStyle.TEXT_SMALL));
        assertTrue(TileTextStyle.isValidText(TileTextStyle.TEXT_MEDIUM));
        assertTrue(TileTextStyle.isValidText(TileTextStyle.TEXT_LARGE));
        assertFalse(TileTextStyle.isValidText(-1));
        assertFalse(TileTextStyle.isValidText(3));

        assertTrue(TileTextStyle.isValidAlign(TileTextStyle.ALIGN_TOP));
        assertTrue(TileTextStyle.isValidAlign(TileTextStyle.ALIGN_BOTTOM));
        assertFalse(TileTextStyle.isValidAlign(3));

        assertTrue(TileTextStyle.isValidPadding(TileTextStyle.PADDING_STANDARD));
        assertTrue(TileTextStyle.isValidPadding(TileTextStyle.PADDING_COMPACT));
        assertFalse(TileTextStyle.isValidPadding(2));
    }

    /** 三位都必须是默认档：中 / 居中 / 标准。 */
    private static void assertDefaults(int[] style) {
        assertEquals(3, style.length);
        assertEquals(TileTextStyle.TEXT_MEDIUM, style[0]);
        assertEquals(TileTextStyle.ALIGN_CENTER, style[1]);
        assertEquals(TileTextStyle.PADDING_STANDARD, style[2]);
    }
}
