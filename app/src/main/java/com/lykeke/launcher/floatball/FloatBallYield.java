package com.lykeke.launcher.floatball;

/**
 *
 * （{@code float_ball_anchor} = 812,22 千分比），换算成屏幕像素后球体落在
 * {@code x=[994,1079] y=[21,67]}；而工具箱弹层标题栏右上角的返回键
 * {@code btn_toolbox_back} 的 bounds 是 {@code [1037,16][1085,64]}（48×48）——
 * <b>重叠 42×43px</b>，球心落在按钮矩形内。4× 放大可清楚看到球体紧贴返回键左下。
 *
 * <p><b>为什么是「让位」不是「挪键」</b>（§8.18.3）：挪键要改版面
 * （标题行左侧要放得下一枚 48dp 按钮），而让位只改<b>浮层的可见性</b>，
 * 一个版面数字都不动。弹层是模态的，底下一层整体退场——<b>浮层之上的球本就不该抢焦点</b>。
 *
 * <p><b>让位要连触摸一起让</b>：隐藏必须<b>同时</b>加 {@code FLAG_NOT_TOUCHABLE}
 * 并 {@code updateViewLayout} 让标志位生效——只把 alpha 调 0 或
 * {@code setVisibility(GONE)} 会留下一个<b>仍然接触摸</b>的窗口
 * （{@link FloatBallAutoHide} 类注释里那条纪律）。
 *
 * <p><b>落点不动</b>：让位只改「此刻在不在屏上」，不动「它平时在哪」——
 * 用户的 {@code float_ball_anchor} 一个字节都不改。
 *
 * <p><b>恢复原样</b>：让位是<b>临时的</b>——弹层关闭 → 球按<b>用户自己的开关档</b>
 * 回到原状，<b>不改变任何落盘值</b>。
 *
 * <p><b>纯逻辑，可 JVM 单测</b>：本类不 import 任何 {@code android.*}，
 * 判定只有「有没有模态弹层开着」与「用户自己的档」两条输入。
 */
public final class FloatBallYield {

    /**
     * 模态弹层的登记处（进程级）。
     *
     * <p><b>为什么是计数而不是布尔</b>：同一时刻可能有两层模态叠着
     * （工具箱弹层之上又开一层）。布尔会在内层关闭时提前恢复球，
     * 而那时外层还开着——球又会压回返回键。计数在最后一层关闭时才归零。
     */
    private static int modalCount;

    /**
     * 让位登记的回调：让位状态变了时被叫一次。
     *
     * <p><b>为什么用回调而不是直接改窗口</b>：本类<b>不持有窗口</b>，
     * 窗口那一侧在 {@link FloatBallService} 里。两边不互相持有，才不会互相钉住。
     */
    public interface Listener {

        /**
         * 「球此刻该不该给模态弹层让位」变了。
         *
         * @param yield true 表示该让位（弹层开着，球要临时隐藏）
         */
        void onYieldChanged(boolean yield);
    }

    /** 回调表（进程级静态表，与 {@code DockOverlayForeground} 同一套写法）。 */
    private static volatile Listener listener;

    /** 回调最后一次收到的状态：用来判「状态真的变了才叫」。 */
    private static boolean lastYield;

    private FloatBallYield() {
    }

    /**
     * 一层模态弹层打开了。
     *
     * <p><b>幂等性</b>：计数只增不减，关闭时用 {@link #modalClosed()} 减回去；
     * 配对不平（只开了不关）只会让球一直让位——<b>宁可球不出现，不可球压住返回键</b>。
     */
    public static void modalOpened() {
        synchronized (FloatBallYield.class) {
            modalCount++;
        }
        notifyIfChanged(true);
    }

    /**
     * 一层模态弹层关闭了。
     *
     * <p>计数不会减到负数——多关一次只会让「计数归零」这件事提前发生，
     * 不至于把计数搞成负数再让后面每一次关闭都变成「仍然让位」。
     */
    public static void modalClosed() {
        boolean stillOpen;
        synchronized (FloatBallYield.class) {
            if (modalCount > 0) {
                modalCount--;
            }
            stillOpen = modalCount > 0;
        }
        notifyIfChanged(stillOpen);
    }

    /**
     * 此刻是不是该让位。
     *
     * @return true 表示有模态弹层开着，球该临时让位
     */
    public static boolean shouldYield() {
        synchronized (FloatBallYield.class) {
            return modalCount > 0;
        }
    }

    /**
     * 球最终该不该显示：<b>用户自己的档</b> 与 <b>让位</b> 两条一起算。
     *
     * <p><b>为什么让位排在最后</b>：让位是<b>临时的、压过一切的</b>——
     * 模态弹层开着时球一定让位，不看用户开关；
     * 弹层关闭后球回到「用户自己的档」，<b>一个落盘值都不改</b>。
     *
     * @param userWants 用户的档算出来「球该显示吗」
     * @return true 表示球该显示
     */
    public static boolean visibleGiven(boolean userWants) {
        return userWants && !shouldYield();
    }

    /**
     * 登记让位回调（服务侧用）。
     *
     * <p><b>登记即补一次当前状态</b>：服务可能<b>晚于</b>弹层开起来
     * （球被系统回收后重启、或用户开着球但服务晚起），
     * 那时它只听「以后变了再说」就永远学不到「此刻该让位」——
     * 球会压在返回键上直到下一次状态变化。所以登记那一刻立刻把当前状态推给它。
     *
     * @param l 回调；为 null 时退订
     */
    public static void setListener(Listener l) {
        listener = l;
        if (l == null) {
            return;
        }
        boolean yield;
        synchronized (FloatBallYield.class) {
            yield = modalCount > 0;
            lastYield = yield;
        }
        l.onYieldChanged(yield);
    }

    /**
     * 叫一次回调——<b>只在让位状态真的变了才叫</b>。
     *
     * <p><b>为什么只在变了才叫</b>：前台节拍每秒报一次，
     * 状态没变就重刷一次窗口纯属浪费，而且会打断淡入淡出动画。
     */
    private static void notifyIfChanged(boolean yield) {
        synchronized (FloatBallYield.class) {
            if (lastYield == yield) {
                return;
            }
            lastYield = yield;
        }
        Listener l = listener;
        if (l != null) {
            l.onYieldChanged(yield);
        }
    }

    /**
     * 当前登记的回调（供测试与调试读；不作为对外契约）。
     *
     * @return 当前回调；没登记时返回 null
     */
    static Listener currentListener() {
        return listener;
    }
}
