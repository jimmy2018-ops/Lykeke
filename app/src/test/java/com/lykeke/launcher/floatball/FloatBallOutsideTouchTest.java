package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.MotionEvent;

import org.junit.Test;

/**
 *
 * <p>要钉死的只有一件事：<b>只有</b> {@code ACTION_OUTSIDE} 才算「点了窗口外面」。
 * 别的动作一律不能触发收起——尤其 {@code ACTION_UP}：气泡自己的点击靠它，
 * 若这里也认，点一下气泡就会「展开又立刻收起」，菜单永远打不开。
 *
 * <p>走 {@code onAction(int)} 而不是在 JVM 里造 {@code MotionEvent}：本工程的单测跑在
 * {@code android.jar} 桩上，桩里事件的取回值不可信，喂动作码才是真在测分流逻辑。
 */
public class FloatBallOutsideTouchTest {

    /** 只计数，不关心实现细节。 */
    private static final class CountingHost implements FloatBallOutsideTouch.Host {

        private int outside;

        @Override
        public void onOutsideTouch() {
            outside++;
        }
    }

    @Test
    public void outsideActionIsTheOnlyOneRecognized() {
        assertTrue("点窗口外面就是 ACTION_OUTSIDE",
                FloatBallOutsideTouch.isOutside(MotionEvent.ACTION_OUTSIDE));
        assertFalse("按在窗口里不能算空白",
                FloatBallOutsideTouch.isOutside(MotionEvent.ACTION_DOWN));
        assertFalse("抬起不能算空白——那是气泡自己的点击",
                FloatBallOutsideTouch.isOutside(MotionEvent.ACTION_UP));
        assertFalse(FloatBallOutsideTouch.isOutside(MotionEvent.ACTION_MOVE));
        assertFalse(FloatBallOutsideTouch.isOutside(MotionEvent.ACTION_CANCEL));
    }

    @Test
    public void outsideTouchCollapsesOnce() {
        CountingHost host = new CountingHost();
        FloatBallOutsideTouch touch = new FloatBallOutsideTouch(host);

        // 窗口外面点一下：系统只回一个 ACTION_OUTSIDE，收起一次
        assertTrue(touch.onAction(MotionEvent.ACTION_OUTSIDE));
        assertEquals(1, host.outside);
    }

    @Test
    public void insideTouchIsNotConsumed() {
        CountingHost host = new CountingHost();
        FloatBallOutsideTouch touch = new FloatBallOutsideTouch(host);

        assertFalse("窗口里的按下要照常往下传", touch.onAction(MotionEvent.ACTION_DOWN));
        assertFalse("抬起是气泡的点击，不能被这里吃掉", touch.onAction(MotionEvent.ACTION_UP));
        assertEquals(0, host.outside);
    }

    @Test
    public void nullEventDoesNotCrash() {
        CountingHost host = new CountingHost();
        FloatBallOutsideTouch touch = new FloatBallOutsideTouch(host);
        assertFalse(touch.onTouch(null, null));
        assertEquals(0, host.outside);
    }

    @Test
    public void hostIsOptional() {
        FloatBallOutsideTouch touch = new FloatBallOutsideTouch(null);
        // 宿主没接（构造参数为 null）时只是不通知，绝不抛
        assertFalse(touch.onTouch(null, null));
        assertTrue(touch.onAction(MotionEvent.ACTION_OUTSIDE));
    }
}
