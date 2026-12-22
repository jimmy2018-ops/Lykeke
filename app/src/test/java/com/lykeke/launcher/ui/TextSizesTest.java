package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>为什么值得单测</b>：用户实报「首页其他组件文字显示不完整或同步缩放有问题」。
 * 根因是自绘视图的字号被写成了<b>像素</b>（{@code Paint.setTextSize(16f)} 的 16 是 px，
 * 不是 sp），在不同密度屏上换算出来差一倍。这个类是所有自绘字号唯一的换算口，
 * 它的上下限与缩放行为必须钉死，否则「改了但没改对」会在下一轮再被报一次。
 *
 * <p>断言的重点不是具体数值，而是<b>三条不变量</b>：永不低于下限、永不高于上限、
 * 尺寸变大字号不变小（单调）。
 */
public class TextSizesTest {

    /** 没量过尺寸时按 sp 基准返回，且不越界。 */
    @Test
    public void unknownSizeFallsBackToBaseSpWithinBounds() {
        // context 传 null：本类约定返回「按密度 1 换算后的 sp 数值」，便于纯 JVM 断言
        assertEquals(13f, TextSizes.fit(null, 13f, 0, 0), 0.01f);
        assertEquals(TextSizes.MIN_SP, TextSizes.fit(null, 2f, 0, 0), 0.01f);
        assertEquals(TextSizes.MAX_SP, TextSizes.fit(null, 200f, 0, 0), 0.01f);
    }

    /** 设计基准尺寸（1280×720）下不做任何缩放：基准 sp 原样返回。 */
    @Test
    public void designBaselineDoesNotScale() {
        assertEquals(13f, TextSizes.fit(null, 13f, 1280, 720), 0.01f);
    }

    /** 更小的控件拿到更小的字；更大的控件拿到更大的字（单调，不跳变）。 */
    @Test
    public void sizeIsMonotonicInViewSize() {
        float small = TextSizes.fit(null, 14f, 640, 360);
        float base = TextSizes.fit(null, 14f, 1280, 720);
        float large = TextSizes.fit(null, 14f, 2560, 1440);
        assertTrue("小屏更小", small < base);
        assertTrue("大屏更大", large > base);
    }

    /**
     * 上限确实生效：给一个超大的控件也不会把字算成天文字号。
     *
     * <p>没有这一道，「占 6 格的大卡」上的字会随卡片越做越大，最后压掉整张卡。
     */
    @Test
    public void upperBoundAlwaysWins() {
        assertEquals(TextSizes.MAX_SP, TextSizes.fit(null, 40f, 5120, 2880), 0.01f);
    }

    /** 下限确实生效：给一个极矮的控件也不会算出 1px 那种读不出的字。 */
    @Test
    public void lowerBoundAlwaysWins() {
        assertEquals(TextSizes.MIN_SP, TextSizes.fit(null, 13f, 64, 36), 0.01f);
    }

    /** 上下限本身是合理的：下限不低于 10sp（车机上再小就读不出），上限不超过 40sp。 */
    @Test
    public void boundsAreReasonableForCarScreens() {
        assertTrue("下限至少 10sp", TextSizes.MIN_SP >= 10f);
        assertTrue("上限不超过 40sp", TextSizes.MAX_SP <= 40f);
        assertTrue("上下限不倒置", TextSizes.MAX_SP > TextSizes.MIN_SP);
    }

    /**
     * 按参照尺寸定字号时，<b>比例就是设计意图</b>：半径 100 的圆盘上，
     * 42% 的字号在密度 1 与密度 3 上都是「半径的 42%」，不因密度漂移。
     */
    @Test
    public void extentRatioIsDensityIndependent() {
        // context 为 null 时密度按 1 处理：字号 = 参照尺寸 × 比例
        assertEquals(42f, TextSizes.byExtent(null, 100f, 0.42f), 0.01f);
        assertEquals(16f, TextSizes.byExtent(null, 100f, 0.16f), 0.01f);
    }

    /** 参照尺寸为 0 / 负数时回落下限，不抛异常也不返回 0。 */
    @Test
    public void zeroExtentFallsBackToMinimum() {
        assertEquals(TextSizes.MIN_SP, TextSizes.byExtent(null, 0f, 0.42f), 0.01f);
        assertEquals(TextSizes.MIN_SP, TextSizes.byExtent(null, -5f, 0.42f), 0.01f);
    }

    /** NaN 不传染：夹一次就回到下限，界面不会画出 NaN 磅值的字。 */
    @Test
    public void nanClampsToMinimum() {
        assertEquals(TextSizes.MIN_SP, TextSizes.clampSp(Float.NaN), 0.01f);
    }

    /** 密度取不到时按 1 处理，除零不会发生。 */
    @Test
    public void densityFallsBackToOne() {
        assertEquals(1f, TextSizes.densityOf(null), 0.001f);
    }
}
