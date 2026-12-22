package com.lykeke.launcher.dlna;

import java.io.IOException;
import java.util.List;

/**
 * SSDP 组播收发（平台层接口）。
 *
 * <p><b>为什么要有它</b>：DLNA 发现走 UDP 组播，真实实现要用 {@code MulticastSocket}，
 * 而编排层（{@link DlnaController}）只需要「发出去、把收到的报文原样拿回来」，
 * 不关心 socket 怎么开、组怎么加。把网络藏在接口后面，编排层才能在 JVM 上用假实现单测。
 *
 * <p><b>真实实现</b>见 {@link DlnaPlatform#newSsdpTransport()}。它需要
 * {@code CHANGE_WIFI_MULTICAST_STATE} 权限（SSDP 组播的硬要求），这是全工程为 DLNA 唯一新增的权限。
 */
public interface SsdpTransport {

    /**
     * 发出一条 SSDP 请求，在超时内收集所有收到的响应报文。
     *
     * @param request        已构造好的请求报文（含 CRLF，见 {@link SsdpMessage#mSearch()}）
     * @param timeoutMillis  最长等待毫秒；非正数按 0 处理
     * @return 收到的原始响应报文列表；一条都没收到返回空表，不返回 null
     * @throws IOException 组播 socket 打开 / 收发失败
     */
    List<String> search(String request, int timeoutMillis) throws IOException;

    /**
     * 释放底层 socket。可重复调用；释放后再调用 {@link #search} 应抛出 {@link IOException}。
     */
    void close();
}
