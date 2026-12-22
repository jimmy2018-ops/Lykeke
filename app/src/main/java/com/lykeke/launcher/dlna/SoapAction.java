package com.lykeke.launcher.dlna;

/**
 * SOAP 信封与 AVTransport 控制体的构造（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p>投屏控制往设备的 {@code AVTransport} 控制点发 SOAP 1.1 请求，本轮需要五个动作：
 * {@code SetAVTransportURI}（带 DIDL-Lite）、{@code Play}、{@code Pause}、
 * {@code Stop}、{@code Seek}，外加一个只读的 {@code GetPositionInfo}。
 *
 * <p>信封结构固定：外层 {@code s:Envelope} + {@code s:Body}，动作元素带
 * {@code xmlns:u} 指向服务 URN。{@code Seek} 的单位固定用 {@code REL_TIME}，
 * 目标值是 {@code HH:MM:SS}（由 {@link DidlLite#formatDuration} 产出）。
 *
 * <p>文本与属性值一律经 {@link DidlLite#escape}；DIDL-Lite 本身已是合法 XML，
 * 作为 {@code CurrentURIMetaData} 的内容原样内嵌，不二次转义。
 */
public final class SoapAction {

    /** AVTransport 服务 URN，也是 SOAPAction 的前缀。 */
    public static final String AV_TRANSPORT_URN =
            "urn:schemas-upnp-org:service:AVTransport:1";

    /** 投屏会话的实例号，UPnP 媒体渲染器通常只认 0。 */
    public static final String INSTANCE_ID = "0";

    /** SOAP 1.1 信封命名空间。 */
    private static final String SOAP_NS = "http://schemas.xmlsoap.org/soap/envelope/";

    /** SOAP 1.1 编码风格。 */
    private static final String SOAP_ENCODING = "http://schemas.xmlsoap.org/soap/encoding/";

    /** SOAP 请求的 Content-Type。 */
    private static final String CONTENT_TYPE = "text/xml; charset=\"utf-8\"";

    /** {@code Seek} 的时间单位：相对时间。 */
    public static final String UNIT_REL_TIME = "REL_TIME";

    private SoapAction() {
    }

    /** SOAP 请求的 {@code Content-Type} 头值。 */
    public static String contentType() {
        return CONTENT_TYPE;
    }

    /**
     * 拼 {@code SOAPAction} 头值：服务 URN + {@code #} + 动作名。
     */
    public static String soapAction(String serviceUrn, String action) {
        return serviceUrn + "#" + action;
    }

    /**
     * {@code SetAVTransportURI}：把当前 URI 与元数据告诉渲染器。
     *
     * @param instanceId 实例号
     * @param uri        拉取地址（本机媒体服务的带 token 地址）
     * @param didl       DIDL-Lite 元数据（由 {@link DidlLite#render} 产出）
     */
    public static String setAvTransportUri(String instanceId, String uri, String didl) {
        String inner = "<InstanceID>" + DidlLite.escape(instanceId) + "</InstanceID>"
                + "<CurrentURI>" + DidlLite.escape(uri) + "</CurrentURI>"
                + "<CurrentURIMetaData>" + (didl == null ? "" : didl) + "</CurrentURIMetaData>";
        return envelope("SetAVTransportURI", AV_TRANSPORT_URN, inner);
    }

    /** {@code Play}。 */
    public static String play(String instanceId) {
        return instanceOnly("Play", instanceId);
    }

    /** {@code Pause}。 */
    public static String pause(String instanceId) {
        return instanceOnly("Pause", instanceId);
    }

    /** {@code Stop}。 */
    public static String stop(String instanceId) {
        return instanceOnly("Stop", instanceId);
    }

    /** {@code GetPositionInfo}（只读，用于读回进度）。 */
    public static String getPositionInfo(String instanceId) {
        return instanceOnly("GetPositionInfo", instanceId);
    }

    /**
     * {@code Seek}：跳到相对时间点。
     *
     * @param instanceId 实例号
     * @param unit       时间单位，本工程固定 {@link #UNIT_REL_TIME}
     * @param target     {@code HH:MM:SS} 形式的目标时间
     */
    public static String seek(String instanceId, String unit, String target) {
        String inner = "<InstanceID>" + DidlLite.escape(instanceId) + "</InstanceID>"
                + "<Unit>" + DidlLite.escape(unit) + "</Unit>"
                + "<Target>" + DidlLite.escape(target) + "</Target>";
        return envelope("Seek", AV_TRANSPORT_URN, inner);
    }

    /** 拼一个完整的 SOAP 1.1 信封。 */
    public static String envelope(String action, String serviceUrn, String inner) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        sb.append("<s:Envelope xmlns:s=\"").append(SOAP_NS).append("\" ")
                .append("s:encodingStyle=\"").append(SOAP_ENCODING).append("\">\n");
        sb.append("<s:Body>\n");
        sb.append("<u:").append(action).append(" xmlns:u=\"").append(serviceUrn).append("\">\n");
        sb.append(inner).append('\n');
        sb.append("</u:").append(action).append(">\n");
        sb.append("</s:Body>\n");
        sb.append("</s:Envelope>");
        return sb.toString();
    }

    private static String instanceOnly(String action, String instanceId) {
        String inner = "<InstanceID>" + DidlLite.escape(instanceId) + "</InstanceID>";
        return envelope(action, AV_TRANSPORT_URN, inner);
    }
}
