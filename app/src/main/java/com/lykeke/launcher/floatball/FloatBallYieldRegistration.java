package com.lykeke.launcher.floatball;

/**
 *
 * <p><b>为什么单独一个类</b>：登记与销账必须<b>成对</b>，
 * 而「开一次登记一次、销毁一次销一次」这条纪律很容易在两处各写一遍时漏掉一边
 * （漏登记 → 球压住返回键；漏销账 → 球永远不回来）。
 * 收在一处，配对就由这个对象自己保证。
 *
 * <p><b>用法</b>：模态弹层那一侧在自己的 {@code onResume} 调 {@link #open()}，
 * 在自己的 {@code onDestroy} 调 {@link #close()}。
 *
 * <p><b>为什么用实例而不是静态</b>：静态计数只管「现在有几层弹层」，
 * 而配对责任落在<b>某一个弹层实例</b>身上——
 * 每层弹层自己记着「我登记过没有」，销毁时只销自己那一份。
 */
public final class FloatBallYieldRegistration {

    /** 本实例登记过没有（防止同一层弹层重复登记）。 */
    private boolean opened;

    /**
     * 一层模态弹层打开了。
     *
     * <p><b>幂等</b>：同一个实例重复调只登记一次。
     */
    public void open() {
        if (opened) {
            return;
        }
        opened = true;
        FloatBallYield.modalOpened();
    }

    /**
     * 这一层模态弹层关闭了。
     *
     * <p><b>幂等</b>：没登记过就不销账（不会把别人的那一份减掉）。
     */
    public void close() {
        if (!opened) {
            return;
        }
        opened = false;
        FloatBallYield.modalClosed();
    }

    /** 本实例登记过没有（供测试与调试读；不作为对外契约）。 */
    boolean isOpened() {
        return opened;
    }
}
