package com.lykeke.launcher.dlna;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link SsdpMessage} 单测：M-SEARCH 报文逐字断言 + 响应解析的正常 / 缺字段 / 非 UPnP 分支。
 */
public class SsdpMessageTest {

    @Test
    public void mSearchWireFormatIsExact() {
        String expected = "M-SEARCH * HTTP/1.1\r\n"
                + "HOST: 239.255.255.250:1900\r\n"
                + "MAN: \"SSDP:DISCOVER\"\r\n"
                + "MX: 3\r\n"
                + "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n"
                + "USER-AGENT: Lykeke-Dlna/1.0\r\n"
                + "\r\n";
        assertEquals(expected, SsdpMessage.mSearch());
    }

    @Test
    public void mSearchDefaultsToMediaRendererAndMxThree() {
        String request = SsdpMessage.mSearch();
        assertTrue(request.contains("MX: 3\r\n"));
        assertTrue(request.contains("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n"));
        assertTrue(request.startsWith("M-SEARCH * HTTP/1.1\r\n"));
        assertTrue(request.endsWith("\r\n\r\n"));
    }

    @Test
    public void mSearchHonoursCustomStAndMx() {
        String request = SsdpMessage.mSearch("ssdp:all", 5);
        assertTrue(request.contains("MX: 5\r\n"));
        assertTrue(request.contains("ST: ssdp:all\r\n"));
    }

    @Test
    public void parseReadsLocationUsnAndSt() {
        SsdpMessage.Response response = SsdpMessage.parse(
                "HTTP/1.1 200 OK\r\n"
                        + "LOCATION: http://192.168.1.20:8200/desc.xml\r\n"
                        + "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n"
                        + "USN: uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1\r\n"
                        + "\r\n");
        assertEquals("http://192.168.1.20:8200/desc.xml", response.location());
        assertEquals("uuid:abc::urn:schemas-upnp-org:device:MediaRenderer:1", response.usn());
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", response.st());
        assertTrue(response.isUpnp());
    }

    @Test
    public void parseKeepsFieldsWhenLocationMissing() {
        SsdpMessage.Response response = SsdpMessage.parse(
                "HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n");
        assertNull(response.location());
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", response.st());
        assertTrue(response.isUpnp());
    }

    @Test
    public void parseNonUpnpDeviceIsNotUpnp() {
        SsdpMessage.Response response = SsdpMessage.parse(
                "HTTP/1.1 200 OK\r\nLOCATION: http://x/desc.xml\r\nST: ssdp:all\r\n\r\n");
        assertFalse(response.isUpnp());
        assertEquals("ssdp:all", response.st());
    }

    @Test
    public void parseMissingStIsNotUpnp() {
        SsdpMessage.Response response = SsdpMessage.parse(
                "HTTP/1.1 200 OK\r\nLOCATION: http://x/desc.xml\r\n\r\n");
        assertNull(response.st());
        assertFalse(response.isUpnp());
    }

    @Test
    public void parseHeaderNamesAreCaseInsensitive() {
        SsdpMessage.Response response = SsdpMessage.parse(
                "HTTP/1.1 200 OK\r\nlocation: http://x/d.xml\r\nusn: uuid:1\r\nst: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n");
        assertEquals("http://x/d.xml", response.location());
        assertEquals("uuid:1", response.usn());
        assertTrue(response.isUpnp());
    }

    @Test
    public void parseToleratesLfOnlyLineEndings() {
        SsdpMessage.Response response = SsdpMessage.parse(
                "HTTP/1.1 200 OK\nLOCATION: http://x/d.xml\nST: urn:schemas-upnp-org:device:MediaRenderer:1\n\n");
        assertEquals("http://x/d.xml", response.location());
        assertTrue(response.isUpnp());
    }

    @Test
    public void parseBlankOrNullReturnsNull() {
        assertNull(SsdpMessage.parse(null));
        assertNull(SsdpMessage.parse(""));
        assertNull(SsdpMessage.parse("   \r\n"));
    }
}
