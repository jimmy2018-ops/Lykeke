package com.lykeke.launcher.data;

import com.lykeke.launcher.climate.ClimateModel;
import com.lykeke.launcher.climate.ClimateState;

/**
 * 空调只读信号源的<b>合成</b>器：按给定顺序取第一个「真的给得出值」的源。
 *
 * <p><b>为什么需要它</b>：820A 车机上有两条互不相干的只读通道 —— ECARX SDK 的
 * {@code IHvacState} 快照（{@link EcarxClimateSignalSource}）与
 * {@code android.car} 的 {@code CarPropertyManager} 属性（{@link CarClimateBridge}）。
 * 前者有的固件不开放、后者有的固件权限不足，且两者能读到的字段覆盖不同。
 * {@code ClimateModel} 只有一个注入点，所以合成这一层，语义是「谁先给出值就用谁」。
 *
 * <p><b>为什么「第一个给出值」而不是「合并两份」</b>：把两份字段逐格拼起来需要
 * 一张「哪个字段以谁为准」的表，那不是事实，是拍脑袋；且两块的数据可能是不同时刻的，
 * 拼出来的快照会是两个时刻的混合物。取先到的那一份，语义简单、可证伪。
 *
 * <p><b>非 820A / 模拟器上行为不变</b>：两条都不通时两个源都自报未就绪，
 * 本类也如实报未就绪，{@code ClimateModel.isDemoMode()} 仍为 true，
 * 面板停在演示态 —— 与接入之前逐字节一致。
 *
 * <p><b>不做判定</b>：本类不判车型、不判能力门（那是调用方
 * {@code LauncherApp} 的事），只做「依次问、第一个就绪的说话」。
 */
public final class CompositeClimateSignalSource implements ClimateModel.ClimateSignalSource {

    /** 按优先级排列的候选源；可能为空。 */
    private final ClimateModel.ClimateSignalSource[] candidates;

    /**
     * @param candidates 候选源，可为 null / 空；数组里的 null 元素会被跳过
     */
    public CompositeClimateSignalSource(ClimateModel.ClimateSignalSource... candidates) {
        this.candidates = candidates != null ? candidates.clone() : new ClimateModel.ClimateSignalSource[0];
    }

    /**
     * 本合成源是否就绪：只要有一个候选自报就绪就算就绪。
     *
     * <p>与 {@link ClimateModel#isDemoMode()} 同一口径 —— 那里判的就是这一个方法。
     * 一个都不就绪时返回 false，模型保持演示态。
     *
     * @return 至少有一条通道可用
     */
    @Override
    public boolean isReady() {
        for (ClimateModel.ClimateSignalSource source : candidates) {
            if (source != null && source.isReady()) {
                return true;
            }
        }
        return false;
    }

    /**
     * 读一份快照：按顺序问候选，返回第一个非 null 的结果。
     *
     * <p>某个源自报就绪但这次读不出值时继续问下一个 —— 就绪只是「上次能读到」的
     * 缓存结论，固件可能中途收权限。全部读不到返回 null（模型不落盘、不改状态）。
     *
     * @return 快照；全不通返回 null
     */
    @Override
    public ClimateState readState() {
        for (ClimateModel.ClimateSignalSource source : candidates) {
            if (source == null) {
                continue;
            }
            ClimateState state = source.readState();
            if (state != null) {
                return state;
            }
        }
        return null;
    }
}
