package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.MotionEvent;

import org.junit.Test;

/**
 *
 * <p>被测对象 {@link TileDoubleTapCycle} 不碰 View、不碰控制器，时间与命中下标都由
 * 测试直接喂进来，所以这里能把三条「不与拖动打架」的规则逐条钉死——
 * 这三条一旦破了，用户拖一下就换大小，那才是真的坏。
 *
 * 因此空白不再是一条可双击的链——点空白只会清链。本类保留三条老规则，
 * 并新增「点空白不再触发任何动作」的反向守卫。
 *
 * <p>动作码用 {@link MotionEvent} 的编译期常量：本工程的单测跑在 {@code android.jar}
 * 桩上，造真事件取回来的动作码不可信（与 {@code FloatBallOutsideTouchTest} 同一口径）。
 */
public class TileDoubleTapCycleTest {

    /** 第一次点击抬起的时间戳，后面按相对偏移算。 */
    private static final long T0 = 10_000L;

    /** 喂一次完整的「按下 + 抬起」，中间不动。 */
    private static boolean tap(TileDoubleTapCycle cycle, long downTime, long upTime, int index) {
        assertFalse("按下永远不触发切档",
                cycle.onAction(MotionEvent.ACTION_DOWN, downTime, index, false));
        return cycle.onAction(MotionEvent.ACTION_UP, upTime, -1, false);
    }

    @Test
    public void twoTapsOnSameTileWithinWindowIsDoubleTap() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse("第一下只是单击", tap(cycle, T0, T0 + 60, 2));
        assertTrue("第二下落在同一块、间隔在窗口内 → 双击", tap(cycle, T0 + 200, T0 + 260, 2));
    }

    @Test
    public void tapsOutsideWindowAreTwoSingleTaps() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();
        long late = T0 + TileDoubleTapCycle.DOUBLE_TAP_MS + 1;

        assertFalse(tap(cycle, T0, T0 + 60, 1));
        assertFalse("超过窗口就是两下单击", tap(cycle, late, late + 60, 1));
        assertTrue("紧接着的这一下才是新的双击",
                tap(cycle, late + 100, late + 160, 1));
    }

    @Test
    public void tapsOnDifferentTilesNeverPair() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, 1));
        assertFalse("点在另一块卡上不能凑成双击", tap(cycle, T0 + 200, T0 + 260, 3));
    }

    @Test
    public void dragVoidsTheChain() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, 0));
        assertFalse("按下在卡片上",
                cycle.onAction(MotionEvent.ACTION_DOWN, T0 + 200, 0, false));
        assertFalse("但这一轮拖过了，抬起不算点击",
                cycle.onAction(MotionEvent.ACTION_UP, T0 + 260, -1, true));
        assertFalse("拖动后链已清空，再点一下只是新的第一下",
                tap(cycle, T0 + 300, T0 + 360, 0));
    }

    @Test
    public void tapOnBlankClearsTheChain() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, 4));
        assertFalse(cycle.onAction(MotionEvent.ACTION_DOWN, T0 + 200, -1, false));
        assertFalse(cycle.onAction(MotionEvent.ACTION_UP, T0 + 240, -1, false));
        assertFalse("空白之后的第一下不能与之前配对", tap(cycle, T0 + 300, T0 + 360, 4));
    }

    /**
     *
     * <p>用户连点两下空白，如果这里返回 true，宿主就会去换大小——没有任何一块卡被选中，
     * 换的是「上一块」的大小，用户会觉得卡片自己变了。
     */
    @Test
    public void blankTapsNeverTriggerAnything() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, -1));
        assertFalse("连点两下空白也不许触发", tap(cycle, T0 + 150, T0 + 210, -1));
        assertFalse(tap(cycle, T0 + 300, T0 + 360, -1));
    }

    @Test
    public void threeTapsCycleOnlyOnce() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, 1));
        assertTrue(tap(cycle, T0 + 150, T0 + 210, 1));
        assertFalse("触发即清链：连按三下只切一档，第三下重新攒", tap(cycle, T0 + 300, T0 + 360, 1));
    }

    @Test
    public void cancelBreaksTheChain() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, 2));
        assertFalse(cycle.onAction(MotionEvent.ACTION_CANCEL, T0 + 150, -1, false));
        assertFalse("被系统打断后不认双击", tap(cycle, T0 + 200, T0 + 260, 2));
    }

    @Test
    public void moveAloneDoesNotAdvanceTheChain() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, 0));
        assertFalse("ACTION_MOVE 既不算点击也不推动链",
                cycle.onAction(MotionEvent.ACTION_MOVE, T0 + 100, -1, false));
        assertTrue("窗口没被 MOVE 打断，第二下仍然成双击", tap(cycle, T0 + 200, T0 + 260, 0));
    }

    @Test
    public void windowBoundaryIsInclusive() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();
        long edge = T0 + TileDoubleTapCycle.DOUBLE_TAP_MS;

        assertFalse(tap(cycle, T0, T0 + 60, 5));
        assertTrue("间隔正好等于窗口仍算双击（<= 而不是 <）", tap(cycle, edge, edge + 60, 5));
    }

    @Test
    public void clearResetsEverything() {
        TileDoubleTapCycle cycle = new TileDoubleTapCycle();

        assertFalse(tap(cycle, T0, T0 + 60, 1));
        cycle.clear();
        assertFalse("清链之后同一块上的下一声响只是第一下", tap(cycle, T0 + 200, T0 + 260, 1));
        assertEquals("双击窗口是唯一的常量口径，测试与实现同源", 400L,
                TileDoubleTapCycle.DOUBLE_TAP_MS);
    }
}
