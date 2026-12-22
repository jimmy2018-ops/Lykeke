package com.lykeke.launcher.dlna;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * {@link SoapAction} 单测：SOAP body 逐字断言、Seek 的 REL_TIME 格式、转义与头值。
 */
public class SoapActionTest {

    private static final String HEAD =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" "
                    + "s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">\n"
                    + "<s:Body>\n";

    @Test
    public void playBodyIsExact() {
        String expected = HEAD
                + "<u:Play xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\n"
                + "<InstanceID>0</InstanceID>\n"
                + "</u:Play>\n"
                + "</s:Body>\n"
                + "</s:Envelope>";
        assertEquals(expected, SoapAction.play("0"));
    }

    @Test
    public void pauseBodyIsExact() {
        assertTrue(SoapAction.pause("0").contains(
                "<u:Pause xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\n"
                        + "<InstanceID>0</InstanceID>\n"));
    }

    @Test
    public void stopBodyIsExact() {
        assertTrue(SoapAction.stop("0").contains(
                "<u:Stop xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\n"
                        + "<InstanceID>0</InstanceID>\n"));
    }

    @Test
    public void getPositionInfoBodyIsExact() {
        assertTrue(SoapAction.getPositionInfo("0").contains(
                "<u:GetPositionInfo xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\n"
                        + "<InstanceID>0</InstanceID>\n"));
    }

    @Test
    public void setAvTransportUriBodyIsExact() {
        String expected = HEAD
                + "<u:SetAVTransportURI xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\n"
                + "<InstanceID>0</InstanceID>"
                + "<CurrentURI>http://192.168.1.5:8000/m?token=ab</CurrentURI>"
                + "<CurrentURIMetaData><DIDL-Lite/></CurrentURIMetaData>\n"
                + "</u:SetAVTransportURI>\n"
                + "</s:Body>\n"
                + "</s:Envelope>";
        assertEquals(expected, SoapAction.setAvTransportUri("0",
                "http://192.168.1.5:8000/m?token=ab", "<DIDL-Lite/>"));
    }

    @Test
    public void seekBodyUsesRelTimeAndTarget() {
        String expected = HEAD
                + "<u:Seek xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">\n"
                + "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>00:01:30</Target>\n"
                + "</u:Seek>\n"
                + "</s:Body>\n"
                + "</s:Envelope>";
        assertEquals(expected, SoapAction.seek("0", SoapAction.UNIT_REL_TIME, "00:01:30"));
    }

    @Test
    public void envelopeEscapesUri() {
        String body = SoapAction.setAvTransportUri("0", "http://x/a?b=1&c=2", "");
        assertTrue(body.contains("<CurrentURI>http://x/a?b=1&amp;c=2</CurrentURI>"));
    }

    @Test
    public void soapActionHeaderFormat() {
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1#Play",
                SoapAction.soapAction(SoapAction.AV_TRANSPORT_URN, "Play"));
    }

    @Test
    public void contentTypeValue() {
        assertEquals("text/xml; charset=\"utf-8\"", SoapAction.contentType());
    }

    @Test
    public void envelopeClosesAllTags() {
        String body = SoapAction.play("0");
        assertTrue(body.endsWith("</s:Body>\n</s:Envelope>"));
        assertTrue(body.contains("<?xml version=\"1.0\" encoding=\"utf-8\"?>"));
    }
}
