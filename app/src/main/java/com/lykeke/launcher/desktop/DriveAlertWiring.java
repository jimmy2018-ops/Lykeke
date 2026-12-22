package com.lykeke.launcher.desktop;

import com.lykeke.launcher.door.DoorAlertSource;
import com.lykeke.launcher.door.DoorSignalSource;
import com.lykeke.launcher.drive.DriveWarnSettings;
import com.lykeke.launcher.domain.AlertAggregator;
import com.lykeke.launcher.domain.AlertFeature;
import com.lykeke.launcher.domain.AlertState;
import com.lykeke.launcher.domain.AlertTextSource;
import com.lykeke.launcher.domain.DrivingState;
import com.lykeke.launcher.energy.BatteryAlertSource;
import com.lykeke.launcher.energy.EnergySignalSource;

/**
 * 车门 / 电池 → 告警聚合器的接线点（本类在 {@code desktop}，与 {@link DoorHost} /
 *
 * <p>照 {@link TireAlertWiring} 的范式，只做三件事：建告警源、登记进
 * {@link AlertAggregator}、在来源每次推送时让聚合器采一轮样。<b>它没有任何判级</b>——
 * 判级在 {@link DoorAlertSource} / {@link BatteryAlertSource}，优先级 / 滞回 /
 * 最短显示全部在聚合器。
 *
 * <p><b>与胎压接线同一条降级口径</b>：{@link AlertFeature#enabled()} 关着（或两个源都拿不到）
 * 时返回空壳，{@link #refresh(long)} 第一次判断就返回，不登记来源、不采样、不改任何状态。
 * 默认档下本功能对现有行为的影响是 0。
 *
 * <p><b>车门开关变化即时生效</b>：{@link DoorAlertSource} 的开关在构造期定一次，
 * 若只建一次，用户在驾驶模式页改了「车门未关提醒」就要重启才生效。本类在每次
 * {@link #refresh(long)} 里比对一次 {@link DriveWarnSettings#isDoorEnabled()}，
 * 变了就原地换一个来源（聚合器按来源 id 去重，会替换掉旧的，确认状态不丢）。
 *
 * <p>线程：{@link #refresh(long)} 由 {@link DoorHost} / {@link EnergyHost} 在各自的
 * 推送路径上调用；聚合器对外方法一律 {@code synchronized}，与读数线程并发安全。
 */
public final class DriveAlertWiring {

    private final AlertAggregator aggregator;
    private final AlertTextSource texts;

    private DoorSignalSource door;
    private DriveWarnSettings warnSettings;
    private DrivingState driving;
    private DoorAlertSource doorSource;
    private int doorEnabledSnapshot = -1;

    private DriveAlertWiring(AlertAggregator aggregator, AlertTextSource texts) {
        this.aggregator = aggregator;
        this.texts = texts;
    }

    /**
     * 把车门 / 电池来源接到告警聚合器上。
     *
     * <p>开关关着（默认）时返回空壳，不登记任何来源。重复调用是安全的：
     * 聚合器按来源 id 去重，重新 attach 只会换掉那一个来源。
     *
     * @param aggregator   目标聚合器；生产传 {@link AlertAggregator#shared()}，单测可传独立实例
     * @param door         车门信号源；null 时不登记车门来源
     * @param energy       能量信号源；null 时不登记电池来源
     * @param warnSettings 行车告警设置（取车门开关当前值）；null 时按「关着」处理
     * @param driving      行驶状态取值口；null 时车门来源恒不报（拿不到行驶态就不报）
     * @param cardTexts    文案取值口（{@link CardTextSource#of}）；null 时不出文案
     * @return 接线句柄；永不为 null
     */
    public static DriveAlertWiring attach(AlertAggregator aggregator, DoorSignalSource door,
                                          EnergySignalSource energy, DriveWarnSettings warnSettings,
                                          DrivingState driving, CardTextSource cardTexts) {
        if (!AlertFeature.enabled() || aggregator == null
                || (door == null && energy == null)) {
            return new DriveAlertWiring(null, null);
        }
        AlertTextSource alertTexts = new DriveAlertTexts(cardTexts);
        DriveAlertWiring wiring = new DriveAlertWiring(aggregator, alertTexts);
        wiring.door = door;
        wiring.warnSettings = warnSettings;
        wiring.driving = driving;
        wiring.registerDoor();
        if (energy != null) {
            aggregator.register(new BatteryAlertSource(energy, alertTexts));
        }
        return wiring;
    }

    /**
     * 来源推来新快照：让聚合器采一轮样。
     *
     * <p>采样节拍就是各来源自己的 5s 轮询，本类不排任何定时器。
     *
     * @param nowMs 本次推送时刻（{@code System.currentTimeMillis()}）
     * @return 聚合器给出的当前应显示的那一条；空壳或机制关着时返回「没有告警」
     */
    public AlertState refresh(long nowMs) {
        if (aggregator == null) {
            return AlertState.none();
        }
        if (door != null) {
            int now = (warnSettings != null && warnSettings.isDoorEnabled()) ? 1 : 0;
            if (now != doorEnabledSnapshot) {
                registerDoor();
            }
        }
        return aggregator.refresh(nowMs);
    }

    /** 按当前车门开关登记（或替换）车门来源。 */
    private void registerDoor() {
        if (door == null || aggregator == null) {
            return;
        }
        boolean enabled = warnSettings != null && warnSettings.isDoorEnabled();
        doorSource = new DoorAlertSource(door, enabled, driving, texts);
        aggregator.register(doorSource);
        doorEnabledSnapshot = enabled ? 1 : 0;
    }

    /** 当前登记的车门来源（排障与单测读；界面不许拿它自己判浮不浮）。 */
    DoorAlertSource doorSource() {
        return doorSource;
    }
}
