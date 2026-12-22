package com.lykeke.launcher.data;

import com.lykeke.launcher.domain.DrivingState;

/**
 * 档位广播 → 行驶状态（data 层，纯 Java，零 android import）。
 *
 * <p>本工程没有车速信号源（{@code data/EcarxMileageSignalSource} 明写车速不取，
 * 全树也没有别的车速 getter），唯一的行驶相关事实是原车档位广播，经
 * {@link ParkingState} 收成一条进程内观测。本类把这条观测翻译成
 * {@link DrivingState}：<b>只有确证收到 D 档</b>才算行驶。
 *
 * <p><b>未知就是 false，不猜</b>：没收到过档位、收到 P / R / N，
 * {@link ParkingState#lastGear()} 都不是 D，本类一律返回 false。调用方据此
 * 「行驶状态拿不到就不报」，不会把未知当成静止或行驶里的任何一种。
 *
 * <p><b>为什么放在 data 层</b>：档位观测是 data 层的静态桥，本类只是把它翻成
 * domain 端口的取值，不新增观测、不新增线程、不落盘、不联网。
 */
public final class GearDrivingState implements DrivingState {

    /** 行驶档。{@code ParkingState} 收到广播后已归一成大写，直接等值比较即可。 */
    private static final String GEAR_DRIVE = "D";

    @Override
    public boolean isDriving() {
        return GEAR_DRIVE.equals(ParkingState.lastGear());
    }
}
