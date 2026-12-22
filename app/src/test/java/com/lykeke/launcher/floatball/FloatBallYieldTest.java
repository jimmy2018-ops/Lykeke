package com.lykeke.launcher.floatball;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

/**
 *
 * （{@code float_ball_anchor} = 812,22 千分比），换算成像素后球体落在
 * {@code x=[994,1079] y=[21,67]}；工具箱弹层标题栏右上角的返回键
 * {@code btn_toolbox_back} bounds 是 {@code [1037,16][1085,64]}（48×48）——
 * <b>重叠 42×43px</b>，球心落在按钮矩形内。用户看着像「返回键被挡住了」。
 *
 * <p><b>修法</b>：弹层开着时球<b>临时让位</b>（隐藏 + 连触摸一起让），
 * 弹层关闭时按<b>用户自己的开关档</b>回来。<b>落点一个字节都不改</b>。
 *
 * <p><b>为什么让位不挪键</b>（§8.18.3）：挪键要改版面，
 * 而让位只改浮层的可见性，一个版面数字都不动。
 */
public class FloatBallYieldTest {

    /** 每个用例前后把计数归零，避免用例之间互相影响。 */
    @After
    public void reset() {
        while (FloatBallYield.shouldYield()) {
            FloatBallYield.modalClosed();
        }
        FloatBallYield.setListener(null);
    }

    /** 没有弹层时球按用户自己的档显示。 */
    @Test
    public void withoutAModalPanelTheBallFollowsTheUserSwitch() {
        assertFalse("没有弹层时不该让位", FloatBallYield.shouldYield());
        assertTrue("用户要球就有球", FloatBallYield.visibleGiven(true));
        assertFalse("用户不要球就没有球", FloatBallYield.visibleGiven(false));
    }

    /** 弹层开着 → 球一定让位，<b>压过用户开关</b>。 */
    @Test
    public void anOpenPanelMakesTheBallYieldEvenIfTheUserWantsIt() {
        FloatBallYield.modalOpened();
        assertTrue("弹层开着就该让位", FloatBallYield.shouldYield());
        assertFalse("让位压过用户开关", FloatBallYield.visibleGiven(true));
        assertFalse("让位压过用户开关", FloatBallYield.visibleGiven(false));
    }

    /** 弹层关闭 → 球按用户自己的档回来，<b>落盘值一个都不改</b>。 */
    @Test
    public void closingThePanelRestoresTheUserSwitch() {
        FloatBallYield.modalOpened();
        FloatBallYield.modalClosed();
        assertFalse("弹层关了就不该让位", FloatBallYield.shouldYield());
        assertTrue("用户要球就有球", FloatBallYield.visibleGiven(true));
        assertFalse("用户不要球就没有球", FloatBallYield.visibleGiven(false));
    }

    /**
     * 叠层时<b>内层关掉不让球回来</b>。
     *
     * <p>布尔会在内层关闭时提前恢复球，而那时外层还开着——球又会压回返回键。
     * 计数在最后一层关闭时才归零。
     */
    @Test
    public void nestedPanelsOnlyReleaseOnTheLastClose() {
        FloatBallYield.modalOpened();
        FloatBallYield.modalOpened();
        FloatBallYield.modalClosed();
        assertTrue("外层还开着，球仍然要让位", FloatBallYield.shouldYield());
        FloatBallYield.modalClosed();
        assertFalse("最后一层关掉了，球才回来", FloatBallYield.shouldYield());
    }

    /** 多关一次不会把计数搞成负数（否则后面每一次关闭都变成「仍然让位」）。 */
    @Test
    public void anExtraCloseDoesNotBreakTheCount() {
        FloatBallYield.modalClosed();
        assertFalse("没有弹层时不该让位", FloatBallYield.shouldYield());
        FloatBallYield.modalOpened();
        FloatBallYield.modalClosed();
        assertFalse("关一次就该归零", FloatBallYield.shouldYield());
    }

    /** 状态变了才叫回调——前台节拍每秒报一次，不变就重刷纯属浪费。 */
    @Test
    public void theListenerIsNotifiedOnStateChange() {
        final int[] calls = new int[]{0};
        final boolean[] last = new boolean[]{false};
        FloatBallYield.setListener(new FloatBallYield.Listener() {
            @Override
            public void onYieldChanged(boolean yield) {
                calls[0]++;
                last[0] = yield;
            }
        });
        // 登记那一刻会补一次当前状态（服务可能晚于弹层开起来）。
        assertEquals("登记即补一次当前状态", 1, calls[0]);
        assertFalse("此刻没有弹层，该状态是「不用让位」", last[0]);

        FloatBallYield.modalOpened();
        assertEquals("开一层弹层要叫一次", 2, calls[0]);
        assertTrue("回调要带「该让位」这个状态", last[0]);

        FloatBallYield.modalClosed();
        assertEquals("关一层弹层要叫一次", 3, calls[0]);
        assertFalse("回调要带「不用让位」这个状态", last[0]);

        // 状态没变就不该再叫（前台节拍每秒报一次）。
        FloatBallYield.modalClosed();
        assertEquals("状态没变就不该再叫", 3, calls[0]);
    }

    /**
     * 服务<b>晚于</b>弹层开起来时，登记那一刻就要学到「此刻该让位」。
     *
     * <p>否则球会压在返回键上——一直压到下一次状态变化为止。
     */
    @Test
    public void aLateListenerLearnsTheCurrentStateOnRegistration() {
        FloatBallYield.modalOpened();
        final boolean[] last = new boolean[]{false};
        FloatBallYield.setListener(new FloatBallYield.Listener() {
            @Override
            public void onYieldChanged(boolean yield) {
                last[0] = yield;
            }
        });
        assertTrue("晚到的服务必须立刻知道「此刻该让位」", last[0]);
    }
}
