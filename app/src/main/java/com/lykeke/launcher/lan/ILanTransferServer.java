package com.lykeke.launcher.lan;

import java.io.IOException;

/**
 * 局域网传输服务契约（domain 层）。
 *
 * <p>车机 USB 口常被占用，换文件改走局域网：车机当 HTTP 服务器，
 * 手机浏览器连上来上传文件。本接口只描述「启停 + 状态 + 事件」，
 * 不暴露 ServerSocket、不暴露存储路径，UI 层只能看到人话级别的结果。
 *
 * <p>实现约束（见 docs/ARCHITECTURE.md 第 1 节）：
 * <ul>
 *   <li>纯 {@link java.net.ServerSocket} + 手写最小 HTTP，不引入第三方 Web 框架；</li>
 *   <li>明文 HTTP，不做 TLS（局域网内可信，且证书属 C 类资源不进仓库）；</li>
 *       口令由 {@code lan/LanTokenGate} 每次启动现生成、不落盘、不进日志；
 *       缺口令或口令不对一律 403，不区分「路由存不存在」；</li>
 *   <li>收到文件即时落盘，页面即时可见。</li>
 * </ul>
 */
public interface ILanTransferServer {

    /**
     * 启动监听。端口被占用、存储不可写时抛 {@link IOException}，
     * 同时通过 {@link Listener#onError(String)} 给出人话原因。
     *
     * @param port 监听端口；传 0 表示由系统分配空闲端口
     * @param l    事件回调，可为 null
     */
    void start(int port, Listener l) throws IOException;

    /** 停止监听并释放端口。未启动时为空操作。 */
    void stop();

    /** 当前是否正在监听。 */
    boolean isRunning();

    /**
     * 手机浏览器应访问的地址，形如 {@code http://192.168.1.20:18080/t/<token>/}。
     *
     * <p><b>恒以斜杠结尾</b>：页面内链接都是相对路径，浏览器按「当前目录」解析，
     * 少了结尾斜杠会把最后一段当文件名，前缀当场被吃掉一段。
     */
    String listenUrl();

    /** 已收文件数（以存储目录里当前的文件数为准）。 */
    int receivedCount();

    /** 服务事件回调。实现方必须在任意线程都能被调用，耗时操作自行切线程。 */
    interface Listener {

        /** 启动成功，url 为手机可访问的地址。 */
        void onStarted(String url);

        /** 收到一个文件并已落盘。 */
        void onFileReceived(String name, long size);

        /** 运行时错误（端口占用 / 存储不可写 / 请求失败），reason 为脱敏后的人话。 */
        void onError(String reason);

        /** 服务已停止。 */
        void onStopped();
    }
}
