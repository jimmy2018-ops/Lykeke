package com.lykeke.launcher.dlna;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * SSDP 报文的构造与解析（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p>只干两件事：拼一条 {@code M-SEARCH} 请求、把一条响应拆成
 * {@code LOCATION / USN / ST} 三个头。不碰 socket、不碰线程，因此逐字断言都能直接写。
 *
 * <p><b>搜索超时口径</b>：{@code MX: 3}（服务方应在 3 秒内应答），
 * 客户端最多等 {@link #TIMEOUT_MILLIS} 毫秒收包。这是本轮定的发现时限。
 */
public final class SsdpMessage {

    /** SSDP 组播地址（组 + 端口）。 */
    public static final String SSDP_GROUP = "239.255.255.250";

    /** SSDP 组播端口，UPnP 标准值。 */
    public static final int SSDP_PORT = 1900;

    /** 组播地址的字符串形式，直接用于 {@code HOST} 头。 */
    public static final String SSDP_ADDRESS = SSDP_GROUP + ":" + SSDP_PORT;

    /** 要发现的设备类型：媒体渲染器（投屏接收方）。 */
    public static final String ST_MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1";

    /** 请求里的 {@code MX}：服务方应在 3 秒内应答。 */
    public static final int MX_SECONDS = 3;

    /** 客户端最多等 4 秒收包。 */
    public static final int TIMEOUT_MILLIS = 4000;

    /** 请求里的 {@code USER-AGENT}。 */
    private static final String USER_AGENT = "Lykeke-Dlna/1.0";

    private SsdpMessage() {
    }

    /**
     * 构造一条 {@code M-SEARCH} 请求。
     *
     * <p>报文逐字为：
     * <pre>
     * M-SEARCH * HTTP/1.1\r\n
     * HOST: 239.255.255.250:1900\r\n
     * MAN: "SSDP:DISCOVER"\r\n
     * MX: 3\r\n
     * ST: &lt;st&gt;\r\n
     * USER-AGENT: Lykeke-Dlna/1.0\r\n
     * \r\n
     * </pre>
     *
     * @param st  要发现的设备类型，通常传 {@link #ST_MEDIA_RENDERER}
     * @param mx  服务方应答时限（秒）
     * @return 可直接交给 {@link SsdpTransport#search} 的报文
     */
    public static String mSearch(String st, int mx) {
        StringBuilder sb = new StringBuilder(160);
        sb.append("M-SEARCH * HTTP/1.1\r\n");
        sb.append("HOST: ").append(SSDP_ADDRESS).append("\r\n");
        sb.append("MAN: \"SSDP:DISCOVER\"\r\n");
        sb.append("MX: ").append(mx).append("\r\n");
        sb.append("ST: ").append(st).append("\r\n");
        sb.append("USER-AGENT: ").append(USER_AGENT).append("\r\n");
        sb.append("\r\n");
        return sb.toString();
    }

    /** 用默认的媒体渲染器类型与 {@value #MX_SECONDS} 秒构造请求。 */
    public static String mSearch() {
        return mSearch(ST_MEDIA_RENDERER, MX_SECONDS);
    }

    /**
     * 解析一条 SSDP 响应。
     *
     * <p>响应是 HTTP 风格的头块，头名大小写不敏感。缺某个头时对应字段为 {@code null}
     * （例如没有 {@code LOCATION} 的响应仍会返回对象，由调用方决定跳过）。
     *
     * @param raw 原始响应报文
     * @return 解析结果；入参为空 / 只有空白时返回 {@code null}
     */
    public static Response parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        Map<String, String> headers = headersOf(raw);
        return new Response(headers.get("location"), headers.get("usn"), headers.get("st"));
    }

    /** 把响应文本拆成小写头名到头值的映射；重复头只取第一次出现的。 */
    private static Map<String, String> headersOf(String raw) {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        String[] lines = raw.split("\r?\n");
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
            if (name.isEmpty() || headers.containsKey(name)) {
                continue;
            }
            String value = line.substring(colon + 1).trim();
            headers.put(name, value);
        }
        return headers;
    }

    /** 一条 SSDP 响应的三个关键字段。 */
    public static final class Response {

        private final String location;
        private final String usn;
        private final String st;

        Response(String location, String usn, String st) {
            this.location = location;
            this.usn = usn;
            this.st = st;
        }

        /** {@code LOCATION}：设备描述 XML 的地址；缺失为 {@code null}。 */
        public String location() {
            return location;
        }

        /** {@code USN}：设备唯一名；缺失为 {@code null}。 */
        public String usn() {
            return usn;
        }

        /** {@code ST}：响应对应的设备类型；缺失为 {@code null}。 */
        public String st() {
            return st;
        }

        /**
         * 是否是 UPnP 设备。
         *
         * <p>判据是 {@code ST} 落在 UPnP 的命名空间里。响应可能是别的组播服务（或没有 {@code ST}），
         * 这些一律不算 UPnP，编排层据此跳过，不拿它当投屏设备。
         */
        public boolean isUpnp() {
            return st != null && st.startsWith("urn:schemas-upnp-org:");
        }
    }
}
