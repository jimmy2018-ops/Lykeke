package com.lykeke.launcher.pet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 *
 * <p><b>纯逻辑，零 Android</b>：{@link PetStateMachine} 只吃数字，所以这里喂假时钟就能
 * 把「多久算久」「事件什么时候过期」「开着车为什么必须休眠」逐条钉住。
 */
public class PetStateMachineTest {

    /** 刚启动时刻。 */
    private static final long T0 = 1_000_000L;

    private PetStateMachine newMachine() {
        return new PetStateMachine();
    }

    // ---------------- 四态进入 ----------------

    @Test
    public void defaultsToIdleWhenNothingIsHappening() {
        PetStateMachine machine = newMachine();
        assertEquals("什么都没发生就是待机", PetState.IDLE,
                machine.update(T0, false, 0L, false, false));
    }

    @Test
    public void playingTurnsItActive() {
        PetStateMachine machine = newMachine();
        assertEquals("在播音乐就是活动态", PetState.ACTIVE,
                machine.update(T0, true, 0L, false, false));
    }

    @Test
    public void longIdleTurnsItSleeping() {
        PetStateMachine machine = newMachine();
        assertEquals("刚好到门槛就该睡", PetState.SLEEPING,
                machine.update(T0, false, PetStateMachine.SLEEP_AFTER_MS, false, false));
        assertEquals("超过门槛还是睡", PetState.SLEEPING,
                machine.update(T0, false, PetStateMachine.SLEEP_AFTER_MS * 3, false, false));
    }

    @Test
    public void justBeforeTheIdleThresholdItIsStillIdle() {
        PetStateMachine machine = newMachine();
        assertEquals("差 1 毫秒还没到，仍是待机", PetState.IDLE,
                machine.update(T0, false, PetStateMachine.SLEEP_AFTER_MS - 1, false, false));
    }

    @Test
    public void anEventTurnsItAlert() {
        PetStateMachine machine = newMachine();
        assertEquals("有事件就是提醒态", PetState.ALERT, machine.update(T0, false, 0L, true, false));
    }

    @Test
    public void alertExpiresAfterItsHoldWindow() {
        PetStateMachine machine = newMachine();
        machine.update(T0, false, 0L, true, false);
        // 有效期之内仍是提醒
        assertEquals("有效期最后一毫秒还是提醒", PetState.ALERT,
                machine.update(T0 + PetStateMachine.ALERT_HOLD_MS - 1, false, 0L, false, false));
        // 过了有效期回落到待机
        assertEquals("过期之后回落到待机", PetState.IDLE,
                machine.update(T0 + PetStateMachine.ALERT_HOLD_MS + 1, false, 0L, false, false));
    }

    // ---------------- 优先级（顺序是硬的） ----------------

    @Test
    public void eventBeatsPlaying() {
        PetStateMachine machine = newMachine();
        assertEquals("有事件时即使在播也先看提醒", PetState.ALERT,
                machine.update(T0, true, 0L, true, false));
    }

    @Test
    public void playingBeatsIdle() {
        PetStateMachine machine = newMachine();
        assertEquals("在播就不睡（用户在听歌，不算没人）", PetState.ACTIVE,
                machine.update(T0, true, PetStateMachine.SLEEP_AFTER_MS * 5, false, false));
    }

    @Test
    public void drivingBeatsEverything() {
        PetStateMachine machine = newMachine();
        assertEquals("确证在行驶时，有事件也必须休眠", PetState.SLEEPING,
                machine.update(T0, true, 0L, true, true));
        assertEquals("确证在行驶时，在播也必须休眠", PetState.SLEEPING,
                machine.update(T0 + 1, true, 0L, false, true));
    }

    @Test
    public void resolveIsTheSameTableAsUpdate() {
        // 纯判定与状态机必须同一套结论，否则「可单测的纯函数」就成了摆设
        assertSame(PetState.SLEEPING, false, true, 0L, true);
        assertSame(PetState.ALERT, true, true, 0L, false);
        assertSame(PetState.ACTIVE, false, true, PetStateMachine.SLEEP_AFTER_MS, false);
        assertSame(PetState.SLEEPING, false, false, PetStateMachine.SLEEP_AFTER_MS, false);
        assertSame(PetState.IDLE, false, false, 0L, false);
    }

    private static void assertSame(PetState expected, boolean alert, boolean playing,
                                   long idleMs, boolean driving) {
        assertEquals(expected, PetStateMachine.resolve(alert, playing, idleMs, driving));
        assertEquals("update 与 resolve 结论必须一致",
                expected, new PetStateMachine().update(T0, playing, idleMs, alert, driving));
    }

    // ---------------- 相位与进度 ----------------

    @Test
    public void progressRestartsWhenTheStateChanges() {
        PetStateMachine machine = newMachine();
        machine.update(T0, false, 0L, false, false);
        assertEquals("待机刚开始进度是 0", 0L, machine.progressIn(T0));
        // 300ms 后还在同一态：进度应推进
        assertEquals(300L, machine.progressIn(T0 + 300));
        // 切到提醒：相位归零，不继承上一态的相位
        machine.update(T0 + 300, false, 0L, true, false);
        assertEquals("换态后相位必须从 0 开始", 0L, machine.progressIn(T0 + 300));
    }

    @Test
    public void progressWrapsInsideEachStatesCycle() {
        PetStateMachine machine = newMachine();
        machine.update(T0, true, 0L, false, false);   // ACTIVE，周期 600ms
        long cycle = PetState.ACTIVE.cycleMs();
        assertEquals("超过一个周期要回到周期内", 20L, machine.progressIn(T0 + cycle + 20));
    }

    @Test
    public void progressNeverGoesNegativeWithAClockThatWentBackwards() {
        PetStateMachine machine = newMachine();
        machine.update(T0, false, 0L, false, false);
        assertEquals("时钟倒走不该画成负相位", 0L, machine.progressIn(T0 - 5000));
    }

    @Test
    public void everyStateHasAPositiveCycle() {
        for (PetState state : PetState.values()) {
            assertTrue(state + " 的动画周期必须为正数（否则取模会除零）",
                    state.cycleMs() > 0L);
        }
    }

    // ---------------- 唤醒 ----------------

    @Test
    public void userTouchingWakesItFromSleepingViaTheInputsIdleSeam() {
        // 醒了的意思是：宿主把 idleMs 归零后，状态机不再判睡
        PetStateMachine machine = newMachine();
        assertEquals(PetState.SLEEPING,
                machine.update(T0, false, PetStateMachine.SLEEP_AFTER_MS, false, false));
        assertEquals("用户一碰，idleMs 归零，立刻回待机", PetState.IDLE,
                machine.update(T0 + 10, false, 0L, false, false));
    }

    @Test
    public void remindLightsTheAlertWithoutWaitingForTheHostLoop() {
        PetStateMachine machine = newMachine();
        machine.remind(T0);
        assertEquals("remind 之后立刻是提醒态", PetState.ALERT,
                machine.update(T0, false, 0L, false, false));
    }

    @Test
    public void elapsedTracksHowLongTheCurrentStateLasted() {
        PetStateMachine machine = newMachine();
        machine.update(T0, false, 0L, false, false);
        assertEquals(700L, machine.elapsedIn(T0 + 700));
        machine.update(T0 + 700, true, 0L, false, false);
        assertEquals("换态后从零算", 0L, machine.elapsedIn(T0 + 700));
    }

    @Test
    public void resetReturnsToTheOutOfBoxState() {
        PetStateMachine machine = newMachine();
        machine.update(T0, false, 0L, true, false);
        assertEquals(PetState.ALERT, machine.state());
        machine.reset();
        assertEquals("reset 之后回到待机", PetState.IDLE, machine.state());
        assertEquals("reset 之后相位也归零", 0L, machine.progressIn(T0));
    }

    @Test
    public void stateChangesOnlyWhenTheFactsReallyChange() {
        // 「静止时不重绘」的上游保证：事实没变，状态对象就必须是同一个枚举值，
        // 视图据此可以完全跳过重绘
        PetStateMachine machine = newMachine();
        PetState first = machine.update(T0, false, 0L, false, false);
        PetState second = machine.update(T0 + 40, false, 0L, false, false);
        assertEquals("事实没变，状态不变", first, second);
    }

    @Test
    public void sleepingIsDistinguishableFromIdle() {
        // 四态互不相等，否则「休眠压暗」这套视觉永远跑不到
        PetStateMachine machine = newMachine();
        PetState idle = machine.update(T0, false, 0L, false, false);
        PetState sleeping = machine.update(T0 + 1, false, PetStateMachine.SLEEP_AFTER_MS, false, false);
        assertNotEquals("休眠与待机必须是不同的枚举值", idle, sleeping);
        assertFalse("休眠不是「要动」的态", PetSurface.animates(sleeping));
        assertTrue("待机是要动的态", PetSurface.animates(idle));
    }
}
