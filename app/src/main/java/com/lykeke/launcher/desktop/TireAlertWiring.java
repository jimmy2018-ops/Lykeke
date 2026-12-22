package com.lykeke.launcher.desktop;

import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.tire.TireAlertSource;
import com.lykeke.launcher.tire.TireModel;

/**
 * 胎压 → 告警聚合器的接线点（本类在 {@code desktop}，与 {@link TireHost} 同层）。
 *
 * <p>只做三件事：建一个 {@link TireAlertSource}、把它登记进 {@link AlertAggregator#shared()}、
 * 在胎压模型每次推送时让聚合器采一轮样。<b>它没有任何判定</b>——判级在
 * {@link TireAlertSource}，优先级 / 滞回 / 最短显示在聚合器。
 *
 * <p><b>为什么不把这段塞进 {@link TireHost}</b>：{@code TireHost} 的职责是「把模型快照推给
 * 胎贴」（单位、卡片订阅、OBD 起停）。告警接线是另一件事——登记到哪个聚合器、开关关着
 * 时不登记、单位要不要跟着卡走。放这里，{@code TireHost} 只多两行调用，规则也只有一处可读。
 *
 * <p><b>开关关着时零成本</b>：{@link #attach} 返回空壳（内部聚合器为 null），
 * {@link #refresh(long)} 与 {@link #setUnit(int)} 第一次判断就返回，不登记来源、
 * 不采样、不改任何状态。默认档下本功能对现有行为的影响是 0。
 *
 * <p>线程：{@link #refresh(long)} 由 {@link TireHost} 在主线程上调用（它已把模型回调切到主线程），
 * 聚合器对外方法一律 {@code synchronized}，与读数线程并发安全。
 */
public final class TireAlertWiring {

    private final AlertAggregator aggregator;
    private final TireAlertTexts texts;

    private TireAlertWiring(AlertAggregator aggregator, TireAlertTexts texts) {
        this.aggregator = aggregator;
        this.texts = texts;
    }

    /**
     * 把胎压模型接到告警聚合器上。
     *
     * <p>开关关着（默认）时返回空壳，不登记任何来源。重复调用是安全的：
     * 聚合器按来源 id 去重，重新 attach 只会换掉那一个来源。
     *
     * @param model 胎压模型；null 时同样返回空壳
     * @param texts 文案取值口（{@link CardTextSource#of}）；null 时不出文案
     * @param unit  当前显示单位
     * @return 接线句柄；永不为 null
     */
    public static TireAlertWiring attach(TireModel model, CardTextSource texts, int unit) {
        if (!AlertFeature.enabled() || model == null) {
            return new TireAlertWiring(null, null);
        }
        TireAlertTexts source = new TireAlertTexts(texts, unit);
        AlertAggregator aggregator = AlertAggregator.shared();
        aggregator.register(new TireAlertSource(model, source));
        return new TireAlertWiring(aggregator, source);
    }

    /**
     * 胎压模型推来新快照：让聚合器采一轮样。
     *
     * <p>采样节拍就是胎压自己的 5s 轮询，本类不排任何定时器。
     *
     * @param nowMs 本次推送时刻（{@code System.currentTimeMillis()}）
     */
    public void refresh(long nowMs) {
        if (aggregator == null) {
            return;
        }
        aggregator.refresh(nowMs);
    }

    /**
     * 跟随胎压卡切换显示单位（用户按一下卡就换一档，带上的数字必须同时变）。
     *
     * @param unit 新单位；非法值由文案层整笔丢弃
     */
    public void setUnit(int unit) {
        if (texts != null) {
            texts.setUnit(unit);
        }
    }
}
