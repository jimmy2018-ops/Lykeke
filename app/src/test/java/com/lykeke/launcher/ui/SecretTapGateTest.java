package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import org.junit.Test;

/**
 *
 * <p>派单要求：「连按 5 次打开侦察页；连按 4 次什么也不发生，不要弹提示」。
 * {@link SecretTapGate} 把「数几次、什么时候开、按键算不算一次」全部收成一个纯逻辑类，
 * 于是这四条能在 JVM 上逐次断言，不必先造一个带布局的 View。
 *
 * <p>守四件事：
 * <ol>
 *   <li><b>4 次不开</b>：差一次就是不开，不许「有时会开」；</li>
 *   <li><b>5 次开且只开一次</b>：计数触发后归零，第 6~9 次不会连开；</li>
 *   <li><b>确认键的按下沿与抬起沿都不许穿透</b>：只吃按下沿的话，{@code View} 会把抬起沿
 *       转成 {@code performClick()}，一次按压数两遍——「按 4 次」实际数成 8 次，后门就漏了；</li>
 *   <li><b>没装东西就不响应</b>：没有注入动作的页面不该因为连点而做任何事。</li>
 * </ol>
 */
public class SecretTapGateTest {

    private static final int REQUIRED = 5;

    /** 记数用的一次性动作。 */
    private static final class Counter implements Runnable {

        private int runs;

        @Override
        public void run() {
            runs++;
        }
    }

    private static KeyEvent down(int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    private static KeyEvent up(int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_UP, keyCode);
    }

    // ---------------- 1. 触摸：连点 ----------------

    @Test
    public void fourTapsDoNothingAtAll() {
        Counter counter = new Counter();
        SecretTapGate gate = new SecretTapGate(REQUIRED, counter);

        for (int i = 0; i < REQUIRED - 1; i++) {
            gate.tap();
        }

        assertEquals("不到 5 次绝不许触发", 0, counter.runs);
        assertEquals("计数要如实攒着", REQUIRED - 1, gate.taps());
    }

    @Test
    public void theFifthTapUnlocksExactlyOnce() {
        Counter counter = new Counter();
        SecretTapGate gate = new SecretTapGate(REQUIRED, counter);

        for (int i = 0; i < REQUIRED; i++) {
            gate.tap();
        }

        assertEquals("第 5 次必须触发一次", 1, counter.runs);
        assertEquals("触发后计数要归零", 0, gate.taps());
    }

    @Test
    public void tapsRightAfterUnlockStartOverInsteadOfFiringAgain() {
        Counter counter = new Counter();
        SecretTapGate gate = new SecretTapGate(REQUIRED, counter);

        for (int i = 0; i < REQUIRED; i++) {
            gate.tap();
        }
        // 6~9 次：只攒了 4 次，不该再开一次
        for (int i = 0; i < REQUIRED - 1; i++) {
            gate.tap();
        }

        assertEquals("第 6~9 次属于新一轮，不许连开", 1, counter.runs);
        assertEquals(REQUIRED - 1, gate.taps());
    }

    // ---------------- 2. 方向键：确认键连按 ----------------

    @Test
    public void fourConfirmKeyPressesDoNothing() {
        Counter counter = new Counter();
        SecretTapGate gate = new SecretTapGate(REQUIRED, counter);

        for (int i = 0; i < REQUIRED - 1; i++) {
            pressConfirm(gate);
        }

        assertEquals(0, counter.runs);
    }

    @Test
    public void theFifthConfirmKeyPressUnlocks() {
        Counter counter = new Counter();
        SecretTapGate gate = new SecretTapGate(REQUIRED, counter);

        for (int i = 0; i < REQUIRED; i++) {
            pressConfirm(gate);
        }

        assertEquals(1, counter.runs);
    }

    /**
     * 一次按压 = 一次计数，不是两次。
     *
     * <p><b>为什么直接驱动 {@code onEdge} 而不是造两个 {@code KeyEvent}</b>：单测里的
     * {@code android.jar} 是桩（{@code returnDefaultValues = true}），{@code KeyEvent.getAction()}
     * 恒返回 0 ＝ {@code ACTION_DOWN}——用 {@code new KeyEvent(ACTION_UP, ...)} 造出来的「抬起」
     * 在 JVM 上照样被读成按下。<b>按下与抬起在 JVM 上分不出来</b>，所以「哪个边沿计数」这一步
     * 由 {@code onEdge} 显式收成入参，才测得了。
     */
    @Test
    public void onlyTheDownEdgeIsCounted() {
        SecretTapGate gate = new SecretTapGate(REQUIRED, new Counter());

        gate.onEdge(KeyEvent.ACTION_UP);
        assertEquals("抬起沿不许计数（否则一次按压数两遍，按 4 次就等于 8 次）", 0, gate.taps());

        gate.onEdge(KeyEvent.ACTION_DOWN);
        assertEquals("按下沿计数一次", 1, gate.taps());

        gate.onEdge(KeyEvent.ACTION_UP);
        assertEquals("再来一次抬起沿，计数不动", 1, gate.taps());
    }

    /**
     * 确认键的按下沿与抬起沿都必须被消费掉。
     *
     * <p>把按键放行给 {@code View}，它就会把抬起沿转成 {@code performClick()}——
     * 于是同一次按压既走 {@code onKey} 又走 {@code onClick}，连击数被凭空翻倍。
     */
    @Test
    public void bothEdgesOfOnePressAreConsumed() {
        SecretTapGate gate = new SecretTapGate(REQUIRED, new Counter());

        assertTrue("按下沿必须被消费", gate.onKey(KeyEvent.KEYCODE_DPAD_CENTER,
                down(KeyEvent.KEYCODE_DPAD_CENTER)));
        assertTrue("抬起沿也必须被消费，否则会被转成一次点击、重复计数",
                gate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, up(KeyEvent.KEYCODE_DPAD_CENTER)));
    }

    @Test
    public void physicalEnterCountsToo() {
        SecretTapGate gate = new SecretTapGate(REQUIRED, new Counter());

        assertTrue("外接键盘 / 部分方控发的是 ENTER",
                gate.onKey(KeyEvent.KEYCODE_ENTER, down(KeyEvent.KEYCODE_ENTER)));
        assertEquals(1, gate.taps());
    }

    @Test
    public void otherKeysArePassedThroughWithoutCounting() {
        SecretTapGate gate = new SecretTapGate(REQUIRED, new Counter());

        for (int keyCode : new int[]{KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_BACK}) {
            assertFalse("方向键 / 返回键必须放行给系统", gate.onKey(keyCode, down(keyCode)));
        }
        assertEquals("放行的按键不许计数", 0, gate.taps());
    }

    @Test
    public void nullEventIsConsumedButNotCounted() {
        SecretTapGate gate = new SecretTapGate(REQUIRED, new Counter());

        assertTrue("IME 回放可能没有事件对象，键还是要吃掉",
                gate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, null));
        assertEquals("没有事件就没有按下沿，不计数", 0, gate.taps());
    }

    // ---------------- 3. 没装东西 ----------------

    @Test
    public void gateWithoutAnActionNeverFires() {
        SecretTapGate gate = new SecretTapGate(REQUIRED, null);

        assertFalse("没装动作的门不该被当成已装", gate.isArmed());
        for (int i = 0; i < REQUIRED * 2; i++) {
            gate.tap();
        }
        assertEquals("没装动作就什么都不记账", 0, gate.taps());
    }

    @Test
    public void nonPositiveRequirementIsTreatedAsUnarmed() {
        Counter counter = new Counter();
        SecretTapGate gate = new SecretTapGate(0, counter);

        assertFalse(gate.isArmed());
        gate.tap();
        assertEquals("次数为 0 不许一按就开", 0, counter.runs);
    }

    @Test
    public void armedGateReportsItselfReady() {
        assertTrue(new SecretTapGate(REQUIRED, new Counter()).isArmed());
        assertTrue("连按 1 次也是合法配置", new SecretTapGate(1, new Counter()).isArmed());
    }

    /**
     * 走真实的按键入口按一次确认键（生产代码走的就是 {@code onKey}）。
     *
     * <p>桩环境里 {@code KeyEvent.getAction()} 恒为 0 ＝ {@code ACTION_DOWN}，所以这里一次
     * {@code onKey} 就等于一次按下沿。**「抬起沿不计数」另由
     * {@link #onlyTheDownEdgeIsCounted()} 守**——那一条必须把边沿摊成入参才测得了。
     */
    private static void pressConfirm(SecretTapGate gate) {
        assertTrue(gate.onKey(KeyEvent.KEYCODE_DPAD_CENTER, down(KeyEvent.KEYCODE_DPAD_CENTER)));
    }
}
