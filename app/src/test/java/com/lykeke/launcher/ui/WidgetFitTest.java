package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <hr>
 * <p><b>它钉住的是界面规范 §8.10.3「小部件不拉伸规则（硬规则）」</b>：
 * 第三方小部件只允许两种摆法——<b>按自然尺寸原样摆</b>，
 * 或者<b>放不下时等比缩小</b>；<b>横向与纵向各拉一次是禁止项</b>。
 *
 * <p><b>为什么是纯函数单测</b>：这一轮改的是<b>摆法</b>，
 * 「不许拉伸」「不许放大」在 JVM 里没有 View，断言不了；
 * 这里钉住算法本身，两个方向（桌面磁贴 / 浮窗）都走这一个出口。
 */
public class WidgetFitTest {

    /**
     * 小部件比台面小：<b>按自然尺寸原样摆</b>，不许放大。
     *
     * 用户当面说「很难看」的一半。
     */
    @Test
    public void widgetSmallerThanStageKeepsItsNaturalSize() {
        int[] fitted = WidgetFit.fitInside(200, 100, 400, 300);

        assertEquals("小部件不许被放大", 200, fitted[0]);
        assertEquals("小部件不许被放大", 100, fitted[1]);
    }

    /**
     * 小部件比台面大：<b>等比缩小</b>，宽高比例保持不变。
     *
     * <p>这是「不许拉伸」的核心：缩小是等比的，两个方向的缩放系数必须一致。
     */
    @Test
    public void widgetLargerThanStageIsScaledDownProportionally() {
        int[] fitted = WidgetFit.fitInside(400, 200, 200, 300);

        assertEquals("宽应缩到可用宽", 200, fitted[0]);
        assertEquals("高应按同一比例缩", 100, fitted[1]);
    }

    /** 只在一侧超限时，仍按等比缩（取两个方向的较小缩放比）。 */
    @Test
    public void oneSideOverflowStillScalesProportionally() {
        int[] fitted = WidgetFit.fitInside(400, 100, 200, 300);

        assertEquals("宽被夹到可用宽", 200, fitted[0]);
        assertEquals("高按同一比例缩", 50, fitted[1]);
    }

    /**
     * 缩放后宽高比必须与自然尺寸一致（等比的严格判据）。
     *
     * <p><b>为什么要有这条</b>：上面几条钉的是具体数字，
     * 这一条钉的是<b>性质</b>——无论什么输入，输出都必须是自然尺寸的等比形。
     * 只要横向与纵向用了不同的系数，这条就红。
     */
    @Test
    public void scaledResultKeepsTheNaturalAspectRatio() {
        int[] natural = new int[]{335, 207};
        int[] fitted = WidgetFit.fitInside(natural[0], natural[1], 300, 400);

        double naturalRatio = natural[0] / (double) natural[1];
        double fittedRatio = fitted[0] / (double) fitted[1];
        assertEquals("等比缩放后宽高比必须不变", naturalRatio, fittedRatio, 0.01);
    }

    /** 不知道自然尺寸（0）时原样返回，不许自己编一个尺寸。 */
    @Test
    public void unknownNaturalSizeIsPassedThrough() {
        int[] fitted = WidgetFit.fitInside(0, 0, 400, 300);

        assertEquals(0, fitted[0]);
        assertEquals(0, fitted[1]);
    }

    /** 还没量出可用空间时不缩（量出来再说）。 */
    @Test
    public void unknownAvailableSizeDoesNotScale() {
        int[] fitted = WidgetFit.fitInside(400, 200, 0, 0);

        assertEquals(400, fitted[0]);
        assertEquals(200, fitted[1]);
    }

    /** 缩放后至少 1px，不许出现 0 宽的视图。 */
    @Test
    public void scaledSizeNeverCollapsesToZero() {
        int[] fitted = WidgetFit.fitInside(4000, 4000, 10, 10);

        assertTrue("宽至少 1px", fitted[0] >= 1);
        assertTrue("高至少 1px", fitted[1] >= 1);
    }

    /**
     * 真实量级复核（本机 DeskClock 数字时钟）。
     *
     * <p><b>为什么要有这条</b>：上面的用例是构造出来的数，
     * 这一条用的是<b>设备上真实量到的</b>自然尺寸与台面尺寸
     * 160dpi 下即 335×207px；框架自动内边距 左12/上4/右12/下20 px）。
     *
     * 内边距是额外的，提供方拿到的是扣掉它之后的盒子。
     * 所以外框是 359×231px，再夹进台面 332×422：
     * 宽被夹到 332，高按同一比例缩到 214（不再是 422px 的拉伸）。
     */
    @Test
    public void deskClockNaturalSizeFitsTheRealDesktopStage() {
        int[] content = new int[]{335, 207};
        int[] frame = WidgetFit.frameAround(content[0], content[1], 12, 4, 12, 20);
        int[] stage = new int[]{332, 422};
        int[] fitted = WidgetFit.fitInside(frame[0], frame[1], stage[0], stage[1]);

        assertEquals("外框宽 = 内容宽 + 左右内边距", 359, frame[0]);
        assertEquals("外框高 = 内容高 + 上下内边距", 231, frame[1]);
        assertEquals("宽被夹到台面宽", stage[0], fitted[0]);
        assertEquals("高按同一比例缩（约 214px，不许是 422px 的拉伸）", 214, fitted[1]);
        assertTrue("高绝不该被拉到台面高", fitted[1] < stage[1]);
    }

    /**
     * 外框 = 内容 + 框架自动内边距。
     *
     * <p><b>为什么这条不能少</b>：{@code minWidth/minHeight} 描述的是提供方
     * <b>内容</b>该占多大，而框架给宿主视图加的那圈内边距是<b>额外</b>的。
     * 外框若直接按自然尺寸给，提供方就被少给了 {@code paddingTop + paddingBottom}
     * 的高度——它自己的图标会被裁掉（本轮真机复现：Settings 小部件图标只剩上半截）。
     */
    @Test
    public void frameAroundAddsTheFrameworkPadding() {
        int[] frame = WidgetFit.frameAround(325, 50, 12, 4, 12, 20);

        assertEquals("外框宽 = 内容宽 + 左 + 右", 349, frame[0]);
        assertEquals("外框高 = 内容高 + 上 + 下", 74, frame[1]);
    }

    /**
     * 补回内边距之后，提供方实得的盒子<b>正好</b>是它声明的内容尺寸。
     *
     * <p>这是本轮那处裁切的判据：补之前提供方实得 26dp 高（要 44dp，裁 18dp），
     * 补之后实得 50dp（≥44dp，图标完整）。
     */
    @Test
    public void providerGetsBackExactlyTheSizeItDeclared() {
        int[] content = new int[]{325, 50};        // Settings 声明的内容尺寸
        int[] frame = WidgetFit.frameAround(content[0], content[1], 12, 4, 12, 20);
        int[] providerBox = new int[]{frame[0] - 12 - 12, frame[1] - 4 - 20};

        assertEquals("提供方实得宽 = 它声明的宽", content[0], providerBox[0]);
        assertEquals("提供方实得高 = 它声明的高", content[1], providerBox[1]);
        assertTrue("图标 32dp + 上内边距 12dp 必须放得下", providerBox[1] >= 44);
    }

    /** 不知道内容尺寸时不许自己编一个外框。 */
    @Test
    public void unknownContentSizeIsPassedThrough() {
        int[] frame = WidgetFit.frameAround(0, 0, 12, 4, 12, 20);

        assertEquals(0, frame[0]);
        assertEquals(0, frame[1]);
    }
}
