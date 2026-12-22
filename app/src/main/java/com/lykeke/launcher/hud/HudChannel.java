package com.lykeke.launcher.hud;

import java.io.Closeable;

/**
 * HUD 下行通道抽象。
 *
 * <p>HUD 屏有蓝牙 SPP 和 BLE 两种接法，实际用哪种取决于硬件。这里把"怎么发一整张图"
 * 这件事抽成一个接口，上层不用关心底下走的是 RFCOMM 还是 GATT。
 *
 * <p>所有实现都必须在 API 19 上可用 —— BLE 扫描只能用已废弃的
 * {@code BluetoothAdapter.startLeScan}，因为 {@code BluetoothLeScanner}
 * 要到 API 21 才有。
 */
public interface HudChannel extends Closeable {

    /** 通道状态。 */
    enum State {
        /** 未连接。 */
        IDLE,
        /** 正在连接。 */
        CONNECTING,
        /** 已连接，可以下发。 */
        READY,
        /** 出错断开。 */
        FAILED,
        /** 蓝牙不可用（无适配器、未开启、无权限）。 */
        UNAVAILABLE
    }

    /** 通道状态回调。 */
    interface Listener {
        void onState(State state, String detail);
    }

    /** 当前状态。 */
    State state();

    /** 链路 MTU，直接决定 {@link Chunker} 每帧能带多少字节。 */
    int mtu();

    /**
     * 连接。回调在主线程触发。
     *
     * @param target 连接目标：BLE 传设备地址字符串，SPP 传已配对设备地址
     */
    void connect(String target, Listener listener);

    /**
     * 下发一整块数据，内部按 {@link #mtu()} 分帧。
     *
     * @return 实际发出的帧数
     * @throws IllegalStateException 通道未就绪
     */
    int send(byte[] data) throws Exception;

    /** 中断连接，可重复调用。 */
    void disconnect();

    @Override
    void close();
}