package com.lykeke.launcher.motion;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p>派单要求的验收有两条落在这个纯函数上：<b>长文字滚动、短文字静止</b>，
 * 以及 <b>reduce motion 开启时静止</b>。滚动本体交给平台 marquee（不写定时器），
 * 因此这里只验判定——判定错了，平台会老老实实滚一段本来就放得下的字，
 * 或者该滚的地方纹丝不动，两种都只有真机上才看得出来。
 */
public class MarqueeMotionTest {

    private static final float WIDTH = 200f;

    // ---------------- 1. 放得下就静止 ----------------

    @Test
    public void shortTextDoesNotScroll() {
        assertFalse("文字比可用宽度窄：静止",
                MarqueeMotion.needsScroll(WIDTH - 1f, WIDTH, true));
        assertFalse("刚好放下也算放得下：静止",
                MarqueeMotion.needsScroll(WIDTH, WIDTH, true));
    }

    @Test
    public void longTextScrolls() {
        assertTrue("文字比可用宽度宽：滚动",
                MarqueeMotion.needsScroll(WIDTH + 1f, WIDTH, true));
        assertTrue("长得多当然也滚",
                MarqueeMotion.needsScroll(WIDTH * 4f, WIDTH, true));
    }

    /** 只宽一个像素也要滚：差一点点就截断成省略号同样读不全。 */
    @Test
    public void onePixelOverflowStillScrolls() {
        assertTrue(MarqueeMotion.needsScroll(WIDTH + 0.5f, WIDTH, true));
    }

    // ---------------- 2. reduce motion ----------------

    /** 系统关掉动画：再长的文字也不滚，退回截断。 */
    @Test
    public void reduceMotionBlocksScrolling() {
        assertFalse("开启减少动画时不许滚",
                MarqueeMotion.needsScroll(WIDTH * 10f, WIDTH, false));
    }

    @Test
    public void reduceMotionOnShortTextIsAlsoStatic() {
        assertFalse(MarqueeMotion.needsScroll(1f, WIDTH, false));
    }

    // ---------------- 3. 退化输入 ----------------

    @Test
    public void zeroOrNegativeSizesNeverScroll() {
        assertFalse("文字宽度为 0 时无从判定，按不滚处理",
                MarqueeMotion.needsScroll(0f, WIDTH, true));
        assertFalse("文字宽度为负（没量出来）按不滚处理",
                MarqueeMotion.needsScroll(-1f, WIDTH, true));
        assertFalse("可用宽度为 0（还没布局）时不许滚",
                MarqueeMotion.needsScroll(WIDTH, 0f, true));
        assertFalse("可用宽度为负按不滚处理",
                MarqueeMotion.needsScroll(WIDTH, -5f, true));
    }

    /** 判定必须只看「宽窄 + 动画开关」两个维度，不随调用次数变化（幂等）。 */
    @Test
    public void decisionIsStableAcrossRepeatedCalls() {
        for (int i = 0; i < 5; i++) {
            assertTrue(MarqueeMotion.needsScroll(WIDTH * 2f, WIDTH, true));
            assertFalse(MarqueeMotion.needsScroll(WIDTH / 2f, WIDTH, true));
            assertFalse(MarqueeMotion.needsScroll(WIDTH * 2f, WIDTH, false));
        }
    }
}
