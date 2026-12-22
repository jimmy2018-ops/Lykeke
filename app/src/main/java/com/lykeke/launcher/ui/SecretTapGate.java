package com.lykeke.launcher.ui;

import android.view.KeyEvent;

/**
 *
 * <p><b>干什么用的</b>：关于页版本行上的隐藏入口——连按确认键 / 连点 5 次打开接口侦察页。
 * 这就是 Android 原生「开发者选项」的手势。
 *
 * <p><b>刻意什么都不做</b>：
 * <ul>
 *   <li><b>不到数不提示</b>：不弹 Toast、不改状态行、不写日志。后门被发现就等于失效，
 *       所以「还差几次」这种反馈一条都没有。</li>
 *   <li><b>不落盘</b>：实例字段就是全部状态，页面每次重建都从 0 开始。它不是开发者功能，
 *       只是后门，不需要跨页面存活。</li>
 * </ul>
 *
 * <p><b>为什么单独成类</b>：计数与按键判定是纯逻辑，抽出来就能在 JVM 单测里逐次断言
 * 「4 次不开、5 次开、第 10 次也不会连着开两次」；留在 {@code AboutPage} 里则必须先造
 * 一个带布局的 View 才测得了，而 JVM 上没有布局。
 *
 * <p><b>按键返回值的口径</b>：确认键的按下沿与抬起沿<b>都必须返回 true</b>。只吃按下沿的话，
 * {@code View} 会把同一次按压的抬起沿转成 {@code performClick()}，一次按压就被数两遍，
 * 「按 4 次」实际变成「按 8 次」——隐藏入口会被误触发。
 */
public final class SecretTapGate {

    /** 连击次数目标。 */
    private final int required;

    /** 够数后要执行的动作；null 表示本门没有装任何东西。 */
    private final Runnable onUnlock;

    /** 已连击几次。 */
    private int taps;

    /**
     * @param required 需要连击几次；非正数表示本门永远不触发
     * @param onUnlock 够数后执行的动作；null 表示本门没装东西
     */
    public SecretTapGate(int required, Runnable onUnlock) {
        this.required = required;
        this.onUnlock = onUnlock;
    }

    /** 本门是否装了东西（宿主注入了动作且次数合法）。没装时视图不该被改成焦点落点。 */
    public boolean isArmed() {
        return onUnlock != null && required > 0;
    }

    /** 已连击几次（供单测核对「不落盘、每次归零」）。 */
    public int taps() {
        return taps;
    }

    /**
     * 记一次连击；够数就执行动作并把计数归零。
     *
     * <p>归零是必须的：否则第 10 次、第 15 次按压会继续满足「≥5」，变成连开三次。
     */
    public void tap() {
        if (!isArmed()) {
            return;
        }
        taps++;
        if (taps < required) {
            return;
        }
        taps = 0;
        onUnlock.run();
    }

    /**
     * 视图按键入口：只认确认键；按下沿计数一次，抬起沿只吞掉。
     *
     * @param keyCode {@code KeyEvent} 键码
     * @param event   原始事件；IME 回放时可能为 null，按「只吃键、不计数」处理
     * @return true 表示本次按键由本门消费（{@code View} 不再把它转成点击）
     */
    public boolean onKey(int keyCode, KeyEvent event) {
        if (!isConfirmKey(keyCode)) {
            return false;
        }
        if (event != null) {
            onEdge(event.getAction());
        }
        return true;
    }

    /**
     * 单个边沿的判定：只有按下沿算一次连击。
     *
     * <p><b>为什么单独开一个方法</b>：{@code getAction()} 是 {@code KeyEvent} 的实例方法，
     * 而单元测试里的 {@code android.jar} 是桩（{@code returnDefaultValues = true}），
     * 它恒返回 0 ＝ {@link KeyEvent#ACTION_DOWN}——<b>按下与抬起在 JVM 上分不出来</b>。
     * 把「看哪个边沿」这一步显式摊成入参，这条分支就能被逐条断言，
     * 而不是躺在只有真机才跑得到的代码里。
     *
     * @param action {@code KeyEvent.ACTION_DOWN} 或 {@code KeyEvent.ACTION_UP}
     */
    void onEdge(int action) {
        if (action == KeyEvent.ACTION_DOWN) {
            tap();
        }
    }

    /** 本门认不认这个键：只认车机方控 / 旋钮的确认键与物理 ENTER。 */
    static boolean isConfirmKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER;
    }
}
