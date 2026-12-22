package com.lykeke.launcher.hud;

/**
 * HUD 连接调度契约（domain 层）。
 *
 * <p>界面只跟这个接口打交道：起停连接、读状态、下发一帧、收回传消息。
 * 底下走 SPP 还是 BLE、怎么分帧、怎么重连，都由实现自己决定，界面不关心。
 *
 * <p>线程约定：{@link Listener} 的回调都在主线程触发，界面可以直接改控件。
 */
public interface IHudController {

    /** 未连接。 */
    int STATE_DISCONNECTED = 0;
    /** 正在连接。 */
    int STATE_CONNECTING = 1;
    /** 已连接，可以下发。 */
    int STATE_CONNECTED = 2;
    /** 出错。通道已关闭，需要重新 {@link #start(Listener)}。 */
    int STATE_ERROR = 3;

    /**
     * 启动连接。
     *
     * <p>已经在连接中或已连接时只替换监听者，不会重连。
     *
     * @param l 状态与回传回调，可为 null（此时只连接不通知）
     */
    void start(Listener l);

    /** 停止并关闭通道，可重复调用。 */
    void stop();

    /** 当前是否已连接且可下发。 */
    boolean isConnected();

    /** 当前连接状态，取值见 {@code STATE_*}。 */
    int connectionState();

    /**
     * 下发一整块数据。
     *
     * <p>实现必须把真正的写操作放到工作线程 —— 蓝牙写是阻塞的，不能占主线程。
     * 未连接或写失败时通过 {@link Listener#onError(String)} 报出来，不静默吞掉。
     *
     * @param frame 待下发数据，内部按链路 MTU 分帧
     */
    void send(byte[] frame);

    /** 连接状态与数据回调。 */
    interface Listener {
        /** 状态变化，取值见 {@code STATE_*}。 */
        void onStateChanged(int state);

        /** 收到一条 HUD 回传消息。 */
        void onInbound(HudMessage msg);

        /** 出错，reason 是可以直接展示的人话。 */
        void onError(String reason);
    }
}
