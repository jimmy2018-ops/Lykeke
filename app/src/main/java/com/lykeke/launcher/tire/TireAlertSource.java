package com.lykeke.launcher.tire;

import com.lykeke.launcher.desktop.CardStateMapper;
import com.lykeke.launcher.domain.AlertSource;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.domain.AlertTextSource;

/**
 * 胎压告警源：把 {@link TireModel#summaryLevel()} 接进告警浮层（纯 Java，零 android import）。
 *
 * <p>判级口径只有一条，来自 {@code docs/告警源盘点与仲裁契约.md} §1.1：
 * <ul>
 *   <li>{@code TIRE_WARN} → {@link AlertState#WARN}；</li>
 *   <li>{@code TIRE_DANGER} → {@link AlertState#DANGER}；</li>
 *   <li>{@code TIRE_NORMAL} / {@code TIRE_OFFLINE} → <b>不浮带</b>
 *       （§4A.9「无读数不许看起来像坏了」：离线是「读不到」，不是「危险」）。</li>
 * </ul>
 *
 * <p><b>为什么本类在 {@code tire} 包而不是 {@code domain} 包</b>：判级常量住在
 * {@code desktop/CardStateMapper}，而 domain 层不许 import {@code desktop}。胎压模块
 * （{@link TireModel} / {@link TireUnitOrder}）本来就按同一口径引它，本类跟着放在这里，
 * 分层红线与「判级只有一处」两条同时成立。
 *
 * <p><b>本类不判浮不浮</b>：它只回答「胎压此刻报什么等级的告警」。优先级、滞回、
 * 最短显示全部在 {@code domain/AlertAggregator}——单一所有者，视图不参与。
 *
 * <p>线程：{@link #sample(long)} 只读 {@link TireModel} 的快照（读侧全是克隆数组），
 * 由 {@code TireAlertWiring} 在主线程调用，不与 OBD 轮询线程抢写。
 */
public final class TireAlertSource implements AlertSource {

    /** 来源标识：优先级表的第一位。 */
    public static final String ID = "tire";

    /**
     * 「查看」动作标识。
     *
     * <p>非 null 即意味着带上那枚动作片可获焦（§4A.8：带默认不进主焦点链，
     * 唯一可选站是「查看」）。动作指向哪里由 UI 层按这个串决定，本层只给标识。
     */
    public static final String ACTION_OPEN = "open:tire";

    private final TireModel model;
    private final AlertTextSource texts;

    /**
     * @param model 胎压模型（只读它，不写）
     * @param texts 文案来源；null 时退回 {@link AlertTextSource#empty()}（只出判定不出文案）
     */
    public TireAlertSource(TireModel model, AlertTextSource texts) {
        this.model = model;
        this.texts = texts != null ? texts : AlertTextSource.empty();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public AlertState sample(long nowMs) {
        if (model == null) {
            return AlertState.none();
        }
        int summary = model.summaryLevel();
        int level = levelOf(summary);
        if (level == AlertState.NONE) {
            return AlertState.none();
        }
        int wheel = worstWheelOf(model.levels(), summary);
        float bar = pressureAt(wheel);
        return AlertState.of(level, ID, texts.value(ID, bar), texts.detail(ID, level, wheel),
                ACTION_OPEN, nowMs, AlertState.DEFAULT_TTL_MS);
    }

    /**
     * 胎压档位 → 告警等级。
     *
     * @param tireStatus {@link CardStateMapper} 的四档之一
     * @return {@link AlertState#WARN} / {@link AlertState#DANGER} / {@link AlertState#NONE}
     */
    static int levelOf(int tireStatus) {
        switch (tireStatus) {
            case CardStateMapper.TIRE_WARN:
                return AlertState.WARN;
            case CardStateMapper.TIRE_DANGER:
                return AlertState.DANGER;
            default:
                return AlertState.NONE;
        }
    }

    /** 第一个达到汇总档位的轮位；一个都不到就返回 0（汇总档位来自同一份数组，正常不会走到）。 */
    static int worstWheelOf(int[] levels, int summary) {
        if (levels == null) {
            return 0;
        }
        for (int i = 0; i < levels.length; i++) {
            if (levels[i] == summary) {
                return i;
            }
        }
        return 0;
    }

    /** 取该轮压力；无读数返回 0（文案侧按「无读数」处理，本层不编造数值）。 */
    private float pressureAt(int wheel) {
        float[] pressures = model.pressures();
        if (pressures == null || wheel < 0 || wheel >= pressures.length) {
            return 0f;
        }
        float bar = pressures[wheel];
        return CardStateMapper.isOffline(bar) ? 0f : bar;
    }
}
