package com.lykeke.launcher.dlna;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/**
 * {@link DeviceDescription} 单测：正常解析、缺 AVTransport、多 service、畸形输入。
 */
public class DeviceDescriptionTest {

    private static final String DESC =
            "<?xml version=\"1.0\"?>"
                    + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">"
                    + "<device>"
                    + "<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>"
                    + "<friendlyName>客厅音箱</friendlyName>"
                    + "<UDN>uuid:1234-5678</UDN>"
                    + "<serviceList>"
                    + "<service>"
                    + "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>"
                    + "<serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>"
                    + "<controlURL>/AVTransport/Control</controlURL>"
                    + "<eventSubURL>/AVTransport/Event</eventSubURL>"
                    + "<SCPDURL>/AVTransport/scpd.xml</SCPDURL>"
                    + "</service>"
                    + "</serviceList>"
                    + "</device></root>";

    @Test
    public void parsesFriendlyNameUdnAndDeviceType() {
        DeviceDescription.Device device = DeviceDescription.parse(DESC);
        assertNotNull(device);
        assertEquals("客厅音箱", device.friendlyName());
        assertEquals("uuid:1234-5678", device.udn());
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", device.deviceType());
    }

    @Test
    public void findsAvTransportControlUrl() {
        DeviceDescription.Device device = DeviceDescription.parse(DESC);
        assertNotNull(device);
        assertEquals("/AVTransport/Control", device.avTransportControlUrl());
    }

    @Test
    public void returnsNullWhenAvTransportMissing() {
        String xml = DESC.replace(
                "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>",
                "<serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>")
                .replace("<controlURL>/AVTransport/Control</controlURL>",
                        "<controlURL>/RenderingControl/Control</controlURL>");
        DeviceDescription.Device device = DeviceDescription.parse(xml);
        assertNotNull(device);
        assertNull(device.avTransportControlUrl());
    }

    @Test
    public void returnsNullWhenAvTransportHasNoControlUrl() {
        String xml = DESC.replace("<controlURL>/AVTransport/Control</controlURL>", "");
        DeviceDescription.Device device = DeviceDescription.parse(xml);
        assertNotNull(device);
        assertNull(device.avTransportControlUrl());
    }

    @Test
    public void keepsAllServicesInOrder() {
        String xml = DESC.replace("</serviceList>",
                "<service>"
                        + "<serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>"
                        + "<serviceId>urn:upnp-org:serviceId:RenderingControl</serviceId>"
                        + "<controlURL>/RenderingControl/Control</controlURL>"
                        + "</service>"
                        + "</serviceList>");
        DeviceDescription.Device device = DeviceDescription.parse(xml);
        assertNotNull(device);
        List<DeviceDescription.Service> services = device.services();
        assertEquals(2, services.size());
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1",
                services.get(0).serviceType());
        assertEquals("urn:schemas-upnp-org:service:RenderingControl:1",
                services.get(1).serviceType());
        assertEquals("/AVTransport/Control", device.avTransportControlUrl());
    }

    @Test
    public void returnsNullForMalformedXml() {
        assertNull(DeviceDescription.parse("<root><device>"));
        assertNull(DeviceDescription.parse("not xml at all"));
    }

    @Test
    public void returnsNullForNullOrBlank() {
        assertNull(DeviceDescription.parse(null));
        assertNull(DeviceDescription.parse(""));
        assertNull(DeviceDescription.parse("   "));
    }

    @Test
    public void parsesServiceFields() {
        DeviceDescription.Device device = DeviceDescription.parse(DESC);
        assertNotNull(device);
        DeviceDescription.Service service = device.services().get(0);
        assertEquals("urn:upnp-org:serviceId:AVTransport", service.serviceId());
        assertEquals("/AVTransport/Event", service.eventSubUrl());
        assertEquals("/AVTransport/scpd.xml", service.scpdUrl());
        assertTrue(service.controlUrl().startsWith("/AVTransport"));
    }
}
