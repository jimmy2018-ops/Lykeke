package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import android.view.KeyEvent;

import org.junit.Test;

/**
 *
 * 「连按好几次才出得去」——因为短按 DOWN 还被本视图吞着调风量，得先按好几下左
 * 走到端、再按一下才出得去。本轮把下键按「风量已是 0 就还键（出块）/ 不是 0 就
 * 减一档」来分，两条硬约束都锁在这里：
 * <ol>
 *   <li><b>风量 0 时下键必须还键</b>（PASS）——这就是「一步跳出本块」；</li>
 *   <li><b>风量 &gt; 0 时下键照旧减一档</b>——「上下调风量」既有能力一个字没丢；</li>
 *   <li>左右换座位、UP 调风量、CENTER/ENTER 开关座位——既有口径不许退化。</li>
 * </ol>
 *
 * <p>纯 JVM：不 new {@code CabinFlowView}，只打纯函数 {@code CabinFlowView.keyAction}
 * ——与 {@code AlertBandKeyRouteTest} 同一做法（{@code unitTests.returnDefaultValues}）。
 */
public class CabinFlowKeyRouteTest {

    private static final int UP = KeyEvent.KEYCODE_DPAD_UP;
    private static final int DOWN = KeyEvent.KEYCODE_DPAD_DOWN;
    private static final int LEFT = KeyEvent.KEYCODE_DPAD_LEFT;
    private static final int RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;
    private static final int CENTER = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final int ENTER = KeyEvent.KEYCODE_ENTER;

    private static final int SEATS = CabinGeometry.SEAT_COUNT;

    // ---------------- 本轮核心：风量 0 时下键 = 一步跳出本块 ----------------

    @Test
    public void downWithFanAtZeroIsTheOneStepExit() {
        assertEquals("早期迭代：风量已是 0 时，下键必须还键（PASS），焦点一步出得去",
                CabinFlowView.KEY_ACTION_PASS,
                CabinFlowView.keyAction(DOWN, 0, SEATS, 0));
        assertEquals("最右座位上同样：风量 0 → 下键还键",
                CabinFlowView.KEY_ACTION_PASS,
                CabinFlowView.keyAction(DOWN, SEATS - 1, SEATS, 0));
    }

    @Test
    public void downWithFanOnStillStepsTheFanDown() {
        assertEquals("风量 > 0 时下键照旧减一档（既有能力一个字没丢）",
                CabinFlowView.KEY_ACTION_FAN_DOWN,
                CabinFlowView.keyAction(DOWN, 0, SEATS, 3));
        assertEquals(CabinFlowView.KEY_ACTION_FAN_DOWN,
                CabinFlowView.keyAction(DOWN, 0, SEATS, 7));
        assertEquals(CabinFlowView.KEY_ACTION_FAN_DOWN,
                CabinFlowView.keyAction(DOWN, 0, SEATS, 1));
    }

    @Test
    public void downIsDifferentAtFanZeroThanAtFanOn() {
        assertNotEquals("同是下键：风量 0 与风量 > 0 必须是两个不同结论",
                CabinFlowView.keyAction(DOWN, 0, SEATS, 0),
                CabinFlowView.keyAction(DOWN, 0, SEATS, 3));
    }

    // ---------------- 既有口径：不许退化 ----------------

    @Test
    public void upAdjustsTheFanOnEverySeat() {
        for (int seat = 0; seat < SEATS; seat++) {
            assertEquals("早期迭代口径：UP 调风量（上方没有可聚焦控件，还键也出不去）",
                    CabinFlowView.KEY_ACTION_FAN_UP,
                    CabinFlowView.keyAction(UP, seat, SEATS, 0));
        }
    }

    @Test
    public void leftAndRightMoveBetweenSeats() {
        assertEquals(CabinFlowView.KEY_ACTION_FOCUS_LEFT,
                CabinFlowView.keyAction(LEFT, 1, SEATS, 0));
        assertEquals(CabinFlowView.KEY_ACTION_FOCUS_RIGHT,
                CabinFlowView.keyAction(RIGHT, 0, SEATS, 0));
    }

    @Test
    public void leftRightAtTheEndsPassTheKeyOut() {
        assertEquals("早期迭代口径：最左座位再按 LEFT 要还键（否则焦点锁死）",
                CabinFlowView.KEY_ACTION_PASS,
                CabinFlowView.keyAction(LEFT, 0, SEATS, 0));
        assertEquals("最右座位再按 RIGHT 要还键",
                CabinFlowView.KEY_ACTION_PASS,
                CabinFlowView.keyAction(RIGHT, SEATS - 1, SEATS, 0));
    }

    @Test
    public void bothEnterKeysToggleTheSeat() {
        assertEquals(CabinFlowView.KEY_ACTION_TOGGLE_SEAT,
                CabinFlowView.keyAction(CENTER, 0, SEATS, 0));
        assertEquals(CabinFlowView.KEY_ACTION_TOGGLE_SEAT,
                CabinFlowView.keyAction(ENTER, 0, SEATS, 0));
    }

    @Test
    public void otherKeysArePassedThrough() {
        assertEquals("不认识的键一律还出去",
                CabinFlowView.KEY_ACTION_PASS,
                CabinFlowView.keyAction(KeyEvent.KEYCODE_BACK, 0, SEATS, 0));
        assertEquals(CabinFlowView.KEY_ACTION_PASS,
                CabinFlowView.keyAction(KeyEvent.KEYCODE_A, 0, SEATS, 0));
    }
}
