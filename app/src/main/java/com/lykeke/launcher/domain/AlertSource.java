package com.lykeke.launcher.domain;

/**
 * 一个告警来源（domain 层契约，纯 Java）。
 *
 * <p>本接口只回答一件事：<b>此刻这一来源报出什么告警</b>。它不判优先级、不做滞回、
 * 不管显示多久——那三件事全部在 {@link AlertAggregator} 一处，来源不许自己判断
 * 「该不该浮」（{@code docs/告警源盘点与仲裁契约.md} §2.5 单一所有者）。
 *
 * <p><b>为什么是「拉」而不是「推」</b>：现有各 Host 已经是 5s 轮询的推送方，
 * 聚合器在同一个回调里回拉一次样本即可，等于零新增节拍；改成推的话，
 * 每个来源都要自己记「上次报了什么」，重复状态散在 N 处。
 *
 * <p>实现方约定：
 * <ul>
 *   <li>{@link #id()} 必须稳定（{@code tire} / {@code door} / …），它是优先级表的键；</li>
 *   <li>{@link #sample(long)} 只读快照，不改任何状态，可被反复调用；</li>
 *   <li>无告警时返回 {@link AlertState#none()}，<b>不返回 {@code null}</b>——
 *       空引用会让聚合器多一条「来源坏了」的分支，而「这一来源没有告警」是正常取值。</li>
 * </ul>
 */
public interface AlertSource {

    /** 来源标识（优先级表的键，稳定不随文案变）。 */
    String id();

    /**
     * 采一次样。
     *
     * @param nowMs 本次采样时刻（{@code System.currentTimeMillis()}）
     * @return 本来源此刻的告警；没有告警返回 {@link AlertState#none()}
     */
    AlertState sample(long nowMs);
}
