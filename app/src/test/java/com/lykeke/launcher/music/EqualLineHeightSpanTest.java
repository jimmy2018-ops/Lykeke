package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Paint;

import org.junit.Test;

/**
 * 等行高 Span 单测（纯 JVM）。
 *
 * <p>{@link Paint.FontMetricsInt} 是纯数据类，在 JVM 上可以 new 出来随便填；
 * {@code chooseHeight} 也只碰这五个字段，所以整条计算路径无需 Android 运行时即可验证。
 */
public class EqualLineHeightSpanTest {

    /** 造一份「原始行高 = descent - ascent」的字体度量。 */
    private static Paint.FontMetricsInt metrics(int ascent, int descent) {
        Paint.FontMetricsInt fm = new Paint.FontMetricsInt();
        fm.ascent = ascent;
        fm.descent = descent;
        fm.top = ascent - 3;
        fm.bottom = descent + 3;
        return fm;
    }

    private static int height(Paint.FontMetricsInt fm) {
        return fm.descent - fm.ascent;
    }

    @Test
    public void nonPositiveHeightLeavesMetricsUntouched() {
        for (int px : new int[]{0, -1, -100}) {
            Paint.FontMetricsInt fm = metrics(-30, 10);
            new EqualLineHeightSpan(px).chooseHeight("行", 0, 1, 0, 0, fm);
            assertEquals("ascent 不能被改", -30, fm.ascent);
            assertEquals("descent 不能被改", 10, fm.descent);
            assertEquals("top 不能被改", -33, fm.top);
            assertEquals("bottom 不能被改", 13, fm.bottom);
        }
    }

    @Test
    public void tallerTargetExpandsToRequestedHeight() {
        Paint.FontMetricsInt fm = metrics(-30, 10);
        new EqualLineHeightSpan(60).chooseHeight("行", 0, 1, 0, 0, fm);
        assertEquals("行高应等于要求值", 60, height(fm));
        assertTrue("仍应包住基线", fm.ascent < 0 && fm.descent > 0);
    }

    @Test
    public void shorterTargetKeepsOriginalHeight() {
        Paint.FontMetricsInt fm = metrics(-30, 10);
        new EqualLineHeightSpan(20).chooseHeight("行", 0, 1, 0, 0, fm);
        assertEquals("只撑不压，压扁会裁字", 40, height(fm));
        assertEquals(-30, fm.ascent);
        assertEquals(10, fm.descent);
    }

    @Test
    public void topAndBottomNeverMoved() {
        Paint.FontMetricsInt fm = metrics(-30, 10);
        new EqualLineHeightSpan(75).chooseHeight("行", 0, 1, 0, 0, fm);
        assertEquals("top 是字体外框，动了会裁掉上伸部", -33, fm.top);
        assertEquals("bottom 同理", 13, fm.bottom);
        assertEquals(75, height(fm));
    }

    @Test
    public void oddDeltaKeepsEveryPixel() {
        // 原高 40，目标 61 → delta 21（奇数）：上方 -30-10=-40，下方 10+11=21
        Paint.FontMetricsInt fm = metrics(-30, 10);
        new EqualLineHeightSpan(61).chooseHeight("行", 0, 1, 0, 0, fm);
        assertEquals("奇数差额不能丢像素", 61, height(fm));
        assertEquals("多出的 1 像素给下方", -40, fm.ascent);
        assertEquals(21, fm.descent);
    }

    @Test
    public void nullMetricsIgnored() {
        // 防御分支：系统理论上不会传 null，但 Span 挂在任意文本上都该安全
        new EqualLineHeightSpan(60).chooseHeight("行", 0, 1, 0, 0, null);
    }

    @Test
    public void heightGetterReportsConfiguredValue() {
        assertEquals(48, new EqualLineHeightSpan(48).getHeightPx());
        assertEquals(0, new EqualLineHeightSpan(0).getHeightPx());
    }
}
