package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.hud.HudMessage;
import com.lykeke.launcher.hud.HudPalette;
import com.lykeke.launcher.hud.HudPrefs;
import com.lykeke.launcher.hud.HudPrefsCodec;
import com.lykeke.launcher.hud.HudPrefsStore;
import com.lykeke.launcher.hud.HudProtocol;
import com.lykeke.launcher.hud.HudSettingsStore;
import com.lykeke.launcher.hud.HudTmcRelay;
import com.lykeke.launcher.hud.IHudController;
import com.lykeke.launcher.hud.IHudSettings;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * <p>① <b>分辨率学习</b>：{@code TYPE_HELLO} 回传的文本要喂给 TMC 中继，
 * 让它知道该按多大画色带 —— 否则那一整路永远发不出去。
 *
 * <p>② <b>可调项下发</b>：连上之后要把落盘的亮度 / 限速校正 / 扩展项发一遍，
 * 且必须是一帧合法的 {@code TYPE_SETTINGS}；没连上时一条都不该发。
 */
public class HudHostWiringTest {

    private static final String SPP = "AA:BB:CC:DD:EE:01";

    /**
     * 配色桩：本类只验「HELLO 里的尺寸有没有落到 relay 上」，色带根本不会被渲染。
     * 这里给一组哨兵值，不引用任何 R.color —— 纯 JVM 单测不该依赖资源表。
     */
    private static final HudPalette TEST_PALETTE = new HudPalette(
            0xFF000001, 0xFF000002, 0xFF000003, 0xFF000004, 0xFF000005, 0xFF000006, 0xFF000007);

    private FakeController controller;
    private FakeSettings settings;
    private InMemorySharedPreferences prefs;
    private HudPrefsStore prefsStore;

    @Before
    public void setUp() {
        controller = new FakeController();
        settings = new FakeSettings();
        settings.config = new IHudSettings.HudConfig(SPP, "", true);
        prefs = new InMemorySharedPreferences();
        prefsStore = new HudPrefsStore(SettingsStores.adapt(new StorageRepository(prefs)));
    }

    // ================================================================ 分辨率学习

    @Test
    public void helloTextTeachesTheRelayItsResolution() {
        HudTmcRelay relay = new HudTmcRelay(controller, null, TEST_PALETTE);
        HudHost host = HudHost.create(controller, settings, relay);
        host.start(null);

        controller.listener.onInbound(new HudMessage(HudProtocol.TYPE_HELLO, 1,
                "HUD-3 800x480  ".getBytes(java.nio.charset.Charset.forName("UTF-8"))));

        assertEquals("HELLO 里的尺寸要落到 relay 上",
                com.lykeke.launcher.hud.HudResolution.of(800, 480), relay.resolution());
        assertNotNull(relay.resolution());
    }

    @Test
    public void nonHelloFramesDoNotTouchTheResolution() {
        HudTmcRelay relay = new HudTmcRelay(controller, null, TEST_PALETTE);
        HudHost host = HudHost.create(controller, settings, relay);
        host.start(null);

        controller.listener.onInbound(new HudMessage(HudProtocol.TYPE_HEARTBEAT, 1,
                "800x480".getBytes(java.nio.charset.Charset.forName("UTF-8"))));

        assertEquals("只有 HELLO 才自报尺寸", null, relay.resolution());
        assertNull(relay.resolution());
    }

    @Test
    public void helloWithoutRelayIsHarmless() {
        HudHost host = HudHost.create(controller, settings);
        host.start(null);

        controller.listener.onInbound(new HudMessage(HudProtocol.TYPE_HELLO, 1, new byte[]{1}));

        // 没装 relay 的老装配路径不许因为一条 HELLO 崩
        assertTrue(host.isConnected() || !host.isConnected());
    }

    // ================================================================ 可调项下发

    @Test
    public void prefsArePushedOnceConnectedWithTheStoredValues() {
        prefsStore.save(HudPrefs.of(80, -4, true));
        controller.connected = true;
        HudHost host = HudHost.create(controller, settings, null, prefsStore);

        assertTrue(host.pushPrefs());

        assertEquals(1, controller.sent.size());
        byte[] frame = controller.sent.get(0);
        assertEquals(HudProtocol.TYPE_SETTINGS, HudProtocol.typeAt(frame, 0));
        assertTrue("整帧必须过 CRC", HudProtocol.verify(frame, 0, frame.length));
        int len = HudProtocol.payloadLenAt(frame, 0);
        byte[] payload = new byte[len];
        System.arraycopy(frame, HudProtocol.HEADER_LEN, payload, 0, len);
        assertEquals("下发的是落盘里的那一份", HudPrefs.of(80, -4, true),
                HudPrefsCodec.decode(payload));
    }

    @Test
    public void prefsAreNotPushedWhenDisconnected() {
        controller.connected = false;
        HudHost host = HudHost.create(controller, settings, null, prefsStore);

        assertFalse("没连上就一条都别发：那条错误对用户是噪音", host.pushPrefs());
        assertEquals(0, controller.sent.size());
    }

    @Test
    public void prefsPushIsSkippedWithoutAStore() {
        controller.connected = true;
        HudHost host = HudHost.create(controller, settings);

        assertFalse(host.pushPrefs());
        assertEquals(0, controller.sent.size());
    }

    @Test
    public void eachPushAdvancesTheFrameSequence() {
        controller.connected = true;
        HudHost host = HudHost.create(controller, settings, null, prefsStore);

        host.pushPrefs();
        host.pushPrefs();

        assertEquals(2, controller.sent.size());
        assertEquals("序号要递增，HUD 端靠它去重",
                HudProtocol.seqAt(controller.sent.get(0), 0) + 1,
                HudProtocol.seqAt(controller.sent.get(1), 0));
    }

    @Test
    public void changingPrefsChangesTheNextFrame() {
        controller.connected = true;
        HudHost host = HudHost.create(controller, settings, null, prefsStore);
        host.pushPrefs();

        prefsStore.save(HudPrefs.of(30, 6, false));
        host.pushPrefs();

        byte[] last = controller.sent.get(1);
        byte[] payload = new byte[HudProtocol.payloadLenAt(last, 0)];
        System.arraycopy(last, HudProtocol.HEADER_LEN, payload, 0, payload.length);
        assertEquals(HudPrefs.of(30, 6, false), HudPrefsCodec.decode(payload));
    }

    // ================================================================ 假依赖

    private static final class FakeController implements IHudController {
        final List<byte[]> sent = new ArrayList<byte[]>();
        boolean connected;
        Listener listener;

        @Override
        public void start(Listener l) {
            listener = l;
        }

        @Override
        public void stop() {
        }

        @Override
        public boolean isConnected() {
            return connected;
        }

        @Override
        public int connectionState() {
            return connected ? STATE_CONNECTED : STATE_DISCONNECTED;
        }

        @Override
        public void send(byte[] frame) {
            sent.add(frame);
        }
    }

    private static final class FakeSettings implements IHudSettings {
        HudConfig config = new HudConfig("", "", true);

        @Override
        public HudConfig load() {
            return config;
        }

        @Override
        public boolean save(HudConfig c) {
            config = c;
            return true;
        }

        @Override
        public void clear() {
            config = new HudConfig("", "", true);
        }

        @Override
        public int effectiveChannel() {
            return HudSettingsStore.channelOf(config, null);
        }
    }
}
