package com.lykeke.launcher.desktop;

import com.lykeke.launcher.door.DoorSignalSource;
import com.lykeke.launcher.door.DoorSnapshot;
import com.lykeke.launcher.energy.EnergySignalSource;
import com.lykeke.launcher.energy.EnergySnapshot;

/**
 *
 * <hr>
 * <p><b>为什么需要它</b>：{@link DoorHost} / {@link EnergyHost} 每 5 秒读一次厂商信号，
 * 把同一份摘要同时推给卡片与告警聚合器。而 {@code door/DoorAlertSource} /
 * {@code energy/BatteryAlertSource} 的采样是<b>拉式</b>的（{@code sample(nowMs)} 里自己
 * 再读一次源）——直接把它们接上，同一轮就变成<b>读两次厂商接口</b>。
 *
 * <p>两次读的代价在这个场景里是真的：老车机上车道门状态与能量状态都走厂商 Binder／反射，
 * 一次读是毫秒级开销；更要紧的是<b>两次读可能读到不同的值</b>——卡片上写「4 门已关」、
 * 告警带却按「3 号门开着」浮出来，用户看到的就是自相矛盾的界面。
 * 本类就是让告警采样复用那次读数的落点。
 *
 * <hr>
 * <p><b>语义</b>：{@link #set} 写入本轮读数（可为 null，表示本轮该源不可用），
 * {@link #readSnapshot} 只回最近一次写入的值，<b>自己不读厂商接口</b>。
 * 于是「读数失败」会如实变成「该告警源不可用」，聚合器按既有降级口径收起那条带，
 * 不会拿上一轮的旧值把带冻住。
 *
 * <p>线程：写入在各自 Host 的轮询线程，读取在聚合器采样里（{@code synchronized}）。
 * 字段用 {@code volatile}——写的是一份不可变快照引用，读到上一轮的值不会画错任何东西
 * （聚合器两次采样之间有 5 秒，且它自己也有降级确认）。
 */
final class SnapshotRelay {

    private SnapshotRelay() {
    }

    /** 车门摘要转交口：{@link DoorHost} 每轮写一次，{@code DoorAlertSource} 读这一份。 */
    static final class Door implements DoorSignalSource {

        private volatile DoorSnapshot latest;

        /** 写入本轮读数；null 表示本轮不可用。 */
        void set(DoorSnapshot snapshot) {
            this.latest = snapshot;
        }

        @Override
        public DoorSnapshot readSnapshot() {
            return latest;
        }

        @Override
        public String reason() {
            // 转交口没有自己的降级原因：真正的原因为空由写入方（DoorHost）从原源取。
            return "";
        }
    }

    /** 能量摘要转交口：{@link EnergyHost} 每轮写一次，{@code BatteryAlertSource} 读这一份。 */
    static final class Energy implements EnergySignalSource {

        private volatile EnergySnapshot latest;

        /** 写入本轮读数；null 表示本轮不可用。 */
        void set(EnergySnapshot snapshot) {
            this.latest = snapshot;
        }

        @Override
        public EnergySnapshot readSnapshot() {
            return latest;
        }

        @Override
        public String reason() {
            return "";
        }

        @Override
        public void release() {
            // 转交口不持任何远端回调（真正的 release 由 EnergyHost 对原源调用）
        }
    }
}
