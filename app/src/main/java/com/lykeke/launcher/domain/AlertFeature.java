package com.lykeke.launcher.domain;

/**
 * 告警浮层的开关（domain 层，纯 Java，零 android import）。
 *
 * <p>这是<b>编译期固定的机制开关</b>，不是用户设置：不开它，全工程的行为与本功能
 * 加入之前一字不差——聚合器不会被调用、不会有任何一条带、也不会有人去问告警状态。
 *
 * <p><b>为什么是静态常量而不是落盘键</b>：本轮的验收要求「关时行为与现在完全一致」，
 * 一个落盘键会引入「默认值读错就把功能打开了」的风险，也给「谁能改它」留了口子。
 * 等浮层带（UI 层）接线完成、实拍验过，再把默认值翻成 {@code true} 就是一处改动。
 *
 * 于是「机制先落地、视图后接」这一段已经走完。
 *
 * <p><b>开关关着时仍然是零成本</b>：{@code AlertAggregator#refresh} / {@code #tick}
 * 第一句就判 {@link #enabled()}，为假时直接返回「没有告警」；
 * {@code desktop/AlertBandHost#attach} 同样第一句就返回不建视图的实例。
 * 也就是说「关」这条路今天仍然可走、仍然零成本——
 * {@link #setEnabled(boolean)} 与 {@link #reset()} 两个写口保留着，单测靠它们
 * 在同一个 JVM 里分别验「开」与「关」两条路。
 */
public final class AlertFeature {

    private static final boolean DEFAULT_ENABLED = true;

    /** 当前开关值；只有本类能改，读侧一律走 {@link #enabled()}。 */
    private static volatile boolean enabled = DEFAULT_ENABLED;

    private AlertFeature() {
    }

    /**
     * 告警浮层机制是否启用。
     *
     * @return true 表示聚合器参与仲裁、浮层带可以出现
     */
    public static boolean enabled() {
        return enabled;
    }

    /**
     * 翻开关（供接线与单测用）。
     *
     * <p>正常运行时无人调用它：正式打开的方式是把 {@link #DEFAULT_ENABLED} 改成 true。
     * 保留写口是为了让单测能在同一个 JVM 里分别验「开」与「关」两条路。
     *
     * @param value 目标值
     */
    public static void setEnabled(boolean value) {
        enabled = value;
    }

    /** 恢复出厂默认（单测 {@code @After} 用，避免开关漏到下一条用例）。 */
    public static void reset() {
        enabled = DEFAULT_ENABLED;
    }
}
