package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.WindowManager;

import org.junit.Test;

/**
 *
 * <p>这条功能最容易出错的地方不是「该不该显示」，而是「隐藏之后还吃不吃触摸」——
 * 只把 alpha 调 0 会留下一个透明但仍抢触摸的窗口，用户表现为「点了桌面没反应」。
 * 所以这里把 {@code FLAG_NOT_TOUCHABLE} 的加减与「必须重挂窗口」都钉死。
 */
public class FloatBallAutoHideControllerTest {

    /** 只记调用次数的窗口重挂实现（不碰真实 WindowManager）。 */
    private static final class Recorder implements FloatBallAutoHideController.WindowHost {
        int reapplies;

        @Override
        public boolean reapply() {
            reapplies++;
            return true;
        }
    }

    /** 新建一份窗口参数，初始可触摸（与挂窗时一致）。 */
    private static WindowManager.LayoutParams params() {
        return new WindowManager.LayoutParams(
                0, 0, 0, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, 0);
    }

    @Test
    public void hidingAddsNotTouchableFlag() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);

        controller.apply(false);

        assertTrue("隐藏必须加 NOT_TOUCHABLE",
                (p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertEquals("标志位必须重挂窗口才生效", 1, host.reapplies);
        assertFalse(controller.isShown());
    }

    @Test
    public void showingClearsNotTouchableFlag() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);
        controller.apply(false);

        controller.apply(true);

        assertTrue("显示必须撤掉 NOT_TOUCHABLE，否则球点不动",
                (p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0);
        assertEquals("两次状态变化各重挂一次", 2, host.reapplies);
        assertTrue(controller.isShown());
    }

    @Test
    public void repeatedSameStateDoesNotRewrapWindow() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);

        controller.apply(true);            // 初始就是显示态，不该动
        controller.apply(true);

        assertEquals("前台节拍会重复报同一个值，幂等不许重复重挂", 0, host.reapplies);
    }

    @Test
    public void settleAppliesWithoutCountingAsTransition() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);

        controller.settle(false);

        assertTrue((p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
        assertFalse(controller.isShown());
        assertEquals(1, host.reapplies);
    }

    @Test
    public void settleToShownLeavesWindowTouchable() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        new FloatBallAutoHideController(null, p, host).settle(true);

        assertTrue("刚挂上窗口时必须是可触摸的",
                (p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0);
    }

    @Test
    public void nullParamsDoesNotCrash() {
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, null, null);
        controller.apply(false);
        assertFalse(controller.isShown());
        controller.apply(true);
        assertTrue(controller.isShown());
    }

    @Test
    public void toggleBackAndForthKeepsFlagInSync() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);
        for (int i = 0; i < 4; i++) {
            controller.apply(false);
            assertTrue("第 " + i + " 轮隐藏", (p.flags
                    & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
            controller.apply(true);
            assertTrue("第 " + i + " 轮显示", (p.flags
                    & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0);
        }
        assertEquals(8, host.reapplies);
    }


    /**
     * 隐藏必须让<b>窗口</b>也看不见，不能只改视图 alpha。
     *
     * <p>API 19 实测：只改视图 alpha 时窗口表面仍是 {@code Surface: alpha=1.0}，
     * 所以这里钉住 {@code LayoutParams.alpha} 落 0。
     */
    @Test
    public void hidingTakesTheWindowAlphaToZero() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);

        controller.apply(false);

        assertEquals("隐藏必须把窗口不透明度落 0，否则球照旧画在屏上",
                0f, p.alpha, 0.0001f);
    }

    @Test
    public void showingTakesTheWindowAlphaBackToOne() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);
        controller.apply(false);

        controller.apply(true);

        assertEquals("显示必须把窗口不透明度抬回 1，否则球回来了却看不见",
                1f, p.alpha, 0.0001f);
    }

    /**
     * 两项窗口属性走<b>同一个出口、只重挂一次</b>。
     *
     * <p>分成两次重挂等于让窗口经历一帧中间态：那一帧里
     * 「不吃触摸但还画着」或「吃触摸但已经看不见」，两种都难看。
     */
    @Test
    public void bothWindowPropertiesLandInOneReapply() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);

        controller.apply(false);

        assertEquals("不透明度与触摸标志必须一次重挂落齐", 1, host.reapplies);
        assertEquals(0f, p.alpha, 0.0001f);
        assertTrue((p.flags & WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) != 0);
    }

    /** 只把窗口参数改到已经对的值时不许重挂（前台节拍每秒来一次）。 */
    @Test
    public void alreadyMatchingWindowParamsAreNotRewrapped() {
        WindowManager.LayoutParams p = params();
        p.alpha = 1f;
        Recorder host = new Recorder();
        FloatBallAutoHideController controller = new FloatBallAutoHideController(null, p, host);

        controller.apply(true);            // 初始就是显示态

        assertEquals("参数已经对了就不许重挂", 0, host.reapplies);
    }

    /** 刚挂上窗口时 settle 到显示态：窗口与视图都必须不透明。 */
    @Test
    public void settleToShownLeavesWindowOpaque() {
        WindowManager.LayoutParams p = params();
        Recorder host = new Recorder();
        new FloatBallAutoHideController(null, p, host).settle(true);

        assertEquals("显示态的窗口必须不透明", 1f, p.alpha, 0.0001f);
    }
}
