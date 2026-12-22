package com.lykeke.launcher.dlna;

import java.io.IOException;

/**
 * 本机媒体服务的最小能力接口（编排层依赖它，真实实现是 {@link DlnaMediaServer}）。
 *
 * <p><b>为什么要单独成一个接口</b>：{@link DlnaController} 只关心「开服务、拿到基址、停服务」
 * 三件事，不该认识 {@code ServerSocket}。把它抽出来，编排层就能在 JVM 上用假实现单测，
 * 真实 socket 只出现在 {@link DlnaMediaServer} 一个类里。
 *
 * <p>接口与实现分开，也避免 {@code DlnaMediaServer implements DlnaMediaServer.Host}
 * 这种自引用（Java 不允许类在声明处引用自己内部尚未定型的接口）。
 */
public interface DlnaMediaHost {

    /**
     * 开始服务，绑定端口并生成本次会话的访问路径。
     *
     * @param token 本次投屏会话的一次性 token
     * @throws IOException 端口绑定失败
     */
    void start(String token) throws IOException;

    /**
     * 本机可被同网段访问的基址，形如 {@code http://192.168.1.20:54321}。
     *
     * @return 基址；未启动时为 {@code null}
     */
    String baseUrl();

    /** 停止服务并释放端口；可重复调用。 */
    void stop();
}
