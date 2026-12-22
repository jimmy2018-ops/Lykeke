package com.lykeke.launcher.dlna;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * 设备描述 XML 的解析（纯函数，零 {@code android.*}，JVM 可测）。
 *
 * <p>SSDP 响应的 {@code LOCATION} 指向一份 UPnP 设备描述，投屏控制只关心其中三样：
 * {@code friendlyName}（给用户看的名字）、{@code UDN}（设备唯一名）、
 * 以及 {@code AVTransport} 服务的 {@code controlURL}（SOAP 往哪发）。
 *
 * <p>用 JDK 自带的 DOM 解析，不引任何第三方库；解析前先做一遍防外部实体的加固，
 * 因为这份 XML 来自同网段的陌生设备，不该允许它拉着我们去读本地文件。
 *
 * <p>解析失败一律返回 {@code null}（调用方跳过该设备），不抛——
 * 发现阶段不能因为一个坏设备把整轮搜索带崩。
 */
public final class DeviceDescription {

    /** AVTransport 服务类型，投屏控制只认这一个服务。 */
    public static final String AV_TRANSPORT_SERVICE = "urn:schemas-upnp-org:service:AVTransport:1";

    /** 服务类型里用来认 AVTransport 的子串。 */
    private static final String AV_TRANSPORT_TAG = "AVTransport";

    private DeviceDescription() {
    }

    /** 设备描述里的一个服务。字段缺失时为 {@code null}。 */
    public static final class Service {

        private final String serviceType;
        private final String serviceId;
        private final String controlUrl;
        private final String eventSubUrl;
        private final String scpdUrl;

        Service(String serviceType, String serviceId, String controlUrl,
                String eventSubUrl, String scpdUrl) {
            this.serviceType = serviceType;
            this.serviceId = serviceId;
            this.controlUrl = controlUrl;
            this.eventSubUrl = eventSubUrl;
            this.scpdUrl = scpdUrl;
        }

        public String serviceType() {
            return serviceType;
        }

        public String serviceId() {
            return serviceId;
        }

        /** SOAP 控制地址；缺失为 {@code null}。 */
        public String controlUrl() {
            return controlUrl;
        }

        public String eventSubUrl() {
            return eventSubUrl;
        }

        public String scpdUrl() {
            return scpdUrl;
        }
    }

    /** 一台被发现的 UPnP 设备。 */
    public static final class Device {

        private final String friendlyName;
        private final String udn;
        private final String deviceType;
        private final List<Service> services;

        Device(String friendlyName, String udn, String deviceType, List<Service> services) {
            this.friendlyName = friendlyName;
            this.udn = udn;
            this.deviceType = deviceType;
            this.services = Collections.unmodifiableList(services);
        }

        public String friendlyName() {
            return friendlyName;
        }

        public String udn() {
            return udn;
        }

        public String deviceType() {
            return deviceType;
        }

        /** 全部服务，保持描述文档里的出现顺序。 */
        public List<Service> services() {
            return services;
        }

        /**
         * AVTransport 服务的 {@code controlURL}。
         *
         * @return 控制地址；描述里没有 AVTransport（或它没有 {@code controlURL}）时返回 {@code null}
         */
        public String avTransportControlUrl() {
            for (Service service : services) {
                if (service.serviceType() != null
                        && service.serviceType().contains(AV_TRANSPORT_TAG)
                        && service.controlUrl() != null) {
                    return service.controlUrl();
                }
            }
            return null;
        }
    }

    /**
     * 解析设备描述 XML。
     *
     * @param xml 设备描述原文
     * @return 解析结果；入参为空、XML 非法、没有根元素时返回 {@code null}
     */
    public static Device parse(String xml) {
        if (xml == null || xml.trim().isEmpty()) {
            return null;
        }
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            harden(factory);
            Document document = factory.newDocumentBuilder()
                    .parse(new InputSource(new StringReader(xml)));
            Element root = document.getDocumentElement();
            if (root == null) {
                return null;
            }
            List<Service> services = new ArrayList<Service>();
            NodeList serviceNodes = root.getElementsByTagName("service");
            for (int i = 0; i < serviceNodes.getLength(); i++) {
                Element element = (Element) serviceNodes.item(i);
                services.add(new Service(
                        textOf(element, "serviceType"),
                        textOf(element, "serviceId"),
                        textOf(element, "controlURL"),
                        textOf(element, "eventSubURL"),
                        textOf(element, "SCPDURL")));
            }
            return new Device(
                    textOf(root, "friendlyName"),
                    textOf(root, "UDN"),
                    textOf(root, "deviceType"),
                    services);
        } catch (Exception e) {
            return null;
        }
    }

    /** 关掉外部实体与外部参数，避免设备描述带着我们读本地文件。特征不支持时安静跳过。 */
    private static void harden(DocumentBuilderFactory factory) {
        setFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
        setFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
        setFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
    }

    private static void setFeature(DocumentBuilderFactory factory, String name, boolean value) {
        try {
            factory.setFeature(name, value);
        } catch (Exception ignored) {
            // 某些解析器不认这个特征；不认就保持默认，不影响正常解析。
        }
    }

    /** 取作用域内第一个指定标签的文本；找不到或为空白返回 {@code null}。 */
    private static String textOf(Element scope, String tag) {
        NodeList nodes = scope.getElementsByTagName(tag);
        if (nodes.getLength() == 0) {
            return null;
        }
        String value = nodes.item(0).getTextContent();
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
