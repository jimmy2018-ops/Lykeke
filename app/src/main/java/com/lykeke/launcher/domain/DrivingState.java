package com.lykeke.launcher.domain;

/**
 * 行驶状态的取值口（domain 层，纯 Java，零 android import）。
 *
 * <p>车门告警要回答「行驶中 + 开门」，但本工程没有车速信号源
 * （{@code data/EcarxMileageSignalSource} 明写车速不取），唯一与行驶相关的事实是
 * 原车档位广播，经 {@code data/ParkingState} 收成一条进程内观测。本端口把
 * 「此刻是否确证在行驶档」这件事收成一处，data 层给实现、适配器只问一句。
 *
 * <p><b>为什么是「确证」而不是「大概是」</b>：与 {@code ParkingState} 同一口径——
 * 只有真的观测到行驶档才算 true；没收到过档位、收到的是驻车 / 倒车 / 空档，
 * 一律 false。调用方<b>不许</b>把「没收到」猜成「静止」或「行驶」里的任何一种；
 * 未知就是 false，由车门适配器按「行驶状态拿不到就不报」处理
 * （{@code docs/告警源盘点与仲裁契约.md} §1.4）。
 *
 * <p>本接口只出事实、不做告警判定：浮不浮、优先级、滞回全部归
 * {@link AlertAggregator}。
 */
public interface DrivingState {

    /**
     * 是否确证在行驶档。
     *
     * @return true 表示有明确的行驶观测；未知、驻车、倒车、空档一律 false
     */
    boolean isDriving();
}
