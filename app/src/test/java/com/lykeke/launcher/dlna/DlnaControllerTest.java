package com.lykeke.launcher.dlna;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * {@link DlnaController} 单测：发现解析、会话结束清设备、关发现不关投屏、切歌清旧会话、
 * Seek 的 REL_TIME 格式。网络全用假实现，不碰真 socket。
 */
public class DlnaControllerTest {

    private static final Executor DIRECT = new Executor() {
        @Override
        public void execute(Runnable command) {
            command.run();
        }
    };

    private static final String LOCATION = "http://192.168.1.20:8200/desc.xml";

    private static String deviceXml(String friendlyName, String controlUrl) {
        return "<?xml version=\"1.0\"?>"
                + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">"
                + "<device>"
                + "<deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>"
                + "<friendlyName>" + friendlyName + "</friendlyName>"
                + "<UDN>uuid:" + friendlyName + "</UDN>"
                + "<serviceList><service>"
                + "<serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>"
                + "<serviceId>urn:upnp-org:serviceId:AVTransport</serviceId>"
                + "<controlURL>" + controlUrl + "</controlURL>"
                + "</service></serviceList>"
                + "</device></root>";
    }

    private static String deviceXmlWithoutAvTransport() {
        return "<?xml version=\"1.0\"?>"
                + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\">"
                + "<device><friendlyName>无投屏</friendlyName>"
                + "<serviceList><service>"
                + "<serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>"
                + "<controlURL>/RenderingControl/Control</controlURL>"
                + "</service></serviceList></device></root>";
    }

    private static String ssdpResponse(String location, String st) {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 200 OK\r\n");
        if (location != null) {
            sb.append("LOCATION: ").append(location).append("\r\n");
        }
        sb.append("ST: ").append(st).append("\r\n");
        sb.append("USN: uuid:test\r\n\r\n");
        return sb.toString();
    }

    private static DeviceDescription.Device device(String friendlyName, String controlUrl) {
        return DeviceDescription.parse(deviceXml(friendlyName, controlUrl));
    }

    private static DidlLite.Track track() {
        return new DidlLite.Track("歌", "艺术家", "专辑", "http://old/a.mp3", "audio/mpeg", 184);
    }

    /** 记录所有 SOAP POST，并可按 location 返回设备描述。 */
    private static final class FakeSoap implements SoapPoster {

        final List<String[]> posts = new ArrayList<String[]>();

        final Map<String, String> descriptions = new HashMap<String, String>();

        String defaultDescription = "";

        String postResponse = "<Envelope/>";

        @Override
        public String post(String url, String soapAction, String body) {
            posts.add(new String[]{url, soapAction, body});
            return postResponse;
        }

        @Override
        public String get(String url) {
            String description = descriptions.get(url);
            return description == null ? defaultDescription : description;
        }

        List<String> actions() {
            List<String> actions = new ArrayList<String>();
            for (String[] post : posts) {
                int hash = post[1].indexOf('#');
                actions.add(hash >= 0 ? post[1].substring(hash + 1) : post[1]);
            }
            return actions;
        }

        String bodyOf(String action) {
            for (String[] post : posts) {
                if (post[1].endsWith("#" + action)) {
                    return post[2];
                }
            }
            return null;
        }
    }

    private static final class FakeSsdp implements SsdpTransport {

        final List<String> responses = new ArrayList<String>();

        String lastRequest;

        int lastTimeout;

        @Override
        public List<String> search(String request, int timeoutMillis) {
            lastRequest = request;
            lastTimeout = timeoutMillis;
            return new ArrayList<String>(responses);
        }

        @Override
        public void close() {
        }
    }

    private static final class FakeMedia implements DlnaMediaHost {

        String token;

        final String baseUrl = "http://127.0.0.1:9999";

        boolean started;

        boolean stopped;

        @Override
        public void start(String token) {
            this.token = token;
            this.started = true;
            this.stopped = false;
        }

        @Override
        public String baseUrl() {
            return baseUrl;
        }

        @Override
        public void stop() {
            this.stopped = true;
        }
    }

    private static final class RecordingListener implements DlnaController.Listener {

        boolean discovering;

        final List<DeviceDescription.Device> devices = new ArrayList<DeviceDescription.Device>();

        boolean casting;

        DeviceDescription.Device castingDevice;

        final List<String> errors = new ArrayList<String>();

        @Override
        public void onDiscoveringChanged(boolean discovering) {
            this.discovering = discovering;
        }

        @Override
        public void onDevicesChanged(List<DeviceDescription.Device> devices) {
            this.devices.clear();
            this.devices.addAll(devices);
        }

        @Override
        public void onCastingChanged(boolean casting, DeviceDescription.Device device) {
            this.casting = casting;
            this.castingDevice = device;
        }

        @Override
        public void onError(String message) {
            errors.add(message);
        }
    }

    private static final class Fixture {

        final FakeSsdp ssdp = new FakeSsdp();

        final FakeSoap soap = new FakeSoap();

        final FakeMedia media = new FakeMedia();

        final RecordingListener listener = new RecordingListener();

        DlnaController controller() {
            return new DlnaController(ssdp, soap, media, listener, DIRECT);
        }

        void oneDevice() {
            ssdp.responses.add(ssdpResponse(LOCATION,
                    "urn:schemas-upnp-org:device:MediaRenderer:1"));
            soap.descriptions.put(LOCATION, deviceXml("客厅音箱", "/AVTransport/Control"));
        }
    }

    @Test
    public void startDiscoveryParsesDevicesAndNotifies() {
        Fixture f = new Fixture();
        f.oneDevice();
        DlnaController controller = f.controller();

        controller.startDiscovery();

        assertFalse(controller.isDiscovering());
        assertEquals(1, controller.devices().size());
        assertEquals("客厅音箱", controller.devices().get(0).friendlyName());
        assertEquals("/AVTransport/Control", controller.devices().get(0).avTransportControlUrl());
        assertEquals(1, f.listener.devices.size());
        assertEquals(SsdpMessage.TIMEOUT_MILLIS, f.ssdp.lastTimeout);
    }

    @Test
    public void discoverySkipsNonUpnpAndMissingLocation() {
        Fixture f = new Fixture();
        f.ssdp.responses.add(ssdpResponse(LOCATION, "ssdp:all"));
        f.ssdp.responses.add(ssdpResponse(null, "urn:schemas-upnp-org:device:MediaRenderer:1"));
        f.oneDevice();
        DlnaController controller = f.controller();

        controller.startDiscovery();

        assertEquals(1, controller.devices().size());
    }

    @Test
    public void discoverySkipsDeviceWithoutAvTransport() {
        Fixture f = new Fixture();
        f.ssdp.responses.add(ssdpResponse(LOCATION,
                "urn:schemas-upnp-org:device:MediaRenderer:1"));
        f.soap.descriptions.put(LOCATION, deviceXmlWithoutAvTransport());
        DlnaController controller = f.controller();

        controller.startDiscovery();

        assertTrue(controller.devices().isEmpty());
    }

    @Test
    public void stopDiscoveryClearsDevicesButKeepsCasting() {
        Fixture f = new Fixture();
        f.oneDevice();
        DlnaController controller = f.controller();
        controller.startDiscovery();
        DeviceDescription.Device device = controller.devices().get(0);
        controller.cast(device, track());
        assertTrue(controller.isCasting());

        controller.stopDiscovery();

        assertFalse(controller.isDiscovering());
        assertTrue(controller.devices().isEmpty());
        assertTrue(controller.isCasting());
        assertNotNull(controller.castingDevice());
        assertFalse(f.media.stopped);
    }

    @Test
    public void castStartsMediaAndPostsSetUriThenPlay() {
        Fixture f = new Fixture();
        DlnaController controller = f.controller();
        DeviceDescription.Device device = device("客厅音箱", "/AVTransport/Control");

        controller.cast(device, track());

        assertTrue(f.media.started);
        assertNotNull(f.media.token);
        assertEquals(2, f.soap.posts.size());
        assertEquals("SetAVTransportURI", f.soap.actions().get(0));
        assertEquals("Play", f.soap.actions().get(1));
        String setBody = f.soap.bodyOf("SetAVTransportURI");
        assertTrue(setBody.contains("http://127.0.0.1:9999/media/" + f.media.token));
        assertTrue(controller.isCasting());
    }

    @Test
    public void castingNewTrackStopsOldSessionFirst() {
        Fixture f = new Fixture();
        DlnaController controller = f.controller();
        DeviceDescription.Device first = device("音箱A", "/AVTransport/A");
        DeviceDescription.Device second = device("音箱B", "/AVTransport/B");

        controller.cast(first, track());
        controller.cast(second, track());

        List<String> actions = f.soap.actions();
        assertEquals(5, actions.size());
        assertEquals("SetAVTransportURI", actions.get(0));
        assertEquals("Play", actions.get(1));
        assertEquals("Stop", actions.get(2));
        assertEquals("SetAVTransportURI", actions.get(3));
        assertEquals("Play", actions.get(4));
        assertEquals("/AVTransport/A", f.soap.posts.get(2)[0]);
        assertEquals("/AVTransport/B", f.soap.posts.get(3)[0]);
        assertEquals(second, controller.castingDevice());
    }

    @Test
    public void stopCastStopsDeviceAndMedia() {
        Fixture f = new Fixture();
        DlnaController controller = f.controller();
        controller.cast(device("客厅音箱", "/AVTransport/Control"), track());

        controller.stopCast();

        assertFalse(controller.isCasting());
        assertNull(controller.castingDevice());
        assertTrue(f.media.stopped);
        assertEquals("Stop", f.soap.actions().get(2));
    }

    @Test
    public void playPauseUseCorrectActions() {
        Fixture f = new Fixture();
        DlnaController controller = f.controller();
        controller.cast(device("客厅音箱", "/AVTransport/Control"), track());

        controller.play();
        controller.pause();

        List<String> actions = f.soap.actions();
        assertEquals("Play", actions.get(2));
        assertEquals("Pause", actions.get(3));
    }

    @Test
    public void seekUsesRelTimeFormat() {
        Fixture f = new Fixture();
        DlnaController controller = f.controller();
        controller.cast(device("客厅音箱", "/AVTransport/Control"), track());

        controller.seek(90L);

        String body = f.soap.bodyOf("Seek");
        assertNotNull(body);
        assertTrue(body.contains("<Unit>REL_TIME</Unit>"));
        assertTrue(body.contains("<Target>00:01:30</Target>"));
    }

    @Test
    public void positionInfoReturnsResponse() {
        Fixture f = new Fixture();
        f.soap.postResponse = "<PositionInfo><AbsolutePosition>30</AbsolutePosition></PositionInfo>";
        DlnaController controller = f.controller();
        controller.cast(device("客厅音箱", "/AVTransport/Control"), track());

        String result = controller.positionInfo();

        assertNotNull(result);
        assertTrue(result.contains("AbsolutePosition"));
    }

    @Test
    public void positionInfoNullWhenNotCasting() {
        Fixture f = new Fixture();
        DlnaController controller = f.controller();
        assertNull(controller.positionInfo());
    }

    @Test
    public void releaseStopsCastAndDiscovery() {
        Fixture f = new Fixture();
        f.oneDevice();
        DlnaController controller = f.controller();
        controller.startDiscovery();
        controller.cast(controller.devices().get(0), track());

        controller.release();

        assertFalse(controller.isCasting());
        assertFalse(controller.isDiscovering());
        assertTrue(controller.devices().isEmpty());
        assertTrue(f.media.stopped);
    }
}
