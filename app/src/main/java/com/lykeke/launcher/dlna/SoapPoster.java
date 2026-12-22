package com.lykeke.launcher.dlna;

import java.io.IOException;

/**
 * SOAP / HTTP 收发（平台层接口）。
 *
 * <p><b>为什么要有它</b>：投屏控制是往设备的 {@code AVTransport} 控制点发 SOAP POST，
 * 设备描述是拉一条普通 HTTP GET。两类请求都走 {@code HttpURLConnection}，
 * 但编排层只关心「把报文发出去、把响应体拿回来」，不关心连接怎么开、超时怎么设。
 * 真实实现见 {@link DlnaPlatform#newSoapPoster()}。
 */
public interface SoapPoster {

    /**
     * 发一条 SOAP POST。
     *
     * @param url        设备 {@code AVTransport} 的 {@code controlURL}（绝对地址）
     * @param soapAction 头里的 {@code SOAPAction}，形如
     *                   {@code urn:schemas-upnp-org:service:AVTransport:1#Play}
     * @param body       完整的 SOAP 信封（见 {@link SoapAction}）
     * @return 服务端响应体；无响应体返回空串
     * @throws IOException 连接 / 读写失败
     */
    String post(String url, String soapAction, String body) throws IOException;

    /**
     * 发一条普通 GET，用于拉设备描述 XML（SSDP 响应里的 {@code LOCATION}）。
     *
     * @param url 设备描述地址（绝对地址）
     * @return 响应体（设备描述 XML）；无响应体返回空串
     * @throws IOException 连接 / 读写失败
     */
    String get(String url) throws IOException;
}
